package com.trax.eco.controller;

import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.F2SDashboardService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/f2s")
@CrossOrigin(origins = "*", maxAge = 3600)
public class F2SDashboardController {

    @Autowired
    private F2SDashboardService dashboardService;

    @GetMapping("/dashboard/stats")
    public ResponseEntity<?> getDashboardStats() {
        try {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl userDetails = (UserDetailsImpl) authentication.getPrincipal();

            Integer roleLevel = userDetails.getRoleLevel();
            String factory = "";
            if (roleLevel != null && roleLevel > 2) {
                factory = userDetails.getFactory();
                if (factory == null) factory = "";
            }

            return ResponseEntity.ok(dashboardService.getDashboardStats(factory));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(java.util.Map.of("message", e.getMessage()));
        }
    }
}
