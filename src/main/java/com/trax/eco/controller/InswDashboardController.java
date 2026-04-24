package com.trax.eco.controller;

import com.trax.eco.service.InswPushService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/dashboard")

public class InswDashboardController {

    @Autowired
    private InswPushService pushService;

    @GetMapping("/stats")
    public ResponseEntity<?> getDashboardStats() {
        return ResponseEntity.ok(Map.of("success", true, "data", pushService.getDashboardStats()));
    }
}
