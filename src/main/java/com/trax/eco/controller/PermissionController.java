package com.trax.eco.controller;

import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.PermissionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/permissions")

public class PermissionController {

    @Autowired
    private PermissionService permissionService;

    /**
     * Get current user's permissions
     */
    @GetMapping("/my")
    public ResponseEntity<?> getMyPermissions() {
        UserDetailsImpl user = getCurrentUser();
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
        return ResponseEntity.ok(result);
    }

    /**
     * Get available pages for permission management
     */
    @GetMapping("/pages")
    public ResponseEntity<?> getAvailablePages() {
        return ResponseEntity.ok(permissionService.getAvailablePages());
    }

    /**
     * SuperAdmin only: get all users with their permissions
     */
    @GetMapping("/all-users")
    public ResponseEntity<?> getAllUsersWithPermissions() {
        UserDetailsImpl user = getCurrentUser();
        Integer roleLevel = user.getRoleLevel();
        // Supervisor (2) and above can access
        if (roleLevel == null || roleLevel > 2) {
            return ResponseEntity.status(403).body(Map.of("error", "Access denied. Supervisor or above only."));
        }
        List<Map<String, Object>> allUsers = permissionService.getAllUsersWithPermissions();

        // SuperAdmin (0) and Admin (1) see all users
        if (roleLevel <= 1) {
            return ResponseEntity.ok(allUsers);
        }

        // Supervisor (2) only sees users from same Factory + Dept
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
        return ResponseEntity.ok(filtered);
    }

    /**
     * SuperAdmin only: grant/update permission
     */
    @PostMapping("/grant")
    public ResponseEntity<?> grantPermission(@RequestBody Map<String, Object> body) {
        UserDetailsImpl user = getCurrentUser();
        if (user.getRoleLevel() == null || user.getRoleLevel() > 2) {
            return ResponseEntity.status(403).body(Map.of("error", "Access denied. Supervisor or above only."));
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
        return ResponseEntity.ok(Map.of("message", "Permission granted successfully"));
    }

    /**
     * SuperAdmin only: revoke permission
     */
    @DeleteMapping("/{employeeCode}/{pageCode}")
    public ResponseEntity<?> revokePermission(@PathVariable String employeeCode, @PathVariable String pageCode) {
        UserDetailsImpl user = getCurrentUser();
        if (user.getRoleLevel() == null || user.getRoleLevel() > 2) {
            return ResponseEntity.status(403).body(Map.of("error", "Access denied. Supervisor or above only."));
        }

        permissionService.revokePermission(employeeCode, pageCode);
        return ResponseEntity.ok(Map.of("message", "Permission revoked successfully"));
    }

    private UserDetailsImpl getCurrentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return (UserDetailsImpl) auth.getPrincipal();
    }
}
