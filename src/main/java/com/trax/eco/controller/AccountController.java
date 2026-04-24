package com.trax.eco.controller;

import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.PermissionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import javax.sql.DataSource;
import java.sql.*;
import java.util.Map;

@RestController
@RequestMapping("/api/accounts")

public class AccountController {

    @Autowired
    private DataSource dataSource;

    @Autowired
    private PermissionService permissionService;

    /**
     * SuperAdmin only: Create a new account
     */
    @PostMapping("/create")
    public ResponseEntity<?> createAccount(@RequestBody Map<String, Object> body) {
        UserDetailsImpl user = getCurrentUser();
        if (user.getRoleLevel() == null || user.getRoleLevel() > 2) {
            return ResponseEntity.status(403).body(Map.of("error", "Access denied. Supervisor or above only."));
        }

        String employeeCode = (String) body.get("employeeCode");
        String employeeName = (String) body.get("employeeName");
        String factory = (String) body.get("factory");
        String dept = (String) body.get("dept");
        String section = (String) body.get("section");
        Integer roleLevel = body.get("roleLevel") != null ? ((Number) body.get("roleLevel")).intValue() : 4;

        if (employeeCode == null || employeeCode.trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Employee Code is required"));
        }

        String defaultPassword = "Abcd@12345678";

        String sql = "INSERT INTO dbo.Accounts (EmployeeCode, EmployeeName, Password, Factory, Dept, Section, RoleLevel, IsActive, MustChangePassword, CreatedBy, CreatedDate) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, 1, 1, ?, GETDATE())";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, employeeCode.trim());
            ps.setString(2, employeeName != null ? employeeName.trim() : null);
            ps.setString(3, defaultPassword);
            ps.setString(4, factory != null ? factory.trim() : null);
            ps.setString(5, dept != null ? dept.trim() : null);
            ps.setString(6, section != null ? section.trim() : null);
            ps.setInt(7, roleLevel);
            ps.setString(8, user.getUsername());

            ps.executeUpdate();
            return ResponseEntity.ok(Map.of("message", "Account created successfully", "employeeCode", employeeCode.trim()));
        } catch (SQLException e) {
            if (e.getMessage().contains("UNIQUE") || e.getMessage().contains("duplicate")) {
                return ResponseEntity.badRequest().body(Map.of("error", "Employee Code '" + employeeCode + "' already exists"));
            }
            return ResponseEntity.status(500).body(Map.of("error", "Failed to create account: " + e.getMessage()));
        }
    }

    /**
     * Change password (for forced password change on first login)
     */
    @PostMapping("/change-password")
    public ResponseEntity<?> changePassword(@RequestBody Map<String, Object> body) {
        UserDetailsImpl user = getCurrentUser();
        String newPassword = (String) body.get("newPassword");

        if (newPassword == null || newPassword.trim().length() < 12) {
            return ResponseEntity.badRequest().body(Map.of("error", "Password must be at least 12 characters"));
        }
        String pwd = newPassword.trim();
        if (!pwd.matches(".*[A-Z].*")) {
            return ResponseEntity.badRequest().body(Map.of("error", "Password must contain at least one uppercase letter"));
        }
        if (!pwd.matches(".*[a-z].*")) {
            return ResponseEntity.badRequest().body(Map.of("error", "Password must contain at least one lowercase letter"));
        }
        if (!pwd.matches(".*[0-9].*")) {
            return ResponseEntity.badRequest().body(Map.of("error", "Password must contain at least one digit"));
        }
        if (!pwd.matches(".*[!@#$%^&*()_+\\-=\\[\\]{};':\"\\\\|,.<>/?].*")) {
            return ResponseEntity.badRequest().body(Map.of("error", "Password must contain at least one special character"));
        }

        String sql = "UPDATE dbo.Accounts SET Password = ?, MustChangePassword = 0, UpdatedBy = ?, UpdatedDate = GETDATE() WHERE EmployeeCode = ?";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, newPassword.trim());
            ps.setString(2, user.getUsername());
            ps.setString(3, user.getUsername());
            ps.executeUpdate();
            return ResponseEntity.ok(Map.of("message", "Password changed successfully"));
        } catch (SQLException e) {
            return ResponseEntity.status(500).body(Map.of("error", "Failed to change password: " + e.getMessage()));
        }
    }

    /**
     * Change password with old password verification (from account menu)
     */
    @PostMapping("/change-password-with-old")
    public ResponseEntity<?> changePasswordWithOld(@RequestBody Map<String, Object> body) {
        UserDetailsImpl user = getCurrentUser();
        String oldPassword = (String) body.get("oldPassword");
        String newPassword = (String) body.get("newPassword");

        if (oldPassword == null || newPassword == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "Old and new passwords are required"));
        }

        // Verify old password
        String verifySql = "SELECT Password FROM dbo.Accounts WHERE EmployeeCode = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(verifySql)) {
            ps.setString(1, user.getUsername());
            ResultSet rs = ps.executeQuery();
            if (rs.next()) {
                String storedPwd = rs.getString("Password");
                if (!oldPassword.equals(storedPwd)) {
                    return ResponseEntity.badRequest().body(Map.of("error", "Current password is incorrect"));
                }
            } else {
                return ResponseEntity.badRequest().body(Map.of("error", "User not found"));
            }
        } catch (SQLException e) {
            return ResponseEntity.status(500).body(Map.of("error", "Failed to verify password: " + e.getMessage()));
        }

        // Update password
        String updateSql = "UPDATE dbo.Accounts SET Password = ?, UpdatedBy = ?, UpdatedDate = GETDATE() WHERE EmployeeCode = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(updateSql)) {
            ps.setString(1, newPassword.trim());
            ps.setString(2, user.getUsername());
            ps.setString(3, user.getUsername());
            ps.executeUpdate();
            return ResponseEntity.ok(Map.of("message", "Password changed successfully"));
        } catch (SQLException e) {
            return ResponseEntity.status(500).body(Map.of("error", "Failed to change password: " + e.getMessage()));
        }
    }

    /**
     * SuperAdmin only: Search staff from HR database for autocomplete
     */
    @GetMapping("/search-staff")
    public ResponseEntity<?> searchStaff(@RequestParam String q) {
        UserDetailsImpl user = getCurrentUser();
        if (user.getRoleLevel() == null || user.getRoleLevel() > 2) {
            return ResponseEntity.status(403).body(Map.of("error", "Access denied. Supervisor or above only."));
        }

        String sql = "SELECT s.*, CAST(CASE WHEN a.EmployeeCode IS NOT NULL THEN 1 ELSE 0 END AS BIT) AS is_existing_account " +
                "FROM hr.dbo.staff s " +
                "LEFT JOIN dbo.Accounts a ON a.EmployeeCode COLLATE DATABASE_DEFAULT = ISNULL(s.id_staff, s.code) COLLATE DATABASE_DEFAULT " +
                "WHERE s.id_staff LIKE ? OR s.code LIKE ? OR s.fullname LIKE ? OR s.id_dept LIKE ? " +
                "ORDER BY s.id_dept, s.code";

        java.util.List<Map<String, Object>> results = new java.util.ArrayList<>();
        String pattern = "%" + q.trim() + "%";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, pattern);
            ps.setString(2, pattern);
            ps.setString(3, pattern);
            ps.setString(4, pattern);
            ResultSet rs = ps.executeQuery();
            java.sql.ResultSetMetaData meta = rs.getMetaData();
            int columnCount = meta.getColumnCount();
            
            while (rs.next()) {
                Map<String, Object> row = new java.util.LinkedHashMap<>();
                for (int i = 1; i <= columnCount; i++) {
                    String colName = meta.getColumnName(i).toLowerCase();
                    // Skip potential large binary/photo columns
                    if (colName.contains("image") || colName.contains("photo") || colName.contains("pic")) continue;
                    Object val = rs.getObject(i);
                    row.put(colName, val != null ? val.toString().trim() : "");
                }
                results.add(row);
            }
        } catch (SQLException e) {
            return ResponseEntity.status(500).body(Map.of("error", "Failed to search staff: " + e.getMessage()));
        }

        return ResponseEntity.ok(results);
    }

    /**
     * SuperAdmin only: Mass create accounts, assign apps, and permissions
     */
    @PostMapping("/bulk-setup")
    public ResponseEntity<?> bulkSetup(@RequestBody Map<String, Object> body) {
        UserDetailsImpl currentUser = getCurrentUser();
        if (currentUser.getRoleLevel() == null || currentUser.getRoleLevel() > 1) {
            return ResponseEntity.status(403).body(Map.of("error", "Access denied. Admin or SuperAdmin only."));
        }

        @SuppressWarnings("unchecked")
        java.util.List<Map<String, String>> users = (java.util.List<Map<String, String>>) body.get("users");
        int roleLevel = body.get("roleLevel") != null ? Integer.parseInt(body.get("roleLevel").toString()) : 4;
        
        @SuppressWarnings("unchecked")
        java.util.List<String> appCodes = (java.util.List<String>) body.get("appCodes");
        
        @SuppressWarnings("unchecked")
        java.util.List<Map<String, Object>> permissions = (java.util.List<Map<String, Object>>) body.get("permissions");

        if (users == null || users.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "No users provided"));
        }

        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                // 1. Bulk Create or Update Accounts
                String mergeAccountSql = 
                    "MERGE INTO Accounts AS target " +
                    "USING (SELECT ? AS EmployeeCode, ? AS EmployeeName, ? AS Factory, ? AS Dept, ? AS Section, ? AS RoleLevel, 1 AS IsActive, ? AS CreatedBy) AS source " +
                    "ON (target.EmployeeCode = source.EmployeeCode) " +
                    "WHEN MATCHED THEN " +
                    "  UPDATE SET EmployeeName = source.EmployeeName, Dept = source.Dept, RoleLevel = source.RoleLevel " +
                    "WHEN NOT MATCHED THEN " +
                    "  INSERT (EmployeeCode, EmployeeName, Password, Factory, Dept, Section, RoleLevel, IsActive, MustChangePassword, CreatedBy, CreatedDate) " +
                    "  VALUES (source.EmployeeCode, source.EmployeeName, 'Abcd@12345678', source.Factory, source.Dept, source.Section, source.RoleLevel, source.IsActive, 1, source.CreatedBy, GETDATE());";
                try (PreparedStatement psAcc = conn.prepareStatement(mergeAccountSql)) {
                    for (Map<String, String> u : users) {
                        psAcc.setString(1, u.get("employeeCode"));
                        psAcc.setString(2, u.get("employeeName"));
                        psAcc.setString(3, u.get("factory"));
                        psAcc.setString(4, u.get("dept"));
                        psAcc.setString(5, u.get("section"));
                        psAcc.setInt(6, roleLevel);
                        psAcc.setString(7, currentUser.getUsername());
                        psAcc.addBatch();
                    }
                    psAcc.executeBatch();
                }

                // 2. Bulk Assign Apps
                if (appCodes != null && !appCodes.isEmpty()) {
                    String insertAppSql = "INSERT INTO dbo.AppPermissions (EmployeeCode, AppCode, GrantedBy) " +
                        "SELECT ?, ?, ? " +
                        "WHERE NOT EXISTS (SELECT 1 FROM dbo.AppPermissions WHERE EmployeeCode = ? AND AppCode = ?)";
                    try (PreparedStatement psApp = conn.prepareStatement(insertAppSql)) {
                        for (Map<String, String> u : users) {
                            String empCode = u.get("employeeCode");
                            for (String app : appCodes) {
                                psApp.setString(1, empCode); psApp.setString(2, app); psApp.setString(3, currentUser.getUsername());
                                psApp.setString(4, empCode); psApp.setString(5, app);
                                psApp.addBatch();
                            }
                        }
                        psApp.executeBatch();
                    }
                }

                // 3. Bulk Merge Permissions
                if (permissions != null && !permissions.isEmpty()) {
                    String mergePermSql =
                        "MERGE INTO Permissions AS target " +
                        "USING (SELECT ? AS EmployeeCode, ? AS PageCode, ? AS CanView, ? AS CanAdd, ? AS CanEdit, ? AS CanDelete, ? AS CanExport, ? AS CanBypassCheck, ? AS BypassQC, ? AS BypassRelax, ? AS BypassLabTest, ? AS BypassSunrise, ? AS GrantedBy) AS source " +
                        "ON (target.EmployeeCode = source.EmployeeCode AND target.PageCode = source.PageCode) " +
                        "WHEN MATCHED THEN " +
                        "  UPDATE SET CanView=source.CanView, CanAdd=source.CanAdd, CanEdit=source.CanEdit, CanDelete=source.CanDelete, CanExport=source.CanExport, CanBypassCheck=source.CanBypassCheck, BypassQC=source.BypassQC, BypassRelax=source.BypassRelax, BypassLabTest=source.BypassLabTest, BypassSunrise=source.BypassSunrise " +
                        "WHEN NOT MATCHED THEN " +
                        "  INSERT (EmployeeCode, PageCode, CanView, CanAdd, CanEdit, CanDelete, CanExport, CanBypassCheck, BypassQC, BypassRelax, BypassLabTest, BypassSunrise, GrantedBy, GrantedDate) " +
                        "  VALUES (source.EmployeeCode, source.PageCode, source.CanView, source.CanAdd, source.CanEdit, source.CanDelete, source.CanExport, source.CanBypassCheck, source.BypassQC, source.BypassRelax, source.BypassLabTest, source.BypassSunrise, source.GrantedBy, GETDATE());";
                    
                    try (PreparedStatement psPerm = conn.prepareStatement(mergePermSql)) {
                        for (Map<String, String> u : users) {
                            String empCode = u.get("employeeCode");
                            for (Map<String, Object> p : permissions) {
                                psPerm.setString(1, empCode);
                                psPerm.setString(2, (String) p.get("pageCode"));
                                psPerm.setBoolean(3, Boolean.TRUE.equals(p.get("canView")));
                                psPerm.setBoolean(4, Boolean.TRUE.equals(p.get("canAdd")));
                                psPerm.setBoolean(5, Boolean.TRUE.equals(p.get("canEdit")));
                                psPerm.setBoolean(6, Boolean.TRUE.equals(p.get("canDelete")));
                                psPerm.setBoolean(7, Boolean.TRUE.equals(p.get("canExport")));
                                psPerm.setBoolean(8, Boolean.TRUE.equals(p.get("canBypassCheck")));
                                psPerm.setBoolean(9, Boolean.TRUE.equals(p.get("bypassQC")));
                                psPerm.setBoolean(10, Boolean.TRUE.equals(p.get("bypassRelax")));
                                psPerm.setBoolean(11, Boolean.TRUE.equals(p.get("bypassLabTest")));
                                psPerm.setBoolean(12, Boolean.TRUE.equals(p.get("bypassSunrise")));
                                psPerm.setString(13, currentUser.getUsername());
                                psPerm.addBatch();
                            }
                        }
                        psPerm.executeBatch();
                    }
                }

                conn.commit();
                return ResponseEntity.ok(Map.of("message", "Bulk setup completed successfully", "count", users.size()));
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.status(500).body(Map.of("error", "Bulk setup failed: " + e.getMessage()));
        }
    }

    /**
     * SuperAdmin only: Toggle user active status
     */
    @PostMapping("/toggle-active")
    public ResponseEntity<?> toggleActive(@RequestBody Map<String, Object> body) {
        UserDetailsImpl user = getCurrentUser();
        if (user.getRoleLevel() == null || user.getRoleLevel() > 2) {
            return ResponseEntity.status(403).body(Map.of("error", "Access denied. Supervisor or above only."));
        }

        String employeeCode = (String) body.get("employeeCode");
        Boolean isActive = (Boolean) body.get("isActive");

        if (employeeCode == null || isActive == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "employeeCode and isActive are required"));
        }

        String sql = "UPDATE dbo.Accounts SET IsActive = ?, UpdatedBy = ?, UpdatedDate = GETDATE() WHERE EmployeeCode = ?";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setBoolean(1, isActive);
            ps.setString(2, user.getUsername());
            ps.setString(3, employeeCode.trim());
            int rows = ps.executeUpdate();
            if (rows == 0) {
                return ResponseEntity.badRequest().body(Map.of("error", "User not found"));
            }
            return ResponseEntity.ok(Map.of("message", isActive ? "User enabled" : "User disabled"));
        } catch (SQLException e) {
            return ResponseEntity.status(500).body(Map.of("error", "Failed to update: " + e.getMessage()));
        }
    }

    /**
     * SuperAdmin only: Update an existing account
     */
    @PutMapping("/update/{employeeCode}")
    public ResponseEntity<?> updateAccount(@PathVariable String employeeCode, @RequestBody Map<String, Object> body) {
        UserDetailsImpl user = getCurrentUser();
        if (user.getRoleLevel() == null || user.getRoleLevel() > 2) {
            return ResponseEntity.status(403).body(Map.of("error", "Access denied. Supervisor or above only."));
        }

        String employeeName = (String) body.get("employeeName");
        String factory = (String) body.get("factory");
        String dept = (String) body.get("dept");
        String section = (String) body.get("section");
        Integer roleLevel = body.get("roleLevel") != null ? ((Number) body.get("roleLevel")).intValue() : 4;

        String sql = "UPDATE dbo.Accounts SET EmployeeName = ?, Factory = ?, Dept = ?, Section = ?, RoleLevel = ?, UpdatedBy = ?, UpdatedDate = GETDATE() WHERE EmployeeCode = ?";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, employeeName != null ? employeeName.trim() : null);
            ps.setString(2, factory != null ? factory.trim() : null);
            ps.setString(3, dept != null ? dept.trim() : null);
            ps.setString(4, section != null ? section.trim() : null);
            ps.setInt(5, roleLevel);
            ps.setString(6, user.getUsername());
            ps.setString(7, employeeCode.trim());
            
            int rows = ps.executeUpdate();
            if (rows == 0) {
                return ResponseEntity.badRequest().body(Map.of("error", "User not found"));
            }
            return ResponseEntity.ok(Map.of("message", "Account updated successfully"));
        } catch (SQLException e) {
            return ResponseEntity.status(500).body(Map.of("error", "Failed to update account: " + e.getMessage()));
        }
    }

    /**
     * SuperAdmin only: Delete a user account
     */
    @DeleteMapping("/delete/{employeeCode}")
    public ResponseEntity<?> deleteUser(@PathVariable String employeeCode) {
        UserDetailsImpl user = getCurrentUser();
        if (user.getRoleLevel() == null || user.getRoleLevel() > 2) {
            return ResponseEntity.status(403).body(Map.of("error", "Access denied. Supervisor or above only."));
        }

        // Prevent self-delete
        if (user.getUsername().equals(employeeCode.trim())) {
            return ResponseEntity.badRequest().body(Map.of("error", "Cannot delete your own account"));
        }

        try (Connection conn = dataSource.getConnection()) {
            // 1. Delete page permissions (Permissions)
            try (PreparedStatement ps = conn.prepareStatement(
                    "DELETE FROM dbo.Permissions WHERE EmployeeCode = ?")) {
                ps.setString(1, employeeCode.trim());
                ps.executeUpdate();
            } catch (SQLException ignored) { /* table may not exist */ }

            // 2. Delete app assignments (AppPermissions)
            try (PreparedStatement ps = conn.prepareStatement(
                    "DELETE FROM dbo.AppPermissions WHERE EmployeeCode = ?")) {
                ps.setString(1, employeeCode.trim());
                ps.executeUpdate();
            } catch (SQLException ignored) { /* table may not exist */ }

            // 3. Delete factory permissions (FactoryPermissions)
            try (PreparedStatement ps = conn.prepareStatement(
                    "DELETE FROM dbo.FactoryPermissions WHERE EmployeeCode = ?")) {
                ps.setString(1, employeeCode.trim());
                ps.executeUpdate();
            } catch (SQLException ignored) { /* table may not exist */ }

            // 4. Delete account
            try (PreparedStatement ps = conn.prepareStatement(
                    "DELETE FROM dbo.Accounts WHERE EmployeeCode = ?")) {
                ps.setString(1, employeeCode.trim());
                int rows = ps.executeUpdate();
                if (rows == 0) {
                    return ResponseEntity.badRequest().body(Map.of("error", "User not found"));
                }
            }
            return ResponseEntity.ok(Map.of("message", "User deleted successfully"));
        } catch (SQLException e) {
            return ResponseEntity.status(500).body(Map.of("error", "Failed to delete: " + e.getMessage()));
        }
    }

    private UserDetailsImpl getCurrentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return (UserDetailsImpl) auth.getPrincipal();
    }
}
