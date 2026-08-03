package com.trax.eco.controller;

import com.trax.eco.security.services.UserDetailsImpl;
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

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Collections;

@RestController
@RequestMapping("/api/permissions")

public class PermissionController {

    @Autowired
    private PermissionService permissionService;

    /**
     * Get current user's permissions
     */
    @GetMapping("/my")
    public ResponseEntity<ApiResponse<Object>> getMyPermissions(@CurrentUser UserDetailsImpl user) {
        Integer roleLevel = user.getRoleLevel();
        boolean isSuperAdmin = permissionService.isSuperAdmin(roleLevel);
        boolean isAdmin = permissionService.isAdminOrAbove(roleLevel);

        Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("isSuperAdmin", isSuperAdmin);
        result.put("isAdmin", isAdmin);
        result.put("roleLevel", roleLevel);
        result.put("roleLabel", permissionService.getRoleLabel(roleLevel));

        if (isSuperAdmin) {
            result.put("permissions", java.util.Collections.emptyList());
        } else {
            result.put("permissions", permissionService.getUserPermissions(user.getUsername()));
        }
        return ResponseEntity.ok(ApiResponse.success(result));
    }

    /**
     * Get available pages for permission management
     */
    @GetMapping("/pages")
    public ResponseEntity<ApiResponse<Object>> getAvailablePages() {
        return ResponseEntity.ok(ApiResponse.success(permissionService.getAvailablePages()));
    }

    /**
     * SuperAdmin only: get all users with their permissions
     */
    @GetMapping("/all-users")
    public ResponseEntity<ApiResponse<Object>> getAllUsersWithPermissions(
            @RequestParam(value = "appCode", required = false) String appCode,
            @CurrentUser UserDetailsImpl user) {
        Integer roleLevel = user.getRoleLevel();
        // Supervisor (2) and above can access
        if (!permissionService.hasAdminAccess(user.getUsername(), roleLevel)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied. Admin access only.");
        }
        List<Map<String, Object>> allUsers = permissionService.getAllUsersWithPermissions();

        // Check if this is a global app or workshop app
        boolean isGlobalApp = appCode != null && (
            "TCC_TEMPLATE".equalsIgnoreCase(appCode) || 
            "RD_MATERIAL".equalsIgnoreCase(appCode) || 
            "IT_INVENTORY".equalsIgnoreCase(appCode)
        );

        // SuperAdmin (0) and Admin (1) see all users
        if (roleLevel <= 1) {
            if (appCode != null && !appCode.isBlank()) {
                Set<String> appUsers = permissionService.getEmployeeCodesByAppAccess(appCode);
                List<Map<String, Object>> filtered = allUsers.stream()
                    .filter(u -> appUsers.contains(((String) u.get("employeeCode")).trim()))
                    .collect(java.util.stream.Collectors.toList());
                return ResponseEntity.ok(ApiResponse.success(filtered));
            }
            return ResponseEntity.ok(ApiResponse.success(allUsers));
        }

        // Supervisor (2)
        // If it's a global app, show all users who have access to this app
        if (isGlobalApp) {
            Set<String> appUsers = permissionService.getEmployeeCodesByAppAccess(appCode);
            List<Map<String, Object>> filteredByApp = allUsers.stream()
                .filter(u -> appUsers.contains(((String) u.get("employeeCode")).trim()))
                .collect(java.util.stream.Collectors.toList());
            return ResponseEntity.ok(ApiResponse.success(filteredByApp));
        }

        // Otherwise (workshop/factory apps), only see users from same Factory + Dept
        String myFactory = user.getFactory();
        String myDept = user.getDept();
        List<Map<String, Object>> filtered = allUsers.stream()
            .filter(u -> {
                String uFactory = (String) u.get("factory");
                String uDept = (String) u.get("dept");
                return (myFactory != null && myFactory.equals(uFactory))
                    && (myDept != null && myDept.equals(uDept));
            })
            .collect(java.util.stream.Collectors.toList());
        return ResponseEntity.ok(ApiResponse.success(filtered));
    }

    /**
     * SuperAdmin only: grant/update permission
     */
    @PostMapping("/grant")
    public ResponseEntity<ApiResponse<Object>> grantPermission(@RequestBody Map<String, Object> body, @CurrentUser UserDetailsImpl user) {
        if (!permissionService.hasAdminAccess(user.getUsername(), user.getRoleLevel())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied. Admin access only.");
        }

        String employeeCode = (String) body.get("employeeCode");
        String pageCode = (String) body.get("pageCode");
        boolean canView = Boolean.TRUE.equals(body.get("canView"));
        boolean canAdd = Boolean.TRUE.equals(body.get("canAdd"));
        boolean canEdit = Boolean.TRUE.equals(body.get("canEdit"));
        boolean canDelete = Boolean.TRUE.equals(body.get("canDelete"));
        boolean canExport = Boolean.TRUE.equals(body.get("canExport"));
        boolean canBypassCheck = Boolean.TRUE.equals(body.get("canBypassCheck"));
        boolean bypassQC = Boolean.TRUE.equals(body.get("bypassQC"));
        boolean bypassRelax = Boolean.TRUE.equals(body.get("bypassRelax"));
        boolean bypassLabTest = Boolean.TRUE.equals(body.get("bypassLabTest"));
        boolean bypassSunrise = Boolean.TRUE.equals(body.get("bypassSunrise"));

        permissionService.grantPermission(employeeCode, pageCode, canView, canAdd, canEdit, canDelete, canExport, canBypassCheck, bypassQC, bypassRelax, bypassLabTest, bypassSunrise, user.getUsername());
        return ResponseEntity.ok(ApiResponse.success(Map.of("message", "Permission granted successfully")));
    }

    /**
     * SuperAdmin only: revoke permission
     */
    @DeleteMapping("/{employeeCode}/{pageCode}")
    public ResponseEntity<ApiResponse<Object>> revokePermission(@PathVariable("employeeCode") String employeeCode, @PathVariable("pageCode") String pageCode, @CurrentUser UserDetailsImpl user) {
        if (!permissionService.hasAdminAccess(user.getUsername(), user.getRoleLevel())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied. Admin access only.");
        }

        permissionService.revokePermission(employeeCode, pageCode);
        return ResponseEntity.ok(ApiResponse.success(Map.of("message", "Permission revoked successfully")));
    }

}
