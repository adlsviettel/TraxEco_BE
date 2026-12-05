package com.trax.eco.gateway;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * High-performance Reverse Proxy Filter running inside traxeco-core-gateway (Port 8200).
 * Keeps 100% of external Frontend / PDA / APK endpoints on port 8200 while routing
 * each sub-application's traffic to its independent Windows Service (ports 8201..8209).
 * Includes automatic zero-downtime retry during single-module restarts.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class GatewayReverseProxyFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(GatewayReverseProxyFilter.class);

    private static final Set<String> HOP_BY_HOP_HEADERS = Set.of(
            "connection",
            "keep-alive",
            "proxy-authenticate",
            "proxy-authorization",
            "te",
            "trailer",
            "transfer-encoding",
            "upgrade",
            "host",
            "content-length",
            "expect"
    );

    private final HttpClient httpClient = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(3))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {

        String path = request.getRequestURI();
        int targetPort = resolveTargetPort(path);

        if (targetPort <= 0) {
            // Handled locally by traxeco-core-gateway (Port 8200)
            filterChain.doFilter(request, response);
            return;
        }

        // Fast-path CORS preflight so browser OPTIONS never blocks even if a child service is restarting
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            String origin = request.getHeader("Origin");
            response.setHeader("Access-Control-Allow-Origin", (origin != null && !origin.isBlank()) ? origin : "*");
            response.setHeader("Access-Control-Allow-Methods", "GET, POST, PUT, PATCH, DELETE, OPTIONS");
            response.setHeader("Access-Control-Allow-Headers", "*");
            response.setHeader("Access-Control-Expose-Headers", "authorization, content-disposition");
            response.setHeader("Access-Control-Allow-Credentials", "true");
            response.setHeader("Access-Control-Max-Age", "3600");
            response.setStatus(HttpServletResponse.SC_OK);
            return;
        }

        String rawQuery = request.getQueryString();
        String targetUriStr = "http://127.0.0.1:" + targetPort + path + (rawQuery != null && !rawQuery.isEmpty() ? "?" + rawQuery : "");

        byte[] requestBody = request.getInputStream().readAllBytes();
        String method = request.getMethod().toUpperCase();

        HttpRequest.BodyPublisher bodyPublisher = (requestBody.length > 0 && !"GET".equals(method) && !"HEAD".equals(method))
                ? HttpRequest.BodyPublishers.ofByteArray(requestBody)
                : ("POST".equals(method) || "PUT".equals(method) || "PATCH".equals(method)
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.noBody());

        HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                .uri(URI.create(targetUriStr))
                .timeout(Duration.ofMinutes(3))
                .method(method, bodyPublisher);

        Enumeration<String> headerNames = request.getHeaderNames();
        while (headerNames != null && headerNames.hasMoreElements()) {
            String headerName = headerNames.nextElement();
            if (headerName == null || HOP_BY_HOP_HEADERS.contains(headerName.toLowerCase())) {
                continue;
            }
            Enumeration<String> values = request.getHeaders(headerName);
            while (values != null && values.hasMoreElements()) {
                String val = values.nextElement();
                if (val != null) {
                    try {
                        reqBuilder.header(headerName, val);
                    } catch (IllegalArgumentException ignored) {
                        // Skip restricted headers
                    }
                }
            }
        }

        String clientIp = request.getHeader("X-Forwarded-For");
        if (clientIp == null || clientIp.isBlank()) {
            clientIp = request.getRemoteAddr();
        }
        reqBuilder.header("X-Forwarded-For", clientIp);
        reqBuilder.header("X-Forwarded-Port", String.valueOf(request.getServerPort()));
        reqBuilder.header("X-Forwarded-Proto", request.getScheme());

        HttpRequest upstreamRequest = reqBuilder.build();

        // Retry up to 10 times (400ms interval = ~4s window) if child service is mid-restart
        int maxAttempts = 10;
        HttpResponse<InputStream> upstreamResponse = null;
        Exception lastException = null;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                upstreamResponse = httpClient.send(upstreamRequest, HttpResponse.BodyHandlers.ofInputStream());
                break;
            } catch (ConnectException ce) {
                lastException = ce;
                if (attempt < maxAttempts) {
                    try {
                        Thread.sleep(400);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            } catch (Exception ex) {
                lastException = ex;
                break;
            }
        }

        if (upstreamResponse == null) {
            log.warn("Downstream module on port {} is unavailable for {} {}: {}",
                    targetPort, method, path, lastException != null ? lastException.getMessage() : "timeout");
            String origin = request.getHeader("Origin");
            response.setHeader("Access-Control-Allow-Origin", (origin != null && !origin.isBlank()) ? origin : "*");
            response.setHeader("Access-Control-Allow-Credentials", "true");
            response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
            response.setContentType("application/json;charset=UTF-8");
            String moduleName = resolveModuleName(targetPort);
            response.getWriter().write(
                    "{\"code\":503,\"success\":false,\"message\":\"Service [" + moduleName +
                    " - port " + targetPort + "] đang khởi động lại hoặc bảo trì. Vui lòng thử lại sau vài giây!\"}"
            );
            return;
        }

        response.setStatus(upstreamResponse.statusCode());
        HttpHeaders respHeaders = upstreamResponse.headers();
        for (Map.Entry<String, List<String>> entry : respHeaders.map().entrySet()) {
            String hName = entry.getKey();
            if (hName == null || hName.startsWith(":") || HOP_BY_HOP_HEADERS.contains(hName.toLowerCase())) {
                continue;
            }
            for (String hVal : entry.getValue()) {
                response.addHeader(hName, hVal);
            }
        }

        try (InputStream in = upstreamResponse.body();
             OutputStream out = response.getOutputStream()) {
            if (in != null) {
                in.transferTo(out);
            }
        }
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static volatile long lastRegistryMtime = -1L;
    private static volatile List<DynamicRouteRule> dynamicRules = List.of();
    private static final Map<Integer, String> dynamicPortNames = new ConcurrentHashMap<>();

    private record DynamicRouteRule(String prefix, int port) {}

    private static synchronized void reloadRegistryIfNeeded() {
        File regFile = new File("services-registry.json");
        if (!regFile.exists()) {
            return;
        }
        long mtime = regFile.lastModified();
        if (mtime == lastRegistryMtime) {
            return;
        }
        try {
            List<Map<String, Object>> list = MAPPER.readValue(regFile, new TypeReference<List<Map<String, Object>>>() {});
            List<DynamicRouteRule> rules = new ArrayList<>();
            for (Map<String, Object> item : list) {
                Object portObj = item.get("port");
                if (!(portObj instanceof Number portNum)) continue;
                int port = portNum.intValue();
                if (port <= 0 || port == 8200) continue;

                Object modObj = item.get("module");
                if (modObj != null) {
                    dynamicPortNames.put(port, String.valueOf(modObj));
                }

                Object routesObj = item.get("routes");
                if (routesObj instanceof List<?> routesList) {
                    for (Object rObj : routesList) {
                        if (rObj == null) continue;
                        String raw = String.valueOf(rObj).trim();
                        if (!raw.startsWith("/")) continue;
                        String clean = raw.replaceAll("/\\*\\*$", "").replaceAll("/\\*$", "").replaceAll("/+$", "");
                        if (clean.length() > 1 && !clean.equals("/api") && !clean.startsWith("/ws-qc")) {
                            rules.add(new DynamicRouteRule(clean, port));
                        }
                    }
                }
            }
            // Sort longer/more-specific prefixes first (e.g. /api/qc-accessory before /api/qc)
            rules.sort((a, b) -> Integer.compare(b.prefix().length(), a.prefix().length()));
            dynamicRules = List.copyOf(rules);
            lastRegistryMtime = mtime;
            log.info("Loaded {} dynamic route prefixes from services-registry.json", dynamicRules.size());
        } catch (Exception e) {
            log.warn("Failed to parse services-registry.json: {}", e.getMessage());
        }
    }

    public static int resolveTargetPort(String path) {
        if (path == null || !path.startsWith("/")) {
            return -1;
        }

        reloadRegistryIfNeeded();
        for (DynamicRouteRule rule : dynamicRules) {
            if (matchesPrefix(path, rule.prefix())) {
                return rule.port();
            }
        }

        if (!path.startsWith("/api/")) {
            return -1;
        }

        // Fallback built-in routing table:
        // 1. Port 8201: FGS-WH (Finished Goods Smart Warehouse)
        if (matchesPrefix(path, "/api/shipping")
                || matchesPrefix(path, "/api/location")
                || matchesPrefix(path, "/api/pack")
                || matchesPrefix(path, "/api/packing-plan")
                || matchesPrefix(path, "/api/pending-po")
                || matchesPrefix(path, "/api/plan-load")
                || matchesPrefix(path, "/api/inspection")
                || matchesPrefix(path, "/api/scan-history")
                || matchesPrefix(path, "/api/v2/label-config")
                || matchesPrefix(path, "/api/total-tv")) {
            return 8201;
        }

        // 2. Port 8202: Fabric-WH (Kho Vải)
        if (matchesPrefix(path, "/api/fabric-wh")) {
            return 8202;
        }

        // 3. Port 8209: COO, QC-Accessory & Accessory-WH (checked before /api/qc)
        if (matchesPrefix(path, "/api/coo")
                || matchesPrefix(path, "/api/qc-accessory")
                || matchesPrefix(path, "/api/accessory-wh")) {
            return 8209;
        }

        // 4. Port 8203: QCFB-WH (Kiểm Vải 4 Điểm & QC Inspection)
        if (matchesPrefix(path, "/api/qcfb")
                || matchesPrefix(path, "/api/qc")) {
            return 8203;
        }

        // 5. Port 8204: Clinic (Phòng Y Tế)
        if (matchesPrefix(path, "/api/clinic")) {
            return 8204;
        }

        // 6. Port 8205: F2S-Delivery (Factory-to-Sewing Delivery)
        if (matchesPrefix(path, "/api/f2s-delivery")
                || matchesPrefix(path, "/api/f2s")) {
            return 8205;
        }

        // 7. Port 8206: TCC Template
        if (matchesPrefix(path, "/api/tcc")) {
            return 8206;
        }

        // 8. Port 8207: IT-Inventory (INSW / CEISA / ERP)
        if (matchesPrefix(path, "/api/insw")
                || matchesPrefix(path, "/api/files")
                || matchesPrefix(path, "/api/master-data")
                || matchesPrefix(path, "/api/logs")
                || matchesPrefix(path, "/api/dashboard")) {
            return 8207;
        }

        // 9. Port 8208: RD-Material Library
        if (matchesPrefix(path, "/api/rd-items")) {
            return 8208;
        }

        // 10. Port 8210: adidas Factory API (Tech Docs sync + Style/PO viewer)
        if (matchesPrefix(path, "/api/factory-api")) {
            return 8210;
        }

        // 11. Port 8211: Kardex PowerPick Report API
        if (matchesPrefix(path, "/api/kardex")) {
            return 8211;
        }

        // Everything else (/api/auth, /api/accounts, /api/permissions, /api/factory-permissions,
        // /api/apps, /api/app-update, /api/tracking, /api/customers, /api/telegram, etc.)
        // is handled directly by traxeco-core-gateway on Port 8200.
        return -1;
    }

    private static boolean matchesPrefix(String path, String prefix) {
        return path.equals(prefix) || path.startsWith(prefix + "/");
    }

    public static String resolveModuleName(int port) {
        String dyn = dynamicPortNames.get(port);
        if (dyn != null && !dyn.isBlank()) {
            return dyn;
        }
        return switch (port) {
            case 8201 -> "traxeco-fgs-wh";
            case 8202 -> "traxeco-fabric-wh";
            case 8203 -> "traxeco-qcfb-wh";
            case 8204 -> "traxeco-clinic";
            case 8205 -> "traxeco-f2s-delivery";
            case 8206 -> "traxeco-tcc";
            case 8207 -> "traxeco-it-inventory";
            case 8208 -> "traxeco-rd-material";
            case 8209 -> "traxeco-coo-accessory";
            case 8210 -> "traxeco-factory-api";
            case 8211 -> "traxeco-kardex";
            default -> "traxeco-core-gateway";
        };
    }
}
