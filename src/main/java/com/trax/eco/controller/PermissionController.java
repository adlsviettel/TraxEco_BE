package com.trax.eco.controller;

import com.trax.eco.payload.response.ApiResponse;
import com.trax.eco.security.RoleLevel;
import com.trax.eco.security.annotation.CurrentUser;
import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.AdminPolicyService;
import com.trax.eco.service.PermissionService;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

@RestController
@RequestMapping("/api/permissions")

public class PermissionController {

    @Autowired
    private PermissionService permissionService;

    @Autowired
    private AdminPolicyService adminPolicyService;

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

        // Calculate canManage for each user
        int myLevel = adminPolicyService.getActorLevel(user);
        String myFactory = user.getFactory();
        for (Map<String, Object> u : allUsers) {
            String emp = (String) u.get("employeeCode");
            Integer uLevel = (Integer) u.get("roleLevel");
            if (uLevel == null) uLevel = RoleLevel.WORKER;
            String uFactory = (String) u.get("factory");

            boolean canManage = false;
            if (emp != null && !emp.trim().equalsIgnoreCase(user.getUsername().trim())) {
                if (myLevel == RoleLevel.SUPER_ADMIN) {
                    canManage = true;
                } else if (myLevel == RoleLevel.ADMIN) {
                    canManage = uLevel > myLevel;
                } else if (myLevel >= RoleLevel.SUPERVISOR) {
                    boolean sameFact = (myFactory == null || myFactory.isBlank()) ||
                            (uFactory != null && myFactory.trim().equalsIgnoreCase(uFactory.trim()));
                    canManage = (uLevel > myLevel) && sameFact;
                }
            }
            u.put("canManage", canManage);
        }

        // Check if this is a global app or workshop app
        boolean isGlobalApp = appCode != null && (
            "TCC_TEMPLATE".equalsIgnoreCase(appCode) || 
            "RD_MATERIAL".equalsIgnoreCase(appCode) || 
            "IT_INVENTORY".equalsIgnoreCase(appCode)
        );

        // SuperAdmin (0) and Admin (1) see all users
        if (roleLevel != null && roleLevel <= 1) {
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
     * Grant/update permission for a single page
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
        boolean canCancel = Boolean.TRUE.equals(body.get("canCancel"));
        boolean canBypassCheck = Boolean.TRUE.equals(body.get("canBypassCheck"));
        boolean bypassQC = Boolean.TRUE.equals(body.get("bypassQC"));
        boolean bypassRelax = Boolean.TRUE.equals(body.get("bypassRelax"));
        boolean bypassLabTest = Boolean.TRUE.equals(body.get("bypassLabTest"));
        boolean bypassSunrise = Boolean.TRUE.equals(body.get("bypassSunrise"));

        AdminPolicyService.Target target = adminPolicyService.loadTarget(employeeCode);
        Map<String, Boolean> flags = new HashMap<>();
        flags.put("canView", canView);
        flags.put("canAdd", canAdd);
        flags.put("canEdit", canEdit);
        flags.put("canDelete", canDelete);
        flags.put("canExport", canExport);
        flags.put("canCancel", canCancel);
        flags.put("canBypassCheck", canBypassCheck);
        flags.put("bypassQC", bypassQC);
        flags.put("bypassRelax", bypassRelax);
        flags.put("bypassLabTest", bypassLabTest);
        flags.put("bypassSunrise", bypassSunrise);
        adminPolicyService.assertCanGrant(user, target, pageCode, flags);

        permissionService.grantPermission(employeeCode, pageCode, canView, canAdd, canEdit, canDelete, canExport, canCancel, canBypassCheck, bypassQC, bypassRelax, bypassLabTest, bypassSunrise, user.getUsername());
        return ResponseEntity.ok(ApiResponse.success(Map.of("message", "Permission granted successfully")));
    }

    /**
     * Save multiple page permissions in a single transaction
     */
    @PostMapping("/batch")
    public ResponseEntity<ApiResponse<Object>> saveBatchPermissions(@RequestBody Map<String, Object> body, @CurrentUser UserDetailsImpl user) {
        if (!permissionService.hasAdminAccess(user.getUsername(), user.getRoleLevel())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied. Admin access only.");
        }

        String employeeCode = (String) body.get("employeeCode");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> changes = (List<Map<String, Object>>) body.get("changes");

        if (employeeCode == null || employeeCode.isBlank() || changes == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "employeeCode and changes are required");
        }

        AdminPolicyService.Target target = adminPolicyService.loadTarget(employeeCode);
        adminPolicyService.assertCanManageUser(user, target);

        List<String> violations = new java.util.ArrayList<>();
        for (Map<String, Object> change : changes) {
            String pageCode = (String) change.get("pageCode");
            Map<String, Boolean> flags = new HashMap<>();
            flags.put("canView", Boolean.TRUE.equals(change.get("canView")));
            flags.put("canAdd", Boolean.TRUE.equals(change.get("canAdd")));
            flags.put("canEdit", Boolean.TRUE.equals(change.get("canEdit")));
            flags.put("canDelete", Boolean.TRUE.equals(change.get("canDelete")));
            flags.put("canExport", Boolean.TRUE.equals(change.get("canExport")));
            flags.put("canCancel", Boolean.TRUE.equals(change.get("canCancel")));
            flags.put("canBypassCheck", Boolean.TRUE.equals(change.get("canBypassCheck")));
            flags.put("bypassQC", Boolean.TRUE.equals(change.get("bypassQC")));
            flags.put("bypassRelax", Boolean.TRUE.equals(change.get("bypassRelax")));
            flags.put("bypassLabTest", Boolean.TRUE.equals(change.get("bypassLabTest")));
            flags.put("bypassSunrise", Boolean.TRUE.equals(change.get("bypassSunrise")));

            try {
                adminPolicyService.assertCanGrant(user, target, pageCode, flags);
            } catch (ResponseStatusException ex) {
                violations.add(pageCode + ": " + ex.getReason());
            }
        }

        if (!violations.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "POLICY_VIOLATION: " + String.join(", ", violations));
        }

        permissionService.saveBatchPermissions(employeeCode, changes, user.getUsername());
        return ResponseEntity.ok(ApiResponse.success(Map.of("message", "Batch permissions saved successfully", "count", changes.size())));
    }

    /**
     * Revoke permission for a page
     */
    @DeleteMapping("/{employeeCode}/{pageCode}")
    public ResponseEntity<ApiResponse<Object>> revokePermission(@PathVariable("employeeCode") String employeeCode, @PathVariable("pageCode") String pageCode, @CurrentUser UserDetailsImpl user) {
        if (!permissionService.hasAdminAccess(user.getUsername(), user.getRoleLevel())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied. Admin access only.");
        }

        AdminPolicyService.Target target = adminPolicyService.loadTarget(employeeCode);
        adminPolicyService.assertCanManageUser(user, target);

        // Check if page belongs to an app managed by actor
        int actorLevel = adminPolicyService.getActorLevel(user);
        if (actorLevel > RoleLevel.ADMIN) {
            String appCode = adminPolicyService.getAppCodeForPage(pageCode);
            if (appCode != null && !appCode.isBlank()) {
                // Must be in actor's apps
                adminPolicyService.assertCanAssignApps(user, List.of(appCode));
            }
        }

        permissionService.revokePermission(employeeCode, pageCode);
        return ResponseEntity.ok(ApiResponse.success(Map.of("message", "Permission revoked successfully")));
    }

}
