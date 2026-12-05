package com.trax.eco.controller;

import com.trax.eco.payload.response.ApiResponse;
import com.trax.eco.security.annotation.CurrentUser;
import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.F2SReportService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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
    public ResponseEntity<ApiResponse<Object>> searchReport(
            @RequestParam("type") String type,
            @RequestParam(value = "level", defaultValue = "DETAIL") String level,
            @RequestParam(value = "po", required = false) String searchPo,
            @RequestParam("from") String from,
            @RequestParam("to") String to,
            @CurrentUser UserDetailsImpl userDetails) {

        Integer roleLevel = userDetails.getRoleLevel();
        String factory = "";
        if (roleLevel != null && roleLevel > 2) {
            factory = userDetails.getFactory();
            if (factory == null) factory = "";
        }

        LocalDateTime fromDate = LocalDateTime.parse(from, DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm"));
        LocalDateTime toDate = LocalDateTime.parse(to, DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm"));

        return ResponseEntity.ok(ApiResponse.success(reportService.searchData(type, level, searchPo, fromDate, toDate, factory)));
    }

    @GetMapping("/reports/export")
    public ResponseEntity<byte[]> exportReport(
            @RequestParam("type") String type,
            @RequestParam(value = "level", defaultValue = "DETAIL") String level,
            @RequestParam(value = "po", required = false) String searchPo,
            @RequestParam("from") String from,
            @RequestParam("to") String to,
            @CurrentUser UserDetailsImpl userDetails) throws java.io.IOException {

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
    }

    @PutMapping("/reports/update/{type}/{id}")
    public ResponseEntity<ApiResponse<Object>> updateDetail(
            @PathVariable("type") String type, 
            @PathVariable("id") String id, 
            @RequestBody java.util.Map<String, Object> payload) {
        
        reportService.updateDetail(type, id, payload);
        return ResponseEntity.ok(ApiResponse.success(java.util.Map.of("message", "Cập nhật thành công")));
    }

    @DeleteMapping("/reports/delete/{type}/{id}")
    public ResponseEntity<ApiResponse<Object>> deleteDetail(
            @PathVariable("type") String type, 
            @PathVariable("id") String id,
            @CurrentUser UserDetailsImpl userDetails) {
        
        String username = userDetails.getUsername();
        reportService.deleteDetail(type, id, username);
        return ResponseEntity.ok(ApiResponse.success(java.util.Map.of("message", "Xóa thành công")));
    }

    @GetMapping("/settings/editable-columns")
    public ResponseEntity<ApiResponse<Object>> getEditableColumns() {
        String cols = reportService.getEditableColumnsSetting();
        return ResponseEntity.ok(ApiResponse.success(java.util.Map.of("columns", cols)));
    }

    @PostMapping("/settings/editable-columns")
    public ResponseEntity<ApiResponse<Object>> setEditableColumns(
            @RequestBody java.util.Map<String, String> body,
            @CurrentUser UserDetailsImpl userDetails) {
        
        if (userDetails.getRoleLevel() > 2) {
            throw new org.springframework.security.access.AccessDeniedException("Chỉ Admin mới có quyền sửa cấu hình");
        }

        String cols = body.get("columns");
        if (cols == null) cols = "";
        reportService.setEditableColumnsSetting(cols);
        return ResponseEntity.ok(ApiResponse.success(java.util.Map.of("message", "Lưu cấu hình thành công")));
    }
}
