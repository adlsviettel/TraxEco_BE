package com.trax.eco.controller;

import com.trax.eco.service.InswPushService;
import com.trax.eco.service.InswErpService;
import com.trax.eco.payload.response.ApiResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/logs")
public class InswAuditLogController {

    @Autowired
    private InswPushService pushService;

    @Autowired
    private InswErpService erpService;

    @GetMapping
    public ResponseEntity<ApiResponse<Object>> getAuditLogs(
            @RequestParam(required = false) String fromDate,
            @RequestParam(required = false) String toDate) {
        return ResponseEntity.ok(ApiResponse.success(pushService.getAuditLogs(fromDate, toDate)));
    }

    @GetMapping("/erp-access")
    public ResponseEntity<ApiResponse<Object>> getErpAccessLogs(
            @RequestParam(required = false) String targetDate,
            @RequestParam(required = false) String fromDate,
            @RequestParam(required = false) String toDate,
            @RequestParam(defaultValue = "100") int limit) {
        if ((fromDate == null || fromDate.isEmpty()) && targetDate != null) fromDate = targetDate;
        if ((toDate == null || toDate.isEmpty()) && targetDate != null) toDate = targetDate;
        return ResponseEntity.ok(ApiResponse.success(erpService.getErpUserAccessLogs(fromDate, toDate, limit)));
    }

    @GetMapping("/erp-transactions")
    public ResponseEntity<ApiResponse<Object>> getErpTransactionAudit(
            @RequestParam(required = false) String targetDate,
            @RequestParam(required = false) String fromDate,
            @RequestParam(required = false) String toDate,
            @RequestParam(defaultValue = "100") int limit) {
        if ((fromDate == null || fromDate.isEmpty()) && targetDate != null) fromDate = targetDate;
        if ((toDate == null || toDate.isEmpty()) && targetDate != null) toDate = targetDate;
        return ResponseEntity.ok(ApiResponse.success(erpService.getErpTransactionAuditLogs(fromDate, toDate, limit)));
    }

    @GetMapping("/erp-receipts")
    public ResponseEntity<ApiResponse<Object>> getErpReceiptLogs(
            @RequestParam(required = false) String targetDate,
            @RequestParam(required = false) String fromDate,
            @RequestParam(required = false) String toDate,
            @RequestParam(defaultValue = "100") int limit) {
        if ((fromDate == null || fromDate.isEmpty()) && targetDate != null) fromDate = targetDate;
        if ((toDate == null || toDate.isEmpty()) && targetDate != null) toDate = targetDate;
        return ResponseEntity.ok(ApiResponse.success(erpService.getErpReceiptLogs(fromDate, toDate, limit)));
    }

    @GetMapping("/erp-expenditures")
    public ResponseEntity<ApiResponse<Object>> getErpExpenditureLogs(
            @RequestParam(required = false) String targetDate,
            @RequestParam(required = false) String fromDate,
            @RequestParam(required = false) String toDate,
            @RequestParam(defaultValue = "100") int limit) {
        if ((fromDate == null || fromDate.isEmpty()) && targetDate != null) fromDate = targetDate;
        if ((toDate == null || toDate.isEmpty()) && targetDate != null) toDate = targetDate;
        return ResponseEntity.ok(ApiResponse.success(erpService.getErpExpenditureLogs(fromDate, toDate, limit)));
    }

    @GetMapping("/erp-stocktakes")
    public ResponseEntity<ApiResponse<Object>> getErpStocktakeLogs(
            @RequestParam(required = false) String targetDate,
            @RequestParam(required = false) String fromDate,
            @RequestParam(required = false) String toDate,
            @RequestParam(defaultValue = "100") int limit) {
        if ((fromDate == null || fromDate.isEmpty()) && targetDate != null) fromDate = targetDate;
        if ((toDate == null || toDate.isEmpty()) && targetDate != null) toDate = targetDate;
        return ResponseEntity.ok(ApiResponse.success(erpService.getErpStocktakeLogs(fromDate, toDate, limit)));
    }
}

