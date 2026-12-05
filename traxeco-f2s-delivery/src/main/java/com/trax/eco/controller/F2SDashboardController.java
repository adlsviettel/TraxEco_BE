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
    public ResponseEntity<ApiResponse<Object>> getDashboardStats(
            @CurrentUser UserDetailsImpl userDetails,
            @RequestParam(value = "factory", required = false) String reqFactory) {
        String factory = reqFactory != null ? reqFactory : "";
        if (factory.isEmpty() && userDetails != null) {
            Integer roleLevel = userDetails.getRoleLevel();
            if (roleLevel != null && roleLevel > 2 && userDetails.getFactory() != null) {
                factory = userDetails.getFactory();
            }
        }
        return ResponseEntity.ok(ApiResponse.success(dashboardService.getDashboardStats(factory)));
    }

    @GetMapping("/dashboard/command-center")
    public ResponseEntity<ApiResponse<Object>> getCommandCenterData(
            @RequestParam(value = "factory", required = false, defaultValue = "ALL") String factory,
            @RequestParam(value = "days", required = false, defaultValue = "3") int days) {
        return ResponseEntity.ok(ApiResponse.success(dashboardService.getCommandCenterData(factory, days)));
    }

    @GetMapping("/dashboard/po-cartons")
    public ResponseEntity<ApiResponse<Object>> getPoCartonDetails(
            @RequestParam("poNo") String poNo,
            @RequestParam(value = "facLine", required = false, defaultValue = "") String facLine) {
        return ResponseEntity.ok(ApiResponse.success(dashboardService.getPoCartonDetails(poNo, facLine)));
    }
}
