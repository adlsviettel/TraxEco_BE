package com.trax.eco.controller;

import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.F2SReportService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

@RestController
@RequestMapping("/api/f2s")
@CrossOrigin(origins = "*", maxAge = 3600)
public class F2SReportController {

    @Autowired
    private F2SReportService reportService;

    @GetMapping("/reports/search")
    public ResponseEntity<?> searchReport(
            @RequestParam("type") String type,
            @RequestParam(value = "level", defaultValue = "DETAIL") String level,
            @RequestParam(value = "po", required = false) String searchPo,
            @RequestParam("from") String from,
            @RequestParam("to") String to) {

        try {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl userDetails = (UserDetailsImpl) authentication.getPrincipal();

            Integer roleLevel = userDetails.getRoleLevel();
            String factory = "";
            if (roleLevel != null && roleLevel > 2) {
                factory = userDetails.getFactory();
                if (factory == null) factory = "";
            }

            LocalDateTime fromDate = LocalDateTime.parse(from, DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm"));
            LocalDateTime toDate = LocalDateTime.parse(to, DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm"));

            return ResponseEntity.ok(reportService.searchData(type, level, searchPo, fromDate, toDate, factory));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(e.getMessage());
        }
    }

    @GetMapping("/reports/export")
    public ResponseEntity<byte[]> exportReport(
            @RequestParam("type") String type,
            @RequestParam(value = "level", defaultValue = "DETAIL") String level,
            @RequestParam(value = "po", required = false) String searchPo,
            @RequestParam("from") String from,
            @RequestParam("to") String to) {

        try {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl userDetails = (UserDetailsImpl) authentication.getPrincipal();

            Integer roleLevel = userDetails.getRoleLevel();
            String factory = ""; // if role <= 2 (SuperAdmin, Admin), factory stays empty -> queries all data
            
            if (roleLevel != null && roleLevel > 2) {
                factory = userDetails.getFactory();
                if (factory == null) factory = "";
            }

            LocalDateTime fromDate = LocalDateTime.parse(from, DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm"));
            LocalDateTime toDate = LocalDateTime.parse(to, DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm"));

            byte[] excelContent = reportService.generateExcelReport(type, level, searchPo, fromDate, toDate, factory);

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
            headers.setContentDispositionFormData("attachment", "F2S_Report_" + type + "_" + level + "_" + from.replace(":","") + ".xlsx");
            headers.setCacheControl("must-revalidate, post-check=0, pre-check=0");

            return ResponseEntity.ok()
                    .headers(headers)
                    .body(excelContent);
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().build();
        }
    }

    @PutMapping("/reports/update/{type}/{id}")
    public ResponseEntity<?> updateDetail(@PathVariable String type, @PathVariable String id, @RequestBody java.util.Map<String, Object> payload) {
        try {
            reportService.updateDetail(type, id, payload);
            return ResponseEntity.ok(java.util.Map.of("message", "Cập nhật thành công"));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(java.util.Map.of("message", e.getMessage()));
        }
    }

    @DeleteMapping("/reports/delete/{type}/{id}")
    public ResponseEntity<?> deleteDetail(@PathVariable String type, @PathVariable String id) {
        try {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl userDetails = (UserDetailsImpl) authentication.getPrincipal();
            String username = userDetails.getUsername();

            reportService.deleteDetail(type, id, username);
            return ResponseEntity.ok(java.util.Map.of("message", "Xóa thành công"));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(java.util.Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/settings/editable-columns")
    public ResponseEntity<?> getEditableColumns() {
        try {
            String cols = reportService.getEditableColumnsSetting();
            return ResponseEntity.ok(java.util.Map.of("columns", cols));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(java.util.Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/settings/editable-columns")
    public ResponseEntity<?> setEditableColumns(@RequestBody java.util.Map<String, String> body) {
        try {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl userDetails = (UserDetailsImpl) authentication.getPrincipal();
            if (userDetails.getRoleLevel() > 2) {
                return ResponseEntity.status(403).body(java.util.Map.of("message", "Chỉ Admin mới có quyền sửa cấu hình"));
            }

            String cols = body.get("columns");
            if (cols == null) cols = "";
            reportService.setEditableColumnsSetting(cols);
            return ResponseEntity.ok(java.util.Map.of("message", "Lưu cấu hình thành công"));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(java.util.Map.of("message", e.getMessage()));
        }
    }
}
