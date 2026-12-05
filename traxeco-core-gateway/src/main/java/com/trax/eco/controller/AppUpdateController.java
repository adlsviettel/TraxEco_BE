package com.trax.eco.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/app-update")
@CrossOrigin(origins = "*")
public class AppUpdateController {

    @Value("${app.apk.update-dir:./updates}")
    private String updateDir;

    @Value("${app.apk.file-name:TraxDashboard.apk}")
    private String apkFileName;

    @Value("${app.apk.version-file:apk-version.json}")
    private String versionFileName;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private File resolveFile(String fileName) {
        File f1 = new File(updateDir, fileName);
        if (f1.exists() && f1.isFile()) return f1;
        File f2 = new File(".", fileName);
        if (f2.exists() && f2.isFile()) return f2;
        File f3 = new File("C:/TraxEcoData/updates", fileName);
        if (f3.exists() && f3.isFile()) return f3;
        return f1;
    }

    @GetMapping("/info")
    public ResponseEntity<Map<String, Object>> getUpdateInfo(HttpServletRequest request) {
        Map<String, Object> result = new LinkedHashMap<>();
        int versionCode = 1;
        String versionName = "1.0.0";
        String releaseNotes = "TraxDashboard Production Update";
        String customApkUrl = null;

        File versionFile = resolveFile(versionFileName);
        if (versionFile.exists()) {
            try {
                JsonNode node = objectMapper.readTree(versionFile);
                if (node.has("versionCode")) versionCode = node.get("versionCode").asInt(1);
                if (node.has("versionName")) versionName = node.get("versionName").asText("1.0.0");
                if (node.has("releaseNotes")) releaseNotes = node.get("releaseNotes").asText(releaseNotes);
                if (node.has("apkUrl") && !node.get("apkUrl").asText().trim().isEmpty()) {
                    customApkUrl = node.get("apkUrl").asText().trim();
                }
            } catch (Exception ignored) {}
        }

        File apkFile = resolveFile(apkFileName);
        long lastModified = apkFile.exists() ? apkFile.lastModified() : System.currentTimeMillis();
        long fileSize = apkFile.exists() ? apkFile.length() : 0L;

        String scheme = request.getScheme();
        String serverHost = request.getServerName();
        int serverPort = request.getServerPort();
        String defaultDownloadUrl = scheme + "://" + serverHost
                + ((serverPort == 80 || serverPort == 443) ? "" : ":" + serverPort)
                + "/api/app-update/download";

        result.put("appName", "TraxDashboard");
        result.put("versionCode", versionCode);
        result.put("versionName", versionName);
        result.put("apkUrl", (customApkUrl != null && !customApkUrl.startsWith("AUTO")) ? customApkUrl : defaultDownloadUrl);
        result.put("releaseNotes", releaseNotes);
        result.put("lastModified", lastModified);
        result.put("fileSize", fileSize);
        result.put("apkExists", apkFile.exists());

        return ResponseEntity.ok(result);
    }

    @RequestMapping(value = "/download", method = {RequestMethod.GET, RequestMethod.HEAD})
    public ResponseEntity<Resource> downloadApk() {
        File apkFile = resolveFile(apkFileName);
        if (!apkFile.exists() || !apkFile.isFile()) {
            return ResponseEntity.notFound().build();
        }

        FileSystemResource resource = new FileSystemResource(apkFile);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType("application/vnd.android.package-archive"));
        headers.setContentLength(apkFile.length());
        headers.setLastModified(apkFile.lastModified());
        headers.set(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + apkFile.getName() + "\"");

        return ResponseEntity.ok()
                .headers(headers)
                .body(resource);
    }
}
