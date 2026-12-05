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
import java.util.*;
import java.util.stream.Collectors;
import com.trax.eco.security.RoleLevel;
import com.trax.eco.service.AdminPolicyService;

@RestController
@RequestMapping("/api/apps")
public class AppController {

    @Autowired
    private AppPermissionService appPermissionService;

    @Autowired
    private PermissionService permissionService;

    @Autowired
    private AdminPolicyService adminPolicyService;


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
        int role = user.getRoleLevel() != null ? user.getRoleLevel() : RoleLevel.WORKER;
        // SuperAdmin and Admin see all active apps (roleLevel <= RoleLevel.ADMIN)
        if (role <= RoleLevel.ADMIN) {
            return ResponseEntity.ok(ApiResponse.success(appPermissionService.getAllApps().stream()
                    .filter(a -> Boolean.TRUE.equals(a.get("isActive")))
                    .map(a -> a.get("appCode"))
                    .toList()));
        }
        return ResponseEntity.ok(ApiResponse.success(appPermissionService.getUserAppCodes(user.getUsername())));
    }

    /**
     * Get user's assigned app codes (Admin / Supervisor)
     */
    @GetMapping("/user/{employeeCode}")
    public ResponseEntity<ApiResponse<Object>> getUserApps(@PathVariable("employeeCode") String employeeCode, @CurrentUser UserDetailsImpl user) {
        if (!permissionService.hasAdminAccess(user.getUsername(), user.getRoleLevel())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied. Admin access only.");
        }
        AdminPolicyService.Target target = adminPolicyService.loadTarget(employeeCode);
        adminPolicyService.assertCanManageUser(user, target);
        return ResponseEntity.ok(ApiResponse.success(appPermissionService.getUserAppCodes(employeeCode)));
    }

    /**
     * Set user's app access (batch) - Admin / Supervisor
     */
    @PostMapping("/user/{employeeCode}")
    public ResponseEntity<ApiResponse<Object>> setUserApps(@PathVariable("employeeCode") String employeeCode, @RequestBody Map<String, Object> body, @CurrentUser UserDetailsImpl user) {
        if (!permissionService.hasAdminAccess(user.getUsername(), user.getRoleLevel())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied. Admin access only.");
        }
        AdminPolicyService.Target target = adminPolicyService.loadTarget(employeeCode);
        adminPolicyService.assertCanManageUser(user, target);

        @SuppressWarnings("unchecked")
        List<String> appCodes = (List<String>) body.get("appCodes");
        if (appCodes == null) {
            appCodes = Collections.emptyList();
        }

        int actorLevel = adminPolicyService.getActorLevel(user);
        Set<String> manageableApps;
        if (actorLevel <= RoleLevel.ADMIN) {
            manageableApps = appPermissionService.getAllAppCodes();
        } else {
            manageableApps = new HashSet<>(appPermissionService.getUserAppCodes(user.getUsername()));
        }

        Set<String> desired = appCodes.stream().map(String::trim).collect(Collectors.toSet());
        for (String code : desired) {
            if (!manageableApps.contains(code)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "CANNOT_ASSIGN_UNOWNED_APP: " + code);
            }
        }

        try {
            AppPermissionService.AppDiff diff = appPermissionService.setUserAppsSafe(employeeCode, desired, manageableApps, user.getUsername());
            return ResponseEntity.ok(ApiResponse.success(Map.of(
                    "message", "App access updated",
                    "added", diff.added(),
                    "removed", diff.removed(),
                    "revokedPageCount", diff.revokedPageCount()
            )));
        } catch (SQLException e) {
            throw new RuntimeException("Failed: " + e.getMessage());
        }
    }
}
