package com.trax.eco.controller;

import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.FactoryPermissionService;
import com.trax.eco.service.PermissionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import com.trax.eco.payload.response.ApiResponse;
import com.trax.eco.security.annotation.CurrentUser;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/factory-permissions")

public class FactoryPermissionController {

    @Autowired
    private FactoryPermissionService factoryPermissionService;

    @Autowired
    private PermissionService permissionService;

    /**
     * Get all distinct factories
     */
    @GetMapping("/factories")
    public ResponseEntity<ApiResponse<Object>> getAllFactories(@CurrentUser UserDetailsImpl user) {
        if (!permissionService.isSuperAdmin(user.getRoleLevel())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied. SuperAdmin only.");
        }
        return ResponseEntity.ok(ApiResponse.success(factoryPermissionService.getAllFactories()));
    }

    /**
     * Get user's factory access for a specific app
     */
    @GetMapping("/{employeeCode}/{appCode}")
    public ResponseEntity<ApiResponse<Object>> getUserFactories(@PathVariable("employeeCode") String employeeCode, @PathVariable("appCode") String appCode, @CurrentUser UserDetailsImpl user) {
        if (!permissionService.isSuperAdmin(user.getRoleLevel())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied. SuperAdmin only.");
        }
        return ResponseEntity.ok(ApiResponse.success(factoryPermissionService.getUserFactories(employeeCode, appCode)));
    }

    /**
     * Set user's factory access for a specific app (batch)
     */
    @PostMapping("/{employeeCode}/{appCode}")
    public ResponseEntity<ApiResponse<Object>> setUserFactories(
            @PathVariable("employeeCode") String employeeCode,
            @PathVariable("appCode") String appCode,
            @RequestBody Map<String, Object> body,
            @CurrentUser UserDetailsImpl user) {
        if (!permissionService.isSuperAdmin(user.getRoleLevel())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied. SuperAdmin only.");
        }
        @SuppressWarnings("unchecked")
        List<String> factories = (List<String>) body.get("factories");
        try {
            factoryPermissionService.setUserFactories(employeeCode, appCode, factories, user.getUsername());
            return ResponseEntity.ok(ApiResponse.success(Map.of("message", "Factory access updated")));
        } catch (SQLException e) {
            throw new RuntimeException("Failed: " + e.getMessage());
        }
    }

    /**
     * Get current user's allowed factories for a specific app (for data filtering)
     */
    @GetMapping("/my/{appCode}")
    public ResponseEntity<ApiResponse<Object>> getMyFactories(@PathVariable("appCode") String appCode, @CurrentUser UserDetailsImpl user) {
        // SuperAdmin sees all
        if (permissionService.isSuperAdmin(user.getRoleLevel())) {
            return ResponseEntity.ok(ApiResponse.success(Map.of("all", true, "factories", List.of())));
        }
        List<String> factories = factoryPermissionService.getUserFactories(user.getUsername(), appCode);
        // Always include user's own factory
        String ownFactory = user.getFactory();
        if (ownFactory != null && !ownFactory.isBlank() && !factories.contains(ownFactory)) {
            factories = new java.util.ArrayList<>(factories);
            factories.add(0, ownFactory);
        }
        return ResponseEntity.ok(ApiResponse.success(Map.of("all", false, "factories", factories)));
    }

}
