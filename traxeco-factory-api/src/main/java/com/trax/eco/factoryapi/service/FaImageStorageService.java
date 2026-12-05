package com.trax.eco.factoryapi.service;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.trax.eco.factoryapi.config.FactoryApiProperties;

import jakarta.annotation.PreDestroy;

/**
 * Tải ảnh mẫu 3D của adidas (Front/Back/Hero/Left/Right) và upload qua HTTP
 * lên server ảnh nội bộ (http://192.168.1.248/techpack_upload.php -> /TechPackImg/<recipeId>/<view>.jpg)
 * để phòng trường hợp link CDN của adidas bị lỗi / hết hạn / chặn mạng.
 *
 * - Hoàn toàn dùng HTTP (không phụ thuộc share SMB \\192.168.1.248\...).
 * - Gom theo recipeId + cache RAM + HTTP HEAD để chống tải/upload trùng.
 * - Nếu 1 ảnh lỗi mạng/CDN -> giữ nguyên URL gốc (không làm hỏng luồng sync PO).
 */
@Service
public class FaImageStorageService {

    private static final Logger log = LoggerFactory.getLogger(FaImageStorageService.class);

    private final boolean enabled;
    private final String uploadUrl;
    private final String publicBaseUrl;
    private final String publicPrefix;
    private final Duration timeout;
    private final HttpClient httpClient;
    private final ExecutorService pool;
    private final ConcurrentHashMap<String, String> knownCached = new ConcurrentHashMap<>();

    public FaImageStorageService(FactoryApiProperties props) {
        FactoryApiProperties.Image cfg = props.image();
        this.enabled = cfg != null && cfg.enabled()
                && cfg.uploadUrl() != null && !cfg.uploadUrl().isBlank();
        this.uploadUrl = this.enabled ? cfg.uploadUrl().trim() : null;
        String base = (cfg != null && cfg.publicBaseUrl() != null && !cfg.publicBaseUrl().isBlank())
                ? cfg.publicBaseUrl().trim() : "http://192.168.1.248/TechPackImg";
        this.publicBaseUrl = base.replaceAll("/+$", "");
        String prefix = (cfg != null && cfg.publicPrefix() != null && !cfg.publicPrefix().isBlank())
                ? cfg.publicPrefix().trim() : "/TechPackImg";
        this.publicPrefix = prefix.replaceAll("/+$", "");
        this.timeout = (cfg != null && cfg.timeout() != null) ? cfg.timeout() : Duration.ofSeconds(10);
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(this.timeout)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        this.pool = Executors.newFixedThreadPool(10, r -> {
            Thread t = new Thread(r, "fa-img-dl");
            t.setDaemon(true);
            return t;
        });
        if (this.enabled) {
            log.info("[FactoryAPI] HTTP image archiving ENABLED -> {} (check={}, served at {})",
                    this.uploadUrl, this.publicBaseUrl, this.publicPrefix);
        }
    }

    @PreDestroy
    void shutdown() {
        pool.shutdownNow();
    }

    public boolean isEnabled() {
        return enabled;
    }

    public boolean isLocalUrl(String url) {
        return url != null && url.startsWith(publicPrefix + "/");
    }

    /**
     * Tải toàn bộ ảnh trong map view -> remoteUrl và upload lên server ảnh nội bộ qua HTTP.
     * Trả về map view -> localUrl (/TechPackImg/<recipeId>/<view>.jpg) hoặc giữ remoteUrl nếu lỗi.
     */
    public Map<String, String> cacheImages(String recipeId, String poNumber, Map<String, String> remoteImages) {
        if (!enabled || remoteImages == null || remoteImages.isEmpty()) {
            return remoteImages == null ? Map.of() : remoteImages;
        }
        String folderKey = sanitize((recipeId != null && !recipeId.isBlank()) ? recipeId : poNumber);
        if (folderKey.isEmpty()) {
            return remoteImages;
        }

        Map<String, CompletableFuture<String>> futures = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : remoteImages.entrySet()) {
            String view = e.getKey();
            String url = e.getValue();
            if (url == null || url.isBlank() || isLocalUrl(url) || !url.startsWith("http")) {
                futures.put(view, CompletableFuture.completedFuture(url));
                continue;
            }
            futures.put(view, CompletableFuture.supplyAsync(() -> ensureCached(folderKey, view, url), pool));
        }

        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, CompletableFuture<String>> e : futures.entrySet()) {
            try {
                out.put(e.getKey(), e.getValue().join());
            } catch (Exception ex) {
                out.put(e.getKey(), remoteImages.get(e.getKey()));
            }
        }
        return out;
    }

    private String ensureCached(String folderKey, String view, String remoteUrl) {
        String safeView = sanitize(view);
        if (safeView.isEmpty()) safeView = "img";
        String cacheKey = folderKey + "/" + safeView;

        // 1. Đã xác nhận trong RAM -> trả về ngay (0 request mạng)
        String cachedPath = knownCached.get(cacheKey);
        if (cachedPath != null) {
            return cachedPath;
        }

        try {
            // 2. Kiểm tra nhanh bằng HTTP HEAD xem server 192.168.1.248 đã có ảnh .jpg chưa
            String defaultFilename = safeView + ".jpg";
            if (existsOnImageServer(folderKey, defaultFilename)) {
                String localPath = publicPrefix + "/" + folderKey + "/" + defaultFilename;
                remember(cacheKey, localPath);
                return localPath;
            }

            // 3. Tải ảnh từ CDN adidas
            HttpRequest dlReq = HttpRequest.newBuilder()
                    .uri(URI.create(remoteUrl))
                    .timeout(timeout)
                    .GET()
                    .build();
            HttpResponse<byte[]> dlRes = httpClient.send(dlReq, HttpResponse.BodyHandlers.ofByteArray());
            if (dlRes.statusCode() != 200 || dlRes.body() == null || dlRes.body().length == 0) {
                log.warn("[FactoryAPI] Image download HTTP {} for {}/{}: {}", dlRes.statusCode(), folderKey, safeView, remoteUrl);
                return remoteUrl;
            }
            String contentType = dlRes.headers().firstValue("Content-Type").orElse("image/jpeg").toLowerCase(Locale.ROOT);
            if (!contentType.startsWith("image/")) {
                log.warn("[FactoryAPI] Unexpected Content-Type '{}' for {}/{}", contentType, folderKey, safeView);
                return remoteUrl;
            }
            String ext = extFromContentType(contentType);
            String filename = safeView + ext;

            // 4. Upload lên server ảnh nội bộ qua HTTP multipart/form-data
            boolean uploaded = uploadViaHttp(folderKey, filename, contentType, dlRes.body());
            if (!uploaded) {
                return remoteUrl;
            }
            String localPath = publicPrefix + "/" + folderKey + "/" + filename;
            remember(cacheKey, localPath);
            return localPath;
        } catch (Exception ex) {
            log.warn("[FactoryAPI] Failed to cache image {}/{}: {}", folderKey, safeView, ex.getMessage());
            return remoteUrl;
        }
    }

    private boolean existsOnImageServer(String folderKey, String filename) {
        try {
            HttpRequest headReq = HttpRequest.newBuilder()
                    .uri(URI.create(publicBaseUrl + "/" + folderKey + "/" + filename))
                    .timeout(Duration.ofSeconds(3))
                    .method("HEAD", HttpRequest.BodyPublishers.noBody())
                    .build();
            HttpResponse<Void> headRes = httpClient.send(headReq, HttpResponse.BodyHandlers.discarding());
            return headRes.statusCode() == 200;
        } catch (Exception ex) {
            return false;
        }
    }

    private boolean uploadViaHttp(String folderKey, String filename, String contentType, byte[] data) throws Exception {
        String boundary = "----TraxEcoImg" + UUID.randomUUID().toString().replace("-", "");
        ByteArrayOutputStream baos = new ByteArrayOutputStream(data.length + 512);

        writeFormField(baos, boundary, "folder", folderKey);
        writeFormField(baos, boundary, "filename", filename);

        baos.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
        baos.write(("Content-Disposition: form-data; name=\"file\"; filename=\"" + filename + "\"\r\n")
                .getBytes(StandardCharsets.UTF_8));
        baos.write(("Content-Type: " + contentType + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        baos.write(data);
        baos.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

        HttpRequest upReq = HttpRequest.newBuilder()
                .uri(URI.create(uploadUrl))
                .timeout(timeout)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(baos.toByteArray()))
                .build();
        HttpResponse<String> upRes = httpClient.send(upReq, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (upRes.statusCode() == 200 && upRes.body() != null && upRes.body().contains("\"ok\":true")) {
            return true;
        }
        log.warn("[FactoryAPI] HTTP image upload failed ({}) for {}/{}: {}",
                upRes.statusCode(), folderKey, filename, upRes.body());
        return false;
    }

    private static void writeFormField(ByteArrayOutputStream out, String boundary, String name, String value) throws Exception {
        out.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(("Content-Disposition: form-data; name=\"" + name + "\"\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.write((value + "\r\n").getBytes(StandardCharsets.UTF_8));
    }

    private void remember(String key, String localPath) {
        if (knownCached.size() > 20_000) {
            knownCached.clear();
        }
        knownCached.put(key, localPath);
    }

    private static String extFromContentType(String ct) {
        if (ct.contains("png")) return ".png";
        if (ct.contains("webp")) return ".webp";
        return ".jpg";
    }

    private static String sanitize(String raw) {
        if (raw == null) return "";
        return raw.trim().replaceAll("[^a-zA-Z0-9._-]", "_");
    }
}
