package com.trax.eco.controller;

import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.AppPermissionService;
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
@RequestMapping("/api/apps")

public class AppController {

    @Autowired
    private AppPermissionService appPermissionService;

    @Autowired
    private PermissionService permissionService;


    /**
     * Get all apps (Supervisor and above)
     */
    @GetMapping
    public ResponseEntity<ApiResponse<Object>> getAllApps(@CurrentUser UserDetailsImpl user) {
        if (!permissionService.hasAdminAccess(user.getUsername(), user.getRoleLevel())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied. Admin access only.");
        }
        return ResponseEntity.ok(ApiResponse.success(appPermissionService.getAllApps()));
    }

    /**
     * Create or update an app (SuperAdmin only)
     */
    @PostMapping
    public ResponseEntity<ApiResponse<Object>> upsertApp(@RequestBody Map<String, Object> body, @CurrentUser UserDetailsImpl user) {
        if (!permissionService.isSuperAdmin(user.getRoleLevel())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied. SuperAdmin only.");
        }
        String appCode = (String) body.get("appCode");
        String appName = (String) body.get("appName");
        Boolean isActive = body.get("isActive") != null ? (Boolean) body.get("isActive") : true;

        if (appCode == null || appCode.isBlank() || appName == null || appName.isBlank()) {
            throw new IllegalArgumentException("appCode and appName are required");
        }
        try {
            appPermissionService.upsertApp(appCode.trim(), appName.trim(), isActive, user.getUsername());
            return ResponseEntity.ok(ApiResponse.success(Map.of("message", "App saved")));
        } catch (SQLException e) {
            throw new RuntimeException("Failed: " + e.getMessage());
        }
    }

    /**
     * Delete an app (SuperAdmin only)
     */
    @DeleteMapping("/{appCode}")
    public ResponseEntity<ApiResponse<Object>> deleteApp(@PathVariable("appCode") String appCode, @CurrentUser UserDetailsImpl user) {
        if (!permissionService.isSuperAdmin(user.getRoleLevel())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied. SuperAdmin only.");
        }
        try {
            appPermissionService.deleteApp(appCode);
            return ResponseEntity.ok(ApiResponse.success(Map.of("message", "App deleted")));
        } catch (SQLException e) {
            throw new RuntimeException("Failed: " + e.getMessage());
        }
    }

    /**
     * Get current user's own assigned app codes (any authenticated user)
     */
    @GetMapping("/my-apps")
    public ResponseEntity<ApiResponse<Object>> getMyApps(@CurrentUser UserDetailsImpl user) {
        // SuperAdmin sees all active apps
        if (permissionService.isSuperAdmin(user.getRoleLevel())) {
            return ResponseEntity.ok(ApiResponse.success(appPermissionService.getAllApps().stream()
                    .filter(a -> Boolean.TRUE.equals(a.get("isActive")))
                    .map(a -> a.get("appCode"))
                    .toList()));
        }
        return ResponseEntity.ok(ApiResponse.success(appPermissionService.getUserAppCodes(user.getUsername())));
    }

    /**
     * Get user's assigned app codes (SuperAdmin only)
     */
    @GetMapping("/user/{employeeCode}")
    public ResponseEntity<ApiResponse<Object>> getUserApps(@PathVariable("employeeCode") String employeeCode, @CurrentUser UserDetailsImpl user) {
        if (!permissionService.hasAdminAccess(user.getUsername(), user.getRoleLevel())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied. Admin access only.");
        }
        return ResponseEntity.ok(ApiResponse.success(appPermissionService.getUserAppCodes(employeeCode)));
    }

    /**
     * Set user's app access (batch) - SuperAdmin only
     */
    @PostMapping("/user/{employeeCode}")
    public ResponseEntity<ApiResponse<Object>> setUserApps(@PathVariable("employeeCode") String employeeCode, @RequestBody Map<String, Object> body, @CurrentUser UserDetailsImpl user) {
        if (!permissionService.hasAdminAccess(user.getUsername(), user.getRoleLevel())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied. Admin access only.");
        }
        @SuppressWarnings("unchecked")
        List<String> appCodes = (List<String>) body.get("appCodes");
        try {
            appPermissionService.setUserApps(employeeCode, appCodes, user.getUsername());
            return ResponseEntity.ok(ApiResponse.success(Map.of("message", "App access updated")));
        } catch (SQLException e) {
            throw new RuntimeException("Failed: " + e.getMessage());
        }
    }



}
