package com.trax.eco.controller;

import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.AppPermissionService;
import com.trax.eco.service.PermissionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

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
    public ResponseEntity<?> getAllApps() {
        UserDetailsImpl user = getCurrentUser();
        if (user.getRoleLevel() == null || user.getRoleLevel() > 2) {
            return ResponseEntity.status(403).body(Map.of("error", "Access denied"));
        }
        return ResponseEntity.ok(appPermissionService.getAllApps());
    }

    /**
     * Create or update an app (SuperAdmin only)
     */
    @PostMapping
    public ResponseEntity<?> upsertApp(@RequestBody Map<String, Object> body) {
        UserDetailsImpl user = getCurrentUser();
        if (!permissionService.isSuperAdmin(user.getRoleLevel())) {
            return ResponseEntity.status(403).body(Map.of("error", "Access denied. SuperAdmin only."));
        }
        String appCode = (String) body.get("appCode");
        String appName = (String) body.get("appName");
        Boolean isActive = body.get("isActive") != null ? (Boolean) body.get("isActive") : true;

        if (appCode == null || appCode.isBlank() || appName == null || appName.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "appCode and appName are required"));
        }
        try {
            appPermissionService.upsertApp(appCode.trim(), appName.trim(), isActive, user.getUsername());
            return ResponseEntity.ok(Map.of("message", "App saved"));
        } catch (SQLException e) {
            return ResponseEntity.status(500).body(Map.of("error", "Failed: " + e.getMessage()));
        }
    }

    /**
     * Delete an app (SuperAdmin only)
     */
    @DeleteMapping("/{appCode}")
    public ResponseEntity<?> deleteApp(@PathVariable String appCode) {
        UserDetailsImpl user = getCurrentUser();
        if (!permissionService.isSuperAdmin(user.getRoleLevel())) {
            return ResponseEntity.status(403).body(Map.of("error", "Access denied. SuperAdmin only."));
        }
        try {
            appPermissionService.deleteApp(appCode);
            return ResponseEntity.ok(Map.of("message", "App deleted"));
        } catch (SQLException e) {
            return ResponseEntity.status(500).body(Map.of("error", "Failed: " + e.getMessage()));
        }
    }

    /**
     * Get current user's own assigned app codes (any authenticated user)
     */
    @GetMapping("/my-apps")
    public ResponseEntity<?> getMyApps() {
        UserDetailsImpl user = getCurrentUser();
        // SuperAdmin sees all active apps
        if (permissionService.isSuperAdmin(user.getRoleLevel())) {
            return ResponseEntity.ok(appPermissionService.getAllApps().stream()
                    .filter(a -> Boolean.TRUE.equals(a.get("isActive")))
                    .map(a -> a.get("appCode"))
                    .toList());
        }
        return ResponseEntity.ok(appPermissionService.getUserAppCodes(user.getUsername()));
    }

    /**
     * Get user's assigned app codes (SuperAdmin only)
     */
    @GetMapping("/user/{employeeCode}")
    public ResponseEntity<?> getUserApps(@PathVariable String employeeCode) {
        UserDetailsImpl user = getCurrentUser();
        if (user.getRoleLevel() == null || user.getRoleLevel() > 2) {
            return ResponseEntity.status(403).body(Map.of("error", "Access denied. Admin only."));
        }
        return ResponseEntity.ok(appPermissionService.getUserAppCodes(employeeCode));
    }

    /**
     * Set user's app access (batch) - SuperAdmin only
     */
    @PostMapping("/user/{employeeCode}")
    public ResponseEntity<?> setUserApps(@PathVariable String employeeCode, @RequestBody Map<String, Object> body) {
        UserDetailsImpl user = getCurrentUser();
        if (user.getRoleLevel() == null || user.getRoleLevel() > 2) {
            return ResponseEntity.status(403).body(Map.of("error", "Access denied. Admin only."));
        }
        @SuppressWarnings("unchecked")
        List<String> appCodes = (List<String>) body.get("appCodes");
        try {
            appPermissionService.setUserApps(employeeCode, appCodes, user.getUsername());
            return ResponseEntity.ok(Map.of("message", "App access updated"));
        } catch (SQLException e) {
            return ResponseEntity.status(500).body(Map.of("error", "Failed: " + e.getMessage()));
        }
    }



    private UserDetailsImpl getCurrentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return (UserDetailsImpl) auth.getPrincipal();
    }
}
