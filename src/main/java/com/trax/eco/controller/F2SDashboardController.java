package com.trax.eco.controller;

import com.trax.eco.security.annotation.CurrentUser;
import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.F2SDashboardService;
import com.trax.eco.payload.response.ApiResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/f2s")
@CrossOrigin(origins = "*", maxAge = 3600)
public class F2SDashboardController {

    @Autowired
    private F2SDashboardService dashboardService;

    @GetMapping("/dashboard/stats")
    public ResponseEntity<ApiResponse<Object>> getDashboardStats(@CurrentUser UserDetailsImpl userDetails) {
        Integer roleLevel = userDetails.getRoleLevel();
        String factory = "";
        if (roleLevel != null && roleLevel > 2) {
            factory = userDetails.getFactory();
            if (factory == null) factory = "";
        }

        return ResponseEntity.ok(ApiResponse.success(dashboardService.getDashboardStats(factory)));
    }
}
