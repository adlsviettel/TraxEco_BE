package com.trax.eco.controller;

import com.trax.eco.service.InswFileService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/files")

public class InswFileController {

    @Autowired
    private InswFileService fileService;

    @GetMapping
    public ResponseEntity<?> listFiles() {
        List<Map<String, Object>> files = fileService.listFiles();
        return ResponseEntity.ok(Map.of("success", true, "data", files));
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> getFileDetail(@PathVariable("id") int id) {
        Map<String, Object> detail = fileService.getFileDetail(id);
        if (detail == null) {
            return ResponseEntity.ok(Map.of("success", false, "message", "File not found"));
        }
        return ResponseEntity.ok(Map.of("success", true, "data", detail));
    }

    @PostMapping("/upload")
    public ResponseEntity<?> uploadFile(
            @RequestParam("file") MultipartFile file,
            @RequestParam("username") String username,
            @RequestParam(value = "fileType", required = false) String fileType) {
        try {
            String fileName = file.getOriginalFilename();
            byte[] bytes = file.getBytes();
            Map<String, Object> result = fileService.uploadFile(fileName, bytes, username, fileType);
            if (result.containsKey("error")) {
                return ResponseEntity.ok(Map.of("success", false, "message", result.get("error")));
            }
            return ResponseEntity.ok(Map.of("success", true, "data", result));
        } catch (Exception e) {
            return ResponseEntity.ok(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @SuppressWarnings("unchecked")
    @PostMapping("/{id}/parsed-data")
    public ResponseEntity<?> saveParsedData(
            @PathVariable("id") int id,
            @RequestParam("username") String username,
            @RequestBody Map<String, Object> body) {
        Map<String, Object> header = (Map<String, Object>) body.get("header");
        List<Map<String, Object>> items = (List<Map<String, Object>>) body.get("items");
        boolean ok = fileService.saveParsedData(id, header, items != null ? items : List.of(), username);
        return ResponseEntity.ok(Map.of("success", ok, "data", ok ? "Saved" : "Failed"));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> deleteFile(@PathVariable("id") int id, @RequestParam("username") String username) {
        boolean ok = fileService.deleteFile(id, username);
        return ResponseEntity.ok(Map.of("success", ok, "data", ok ? "Deleted" : "Failed"));
    }

    @GetMapping("/{id}/pdf")
    public ResponseEntity<?> viewPdf(@PathVariable("id") int id) {
        Map<String, Object> fileInfo = fileService.getFileForView(id);
        if (fileInfo == null || !fileInfo.containsKey("file")) {
            return ResponseEntity.status(404)
                    .header(HttpHeaders.CONTENT_TYPE, MediaType.TEXT_PLAIN_VALUE)
                    .body("PDF file not found on server storage.");
        }
        File file = (File) fileInfo.get("file");
        String fileName = (String) fileInfo.get("fileName");
        try {
            Resource resource = new UrlResource(file.toURI());
            String encodedFileName = URLEncoder.encode(fileName, StandardCharsets.UTF_8).replace("+", "%20");
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_PDF)
                    .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename*=UTF-8''" + encodedFileName)
                    .header(HttpHeaders.CACHE_CONTROL, "no-cache, no-store, must-revalidate")
                    .body(resource);
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error reading file: " + e.getMessage());
        }
    }

    @GetMapping("/{id}/download")
    public ResponseEntity<?> downloadFile(@PathVariable("id") int id) {
        Map<String, Object> fileInfo = fileService.getFileForView(id);
        if (fileInfo == null || !fileInfo.containsKey("file")) {
            return ResponseEntity.status(404).body("File not found");
        }
        File file = (File) fileInfo.get("file");
        String fileName = (String) fileInfo.get("fileName");
        try {
            Resource resource = new UrlResource(file.toURI());
            String encodedFileName = URLEncoder.encode(fileName, StandardCharsets.UTF_8).replace("+", "%20");
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encodedFileName)
                    .body(resource);
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error reading file: " + e.getMessage());
        }
    }
}
