package com.trax.eco.controller;

import com.trax.eco.service.InswPushService;
import com.trax.eco.payload.response.ApiResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/logs")

public class InswAuditLogController {

    @Autowired
    private InswPushService pushService;

    @GetMapping
    public ResponseEntity<ApiResponse<Object>> getAuditLogs() {
        return ResponseEntity.ok(ApiResponse.success(pushService.getAuditLogs()));
    }
}
