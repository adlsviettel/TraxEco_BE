package com.trax.eco.controller;

import com.trax.eco.service.InswPushService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/logs")

public class InswAuditLogController {

    @Autowired
    private InswPushService pushService;

    @GetMapping
    public ResponseEntity<?> getAuditLogs() {
        return ResponseEntity.ok(Map.of("success", true, "data", pushService.getAuditLogs()));
    }
}
