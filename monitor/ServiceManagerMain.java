import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.*;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Standalone Pure-Java Service Manager & Live Monitor for TraxEco Modular Backend.
 * Runs as a lightweight .jar (traxeco-service-manager.jar) on Windows Server with ZERO external dependencies!
 */
public class ServiceManagerMain {

    static class ModuleDef {
        final String key;
        final boolean isBuiltIn;
        final boolean isLibrary;
        final String module;
        final String title;
        final String shortName;
        final String serviceName;
        final Integer port;
        final String jarName;
        final String jarRelPath;
        final String xmx;
        final String color;
        final String[] routes;

        ModuleDef(String key, boolean isBuiltIn, boolean isLibrary, String module, String title, String shortName,
                  String serviceName, Integer port, String jarName, String jarRelPath,
                  String xmx, String color, String[] routes) {
            this.key = key;
            this.isBuiltIn = isBuiltIn;
            this.isLibrary = isLibrary;
            this.module = module;
            this.title = title;
            this.shortName = shortName;
            this.serviceName = serviceName;
            this.port = port;
            this.jarName = jarName;
            this.jarRelPath = jarRelPath;
            this.xmx = xmx;
            this.color = color;
            this.routes = routes;
        }
    }

    static final List<ModuleDef> MODULES = new CopyOnWriteArrayList<>(List.of(
        new ModuleDef("gateway", true, false, "traxeco-core-gateway", "Core Gateway & Auth", "GATEWAY",
            "TraxEco-Gateway", 8200, "traxeco-core-gateway.jar", "dist-services/traxeco-core-gateway.jar",
            "512m", "#0284c7", new String[]{"/api/auth/**", "/api/accounts/**", "/api/permissions/**", "/api/apps/**", "/ws-qc/**", "Reverse Proxy -> 8201+"}),
        new ModuleDef("fgs", true, false, "traxeco-fgs-wh", "FGS Smart Warehouse", "FGS-WH",
            "TraxEco-FGS", 8201, "traxeco-fgs-wh.jar", "dist-services/traxeco-fgs-wh.jar",
            "768m", "#2563eb", new String[]{"/api/shipping", "/api/location", "/api/pack", "/api/packing-plan", "/api/pending-po", "/api/plan-load", "/api/inspection", "/api/scan-history", "/api/v2/label-config", "/api/total-tv"}),
        new ModuleDef("fabric", true, false, "traxeco-fabric-wh", "Fabric Warehouse (Kho Vải)", "FABRIC-WH",
            "TraxEco-FabricWH", 8202, "traxeco-fabric-wh.jar", "dist-services/traxeco-fabric-wh.jar",
            "768m", "#16a34a", new String[]{"/api/fabric-wh/**"}),
        new ModuleDef("qcfb", true, false, "traxeco-qcfb-wh", "QCFB 4-Point Inspection", "QCFB-WH",
            "TraxEco-QCFB", 8203, "traxeco-qcfb-wh.jar", "dist-services/traxeco-qcfb-wh.jar",
            "512m", "#0d9488", new String[]{"/api/qcfb/**", "/api/qc/**"}),
        new ModuleDef("clinic", true, false, "traxeco-clinic", "Clinic Management (Y Tế)", "CLINIC",
            "TraxEco-Clinic", 8204, "traxeco-clinic.jar", "dist-services/traxeco-clinic.jar",
            "512m", "#e11d48", new String[]{"/api/clinic/**"}),
        new ModuleDef("f2s", true, false, "traxeco-f2s-delivery", "F2S Sewing Delivery", "F2S-DELIVERY",
            "TraxEco-F2S", 8205, "traxeco-f2s-delivery.jar", "dist-services/traxeco-f2s-delivery.jar",
            "512m", "#ea580c", new String[]{"/api/f2s/**", "/api/f2s-delivery/**"}),
        new ModuleDef("tcc", true, false, "traxeco-tcc", "TCC Template System", "TCC",
            "TraxEco-TCC", 8206, "traxeco-tcc.jar", "dist-services/traxeco-tcc.jar",
            "512m", "#7c3aed", new String[]{"/api/tcc/**"}),
        new ModuleDef("it", true, false, "traxeco-it-inventory", "IT Inventory (INSW / ERP)", "IT-INVENTORY",
            "TraxEco-ITInventory", 8207, "traxeco-it-inventory.jar", "dist-services/traxeco-it-inventory.jar",
            "512m", "#4f46e5", new String[]{"/api/insw/**", "/api/files/**", "/api/master-data/**", "/api/logs/**", "/api/dashboard/**"}),
        new ModuleDef("rd", true, false, "traxeco-rd-material", "RD Material Library & AI", "RD-MATERIAL",
            "TraxEco-RDMaterial", 8208, "traxeco-rd-material.jar", "dist-services/traxeco-rd-material.jar",
            "512m", "#9333ea", new String[]{"/api/rd-items/**"}),
        new ModuleDef("coo", true, false, "traxeco-coo-accessory", "COO, QC-Acc & Accessory WH", "COO-ACCESSORY",
            "TraxEco-COOAccessory", 8209, "traxeco-coo-accessory.jar", "dist-services/traxeco-coo-accessory.jar",
            "512m", "#d97706", new String[]{"/api/coo/**", "/api/qc-accessory/**", "/api/accessory-wh/**"})
    ));

    static final Path ROOT_DIR = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
    static final Path REGISTRY_FILE = ROOT_DIR.resolve("services-registry.json");
    static final Path TELEGRAM_FILE = ROOT_DIR.resolve("telegram-config.json");
    static final Path DIST_DIR = ROOT_DIR.resolve("dist-services");
    static final Path RUNTIME_DIR = DIST_DIR.resolve("runtime");
    static final Path LOGS_DIR = ROOT_DIR.resolve("logs");
    static final int MONITOR_PORT = Integer.parseInt(System.getProperty("monitor.port", "8099"));

    static final Map<String, String> activeOps = new ConcurrentHashMap<>();
    static final Map<String, List<String>> buildLogs = new ConcurrentHashMap<>();
    static final List<Map<String, String>> eventTimeline = new CopyOnWriteArrayList<>();
    static final Map<Integer, Long> pidStartTimes = new ConcurrentHashMap<>();
    static final Map<String, Boolean> prevServiceUpState = new ConcurrentHashMap<>();
    static final Set<String> alertedDownSet = ConcurrentHashMap.newKeySet();
    static final ExecutorService workerPool = Executors.newCachedThreadPool();
    static volatile long lastAutoRamCleanMs = 0L;

    static {
        System.setProperty("java.net.preferIPv4Stack", "true");
        System.setProperty("java.net.preferIPv6Addresses", "false");
        ensureTelegramDnsHostEntry();
    }

    static final HttpClient httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build();

    static volatile boolean tgEnabled = true;
    static volatile String tgBotToken = "9112370530:AAFkw4F42I-gcHzQKlO6g8FZHMq0IvN5qAw";
    static volatile String tgChatId = "6432191273";
    static volatile String tgProxyUrl = "https://script.google.com/macros/s/AKfycbzcSyUQuxwxh6Vl50agelBhkwBXWC7DbIJrlxgsY0KMdeR9U6QGPdOINlI7l6usCMRHsQ/exec";
    static volatile boolean tgNotifyOnDown = true;
    static volatile boolean tgNotifyOnRecover = true;
    static volatile boolean tgBotConnected = false;
    static volatile String tgBotUsername = "TraxEco_Bot";
    static volatile long tgLastUpdateId = 0L;

    static volatile String cachedStatusJson = "{}";
    static String javaExe = "java";

    public static void main(String[] args) throws Exception {
        Files.createDirectories(DIST_DIR);
        Files.createDirectories(RUNTIME_DIR);
        Files.createDirectories(LOGS_DIR);
        loadRegistryFile();
        loadTelegramConfig();
        ensureTelegramDnsHostEntry();

        File jdk21 = new File("C:\\Program Files\\Java\\jdk-21\\bin\\java.exe");
        if (jdk21.exists()) {
            javaExe = jdk21.getAbsolutePath();
        } else {
            String javaHome = System.getProperty("java.home");
            if (javaHome != null && new File(javaHome, "bin\\java.exe").exists()) {
                javaExe = new File(javaHome, "bin\\java.exe").getAbsolutePath();
            }
        }

        addEvent("system", "info", "TraxEco Pure-Java Service Manager (.jar) initialized on port " + MONITOR_PORT);
        refreshTelemetry();

        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        scheduler.scheduleWithFixedDelay(ServiceManagerMain::refreshTelemetry, 1500, 1500, TimeUnit.MILLISECONDS);
        scheduler.scheduleWithFixedDelay(() -> workerPool.submit(() -> runAutoRamCleaner("Định kỳ 15 phút", false)), 15, 15, TimeUnit.MINUTES);

        HttpServer server = HttpServer.create(new InetSocketAddress("0.0.0.0", MONITOR_PORT), 0);
        server.setExecutor(workerPool);

        server.createContext("/", ex -> {
            if ("OPTIONS".equalsIgnoreCase(ex.getRequestMethod())) {
                sendCors(ex, 200, new byte[0], "text/plain");
                return;
            }
            String path = ex.getRequestURI().getPath();
            if ("/".equals(path) || "/index.html".equals(path)) {
                byte[] htmlBytes = loadIndexHtml();
                sendCors(ex, 200, htmlBytes, "text/html; charset=utf-8");
            } else {
                sendCors(ex, 404, "{\"error\":\"Not found\"}".getBytes(StandardCharsets.UTF_8), "application/json");
            }
        });

        server.createContext("/api/status", ex -> {
            sendCors(ex, 200, cachedStatusJson.getBytes(StandardCharsets.UTF_8), "application/json; charset=utf-8");
        });

        server.createContext("/api/ram/clean", ex -> {
            if ("OPTIONS".equalsIgnoreCase(ex.getRequestMethod())) {
                sendCors(ex, 200, new byte[0], "text/plain");
                return;
            }
            String res = runAutoRamCleaner("Thủ công / API", true);
            sendCors(ex, 200, res.getBytes(StandardCharsets.UTF_8), "application/json; charset=utf-8");
        });

        server.createContext("/api/logs", ex -> {
            Map<String, String> q = parseQuery(ex.getRequestURI().getRawQuery());
            String key = q.getOrDefault("key", "gateway");
            ModuleDef mod = findModule(key);
            if (mod == null) {
                sendCors(ex, 404, "{\"error\":\"Unknown module\"}".getBytes(StandardCharsets.UTF_8), "application/json");
                return;
            }
            List<String> outLines = readTailLines(LOGS_DIR.resolve(mod.module + ".out.log"), 220);
            List<String> errLines = readTailLines(LOGS_DIR.resolve(mod.module + ".err.log"), 120);
            List<String> bLines = buildLogs.getOrDefault(mod.key, List.of());
            String json = "{"
                + "\"key\":" + qStr(mod.key) + ","
                + "\"module\":" + qStr(mod.module) + ","
                + "\"title\":" + qStr(mod.title) + ","
                + "\"port\":" + (mod.port != null ? mod.port : "null") + ","
                + "\"buildLogs\":" + toJsonArray(bLines) + ","
                + "\"outLogs\":" + toJsonArray(outLines) + ","
                + "\"errLogs\":" + toJsonArray(errLines)
                + "}";
            sendCors(ex, 200, json.getBytes(StandardCharsets.UTF_8), "application/json; charset=utf-8");
        });

        server.createContext("/api/logs/clear", ex -> {
            Map<String, String> q = parseQuery(ex.getRequestURI().getRawQuery());
            String key = q.getOrDefault("key", "");
            ModuleDef mod = findModule(key);
            if (mod != null) {
                buildLogs.remove(mod.key);
                try { Files.writeString(LOGS_DIR.resolve(mod.module + ".out.log"), ""); } catch (Exception ignored) {}
                try { Files.writeString(LOGS_DIR.resolve(mod.module + ".err.log"), ""); } catch (Exception ignored) {}
                addEvent(mod.key, "info", "Đã xóa log của service [" + mod.title + "] (Port :" + mod.port + ").");
                workerPool.submit(() -> sendTelegramMessage(
                    "🧹 <b>[WEB MONITOR] ĐÃ XÓA LOG SERVICE</b>\n"
                    + "• <b>Service:</b> " + escapeHtml(mod.title) + " (<code>:" + mod.port + "</code>)",
                    tgChatId
                ));
            }
            sendCors(ex, 200, "{\"ok\":true}".getBytes(StandardCharsets.UTF_8), "application/json");
        });

        server.createContext("/api/upload-jar", ex -> {
            if ("OPTIONS".equalsIgnoreCase(ex.getRequestMethod())) {
                sendCors(ex, 200, new byte[0], "text/plain");
                return;
            }
            Map<String, String> q = parseQuery(ex.getRequestURI().getRawQuery());
            String key = q.getOrDefault("key", "");
            ModuleDef mod = findModule(key);
            if (mod == null || mod.isLibrary) {
                sendCors(ex, 400, "{\"error\":\"Invalid module\"}".getBytes(StandardCharsets.UTF_8), "application/json");
                return;
            }
            Path destJar = DIST_DIR.resolve(mod.jarName);
            Path tmpJar = DIST_DIR.resolve(mod.jarName + ".uploading");
            try (InputStream in = ex.getRequestBody();
                 OutputStream out = Files.newOutputStream(tmpJar, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)) {
                long bytes = in.transferTo(out);
                out.flush();
                Files.move(tmpJar, destJar, StandardCopyOption.REPLACE_EXISTING);
                String mb = String.format(Locale.US, "%.1f", bytes / (1024.0 * 1024.0));
                appendBuildLog(mod.key, "Uploaded new " + mod.jarName + " (" + mb + " MB) via Web Monitor.");
                addEvent(mod.key, "info", "Uploaded new " + mod.jarName + " (" + mb + " MB). Auto-restarting " + mod.title + "...");
                workerPool.submit(() -> sendTelegramMessage(
                    "📤 <b>[WEB MONITOR] ĐÃ UPLOAD FILE .JAR MỚI</b>\n"
                    + "━━━━━━━━━━━━━━━━━━━━\n"
                    + "• <b>Service:</b> " + escapeHtml(mod.title) + " (<code>" + mod.key + "</code>)\n"
                    + "• <b>File .JAR:</b> <code>" + escapeHtml(mod.jarName) + "</code> (<b>" + mb + " MB</b>)\n"
                    + "• <b>Port:</b> <code>:" + mod.port + "</code>\n"
                    + "• <b>Trạng thái:</b> ⏳ Đang tự động Restart lại riêng service này...",
                    tgChatId
                ));
                workerPool.submit(() -> performModuleAction(mod.key, "restart", false));
                sendCors(ex, 200, ("{\"ok\":true,\"sizeMb\":\"" + mb + "\"}").getBytes(StandardCharsets.UTF_8), "application/json");
            } catch (Exception e) {
                sendCors(ex, 500, ("{\"error\":" + qStr(e.getMessage()) + "}").getBytes(StandardCharsets.UTF_8), "application/json");
            }
        });

        server.createContext("/api/action", ex -> {
            if ("OPTIONS".equalsIgnoreCase(ex.getRequestMethod())) {
                sendCors(ex, 200, new byte[0], "text/plain");
                return;
            }
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String key = extractJsonField(body, "key");
            String action = extractJsonField(body, "action");
            if ("all".equals(key)) {
                workerPool.submit(() -> performBulkAction(action, false));
            } else {
                workerPool.submit(() -> performModuleAction(key, action, false));
            }
            sendCors(ex, 200, "{\"accepted\":true}".getBytes(StandardCharsets.UTF_8), "application/json");
        });

        server.createContext("/api/services/save", ex -> {
            if ("OPTIONS".equalsIgnoreCase(ex.getRequestMethod())) {
                sendCors(ex, 200, new byte[0], "text/plain");
                return;
            }
            try {
                String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                String key = extractJsonField(body, "key").trim().toLowerCase().replaceAll("[^a-z0-9_-]", "");
                String title = extractJsonField(body, "title").trim();
                String portStr = extractJsonAny(body, "port");
                int port = portStr.isEmpty() ? 0 : Integer.parseInt(portStr);
                if (key.isEmpty() || title.isEmpty() || port < 1024 || port > 65535) {
                    sendCors(ex, 400, "{\"error\":\"Vui lòng nhập đầy đủ Key, Tên hiển thị và Port hợp lệ (1024-65535)!\"}".getBytes(StandardCharsets.UTF_8), "application/json");
                    return;
                }
                if (port == 8100 || port == MONITOR_PORT) {
                    sendCors(ex, 400, ("{\"error\":\"Port " + port + " đã được đặt riêng!\"}").getBytes(StandardCharsets.UTF_8), "application/json");
                    return;
                }
                for (ModuleDef m : MODULES) {
                    if (m.port != null && m.port == port && !m.key.equalsIgnoreCase(key)) {
                        sendCors(ex, 400, ("{\"error\":\"Port " + port + " đang được dùng bởi [" + m.title + "]!\"}").getBytes(StandardCharsets.UTF_8), "application/json");
                        return;
                    }
                }
                String shortName = extractJsonField(body, "shortName").trim();
                if (shortName.isEmpty()) shortName = key.toUpperCase();
                String moduleName = extractJsonField(body, "module").trim();
                if (moduleName.isEmpty()) moduleName = "traxeco-" + key;
                String jarName = extractJsonField(body, "jarName").trim();
                if (jarName.isEmpty()) jarName = moduleName + ".jar";
                if (!jarName.toLowerCase().endsWith(".jar")) jarName += ".jar";
                String serviceName = extractJsonField(body, "serviceName").trim();
                if (serviceName.isEmpty()) serviceName = "TraxEco-" + shortName.replaceAll("[^A-Za-z0-9]", "");
                String xmx = extractJsonField(body, "xmx").trim();
                if (xmx.isEmpty()) xmx = "512m";
                String color = extractJsonField(body, "color").trim();
                if (color.isEmpty()) color = "#06b6d4";
                String routesRaw = extractJsonField(body, "routesCsv").trim();
                if (routesRaw.isEmpty()) routesRaw = "/api/" + key + "/**";
                String[] routes = Arrays.stream(routesRaw.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toArray(String[]::new);
                String routesJoined = String.join(", ", routes);
                String finalJarName = jarName;
                String finalXmx = xmx;

                int existingIdx = -1;
                boolean isBuiltIn = false;
                for (int i = 0; i < MODULES.size(); i++) {
                    if (MODULES.get(i).key.equalsIgnoreCase(key)) {
                        existingIdx = i;
                        isBuiltIn = MODULES.get(i).isBuiltIn;
                        break;
                    }
                }
                ModuleDef def = new ModuleDef(key, isBuiltIn, false, moduleName, title, shortName, serviceName, port, jarName, "dist-services/" + jarName, xmx, color, routes);
                if (existingIdx >= 0) {
                    MODULES.set(existingIdx, def);
                    addEvent(key, "info", "Đã cập nhật cấu hình service [" + title + "] (Port :" + port + ")");
                    workerPool.submit(() -> sendTelegramMessage(
                        "✏️ <b>[WEB MONITOR] ĐÃ SỬA CẤU HÌNH SERVICE</b>\n"
                        + "━━━━━━━━━━━━━━━━━━━━\n"
                        + "• <b>Service:</b> " + escapeHtml(title) + " (<code>" + key + "</code>)\n"
                        + "• <b>Port:</b> <code>:" + port + "</code> | <b>Max RAM:</b> <code>" + escapeHtml(finalXmx) + "</code>\n"
                        + "• <b>File .JAR:</b> <code>dist-services/" + escapeHtml(finalJarName) + "</code>\n"
                        + "• <b>API Routes:</b> <code>" + escapeHtml(routesJoined) + "</code>\n"
                        + "👉 Xem chi tiết: /info_" + key + " | Restart: /restart_" + key,
                        tgChatId
                    ));
                } else {
                    MODULES.add(def);
                    addEvent(key, "success", "Đã thêm service mới [" + title + "] tại Port :" + port);
                    workerPool.submit(() -> sendTelegramMessage(
                        "➕ <b>[WEB MONITOR] ĐÃ THÊM SERVICE MỚI VÀO HỆ THỐNG</b>\n"
                        + "━━━━━━━━━━━━━━━━━━━━\n"
                        + "• <b>Service:</b> " + escapeHtml(title) + " (<code>" + key + "</code>)\n"
                        + "• <b>Port:</b> <code>:" + port + "</code> | <b>Max RAM:</b> <code>" + escapeHtml(finalXmx) + "</code>\n"
                        + "• <b>File .JAR:</b> <code>dist-services/" + escapeHtml(finalJarName) + "</code>\n"
                        + "• <b>API Routes:</b> <code>" + escapeHtml(routesJoined) + "</code>\n"
                        + "👉 Kiểm tra: /info_" + key + " | Bật service: /start_" + key,
                        tgChatId
                    ));
                }
                saveRegistryFile();

                String installWinSvc = extractJsonAny(body, "installWinService");
                if ("true".equalsIgnoreCase(installWinSvc)) {
                    Path hostExe = ROOT_DIR.resolve("TraxEcoServiceHost.exe");
                    if (Files.exists(hostExe)) {
                        String binPath = "\\\"" + hostExe.toAbsolutePath() + "\\\" \\\"" + serviceName + "\\\" " + port + " \\\"dist-services\\" + jarName + "\\\" " + xmx + " \\\"" + moduleName + "\\\"";
                        runCmdOutput("sc.exe create \"" + serviceName + "\" binPath= \"" + binPath + "\" DisplayName= \"TraxEco - " + title + " (Port " + port + ")\" start= auto");
                        runCmdOutput("sc.exe failure \"" + serviceName + "\" reset= 86400 actions= restart/3000/restart/5000/restart/10000");
                        addEvent(key, "info", "Đã đăng ký Windows Service [" + serviceName + "] trong services.msc.");
                    }
                }
                refreshTelemetry();
                sendCors(ex, 200, "{\"ok\":true}".getBytes(StandardCharsets.UTF_8), "application/json");
            } catch (Exception e) {
                sendCors(ex, 400, ("{\"error\":" + qStr(e.getMessage()) + "}").getBytes(StandardCharsets.UTF_8), "application/json");
            }
        });

        server.createContext("/api/services/delete", ex -> {
            if ("OPTIONS".equalsIgnoreCase(ex.getRequestMethod())) {
                sendCors(ex, 200, new byte[0], "text/plain");
                return;
            }
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String key = extractJsonField(body, "key").trim();
            if ("gateway".equalsIgnoreCase(key)) {
                sendCors(ex, 400, "{\"error\":\"Không thể xóa Core Gateway (:8200)!\"}".getBytes(StandardCharsets.UTF_8), "application/json");
                return;
            }
            ModuleDef mod = findModule(key);
            if (mod == null) {
                sendCors(ex, 404, "{\"error\":\"Không tìm thấy service!\"}".getBytes(StandardCharsets.UTF_8), "application/json");
                return;
            }
            try { stopSingleService(mod); } catch (Exception ignored) {}
            if (mod.serviceName != null) {
                runCmdOutput("sc.exe delete \"" + mod.serviceName + "\"");
            }
            MODULES.remove(mod);
            prevServiceUpState.remove(mod.key);
            alertedDownSet.remove(mod.key);
            saveRegistryFile();
            addEvent("system", "warn", "Đã xóa service [" + mod.title + "] (Port :" + mod.port + ").");
            int remaining = MODULES.size();
            workerPool.submit(() -> sendTelegramMessage(
                "🗑 <b>[WEB MONITOR] ĐÃ XÓA SERVICE KHỎI HỆ THỐNG</b>\n"
                + "━━━━━━━━━━━━━━━━━━━━\n"
                + "• <b>Service đã xóa:</b> " + escapeHtml(mod.title) + " (<code>" + mod.key + "</code>)\n"
                + "• <b>Port giải phóng:</b> <code>:" + mod.port + "</code>\n"
                + "• <b>File .JAR:</b> <code>" + escapeHtml(mod.jarName) + "</code>\n"
                + "• <b>Tổng số service còn lại:</b> <b>" + remaining + " services</b>\n"
                + "👉 Xem trạng thái hệ thống: /status",
                tgChatId
            ));
            refreshTelemetry();
            sendCors(ex, 200, "{\"ok\":true}".getBytes(StandardCharsets.UTF_8), "application/json");
        });

        server.createContext("/api/telegram/config", ex -> {
            if ("OPTIONS".equalsIgnoreCase(ex.getRequestMethod())) {
                sendCors(ex, 200, new byte[0], "text/plain");
                return;
            }
            if ("GET".equalsIgnoreCase(ex.getRequestMethod())) {
                String json = "{"
                    + "\"enabled\":" + tgEnabled + ","
                    + "\"botToken\":" + qStr(tgBotToken) + ","
                    + "\"chatId\":" + qStr(tgChatId) + ","
                    + "\"proxyUrl\":" + qStr(tgProxyUrl) + ","
                    + "\"notifyOnDown\":" + tgNotifyOnDown + ","
                    + "\"notifyOnRecover\":" + tgNotifyOnRecover + ","
                    + "\"botConnected\":" + tgBotConnected + ","
                    + "\"botUsername\":" + qStr(tgBotUsername)
                    + "}";
                sendCors(ex, 200, json.getBytes(StandardCharsets.UTF_8), "application/json");
                return;
            }
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            tgEnabled = "true".equalsIgnoreCase(extractJsonAny(body, "enabled"));
            String bt = extractJsonField(body, "botToken").trim();
            if (!bt.isEmpty()) tgBotToken = bt;
            tgChatId = extractJsonField(body, "chatId").trim();
            tgProxyUrl = extractJsonField(body, "proxyUrl").trim();
            tgNotifyOnDown = "true".equalsIgnoreCase(extractJsonAny(body, "notifyOnDown"));
            tgNotifyOnRecover = "true".equalsIgnoreCase(extractJsonAny(body, "notifyOnRecover"));
            saveTelegramConfig();
            addEvent("system", "info", "Đã cập nhật cấu hình Telegram Bot (Chat ID: " + tgChatId + ").");
            refreshTelemetry();
            sendCors(ex, 200, "{\"ok\":true}".getBytes(StandardCharsets.UTF_8), "application/json");
        });

        server.createContext("/api/telegram/test", ex -> {
            if ("OPTIONS".equalsIgnoreCase(ex.getRequestMethod())) {
                sendCors(ex, 200, new byte[0], "text/plain");
                return;
            }
            refreshTelemetry();
            boolean ok = sendTelegramMessage(
                "🔔 <b>[TRAXECO MONITOR] KẾT NỐI TELEGRAM BOT THÀNH CÔNG!</b>\n\n"
                + buildTelegramStatusMessage()
                + "\n\n"
                + buildTelegramHelpMessage(),
                tgChatId
            );
            if (ok) {
                addEvent("system", "success", "Đã gửi tin nhắn Test + Hướng dẫn lệnh (/help) tới Telegram!");
                sendCors(ex, 200, "{\"ok\":true}".getBytes(StandardCharsets.UTF_8), "application/json");
            } else {
                sendCors(ex, 500, "{\"error\":\"Không gửi được tin nhắn Telegram. Vui lòng kiểm tra Bot Token và Chat ID!\"}".getBytes(StandardCharsets.UTF_8), "application/json");
            }
        });

        workerPool.submit(ServiceManagerMain::startTelegramPolling);

        server.start();
        System.out.println("===================================================================");
        System.out.println(" TraxEco Pure-Java Service Manager (.jar) listening on port " + MONITOR_PORT);
        System.out.println(" Dashboard URL: http://localhost:" + MONITOR_PORT);
        System.out.println("===================================================================");

        for (String a : args) {
            if ("--auto-start".equalsIgnoreCase(a)) {
                workerPool.submit(() -> {
                    try { Thread.sleep(800); } catch (InterruptedException ignored) {}
                    performBulkAction("start-all", false);
                });
            }
        }
    }

    static byte[] loadIndexHtml() throws IOException {
        Path externalHtml1 = ROOT_DIR.resolve("monitor").resolve("index.html");
        if (Files.exists(externalHtml1)) {
            return Files.readAllBytes(externalHtml1);
        }
        Path externalHtml2 = ROOT_DIR.resolve("index.html");
        if (Files.exists(externalHtml2)) {
            return Files.readAllBytes(externalHtml2);
        }
        try (InputStream in = ServiceManagerMain.class.getResourceAsStream("/index.html")) {
            if (in != null) return in.readAllBytes();
        }
        return "<h1>TraxEco Service Manager</h1>".getBytes(StandardCharsets.UTF_8);
    }

    static void refreshTelemetry() {
        try {
            String netstatOut = runCmdOutput("netstat -ano");
            String tasklistOut = runCmdOutput("tasklist /FO CSV /NH /FI \"IMAGENAME eq java.exe\"");

            Set<Integer> knownPorts = new HashSet<>();
            for (ModuleDef md : MODULES) {
                if (md.port != null) knownPorts.add(md.port);
            }
            Map<Integer, Integer> portToPid = new HashMap<>();
            Pattern pNet = Pattern.compile("^TCP\\s+\\S+:(\\d+)\\s+\\S+\\s+LISTENING\\s+(\\d+)$", Pattern.CASE_INSENSITIVE);
            for (String line : netstatOut.split("\\r?\\n")) {
                Matcher m = pNet.matcher(line.trim());
                if (m.find()) {
                    int port = Integer.parseInt(m.group(1));
                    int pid = Integer.parseInt(m.group(2));
                    if (knownPorts.contains(port) && pid > 0) {
                        portToPid.put(port, pid);
                        pidStartTimes.putIfAbsent(pid, System.currentTimeMillis());
                    }
                }
            }

            Map<Integer, Double> pidToRamMb = new HashMap<>();
            for (String line : tasklistOut.split("\\r?\\n")) {
                String t = line.trim();
                if (!t.startsWith("\"")) continue;
                String[] parts = t.split("\",\"");
                if (parts.length >= 5) {
                    try {
                        int pid = Integer.parseInt(parts[1].replace("\"", "").trim());
                        String memDigits = parts[4].replaceAll("[^0-9]", "");
                        long memKb = memDigits.isEmpty() ? 0 : Long.parseLong(memDigits);
                        pidToRamMb.put(pid, Math.round((memKb / 1024.0) * 10.0) / 10.0);
                    } catch (Exception ignored) {}
                }
            }

            StringBuilder modsJson = new StringBuilder("[");
            boolean first = true;
            for (ModuleDef m : MODULES) {
                if (!first) modsJson.append(",");
                first = false;

                Path jarPath = DIST_DIR.resolve(m.jarName);
                boolean jarExists = Files.exists(jarPath);
                String jarSizeMb = "null";
                String jarModifiedAt = "null";
                if (jarExists) {
                    try {
                        long sz = Files.size(jarPath);
                        jarSizeMb = String.format(Locale.US, "%.1f", sz / (1024.0 * 1024.0));
                        jarModifiedAt = qStr(Files.getLastModifiedTime(jarPath).toInstant().toString());
                    } catch (Exception ignored) {}
                }

                Integer pid = m.port != null ? portToPid.get(m.port) : null;
                Integer latency = m.port != null ? checkPortLatency(m.port, 180) : null;
                boolean isUp = pid != null || latency != null;
                String activeOp = activeOps.get(m.key);
                String status = activeOp != null ? activeOp.toUpperCase() : (isUp ? "ONLINE" : "OFFLINE");
                Double ramMb = pid != null ? pidToRamMb.get(pid) : null;
                Long startMs = pid != null ? pidStartTimes.get(pid) : null;
                long uptimeSec = startMs != null ? Math.max(1, (System.currentTimeMillis() - startMs) / 1000) : 0;

                Boolean prevUp = prevServiceUpState.put(m.key, isUp);
                if (tgEnabled && activeOp == null && prevUp != null) {
                    String nowStr = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"));
                    if (prevUp && !isUp && tgNotifyOnDown) {
                        alertedDownSet.add(m.key);
                        addEvent(m.key, "error", "⚠️ Service [" + m.title + "] (Port :" + m.port + ") vừa bị DOWN! Đã gửi cảnh báo Telegram.");
                        String downMsg = "🚨 <b>[TRAXECO MONITOR] CẢNH BÁO SERVICE BỊ DOWN!</b>\n"
                            + "━━━━━━━━━━━━━━━━━━━━\n"
                            + "• <b>Service:</b> " + escapeHtml(m.title) + " (<code>" + m.key + "</code>)\n"
                            + "• <b>Port:</b> <code>:" + m.port + "</code> | <b>WinSvc:</b> <code>" + escapeHtml(m.serviceName) + "</code>\n"
                            + "• <b>Thời gian:</b> " + nowStr + "\n\n"
                            + "👉 <b>Lệnh xử lý nhanh ngay trên Telegram:</b>\n"
                            + "• Khởi động lại: <code>/restart/" + m.key + "</code> (hoặc bấm /restart_" + m.key + ")\n"
                            + "• Bật lại: <code>/start/" + m.key + "</code> (hoặc bấm /start_" + m.key + ")\n"
                            + "• Xem log: <code>/log/" + m.key + "</code> (hoặc bấm /log_" + m.key + ")\n"
                            + "• Xem log lỗi: <code>/err/" + m.key + "</code> (hoặc bấm /err_" + m.key + ")";
                        workerPool.submit(() -> sendTelegramMessage(downMsg, tgChatId));
                    } else if (!prevUp && isUp && alertedDownSet.remove(m.key) && tgNotifyOnRecover) {
                        String upMsg = "✅ <b>[TRAXECO MONITOR] SERVICE ĐÃ ONLINE TRỞ LẠI!</b>\n"
                            + "━━━━━━━━━━━━━━━━━━━━\n"
                            + "• <b>Service:</b> " + escapeHtml(m.title) + " (<code>:" + m.port + "</code>)\n"
                            + "• <b>PID:</b> <code>" + (pid != null ? pid : "-") + "</code> | <b>Ping:</b> <code>" + (latency != null ? latency : 1) + "ms</code>\n"
                            + "• <b>Thời gian:</b> " + nowStr;
                        workerPool.submit(() -> sendTelegramMessage(upMsg, tgChatId));
                    }
                }

                modsJson.append("{")
                    .append("\"key\":").append(qStr(m.key)).append(",")
                    .append("\"isBuiltIn\":").append(m.isBuiltIn).append(",")
                    .append("\"isLibrary\":").append(m.isLibrary).append(",")
                    .append("\"module\":").append(qStr(m.module)).append(",")
                    .append("\"title\":").append(qStr(m.title)).append(",")
                    .append("\"shortName\":").append(qStr(m.shortName)).append(",")
                    .append("\"serviceName\":").append(qStr(m.serviceName)).append(",")
                    .append("\"port\":").append(m.port != null ? m.port : "null").append(",")
                    .append("\"jarName\":").append(qStr(m.jarName)).append(",")
                    .append("\"xmx\":").append(qStr(m.xmx)).append(",")
                    .append("\"color\":").append(qStr(m.color)).append(",")
                    .append("\"routes\":").append(toJsonArray(Arrays.asList(m.routes))).append(",")
                    .append("\"status\":").append(qStr(status)).append(",")
                    .append("\"isUp\":").append(isUp).append(",")
                    .append("\"activeOp\":").append(activeOp != null ? qStr(activeOp) : "null").append(",")
                    .append("\"pid\":").append(pid != null ? pid : "null").append(",")
                    .append("\"ramMb\":").append(ramMb != null ? ramMb : "null").append(",")
                    .append("\"uptimeSec\":").append(isUp && uptimeSec > 0 ? uptimeSec : "null").append(",")
                    .append("\"latencyMs\":").append(latency != null ? latency : "null").append(",")
                    .append("\"jarExists\":").append(jarExists).append(",")
                    .append("\"jarSizeMb\":").append(jarSizeMb).append(",")
                    .append("\"jarModifiedAt\":").append(jarModifiedAt)
                    .append("}");
            }
            modsJson.append("]");

            com.sun.management.OperatingSystemMXBean osBean =
                (com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean();
            double totalGb = Math.round((osBean.getTotalMemorySize() / 1073741824.0) * 10.0) / 10.0;
            double freeGb = Math.round((osBean.getFreeMemorySize() / 1073741824.0) * 10.0) / 10.0;
            int cpus = Runtime.getRuntime().availableProcessors();

            if (freeGb < 1.5 && (System.currentTimeMillis() - lastAutoRamCleanMs) > 180_000L) {
                lastAutoRamCleanMs = System.currentTimeMillis();
                workerPool.submit(() -> runAutoRamCleaner("Tự động khi Free RAM < 1.5GB", false));
            }

            StringBuilder evJson = new StringBuilder("[");
            boolean firstEv = true;
            for (Map<String, String> ev : eventTimeline) {
                if (!firstEv) evJson.append(",");
                firstEv = false;
                evJson.append("{")
                    .append("\"timestamp\":").append(qStr(ev.get("timestamp"))).append(",")
                    .append("\"key\":").append(qStr(ev.get("key"))).append(",")
                    .append("\"type\":").append(qStr(ev.get("type"))).append(",")
                    .append("\"message\":").append(qStr(ev.get("message")))
                    .append("}");
            }
            evJson.append("]");

            cachedStatusJson = "{"
                + "\"monitorVersion\":2,"
                + "\"updatedAt\":" + qStr(Instant.now().toString()) + ","
                + "\"host\":{"
                + "\"totalMemGb\":" + totalGb + ","
                + "\"freeMemGb\":" + freeGb + ","
                + "\"cpus\":" + cpus + ","
                + "\"javaHome\":" + qStr(javaExe)
                + "},"
                + "\"telegram\":{"
                + "\"enabled\":" + tgEnabled + ","
                + "\"chatId\":" + qStr(tgChatId) + ","
                + "\"notifyOnDown\":" + tgNotifyOnDown + ","
                + "\"botConnected\":" + tgBotConnected + ","
                + "\"botUsername\":" + qStr(tgBotUsername)
                + "},"
                + "\"modules\":" + modsJson + ","
                + "\"events\":" + evJson
                + "}";
        } catch (Exception ignored) {}
    }

    static void performModuleAction(String key, String action, boolean silentTelegram) {
        ModuleDef mod = findModule(key);
        if (mod == null || mod.isLibrary || activeOps.containsKey(mod.key)) return;
        try {
            if ("stop".equals(action)) {
                addEvent(mod.key, "warn", "Stopping " + mod.title + " (Port " + mod.port + ")...");
                stopSingleService(mod);
                addEvent(mod.key, "info", "Stopped " + mod.title + " (Port " + mod.port + ").");
                if (!silentTelegram) {
                    workerPool.submit(() -> sendTelegramMessage(
                        "⏹ <b>[WEB MONITOR] ĐÃ DỪNG SERVICE</b>\n"
                        + "━━━━━━━━━━━━━━━━━━━━\n"
                        + "• <b>Service:</b> " + escapeHtml(mod.title) + " (<code>" + mod.key + "</code>)\n"
                        + "• <b>Port:</b> <code>:" + mod.port + "</code> — 🔴 <b>OFFLINE</b>\n"
                        + "👉 Bật lại từ Telegram: <code>/start/" + mod.key + "</code> (/start_" + mod.key + ")",
                        tgChatId
                    ));
                }
            } else if ("start".equals(action)) {
                addEvent(mod.key, "info", "Starting " + mod.title + " (Port " + mod.port + ")...");
                String elapsed = startSingleService(mod);
                addEvent(mod.key, "success", mod.title + " (Port " + mod.port + ") is ONLINE in " + elapsed + "s.");
                if (!silentTelegram) {
                    workerPool.submit(() -> sendTelegramMessage(
                        "▶️ <b>[WEB MONITOR] ĐÃ BẬT SERVICE THÀNH CÔNG</b>\n"
                        + "━━━━━━━━━━━━━━━━━━━━\n"
                        + "• <b>Service:</b> " + escapeHtml(mod.title) + " (<code>" + mod.key + "</code>)\n"
                        + "• <b>Port:</b> <code>:" + mod.port + "</code> — 🟢 <b>ONLINE</b> (sau <code>" + elapsed + "s</code>)\n"
                        + "👉 Xem chi tiết: /info_" + mod.key + " | Xem log: /log_" + mod.key,
                        tgChatId
                    ));
                }
            } else if ("restart".equals(action) || "rebuild".equals(action)) {
                addEvent(mod.key, "info", "Restarting ONLY " + mod.title + " (Port " + mod.port + ")...");
                stopSingleService(mod);
                String elapsed = startSingleService(mod);
                addEvent(mod.key, "success", "Restarted " + mod.title + " (Port " + mod.port + ") in " + elapsed + "s (Other services untouched).");
                if (!silentTelegram) {
                    workerPool.submit(() -> sendTelegramMessage(
                        "🔄 <b>[WEB MONITOR] ĐÃ RESTART SERVICE THÀNH CÔNG</b>\n"
                        + "━━━━━━━━━━━━━━━━━━━━\n"
                        + "• <b>Service:</b> " + escapeHtml(mod.title) + " (<code>" + mod.key + "</code>)\n"
                        + "• <b>Port:</b> <code>:" + mod.port + "</code> — 🟢 <b>ONLINE</b> (sau <code>" + elapsed + "s</code>)\n"
                        + "👉 Xem chi tiết: /info_" + mod.key + " | Xem log: /log_" + mod.key,
                        tgChatId
                    ));
                }
            }
        } catch (Exception e) {
            appendBuildLog(mod.key, "ERROR: " + e.getMessage());
            addEvent(mod.key, "error", mod.title + " (" + action + ") failed: " + e.getMessage());
            if (!silentTelegram) {
                workerPool.submit(() -> sendTelegramMessage(
                    "❌ <b>[WEB MONITOR] LỖI THAO TÁC SERVICE (" + escapeHtml(action.toUpperCase()) + ")</b>\n"
                    + "━━━━━━━━━━━━━━━━━━━━\n"
                    + "• <b>Service:</b> " + escapeHtml(mod.title) + " (<code>:" + mod.port + "</code>)\n"
                    + "• <b>Lỗi:</b> <code>" + escapeHtml(e.getMessage()) + "</code>\n"
                    + "👉 Xem log lỗi: /err_" + mod.key + " | Thử lại: /restart_" + mod.key,
                    tgChatId
                ));
            }
        } finally {
            activeOps.remove(mod.key);
            refreshTelemetry();
        }
    }

    static void performBulkAction(String action, boolean fromTelegram) {
        if ("start-all".equals(action)) {
            List<ModuleDef> stoppedMods = new ArrayList<>();
            for (ModuleDef mod : MODULES) {
                if (mod.isLibrary) continue;
                if (checkPortLatency(mod.port, 150) == null && !activeOps.containsKey(mod.key)) {
                    stoppedMods.add(mod);
                }
            }
            if (stoppedMods.isEmpty()) {
                addEvent("system", "info", "Tất cả services đều đang chạy (ONLINE), không có service nào cần Start.");
                return;
            }
            String names = String.join(", ", stoppedMods.stream().map(m -> m.shortName).toList());
            addEvent("system", "info", "Đang khởi động " + stoppedMods.size() + " service đang dừng: " + names + "...");
            if (!fromTelegram) {
                sendTelegramMessage(
                    "▶️ <b>[WEB MONITOR] ĐANG BẬT " + stoppedMods.size() + " SERVICE ĐANG DỪNG</b>\n"
                    + "• <b>Danh sách:</b> <code>" + escapeHtml(names) + "</code>",
                    tgChatId
                );
            }
            for (ModuleDef mod : stoppedMods) {
                performModuleAction(mod.key, "start", true);
            }
            refreshTelemetry();
            if (!fromTelegram) {
                sendTelegramMessage(buildTelegramStatusMessage(), tgChatId);
            }
        } else if ("stop-all".equals(action)) {
            addEvent("system", "warn", "Stopping all TraxEco modular services...");
            if (!fromTelegram) {
                sendTelegramMessage("⏹ <b>[WEB MONITOR] ĐANG DỪNG TOÀN BỘ " + MODULES.size() + " SERVICES...</b>", tgChatId);
            }
            for (ModuleDef mod : MODULES) {
                if (!mod.isLibrary) performModuleAction(mod.key, "stop", true);
            }
            refreshTelemetry();
            if (!fromTelegram) {
                sendTelegramMessage(buildTelegramStatusMessage(), tgChatId);
            }
        } else if ("restart-all".equals(action)) {
            addEvent("system", "info", "Restarting all TraxEco modular services...");
            if (!fromTelegram) {
                sendTelegramMessage("🔄 <b>[WEB MONITOR] ĐANG RESTART TOÀN BỘ " + MODULES.size() + " SERVICES...</b>", tgChatId);
            }
            for (ModuleDef mod : MODULES) {
                if (!mod.isLibrary) {
                    performModuleAction(mod.key, "restart", true);
                }
            }
            refreshTelemetry();
            if (!fromTelegram) {
                sendTelegramMessage(buildTelegramStatusMessage(), tgChatId);
            }
        }
    }

    static Set<Integer> findPidsOnPort(int port) {
        Set<Integer> pids = new LinkedHashSet<>();
        String netstat = runCmdOutput("netstat -ano");
        Pattern p = Pattern.compile("^TCP\\s+\\S+:" + port + "\\s+\\S+\\s+LISTENING\\s+(\\d+)$", Pattern.CASE_INSENSITIVE);
        for (String line : netstat.split("\\r?\\n")) {
            Matcher m = p.matcher(line.trim());
            if (m.find()) {
                try {
                    int pid = Integer.parseInt(m.group(1));
                    if (pid > 0) pids.add(pid);
                } catch (Exception ignored) {}
            }
        }
        return pids;
    }

    static void stopSingleService(ModuleDef mod) {
        activeOps.put(mod.key, "stopping");
        appendBuildLog(mod.key, "Stopping " + mod.module + " (Port " + mod.port + ")...");
        if (mod.serviceName != null && !mod.serviceName.isEmpty()) {
            String scStopOut = runCmdOutput("sc.exe stop \"" + mod.serviceName + "\"");
            if (scStopOut != null && scStopOut.contains("STOP_PENDING")) {
                long waitSc = System.currentTimeMillis();
                while (System.currentTimeMillis() - waitSc < 3500) {
                    if (checkPortLatency(mod.port, 120) == null) break;
                    try { Thread.sleep(200); } catch (InterruptedException ignored) {}
                }
            }
        }

        boolean accessDenied = false;
        for (int attempt = 0; attempt < 3; attempt++) {
            Set<Integer> pids = findPidsOnPort(mod.port);
            if (pids.isEmpty() && checkPortLatency(mod.port, 120) == null) {
                break;
            }
            for (int pid : pids) {
                appendBuildLog(mod.key, "Killing PID " + pid + " on port " + mod.port + "...");
                runCmdOutput("powershell -NoProfile -Command \"$p = Get-CimInstance Win32_Process -Filter 'ProcessId=" + pid + "' -ErrorAction SilentlyContinue; $ids = @(" + pid + "); if ($p -and $p.ParentProcessId) { $ids += $p.ParentProcessId }; Get-CimInstance Win32_Service -ErrorAction SilentlyContinue | Where-Object { $ids -contains $_.ProcessId } | ForEach-Object { Stop-Service -Name $_.Name -Force -ErrorAction SilentlyContinue }\"");
                String killOut = runCmdOutput("taskkill /F /T /PID " + pid);
                if (killOut != null && (killOut.toLowerCase().contains("access is denied") || killOut.toLowerCase().contains("access denied"))) {
                    accessDenied = true;
                    appendBuildLog(mod.key, "WARN: taskkill PID " + pid + " returned Access Denied: " + killOut.trim());
                }
                pidStartTimes.remove(pid);
            }
            long waitStart = System.currentTimeMillis();
            while (System.currentTimeMillis() - waitStart < 2500) {
                if (checkPortLatency(mod.port, 120) == null && findPidsOnPort(mod.port).isEmpty()) break;
                try { Thread.sleep(150); } catch (InterruptedException ignored) {}
            }
            if (checkPortLatency(mod.port, 120) == null && findPidsOnPort(mod.port).isEmpty()) {
                break;
            }
        }

        if (checkPortLatency(mod.port, 150) != null || !findPidsOnPort(mod.port).isEmpty()) {
            prevServiceUpState.put(mod.key, true);
            String reason = accessDenied
                ? "Không đủ quyền (Access Denied) để tắt PID trên Port :" + mod.port + ". Hãy chạy 1-Start-Service-Manager.bat hoặc Install-Windows-Service-1Click.bat bằng quyền Run as Administrator!"
                : "Tiến trình trên Port :" + mod.port + " vẫn đang chạy hoặc tự động bật lại bởi một dịch vụ bên ngoài!";
            throw new RuntimeException(reason);
        }

        prevServiceUpState.put(mod.key, false);
        alertedDownSet.remove(mod.key);
    }

    static String startSingleService(ModuleDef mod) throws Exception {
        activeOps.put(mod.key, "starting");
        Path jarPath = DIST_DIR.resolve(mod.jarName);
        if (!Files.exists(jarPath)) {
            throw new RuntimeException("Không tìm thấy file .JAR: " + jarPath + " (Hãy bấm nút Upload .jar trên thẻ service!)");
        }
        Files.createDirectories(RUNTIME_DIR);
        Path runJar = RUNTIME_DIR.resolve(mod.module + ".run.jar");
        boolean copiedStandard = false;
        for (int i = 0; i < 4; i++) {
            try {
                Files.copy(jarPath, runJar, StandardCopyOption.REPLACE_EXISTING);
                copiedStandard = true;
                break;
            } catch (Exception e) {
                try { Thread.sleep(250); } catch (InterruptedException ignored) {}
            }
        }
        if (!copiedStandard) {
            runJar = RUNTIME_DIR.resolve(mod.module + ".run-" + System.currentTimeMillis() + ".jar");
            Files.copy(jarPath, runJar, StandardCopyOption.REPLACE_EXISTING);
        }

        boolean startedViaWinService = false;
        String scQuery = (mod.serviceName != null && copiedStandard) ? runCmdOutput("sc.exe query \"" + mod.serviceName + "\"") : "";
        if (scQuery != null && scQuery.contains("SERVICE_NAME")) {
            long waitStop = System.currentTimeMillis();
            while (scQuery.contains("STOP_PENDING") && System.currentTimeMillis() - waitStop < 4000) {
                try { Thread.sleep(250); } catch (InterruptedException ignored) {}
                scQuery = runCmdOutput("sc.exe query \"" + mod.serviceName + "\"");
            }
            appendBuildLog(mod.key, "Starting Windows Service [" + mod.serviceName + "] on port " + mod.port + "...");
            String scStart = runCmdOutput("sc.exe start \"" + mod.serviceName + "\"");
            if (scStart != null && (scStart.contains("START_PENDING") || scStart.contains("RUNNING"))) {
                startedViaWinService = true;
            } else {
                appendBuildLog(mod.key, "Windows Service start fallback -> spawning JVM directly...");
            }
        }

        Process startedProc = null;
        if (!startedViaWinService) {
            appendBuildLog(mod.key, "Spawning JVM for " + mod.jarName + " on port :" + mod.port + " (-Xmx" + mod.xmx + ")...");
            File outLog = LOGS_DIR.resolve(mod.module + ".out.log").toFile();
            File errLog = LOGS_DIR.resolve(mod.module + ".err.log").toFile();

            ProcessBuilder pb = new ProcessBuilder(
                javaExe,
                "-Xms128m",
                "-Xmx" + (mod.xmx != null ? mod.xmx : "512m"),
                "-Dfile.encoding=UTF-8",
                "-Dserver.port=" + mod.port,
                "-jar",
                runJar.toAbsolutePath().toString(),
                "--server.port=" + mod.port
            );
            pb.directory(ROOT_DIR.toFile());
            pb.redirectOutput(ProcessBuilder.Redirect.appendTo(outLog));
            pb.redirectError(ProcessBuilder.Redirect.appendTo(errLog));
            startedProc = pb.start();
        }

        long startWait = System.currentTimeMillis();
        while (System.currentTimeMillis() - startWait < 90000) {
            if (checkPortLatency(mod.port, 200) != null) {
                String elapsed = String.format(Locale.US, "%.1f", (System.currentTimeMillis() - startWait) / 1000.0);
                prevServiceUpState.put(mod.key, true);
                alertedDownSet.remove(mod.key);
                appendBuildLog(mod.key, "SUCCESS: " + mod.module + " is ONLINE on port " + mod.port + " in " + elapsed + "s!");
                return elapsed;
            }
            if (startedProc != null && !startedProc.isAlive() && System.currentTimeMillis() - startWait > 1500) {
                List<String> errs = readTailLines(LOGS_DIR.resolve(mod.module + ".err.log"), 5);
                if (errs.isEmpty()) errs = readTailLines(LOGS_DIR.resolve(mod.module + ".out.log"), 5);
                String tail = errs.isEmpty() ? ("Exit code " + startedProc.exitValue()) : String.join(" | ", errs);
                throw new RuntimeException("File .JAR tự dừng khi khởi động (Exit " + startedProc.exitValue() + "): " + tail);
            }
            Thread.sleep(300);
        }
        throw new RuntimeException("Quá thời gian chờ (90s) nhưng Port :" + mod.port + " chưa phản hồi!");
    }

    static Integer checkPortLatency(int port, int timeoutMs) {
        long t0 = System.nanoTime();
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", port), timeoutMs);
            return Math.max(1, (int) ((System.nanoTime() - t0) / 1_000_000L));
        } catch (Exception e) {
            return null;
        }
    }

    static String runCmdOutput(String cmd) {
        try {
            Process p = new ProcessBuilder("cmd.exe", "/c", cmd).redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            p.waitFor(5, TimeUnit.SECONDS);
            return out;
        } catch (Exception e) {
            return "";
        }
    }

    static void appendBuildLog(String key, String line) {
        List<String> list = buildLogs.computeIfAbsent(key, k -> new CopyOnWriteArrayList<>());
        String ts = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"));
        list.add("[" + ts + "] " + line);
        while (list.size() > 400) list.remove(0);
    }

    static void addEvent(String key, String type, String message) {
        Map<String, String> ev = new LinkedHashMap<>();
        ev.put("timestamp", Instant.now().toString());
        ev.put("key", key);
        ev.put("type", type);
        ev.put("message", message);
        eventTimeline.add(0, ev);
        while (eventTimeline.size() > 80) eventTimeline.remove(eventTimeline.size() - 1);
    }

    static List<String> readTailLines(Path file, int maxLines) {
        try {
            if (!Files.exists(file)) return List.of();
            List<String> all = Files.readAllLines(file, StandardCharsets.UTF_8);
            return all.size() <= maxLines ? all : all.subList(all.size() - maxLines, all.size());
        } catch (Exception e) {
            return List.of();
        }
    }

    static ModuleDef findModule(String key) {
        for (ModuleDef m : MODULES) {
            if (m.key.equalsIgnoreCase(key)) return m;
        }
        return null;
    }

    static Map<String, String> parseQuery(String raw) {
        Map<String, String> map = new HashMap<>();
        if (raw == null || raw.isEmpty()) return map;
        for (String pair : raw.split("&")) {
            int idx = pair.indexOf('=');
            if (idx > 0) map.put(pair.substring(0, idx), pair.substring(idx + 1));
        }
        return map;
    }

    static String extractJsonField(String json, String field) {
        Matcher m = Pattern.compile("\"" + field + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        return m.find() ? m.group(1) : "";
    }

    static String extractJsonAny(String json, String field) {
        Matcher m = Pattern.compile("\"" + field + "\"\\s*:\\s*\"?([^\",}\\s]+)\"?").matcher(json);
        return m.find() ? m.group(1) : "";
    }

    static void loadRegistryFile() {
        try {
            if (!Files.exists(REGISTRY_FILE)) return;
            String raw = Files.readString(REGISTRY_FILE, StandardCharsets.UTF_8);
            Matcher objMatcher = Pattern.compile("\\{[^{}]*\\}").matcher(raw);
            List<ModuleDef> loaded = new ArrayList<>();
            while (objMatcher.find()) {
                String obj = objMatcher.group();
                String key = extractJsonField(obj, "key").trim();
                String title = extractJsonField(obj, "title").trim();
                String portStr = extractJsonAny(obj, "port");
                if (key.isEmpty() || title.isEmpty() || portStr.isEmpty()) continue;
                int port = Integer.parseInt(portStr);
                boolean isBuiltIn = "true".equalsIgnoreCase(extractJsonAny(obj, "isBuiltIn"));
                String module = extractJsonField(obj, "module");
                if (module.isEmpty()) module = "traxeco-" + key;
                String shortName = extractJsonField(obj, "shortName");
                if (shortName.isEmpty()) shortName = key.toUpperCase();
                String serviceName = extractJsonField(obj, "serviceName");
                if (serviceName.isEmpty()) serviceName = "TraxEco-" + shortName;
                String jarName = extractJsonField(obj, "jarName");
                if (jarName.isEmpty()) jarName = module + ".jar";
                String xmx = extractJsonField(obj, "xmx");
                if (xmx.isEmpty()) xmx = "512m";
                String color = extractJsonField(obj, "color");
                if (color.isEmpty()) color = "#06b6d4";

                List<String> routeList = new ArrayList<>();
                Matcher arrMatcher = Pattern.compile("\"routes\"\\s*:\\s*\\[(.*?)\\]", Pattern.DOTALL).matcher(obj);
                if (arrMatcher.find()) {
                    Matcher strMatcher = Pattern.compile("\"([^\"]+)\"").matcher(arrMatcher.group(1));
                    while (strMatcher.find()) {
                        routeList.add(strMatcher.group(1));
                    }
                }
                if (routeList.isEmpty()) routeList.add("/api/" + key + "/**");
                loaded.add(new ModuleDef(key, isBuiltIn, false, module, title, shortName, serviceName, port, jarName, "dist-services/" + jarName, xmx, color, routeList.toArray(String[]::new)));
            }
            if (!loaded.isEmpty()) {
                MODULES.clear();
                MODULES.addAll(loaded);
            }
        } catch (Exception ignored) {}
    }

    static void saveRegistryFile() {
        try {
            StringBuilder sb = new StringBuilder("[\n");
            for (int i = 0; i < MODULES.size(); i++) {
                ModuleDef m = MODULES.get(i);
                if (i > 0) sb.append(",\n");
                sb.append("  {\n")
                  .append("    \"key\": ").append(qStr(m.key)).append(",\n")
                  .append("    \"isBuiltIn\": ").append(m.isBuiltIn).append(",\n")
                  .append("    \"module\": ").append(qStr(m.module)).append(",\n")
                  .append("    \"title\": ").append(qStr(m.title)).append(",\n")
                  .append("    \"shortName\": ").append(qStr(m.shortName)).append(",\n")
                  .append("    \"serviceName\": ").append(qStr(m.serviceName)).append(",\n")
                  .append("    \"port\": ").append(m.port).append(",\n")
                  .append("    \"jarName\": ").append(qStr(m.jarName)).append(",\n")
                  .append("    \"jarRelPath\": ").append(qStr("dist-services/" + m.jarName)).append(",\n")
                  .append("    \"xmx\": ").append(qStr(m.xmx)).append(",\n")
                  .append("    \"color\": ").append(qStr(m.color)).append(",\n")
                  .append("    \"routes\": ").append(toJsonArray(Arrays.asList(m.routes))).append("\n")
                  .append("  }");
            }
            sb.append("\n]\n");
            Files.writeString(REGISTRY_FILE, sb.toString(), StandardCharsets.UTF_8);
        } catch (Exception ignored) {}
    }

    static void loadTelegramConfig() {
        try {
            if (!Files.exists(TELEGRAM_FILE)) return;
            String raw = Files.readString(TELEGRAM_FILE, StandardCharsets.UTF_8);
            String en = extractJsonAny(raw, "enabled");
            if (!en.isEmpty()) tgEnabled = "true".equalsIgnoreCase(en);
            String bt = extractJsonField(raw, "botToken").trim();
            if (!bt.isEmpty()) tgBotToken = bt;
            String cid = extractJsonField(raw, "chatId").trim();
            if (!cid.isEmpty()) tgChatId = cid;
            String px = extractJsonField(raw, "proxyUrl").trim();
            if (!px.isEmpty()) tgProxyUrl = px;
            String nd = extractJsonAny(raw, "notifyOnDown");
            if (!nd.isEmpty()) tgNotifyOnDown = "true".equalsIgnoreCase(nd);
            String nr = extractJsonAny(raw, "notifyOnRecover");
            if (!nr.isEmpty()) tgNotifyOnRecover = "true".equalsIgnoreCase(nr);
        } catch (Exception ignored) {}
    }

    static void saveTelegramConfig() {
        try {
            String json = "{\n"
                + "  \"enabled\": " + tgEnabled + ",\n"
                + "  \"botToken\": " + qStr(tgBotToken) + ",\n"
                + "  \"chatId\": " + qStr(tgChatId) + ",\n"
                + "  \"proxyUrl\": " + qStr(tgProxyUrl) + ",\n"
                + "  \"notifyOnDown\": " + tgNotifyOnDown + ",\n"
                + "  \"notifyOnRecover\": " + tgNotifyOnRecover + "\n"
                + "}\n";
            Files.writeString(TELEGRAM_FILE, json, StandardCharsets.UTF_8);
        } catch (Exception ignored) {}
    }

    static String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    static void ensureTelegramDnsHostEntry() {
        try {
            Path hostsPath = Paths.get("C:\\Windows\\System32\\drivers\\etc\\hosts");
            if (Files.exists(hostsPath)) {
                String content = Files.readString(hostsPath, StandardCharsets.UTF_8);
                if (!content.contains("api.telegram.org")) {
                    Files.writeString(hostsPath, "\r\n149.154.166.110 api.telegram.org\r\n", StandardCharsets.UTF_8, StandardOpenOption.APPEND);
                }
            }
        } catch (Exception ignored) {}
    }

    static String stripHtmlTags(String s) {
        if (s == null) return "";
        return s.replaceAll("</?(?:b|strong|i|em|u|s|code|pre|a)[^>]*>", "")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&amp;", "&");
    }

    static boolean sendTelegramMessage(String text, String targetChatId) {
        if (!tgEnabled || tgBotToken == null || tgBotToken.isEmpty()) return false;
        String cid = (targetChatId != null && !targetChatId.isEmpty()) ? targetChatId : tgChatId;
        if (cid == null || cid.isEmpty()) return false;
        String cleanText = stripHtmlTags(text);

        if (tgProxyUrl != null && !tgProxyUrl.isEmpty()) {
            try {
                String body = "{\"token\":" + qStr(tgBotToken) + ",\"bot_token\":" + qStr(tgBotToken) + ",\"chat_id\":" + qStr(cid) + ",\"text\":" + qStr(cleanText) + "}";
                HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(tgProxyUrl))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
                HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
                if (res.statusCode() >= 200 && res.statusCode() < 400 && (res.body() == null || !res.body().contains("Exception:"))) {
                    return true;
                }
            } catch (Exception ignored) {}
        }

        try {
            String body = "{\"chat_id\":" + qStr(cid) + ",\"text\":" + qStr(cleanText) + ",\"disable_web_page_preview\":true}";
            HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("https://api.telegram.org/bot" + tgBotToken + "/sendMessage"))
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
            HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() >= 200 && res.statusCode() < 300) return true;
        } catch (Exception ignored) {}
        return false;
    }

    static String buildTelegramHelpMessage() {
        StringBuilder keys = new StringBuilder();
        for (ModuleDef m : MODULES) {
            if (m.isLibrary) continue;
            boolean up = checkPortLatency(m.port, 120) != null;
            String icon = up ? "🟢" : "🔴";
            String act = up ? ("/restart_" + m.key + " | /stop_" + m.key) : ("/start_" + m.key);
            keys.append(icon).append(" <b>:").append(m.port).append("</b> <code>").append(m.key).append("</code> — ").append(escapeHtml(m.title)).append("\n")
                .append("   👉 /info_").append(m.key).append(" | ").append(act).append(" | /log_").append(m.key).append(" | /err_").append(m.key).append("\n");
        }
        return "🤖 <b>TRAXECO SERVICE MANAGER BOT (@" + tgBotUsername + ")</b>\n"
            + "━━━━━━━━━━━━━━━━━━━━\n"
            + "📌 <b>1. Giám sát & Kiểm tra Hệ thống:</b>\n"
            + "• <code>/status</code> — Bảng trạng thái 🟢/🔴, PID, RAM toàn bộ services\n"
            + "• <code>/server</code> — Thông số máy chủ vật lý (CPU, RAM Host, JDK)\n"
            + "• <code>/events</code> — Xem 10 lịch sử sự kiện / thao tác mới nhất\n"
            + "• <code>/info/fgs</code> (hoặc chạm /info_fgs) — Xem chi tiết sâu 1 service (PID, Ping, .JAR, Routes)\n"
            + "• <code>/help</code> — Hiển thị bảng đầy đủ các tính năng này\n\n"
            + "⚡ <b>2. Điều khiển từng Service độc lập (Hỗ trợ cả dấu <code>/</code> hoặc <code>_</code>):</b>\n"
            + "• <code>/restart/fgs</code> (hoặc chạm /restart_fgs) — Restart riêng FGS (~3s)\n"
            + "• <code>/start/fgs</code> (hoặc chạm /start_fgs) — Bật riêng FGS\n"
            + "• <code>/stop/fgs</code> (hoặc chạm /stop_fgs) — Dừng riêng FGS\n\n"
            + "🚀 <b>3. Điều khiển Hàng loạt (Bulk Actions):</b>\n"
            + "• <code>/start/all</code> (hoặc chạm /start_all) — <b>Chỉ bật các service đang dừng</b>\n"
            + "• <code>/restart/all</code> (hoặc chạm /restart_all) — Restart toàn bộ các service đang chạy\n"
            + "• <code>/stop/all</code> (hoặc chạm /stop_all) — Dừng toàn bộ các service\n\n"
            + "📜 <b>4. Tra cứu & Xóa Log trực tiếp trên Telegram:</b>\n"
            + "• <code>/log/fgs</code> (hoặc chạm /log_fgs) — Xem 25 dòng log mới nhất của FGS\n"
            + "• <code>/err/fgs</code> (hoặc chạm /err_fgs) — Xem riêng log lỗi (Stderr / Exception)\n"
            + "• <code>/clearlog/fgs</code> (hoặc chạm /clearlog_fgs) — Xóa sạch log cũ của FGS\n\n"
            + "🔔 <b>5. Bật / Tắt Cảnh báo Tự động khi Bảo trì:</b>\n"
            + "• <code>/mute</code> — Tạm tắt thông báo tự động khi đang bảo trì\n"
            + "• <code>/unmute</code> — Bật lại cảnh báo tự động khi có service bị Down\n\n"
            + "🗂 <b>6. Danh sách " + MODULES.size() + " Services & Lệnh chạm nhanh 1-Click:</b>\n"
            + keys;
    }

    static String buildTelegramStatusMessage() {
        int upCount = 0;
        StringBuilder lines = new StringBuilder();
        for (ModuleDef m : MODULES) {
            if (m.isLibrary) continue;
            boolean up = checkPortLatency(m.port, 160) != null;
            if (up) upCount++;
            String icon = activeOps.containsKey(m.key) ? "🟡" : (up ? "🟢" : "🔴");
            String state = up ? ("<b>ONLINE</b> (👉 /restart_" + m.key + " | /log_" + m.key + ")") : ("<b>OFFLINE</b> (👉 /start_" + m.key + " | /err_" + m.key + ")");
            lines.append(icon).append(" <b>:").append(m.port).append("</b> <code>").append(m.key).append("</code> — ").append(escapeHtml(m.shortName)).append(": ").append(state).append("\n");
        }
        int stopped = MODULES.size() - upCount;
        return "📊 <b>TRẠNG THÁI HỆ THỐNG TRAXECO (" + upCount + "/" + MODULES.size() + " ONLINE)</b>\n"
            + "━━━━━━━━━━━━━━━━━━━━\n"
            + lines
            + "━━━━━━━━━━━━━━━━━━━━\n"
            + (stopped > 0 ? ("⚠️ Có <b>" + stopped + "</b> service đang dừng 👉 Chạm /start_all để bật lại!\n") : "")
            + "💡 Chạm /help • /server • /events để xem thêm.";
    }

    static String buildTelegramServerMessage() {
        com.sun.management.OperatingSystemMXBean osBean =
            (com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean();
        double totalGb = Math.round((osBean.getTotalMemorySize() / 1073741824.0) * 10.0) / 10.0;
        double freeGb = Math.round((osBean.getFreeMemorySize() / 1073741824.0) * 10.0) / 10.0;
        int cpus = Runtime.getRuntime().availableProcessors();
        return "🖥 <b>THÔNG SỐ MÁY CHỦ (SERVER HEALTH)</b>\n"
            + "━━━━━━━━━━━━━━━━━━━━\n"
            + "• <b>CPU Threads:</b> <code>" + cpus + " vCores</code>\n"
            + "• <b>RAM Máy Chủ (Trống / Tổng):</b> <code>" + freeGb + " GB / " + totalGb + " GB</code>\n"
            + "• <b>Java Runtime:</b> <code>" + escapeHtml(javaExe) + "</code>\n"
            + "• <b>Monitor Port:</b> <code>:" + MONITOR_PORT + "</code> | <b>Gateway Port:</b> <code>:8200</code>\n"
            + "• <b>Cảnh báo Down tự động:</b> " + (tgNotifyOnDown ? "🟢 Đang BẬT (/mute để tắt)" : "🔴 Đang TẮT (/unmute để bật)");
    }

    static String buildTelegramEventsMessage() {
        if (eventTimeline.isEmpty()) {
            return "⚡ <b>LỊCH SỬ THAO TÁC & SỰ KIỆN</b>\nChưa có sự kiện nào được ghi nhận.";
        }
        StringBuilder sb = new StringBuilder("⚡ <b>10 SỰ KIỆN / THAO TÁC MỚI NHẤT</b>\n━━━━━━━━━━━━━━━━━━━━\n");
        int count = Math.min(10, eventTimeline.size());
        for (int i = 0; i < count; i++) {
            Map<String, String> ev = eventTimeline.get(i);
            String tp = ev.getOrDefault("type", "info");
            String icon = "error".equals(tp) ? "🔴" : ("warn".equals(tp) ? "🟡" : ("success".equals(tp) ? "🟢" : "🔵"));
            sb.append(icon).append(" <b>[").append(escapeHtml(ev.getOrDefault("key", "SYS").toUpperCase())).append("]</b> ")
              .append(escapeHtml(ev.getOrDefault("message", ""))).append("\n");
        }
        return sb.toString();
    }

    static String buildTelegramServiceInfoMessage(ModuleDef mod) {
        Integer latency = checkPortLatency(mod.port, 180);
        boolean up = latency != null;
        Path jarPath = DIST_DIR.resolve(mod.jarName);
        String jarSize = "-";
        if (Files.exists(jarPath)) {
            try { jarSize = String.format(Locale.US, "%.1f MB", Files.size(jarPath) / (1024.0 * 1024.0)); } catch (Exception ignored) {}
        }
        return "🔍 <b>CHI TIẾT SERVICE: " + escapeHtml(mod.title) + "</b>\n"
            + "━━━━━━━━━━━━━━━━━━━━\n"
            + "• <b>Mã (Key):</b> <code>" + mod.key + "</code> | <b>Module:</b> <code>" + escapeHtml(mod.module) + "</code>\n"
            + "• <b>Trạng thái:</b> <b>" + (up ? "🟢 ONLINE" : "🔴 OFFLINE") + "</b>\n"
            + "• <b>Port:</b> <code>:" + mod.port + "</code> | <b>Ping:</b> <code>" + (latency != null ? (latency + "ms") : "-") + "</code>\n"
            + "• <b>Max RAM (-Xmx):</b> <code>" + mod.xmx + "</code>\n"
            + "• <b>Windows Service:</b> <code>" + escapeHtml(mod.serviceName) + "</code>\n"
            + "• <b>File .JAR:</b> <code>" + escapeHtml(mod.jarName) + "</code> (" + jarSize + ")\n"
            + "• <b>API Routes:</b> <code>" + escapeHtml(String.join(", ", mod.routes)) + "</code>\n\n"
            + "👉 <b>Lệnh thao tác nhanh:</b>\n"
            + "• /restart_" + mod.key + " | /start_" + mod.key + " | /stop_" + mod.key + "\n"
            + "• /log_" + mod.key + " | /err_" + mod.key + " | /clearlog_" + mod.key;
    }

    static void handleTelegramCommand(String rawText, String fromChatId) {
        String clean = rawText.trim().replaceAll("@[A-Za-z0-9_]+", "");
        if (!clean.startsWith("/")) return;

        String cmd = "";
        String targetKey = "";
        Matcher mSlash = Pattern.compile("^/([a-zA-Z]+)/([a-zA-Z0-9_-]+)$").matcher(clean);
        Matcher mUnder = Pattern.compile("^/([a-zA-Z]+)_([a-zA-Z0-9_-]+)$").matcher(clean);
        Matcher mSpace = Pattern.compile("^/([a-zA-Z]+)(?:\\s+([a-zA-Z0-9_-]+))?$").matcher(clean);

        if (mSlash.find()) {
            cmd = mSlash.group(1).toLowerCase();
            targetKey = mSlash.group(2).toLowerCase();
        } else if (mUnder.find()) {
            cmd = mUnder.group(1).toLowerCase();
            targetKey = mUnder.group(2).toLowerCase();
        } else if (mSpace.find()) {
            cmd = mSpace.group(1).toLowerCase();
            targetKey = mSpace.group(2) != null ? mSpace.group(2).toLowerCase() : "";
        } else {
            cmd = clean.substring(1).toLowerCase();
        }

        if ("help".equals(cmd) || "menu".equals(cmd) || ("start".equals(cmd) && targetKey.isEmpty())) {
            sendTelegramMessage(buildTelegramHelpMessage(), fromChatId);
            return;
        }
        if ("status".equals(cmd) || "list".equals(cmd) || "ping".equals(cmd)) {
            refreshTelemetry();
            sendTelegramMessage(buildTelegramStatusMessage(), fromChatId);
            return;
        }
        if ("server".equals(cmd) || "host".equals(cmd) || "ram".equals(cmd)) {
            sendTelegramMessage(buildTelegramServerMessage(), fromChatId);
            return;
        }
        if ("cleanram".equals(cmd) || "trimram".equals(cmd)) {
            runAutoRamCleaner("Telegram /cleanram", true);
            return;
        }
        if ("events".equals(cmd) || "history".equals(cmd)) {
            sendTelegramMessage(buildTelegramEventsMessage(), fromChatId);
            return;
        }
        if ("mute".equals(cmd)) {
            tgNotifyOnDown = false;
            saveTelegramConfig();
            sendTelegramMessage("🔕 Đã <b>TẠM TẮT</b> cảnh báo tự động khi Service Down (chế độ bảo trì).\n👉 Gõ <code>/unmute</code> để bật lại khi bảo trì xong!", fromChatId);
            return;
        }
        if ("unmute".equals(cmd)) {
            tgNotifyOnDown = true;
            saveTelegramConfig();
            sendTelegramMessage("🔔 Đã <b>BẬT LẠI</b> cảnh báo tự động khi có Service bị Down!", fromChatId);
            return;
        }
        if ("info".equals(cmd) || "detail".equals(cmd)) {
            if (targetKey.isEmpty()) {
                sendTelegramMessage("⚠️ Vui lòng nhập kèm mã service! Ví dụ: <code>/info/fgs</code> (hoặc chạm /info_fgs)", fromChatId);
                return;
            }
            ModuleDef mod = findModule(targetKey);
            if (mod == null) {
                sendTelegramMessage("❌ Không tìm thấy service <code>" + escapeHtml(targetKey) + "</code>. Gõ <code>/help</code> để xem danh sách mã!", fromChatId);
                return;
            }
            sendTelegramMessage(buildTelegramServiceInfoMessage(mod), fromChatId);
            return;
        }
        if ("clearlog".equals(cmd) || "clearlogs".equals(cmd)) {
            if (targetKey.isEmpty()) {
                sendTelegramMessage("⚠️ Vui lòng chỉ định mã service! Ví dụ: <code>/clearlog/fgs</code>", fromChatId);
                return;
            }
            ModuleDef mod = findModule(targetKey);
            if (mod == null) {
                sendTelegramMessage("❌ Không tìm thấy service <code>" + escapeHtml(targetKey) + "</code>!", fromChatId);
                return;
            }
            buildLogs.remove(mod.key);
            try { Files.writeString(LOGS_DIR.resolve(mod.module + ".out.log"), ""); } catch (Exception ignored) {}
            try { Files.writeString(LOGS_DIR.resolve(mod.module + ".err.log"), ""); } catch (Exception ignored) {}
            sendTelegramMessage("🗑 Đã xóa sạch log của <b>" + escapeHtml(mod.title) + "</b> (<code>:" + mod.port + "</code>)!", fromChatId);
            return;
        }
        if ("log".equals(cmd) || "logs".equals(cmd) || "err".equals(cmd) || "error".equals(cmd)) {
            if (targetKey.isEmpty()) {
                sendTelegramMessage("⚠️ Vui lòng chỉ định mã service! Ví dụ: <code>/log/fgs</code> hoặc bấm /log_fgs", fromChatId);
                return;
            }
            ModuleDef mod = findModule(targetKey);
            if (mod == null) {
                sendTelegramMessage("❌ Không tìm thấy service <code>" + escapeHtml(targetKey) + "</code>. Gõ <code>/help</code> để xem danh sách mã!", fromChatId);
                return;
            }
            boolean errOnly = "err".equals(cmd) || "error".equals(cmd);
            List<String> lines = new ArrayList<>();
            lines.addAll(readTailLines(LOGS_DIR.resolve(mod.module + ".err.log"), errOnly ? 25 : 10));
            if (!errOnly) {
                lines.addAll(readTailLines(LOGS_DIR.resolve(mod.module + ".out.log"), 20));
            }
            String joined = String.join("\n", lines);
            if (joined.length() > 3200) joined = joined.substring(joined.length() - 3200);
            if (joined.isBlank()) joined = "(Chưa có dữ liệu log)";
            sendTelegramMessage(
                "📜 <b>" + (errOnly ? "ERROR LOG" : "LIVE LOG") + ": " + escapeHtml(mod.title) + " (:" + mod.port + ")</b>\n"
                + "<pre>" + escapeHtml(joined) + "</pre>\n"
                + "👉 Restart nhanh: <code>/restart/" + mod.key + "</code> (/restart_" + mod.key + ")",
                fromChatId
            );
            return;
        }
        if ("restart".equals(cmd) || "start".equals(cmd) || "stop".equals(cmd)) {
            if (targetKey.isEmpty()) {
                sendTelegramMessage("⚠️ Vui lòng nhập kèm mã service! Ví dụ: <code>/" + cmd + "/fgs</code> (hoặc bấm /" + cmd + "_fgs)", fromChatId);
                return;
            }
            if ("all".equals(targetKey)) {
                String bulk = cmd + "-all";
                sendTelegramMessage("⏳ Đang thực hiện lệnh <b>" + bulk.toUpperCase() + "</b>...", fromChatId);
                performBulkAction(bulk, true);
                refreshTelemetry();
                sendTelegramMessage(buildTelegramStatusMessage(), fromChatId);
                return;
            }
            ModuleDef mod = findModule(targetKey);
            if (mod == null) {
                sendTelegramMessage("❌ Không tìm thấy service <code>" + escapeHtml(targetKey) + "</code>. Gõ <code>/help</code> để xem danh sách mã!", fromChatId);
                return;
            }
            addEvent(mod.key, "info", "[Telegram Bot] Nhận lệnh /" + cmd + "/" + mod.key + " từ Telegram.");
            sendTelegramMessage("⏳ Đang thực hiện <b>" + cmd.toUpperCase() + "</b> cho service <b>" + escapeHtml(mod.title) + "</b> (Port <code>:" + mod.port + "</code>)...", fromChatId);
            performModuleAction(mod.key, cmd, true);
            boolean upNow = checkPortLatency(mod.port, 200) != null;
            if ("stop".equals(cmd)) {
                sendTelegramMessage("⏹ Đã dừng service <b>" + escapeHtml(mod.title) + "</b> (Port <code>:" + mod.port + "</code>).\n👉 Bật lại: <code>/start/" + mod.key + "</code> (/start_" + mod.key + ")", fromChatId);
            } else if (upNow) {
                sendTelegramMessage("✅ <b>" + cmd.toUpperCase() + " THÀNH CÔNG!</b>\n• <b>Service:</b> " + escapeHtml(mod.title) + " (<code>:" + mod.port + "</code>) đang 🟢 ONLINE!", fromChatId);
            } else {
                sendTelegramMessage("⚠️ Lệnh " + cmd + " đã chạy xong nhưng Port :" + mod.port + " chưa phản hồi. Xem log: <code>/err/" + mod.key + "</code>", fromChatId);
            }
            return;
        }
        sendTelegramMessage("❓ Lệnh không hợp lệ: <code>" + escapeHtml(clean) + "</code>\n👉 Gõ <code>/help</code> để xem danh sách lệnh hỗ trợ!", fromChatId);
    }

    static void startTelegramPolling() {
        while (true) {
            try {
                if (tgEnabled && tgBotToken != null && !tgBotToken.isEmpty()) {
                    String body = null;
                    try {
                        int pollTimeout = tgBotConnected ? 8 : 1;
                        HttpRequest req = HttpRequest.newBuilder()
                            .uri(URI.create("https://api.telegram.org/bot" + tgBotToken + "/getUpdates?offset=" + tgLastUpdateId + "&timeout=" + pollTimeout))
                            .timeout(Duration.ofSeconds(15))
                            .GET().build();
                        HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
                        if (res.statusCode() == 200 && res.body() != null && res.body().contains("\"ok\":true")) {
                            tgBotConnected = true;
                            body = res.body();
                        }
                    } catch (Exception ignored) {}

                    if (body == null && tgProxyUrl != null && !tgProxyUrl.isEmpty()) {
                        try {
                            String proxyPayload = "{\"token\":" + qStr(tgBotToken) + ",\"bot_token\":" + qStr(tgBotToken) + ",\"method\":\"getUpdates\",\"action\":\"getUpdates\",\"offset\":" + tgLastUpdateId + "}";
                            HttpRequest req = HttpRequest.newBuilder()
                                .uri(URI.create(tgProxyUrl))
                                .timeout(Duration.ofSeconds(12))
                                .header("Content-Type", "application/json")
                                .POST(HttpRequest.BodyPublishers.ofString(proxyPayload, StandardCharsets.UTF_8))
                                .build();
                            HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
                            if (res.statusCode() >= 200 && res.statusCode() < 400 && res.body() != null && res.body().contains("\"result\"")) {
                                tgBotConnected = true;
                                body = res.body();
                            }
                        } catch (Exception ignored) {}
                    }

                    if (body != null) {
                        String[] chunks = body.split("\"update_id\"\\s*:\\s*");
                        for (int i = 1; i < chunks.length; i++) {
                            String chunk = chunks[i];
                            Matcher idM = Pattern.compile("^(\\d+)").matcher(chunk.trim());
                            if (!idM.find()) continue;
                            long uid = Long.parseLong(idM.group(1));
                            if (uid >= tgLastUpdateId) {
                                tgLastUpdateId = uid + 1;
                            }
                            Matcher txtM = Pattern.compile("\"text\"\\s*:\\s*\"([^\"]+)\"").matcher(chunk);
                            if (!txtM.find()) {
                                txtM = Pattern.compile("\"data\"\\s*:\\s*\"([^\"]+)\"").matcher(chunk);
                            }
                            if (txtM.find()) {
                                String txt = txtM.group(1).replace("\\/", "/").trim();
                                Matcher chatM = Pattern.compile("\"chat\"\\s*:\\s*\\{[^}]*?\"id\"\\s*:\\s*(-?\\d+)").matcher(chunk);
                                String fromChat = chatM.find() ? chatM.group(1) : tgChatId;
                                if (fromChat != null && !fromChat.isEmpty() && !fromChat.equals(tgChatId)) {
                                    tgChatId = fromChat;
                                    saveTelegramConfig();
                                }
                                if (txt.startsWith("/")) {
                                    final String cmdTxt = txt;
                                    final String targetChat = fromChat;
                                    workerPool.submit(() -> handleTelegramCommand(cmdTxt, targetChat));
                                }
                            }
                        }
                    }
                }
            } catch (Exception ignored) {}
            try { Thread.sleep(1500); } catch (InterruptedException ignored) {}
        }
    }

    static String qStr(String s) {
        if (s == null) return "null";
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\r", "").replace("\n", "\\n") + "\"";
    }

    static String toJsonArray(List<String> list) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append(qStr(list.get(i)));
        }
        return sb.append("]").toString();
    }

    static synchronized String runAutoRamCleaner(String reason, boolean notifyTg) {
        try {
            com.sun.management.OperatingSystemMXBean osBean =
                (com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean();
            double beforeFreeGb = Math.round((osBean.getFreeMemorySize() / 1073741824.0) * 10.0) / 10.0;
            double totalGb = Math.round((osBean.getTotalMemorySize() / 1073741824.0) * 10.0) / 10.0;

            Path exeFile = ROOT_DIR.resolve("TraxEcoRamCleaner.exe");
            if (!Files.exists(exeFile)) {
                Path csFile = ROOT_DIR.resolve("TraxEcoRamCleaner.cs");
                String cs =
                    "using System;\n" +
                    "using System.Diagnostics;\n" +
                    "using System.Runtime.InteropServices;\n" +
                    "public class TraxEcoRamCleaner {\n" +
                    "  [DllImport(\"psapi.dll\")] static extern bool EmptyWorkingSet(IntPtr hProcess);\n" +
                    "  public static void Main() {\n" +
                    "    int count = 0;\n" +
                    "    foreach (Process p in Process.GetProcesses()) {\n" +
                    "      try { if (p.WorkingSet64 > 15 * 1024 * 1024) { if (EmptyWorkingSet(p.Handle)) count++; } } catch {}\n" +
                    "    }\n" +
                    "    Console.WriteLine(\"TRIMMED=\" + count);\n" +
                    "  }\n" +
                    "}\n";
                Files.writeString(csFile, cs, StandardCharsets.UTF_8);
                runCmdOutput("\"C:\\Windows\\Microsoft.NET\\Framework64\\v4.0.30319\\csc.exe\" /nologo /out:\"" + exeFile.toAbsolutePath() + "\" \"" + csFile.toAbsolutePath() + "\"");
                Files.deleteIfExists(csFile);
            }

            String out = Files.exists(exeFile) ? runCmdOutput("\"" + exeFile.toAbsolutePath() + "\"") : "";
            int trimmed = 0;
            Matcher m = Pattern.compile("TRIMMED=(\\d+)").matcher(out != null ? out : "");
            if (m.find()) trimmed = Integer.parseInt(m.group(1));

            Thread.sleep(400);
            double afterFreeGb = Math.round((osBean.getFreeMemorySize() / 1073741824.0) * 10.0) / 10.0;
            lastAutoRamCleanMs = System.currentTimeMillis();
            addEvent("system", "info", "🧹 Auto-RAM Cleaner (" + reason + "): Đã thu hồi Working Set (" + trimmed + " tiến trình), RAM trống: " + beforeFreeGb + " GB -> " + afterFreeGb + " GB / " + totalGb + " GB.");
            refreshTelemetry();
            if (notifyTg) {
                sendTelegramMessage(
                    "🧹 <b>[AUTO-RAM CLEANER] ĐÃ THU HỒI BỘ NHỚ ĐỆM</b>\n"
                    + "━━━━━━━━━━━━━━━━━━━━\n"
                    + "• <b>Kích hoạt:</b> " + escapeHtml(reason) + "\n"
                    + "• <b>Số tiến trình thu hồi:</b> <code>" + trimmed + " processes</code>\n"
                    + "• <b>RAM Trống:</b> <code>" + beforeFreeGb + " GB</code> ➡️ <b><code>" + afterFreeGb + " GB / " + totalGb + " GB</code></b>",
                    tgChatId
                );
            }
            return "{\"ok\":true,\"trimmedProcesses\":" + trimmed + ",\"beforeFreeGb\":" + beforeFreeGb + ",\"afterFreeGb\":" + afterFreeGb + "}";
        } catch (Exception e) {
            return "{\"ok\":false,\"error\":" + qStr(e.getMessage()) + "}";
        }
    }

    static void sendCors(HttpExchange ex, int status, byte[] body, String contentType) throws IOException {
        ex.getResponseHeaders().set("Content-Type", contentType);
        ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        ex.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        ex.getResponseHeaders().set("Access-Control-Allow-Headers", "*");
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(status, body.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(body);
        }
    }
}
