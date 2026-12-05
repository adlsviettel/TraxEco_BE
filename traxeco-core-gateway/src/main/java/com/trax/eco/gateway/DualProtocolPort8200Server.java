package com.trax.eco.gateway;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.boot.web.servlet.server.ConfigurableServletWebServerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyFactory;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Dual-Protocol (HTTP + HTTPS / WS + WSS) Port Unification Listener on Port 8200.
 * Allows Port 8200 to simultaneously accept:
 *   - https://192.168.14.10:8200/api/... and wss://192.168.14.10:8200/ws-qc
 *   - http://192.168.14.10:8200/api/...  and ws://192.168.14.10:8200/ws-qc
 * by inspecting the first byte of each incoming TCP connection (0x16 = TLS Handshake).
 *
 * Also automatically detects Apache's SSL certificate & private key on the server
 * (if present) so browsers that already trust https://192.168.14.10:443 immediately
 * trust https://192.168.14.10:8200 without any extra certificate warning.
 */
@Configuration
public class DualProtocolPort8200Server {

    private static final Logger log = LoggerFactory.getLogger(DualProtocolPort8200Server.class);

    @Value("${traxeco.gateway.public-port:8200}")
    private int publicPort;

    @Value("${traxeco.gateway.internal-http-port:18200}")
    private int internalHttpPort;

    private volatile boolean running = false;
    private ServerSocket serverSocket;
    private final ExecutorService executor = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "gw-dual-8200");
        t.setDaemon(true);
        return t;
    });

    @Bean
    public WebServerFactoryCustomizer<ConfigurableServletWebServerFactory> gatewayTomcatInternalPortCustomizer() {
        return factory -> {
            log.info("Binding internal Tomcat HTTP connector to 127.0.0.1:{} (Public HTTP+HTTPS port: {})",
                    internalHttpPort, publicPort);
            factory.setPort(internalHttpPort);
        };
    }

    @EventListener(ApplicationReadyEvent.class)
    public void startDualProtocolServer() {
        if (publicPort <= 0 || publicPort == internalHttpPort) {
            log.info("DualProtocolPort8200Server skipped (publicPort={}, internalHttpPort={})", publicPort, internalHttpPort);
            return;
        }
        try {
            SSLSocketFactory sslSocketFactory = buildSslContext().getSocketFactory();
            serverSocket = new ServerSocket();
            serverSocket.setReuseAddress(true);
            serverSocket.bind(new InetSocketAddress("0.0.0.0", publicPort), 1024);
            running = true;

            log.info("==================================================================");
            log.info("TraxEco Core Gateway Dual-Protocol Listener ACTIVE on Port {}", publicPort);
            log.info("  -> HTTPS / WSS : https://0.0.0.0:{}/api", publicPort);
            log.info("  -> HTTP  / WS  : http://0.0.0.0:{}/api", publicPort);
            log.info("  -> Internal Tomcat HTTP loop: 127.0.0.1:{}", internalHttpPort);
            log.info("==================================================================");

            executor.submit(() -> acceptLoop(sslSocketFactory));
        } catch (Exception e) {
            log.error("Failed to start DualProtocolPort8200Server on port {}: {}", publicPort, e.getMessage(), e);
        }
    }

    private void acceptLoop(SSLSocketFactory sslSocketFactory) {
        while (running && serverSocket != null && !serverSocket.isClosed()) {
            try {
                Socket clientSocket = serverSocket.accept();
                executor.submit(() -> handleConnection(clientSocket, sslSocketFactory));
            } catch (IOException e) {
                if (running) {
                    log.debug("Accept error on port {}: {}", publicPort, e.getMessage());
                }
            }
        }
    }

    private void handleConnection(Socket rawClient, SSLSocketFactory sslSocketFactory) {
        Socket activeClient = rawClient;
        Socket upstream = null;
        try {
            rawClient.setTcpNoDelay(true);
            rawClient.setSoTimeout(30_000);

            InputStream rawIn = rawClient.getInputStream();
            byte[] firstBuf = new byte[4096];
            int n;
            try {
                n = rawIn.read(firstBuf);
            } catch (IOException readEx) {
                closeQuietly(rawClient);
                return;
            }

            if (n <= 0) {
                // Empty TCP health check probe (e.g. ServiceManagerMain port check)
                closeQuietly(rawClient);
                return;
            }

            boolean isTls = (firstBuf[0] & 0xFF) == 0x16;

            final InputStream clientIn;
            final OutputStream clientOut;

            if (isTls) {
                SSLSocket sslSocket = (SSLSocket) sslSocketFactory.createSocket(
                        rawClient,
                        new ByteArrayInputStream(firstBuf, 0, n),
                        true
                );
                sslSocket.setUseClientMode(false);
                sslSocket.setSoTimeout(30_000);
                sslSocket.startHandshake();
                sslSocket.setSoTimeout(180_000);
                activeClient = sslSocket;
                clientIn = sslSocket.getInputStream();
                clientOut = sslSocket.getOutputStream();
            } else {
                rawClient.setSoTimeout(180_000);
                clientIn = rawIn;
                clientOut = rawClient.getOutputStream();
            }

            upstream = new Socket();
            upstream.setTcpNoDelay(true);
            upstream.setSoTimeout(180_000);
            upstream.connect(new InetSocketAddress("127.0.0.1", internalHttpPort), 5_000);

            final Socket finalUpstream = upstream;
            final Socket finalClient = activeClient;
            final InputStream upstreamIn = upstream.getInputStream();
            final OutputStream upstreamOut = upstream.getOutputStream();

            if (!isTls) {
                upstreamOut.write(firstBuf, 0, n);
                upstreamOut.flush();
            }

            Future<?> upstreamToClient = executor.submit(() -> {
                try {
                    pipe(upstreamIn, clientOut);
                } catch (IOException ignored) {
                } finally {
                    closeQuietly(finalClient);
                    closeQuietly(finalUpstream);
                }
            });

            try {
                pipe(clientIn, upstreamOut);
                try {
                    upstream.shutdownOutput();
                } catch (IOException ignored) {
                }
            } catch (IOException ignored) {
            }

            try {
                upstreamToClient.get();
            } catch (Exception ignored) {
            }
        } catch (Exception e) {
            log.debug("Connection error on port {}: {}", publicPort, e.getMessage());
        } finally {
            closeQuietly(activeClient);
            closeQuietly(upstream);
        }
    }

    private static void pipe(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[16384];
        int len;
        while ((len = in.read(buf)) != -1) {
            out.write(buf, 0, len);
            out.flush();
        }
    }

    private SSLContext buildSslContext() throws Exception {
        char[] password = "password".toCharArray();
        KeyStore keyStore = tryLoadApacheSslKeyStore(password);
        if (keyStore == null) {
            keyStore = KeyStore.getInstance("PKCS12");
            ClassPathResource resource = new ClassPathResource("keystore.p12");
            try (InputStream is = resource.getInputStream()) {
                keyStore.load(is, password);
            }
            log.info("Loaded bundled PKCS12 SSL keystore (classpath:keystore.p12) for port {}", publicPort);
        }

        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(keyStore, password);

        SSLContext sslContext = SSLContext.getInstance("TLS");
        sslContext.init(kmf.getKeyManagers(), null, null);
        return sslContext;
    }

    /**
     * Attempts to discover Apache's SSL certificate and private key on the Windows Server
     * so Port 8200 uses the exact same certificate as Port 443.
     */
    private KeyStore tryLoadApacheSslKeyStore(char[] password) {
        try {
            Set<File> apacheRoots = new LinkedHashSet<>();

            // 1. Discover from running httpd.exe process if present
            ProcessHandle.allProcesses().forEach(ph -> {
                try {
                    Optional<String> cmdOpt = ph.info().command();
                    if (cmdOpt.isPresent()) {
                        String cmd = cmdOpt.get();
                        if (cmd.toLowerCase().endsWith("httpd.exe")) {
                            File binDir = new File(cmd).getParentFile();
                            if (binDir != null && binDir.getParentFile() != null) {
                                apacheRoots.add(binDir.getParentFile());
                            }
                        }
                    }
                } catch (Exception ignored) {
                }
            });

            // 2. Common XAMPP / Apache directories
            String[] commonDirs = {
                    "C:/xampp/apache",
                    "D:/xampp/apache",
                    "E:/xampp/apache",
                    "C:/Apache24",
                    "D:/Apache24"
            };
            for (String dir : commonDirs) {
                File f = new File(dir);
                if (f.isDirectory()) {
                    apacheRoots.add(f);
                }
            }

            for (File root : apacheRoots) {
                File crtFile = null;
                File keyFile = null;

                File sslConf = new File(root, "conf/extra/httpd-ssl.conf");
                if (sslConf.isFile()) {
                    String content = Files.readString(sslConf.toPath(), StandardCharsets.UTF_8);
                    String crtPath = extractApacheDirective(content, "SSLCertificateFile");
                    String keyPath = extractApacheDirective(content, "SSLCertificateKeyFile");
                    if (crtPath != null) {
                        File f = resolveApachePath(root, crtPath);
                        if (f.isFile()) crtFile = f;
                    }
                    if (keyPath != null) {
                        File f = resolveApachePath(root, keyPath);
                        if (f.isFile()) keyFile = f;
                    }
                }

                if (crtFile == null) {
                    File defCrt = new File(root, "conf/ssl.crt/server.crt");
                    if (defCrt.isFile()) crtFile = defCrt;
                }
                if (keyFile == null) {
                    File defKey = new File(root, "conf/ssl.key/server.key");
                    if (defKey.isFile()) keyFile = defKey;
                }

                if (crtFile != null && keyFile != null && crtFile.isFile() && keyFile.isFile()) {
                    KeyStore ks = createKeyStoreFromPem(crtFile, keyFile, password);
                    if (ks != null) {
                        log.info("Loaded Apache SSL Certificate [{}] & Key [{}] for Port {}",
                                crtFile.getAbsolutePath(), keyFile.getAbsolutePath(), publicPort);
                        return ks;
                    }
                }
            }
        } catch (Exception e) {
            log.debug("Could not load Apache SSL cert, falling back to keystore.p12: {}", e.getMessage());
        }
        return null;
    }

    private static String extractApacheDirective(String confContent, String directive) {
        Pattern p = Pattern.compile("(?m)^\\s*" + Pattern.quote(directive) + "\\s+\"?([^\"#\\r\\n]+)\"?");
        Matcher m = p.matcher(confContent);
        if (m.find()) {
            return m.group(1).trim();
        }
        return null;
    }

    private static File resolveApachePath(File apacheRoot, String rawPath) {
        File f = new File(rawPath);
        if (f.isAbsolute() && f.isFile()) {
            return f;
        }
        return new File(apacheRoot, rawPath);
    }

    private static KeyStore createKeyStoreFromPem(File crtFile, File keyFile, char[] password) throws Exception {
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        List<Certificate> certs = new ArrayList<>();
        try (InputStream in = new FileInputStream(crtFile)) {
            Collection<? extends Certificate> parsed = cf.generateCertificates(in);
            certs.addAll(parsed);
        }
        if (certs.isEmpty()) {
            return null;
        }

        String keyPem = Files.readString(keyFile.toPath(), StandardCharsets.US_ASCII);
        PrivateKey privateKey = parsePemPrivateKey(keyPem);
        if (privateKey == null) {
            return null;
        }

        KeyStore ks = KeyStore.getInstance("PKCS12");
        ks.load(null, password);
        ks.setKeyEntry("traxeco", privateKey, password, certs.toArray(new Certificate[0]));
        return ks;
    }

    private static PrivateKey parsePemPrivateKey(String pem) throws Exception {
        if (pem.contains("-----BEGIN PRIVATE KEY-----")) {
            String base64 = pem
                    .replaceAll("-----BEGIN PRIVATE KEY-----", "")
                    .replaceAll("-----END PRIVATE KEY-----", "")
                    .replaceAll("\\s+", "");
            byte[] der = Base64.getDecoder().decode(base64);
            try {
                return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
            } catch (Exception e) {
                return KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(der));
            }
        } else if (pem.contains("-----BEGIN RSA PRIVATE KEY-----")) {
            String base64 = pem
                    .replaceAll("-----BEGIN RSA PRIVATE KEY-----", "")
                    .replaceAll("-----END RSA PRIVATE KEY-----", "")
                    .replaceAll("\\s+", "");
            byte[] pkcs1 = Base64.getDecoder().decode(base64);
            byte[] pkcs8 = wrapPkcs1ToPkcs8(pkcs1);
            return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
        }
        return null;
    }

    /**
     * Wraps a PKCS#1 RSA Private Key DER byte array into a PKCS#8 PrivateKeyInfo DER structure.
     */
    private static byte[] wrapPkcs1ToPkcs8(byte[] pkcs1) throws IOException {
        byte[] version = new byte[]{0x02, 0x01, 0x00};
        byte[] rsaAlgId = new byte[]{
                0x30, 0x0d,
                0x06, 0x09, 0x2a, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xf7, 0x0d, 0x01, 0x01, 0x01,
                0x05, 0x00
        };
        byte[] octetString = encodeDerTlv((byte) 0x04, pkcs1);
        ByteArrayOutputStream inner = new ByteArrayOutputStream();
        inner.write(version);
        inner.write(rsaAlgId);
        inner.write(octetString);
        return encodeDerTlv((byte) 0x30, inner.toByteArray());
    }

    private static byte[] encodeDerTlv(byte tag, byte[] value) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(tag);
        int len = value.length;
        if (len < 128) {
            out.write(len);
        } else if (len < 256) {
            out.write(0x81);
            out.write(len);
        } else if (len < 65536) {
            out.write(0x82);
            out.write((len >> 8) & 0xFF);
            out.write(len & 0xFF);
        } else {
            out.write(0x83);
            out.write((len >> 16) & 0xFF);
            out.write((len >> 8) & 0xFF);
            out.write(len & 0xFF);
        }
        out.write(value);
        return out.toByteArray();
    }

    @PreDestroy
    public void stopServer() {
        running = false;
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {
            }
        }
        executor.shutdownNow();
    }

    private static void closeQuietly(Socket s) {
        if (s != null) {
            try {
                s.close();
            } catch (IOException ignored) {
            }
        }
    }
}
