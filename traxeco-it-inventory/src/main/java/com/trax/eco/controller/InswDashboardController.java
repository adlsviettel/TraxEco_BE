package com.trax.eco.controller;

import com.trax.eco.service.InswPushService;
import com.trax.eco.payload.response.ApiResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/dashboard")

public class InswDashboardController {

    @Autowired
    private InswPushService pushService;

    @GetMapping("/stats")
    public ResponseEntity<ApiResponse<Object>> getDashboardStats() {
        return ResponseEntity.ok(ApiResponse.success(pushService.getDashboardStats()));
    }
}
