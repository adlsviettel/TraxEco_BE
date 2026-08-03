package com.trax.eco.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.*;
import java.util.*;

@Service
public class PermissionService {

    private static final Logger logger = LoggerFactory.getLogger(PermissionService.class);

    // PageCode constant for Issue Fabric
    public static final String PAGE_ISSUE_FABRIC = "fb_issue";

    @Autowired
    private DataSource dataSource;

    /**
     * SuperAdmin = RoleLevel 0 (full access)
     */
    public boolean isSuperAdmin(Integer roleLevel) {
        return roleLevel != null && roleLevel == 0;
    }

    /**
     * Admin = RoleLevel 1
     */
    public boolean isAdmin(Integer roleLevel) {
        return roleLevel != null && roleLevel == 1;
    }

    /**
     * SuperAdmin or Admin — has elevated access
     */
    public boolean isAdminOrAbove(Integer roleLevel) {
        return isSuperAdmin(roleLevel) || isAdmin(roleLevel);
    }

    /**
     * Role label from RoleLevel
     */
    
    public boolean hasAdminAccess(String username, Integer roleLevel) {
        if (roleLevel != null && roleLevel <= 2) return true;
        List<Map<String, Object>> perms = getUserPermissions(username);
        for (Map<String, Object> p : perms) {
            String pageCode = (String) p.get("pageCode");
            if (pageCode != null && pageCode.toLowerCase().endsWith("admin") && Boolean.TRUE.equals(p.get("canView"))) {
                return true;
            }
        }
        return false;
    }

    public String getRoleLabel(Integer roleLevel) {
        if (roleLevel == null) return "Worker";
        switch (roleLevel) {
            case 0: return "SuperAdmin";
            case 1: return "Admin";
            case 2: return "Supervisor";
            case 3: return "Staff";
            case 4: return "Worker";
            default: return "Worker";
        }
    }

    /**
     * Get permissions for a specific user
     */
    public List<Map<String, Object>> getUserPermissions(String employeeCode) {
        String sql = "SELECT Id, EmployeeCode, PageCode, CanView, CanEdit, CanAdd, CanDelete, CanExport, " +
                "ISNULL(CanBypassCheck, 0) AS CanBypassCheck, " +
                "ISNULL(BypassQC, 0) AS BypassQC, ISNULL(BypassRelax, 0) AS BypassRelax, " +
                "ISNULL(BypassLabTest, 0) AS BypassLabTest, ISNULL(BypassSunrise, 0) AS BypassSunrise, " +
                "GrantedBy, GrantedDate " +
                "FROM dbo.Permissions WHERE EmployeeCode = ?";

        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, employeeCode);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                result.add(mapPermRow(rs));
            }
        } catch (SQLException e) {
            logger.error("Error getting user permissions: {}", e.getMessage(), e);
        }
        return result;
    }

    public Set<String> getEmployeeCodesByAppAccess(String appCode) {
        if (appCode == null || appCode.isBlank()) return Collections.emptySet();
        String sql = "SELECT EmployeeCode FROM dbo.AppPermissions WHERE AppCode = ?";
        Set<String> result = new HashSet<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, appCode.trim());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(rs.getString("EmployeeCode").trim());
                }
            }
        } catch (SQLException e) {
            logger.error("Error getting employee codes by app: {}", e.getMessage(), e);
        }
        return result;
    }

    /**
     * Get all users with their permissions (for admin panel) — from Accounts table
     */
    public List<Map<String, Object>> getAllUsersWithPermissions() {
        String sql = "SELECT a.EmployeeCode, a.EmployeeName, a.Email, a.Factory, a.Dept, a.Section, a.RoleLevel, a.IsActive, " +
                "p.PageCode, p.CanView, p.CanAdd, p.CanEdit, p.CanDelete, p.CanExport, " +
                "ISNULL(p.CanBypassCheck, 0) AS CanBypassCheck, " +
                "ISNULL(p.BypassQC, 0) AS BypassQC, ISNULL(p.BypassRelax, 0) AS BypassRelax, " +
                "ISNULL(p.BypassLabTest, 0) AS BypassLabTest, ISNULL(p.BypassSunrise, 0) AS BypassSunrise, " +
                "p.GrantedBy " +
                "FROM dbo.Accounts a " +
                "LEFT JOIN dbo.Permissions p ON a.EmployeeCode = p.EmployeeCode " +
                "ORDER BY a.RoleLevel, a.EmployeeName, p.PageCode";

        Map<String, Map<String, Object>> userMap = new LinkedHashMap<>();

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                String empCode = rs.getString("EmployeeCode");

                Map<String, Object> user = userMap.get(empCode);
                if (user == null) {
                    user = new LinkedHashMap<>();
                    Integer roleLevel = rs.getObject("RoleLevel") != null ? rs.getInt("RoleLevel") : 4;
                    user.put("employeeCode", empCode);
                    user.put("employeeName", rs.getString("EmployeeName"));
                    user.put("email", rs.getString("Email"));
                    user.put("factory", rs.getString("Factory"));
                    user.put("dept", rs.getString("Dept"));
                    user.put("section", rs.getString("Section"));
                    user.put("roleLevel", roleLevel);
                    user.put("roleLabel", getRoleLabel(roleLevel));
                    user.put("isSuperAdmin", isSuperAdmin(roleLevel));
                    user.put("isAdmin", isAdminOrAbove(roleLevel));
                    user.put("isActive", rs.getBoolean("IsActive"));
                    user.put("permissions", new ArrayList<Map<String, Object>>());
                    userMap.put(empCode, user);
                }

                String pageCode = rs.getString("PageCode");
                if (pageCode != null) {
                    Map<String, Object> perm = new LinkedHashMap<>();
                    perm.put("pageCode", pageCode);
                    perm.put("canView", rs.getBoolean("CanView"));
                    perm.put("canAdd", rs.getBoolean("CanAdd"));
                    perm.put("canEdit", rs.getBoolean("CanEdit"));
                    perm.put("canDelete", rs.getBoolean("CanDelete"));
                    perm.put("canExport", rs.getBoolean("CanExport"));
                    perm.put("canBypassCheck", rs.getBoolean("CanBypassCheck"));
                    perm.put("bypassQC", rs.getBoolean("BypassQC"));
                    perm.put("bypassRelax", rs.getBoolean("BypassRelax"));
                    perm.put("bypassLabTest", rs.getBoolean("BypassLabTest"));
                    perm.put("bypassSunrise", rs.getBoolean("BypassSunrise"));
                    perm.put("grantedBy", rs.getString("GrantedBy"));
                    @SuppressWarnings("unchecked")
                    List<Map<String, Object>> perms = (List<Map<String, Object>>) user.get("permissions");
                    perms.add(perm);
                }
            }
            logger.info("getAllUsersWithPermissions: loaded {} users", userMap.size());
        } catch (SQLException e) {
            logger.error("Error getting all users with permissions: {}", e.getMessage(), e);
        }
        return new ArrayList<>(userMap.values());
    }

    /**
     * Grant / update permission for a user on a specific page
     */
    public void grantPermission(String employeeCode, String pageCode,
                                boolean canView, boolean canAdd, boolean canEdit,
                                boolean canDelete, boolean canExport, boolean canBypassCheck, 
                                boolean bypassQC, boolean bypassRelax, boolean bypassLabTest, boolean bypassSunrise, String grantedBy) {
        String sql = "IF EXISTS (SELECT 1 FROM dbo.Permissions WHERE EmployeeCode = ? AND PageCode = ?) " +
                "UPDATE dbo.Permissions SET CanView=?, CanAdd=?, CanEdit=?, CanDelete=?, CanExport=?, CanBypassCheck=?, " +
                "BypassQC=?, BypassRelax=?, BypassLabTest=?, BypassSunrise=?, GrantedBy=?, GrantedDate=GETDATE() " +
                "WHERE EmployeeCode = ? AND PageCode = ? " +
                "ELSE " +
                "INSERT INTO dbo.Permissions (EmployeeCode, PageCode, CanView, CanAdd, CanEdit, CanDelete, CanExport, CanBypassCheck, " +
                "BypassQC, BypassRelax, BypassLabTest, BypassSunrise, GrantedBy, GrantedDate) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, GETDATE())";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            // WHERE clause for EXISTS check
            ps.setString(1, employeeCode);
            ps.setString(2, pageCode);
            // UPDATE SET values
            ps.setBoolean(3, canView);
            ps.setBoolean(4, canAdd);
            ps.setBoolean(5, canEdit);
            ps.setBoolean(6, canDelete);
            ps.setBoolean(7, canExport);
            ps.setBoolean(8, canBypassCheck);
            ps.setBoolean(9, bypassQC);
            ps.setBoolean(10, bypassRelax);
            ps.setBoolean(11, bypassLabTest);
            ps.setBoolean(12, bypassSunrise);
            ps.setString(13, grantedBy);
            // UPDATE WHERE clause
            ps.setString(14, employeeCode);
            ps.setString(15, pageCode);
            // INSERT VALUES
            ps.setString(16, employeeCode);
            ps.setString(17, pageCode);
            ps.setBoolean(18, canView);
            ps.setBoolean(19, canAdd);
            ps.setBoolean(20, canEdit);
            ps.setBoolean(21, canDelete);
            ps.setBoolean(22, canExport);
            ps.setBoolean(23, canBypassCheck);
            ps.setBoolean(24, bypassQC);
            ps.setBoolean(25, bypassRelax);
            ps.setBoolean(26, bypassLabTest);
            ps.setBoolean(27, bypassSunrise);
            ps.setString(28, grantedBy);

            ps.executeUpdate();
            logger.info("Permission granted: {} -> {} by {}", employeeCode, pageCode, grantedBy);
        } catch (SQLException e) {
            logger.error("Error granting permission: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to grant permission: " + e.getMessage(), e);
        }
    }

    /**
     * Revoke all permissions for a user on a specific page
     */
    public void revokePermission(String employeeCode, String pageCode) {
        String sql = "DELETE FROM dbo.Permissions WHERE EmployeeCode = ? AND PageCode = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, employeeCode);
            ps.setString(2, pageCode);
            int deleted = ps.executeUpdate();
            logger.info("Permission revoked: {} -> {} (deleted={})", employeeCode, pageCode, deleted);
        } catch (SQLException e) {
            logger.error("Error revoking permission: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to revoke permission: " + e.getMessage(), e);
        }
    }

    private Map<String, Object> mapPermRow(ResultSet rs) throws SQLException {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", rs.getInt("Id"));
        row.put("employeeCode", rs.getString("EmployeeCode"));
        row.put("pageCode", rs.getString("PageCode"));
        row.put("canView", rs.getBoolean("CanView"));
        row.put("canAdd", rs.getBoolean("CanAdd"));
        row.put("canEdit", rs.getBoolean("CanEdit"));
        row.put("canDelete", rs.getBoolean("CanDelete"));
        row.put("canExport", rs.getBoolean("CanExport"));
        row.put("canBypassCheck", rs.getBoolean("CanBypassCheck"));
        row.put("bypassQC", rs.getBoolean("BypassQC"));
        row.put("bypassRelax", rs.getBoolean("BypassRelax"));
        row.put("bypassLabTest", rs.getBoolean("BypassLabTest"));
        row.put("bypassSunrise", rs.getBoolean("BypassSunrise"));
        row.put("grantedBy", rs.getString("GrantedBy"));
        row.put("grantedDate", rs.getTimestamp("GrantedDate"));
        return row;
    }

    /**
     * Check individual bypass permissions
     */
    public Map<String, Boolean> getBypassPermissions(String employeeCode, String pageCode) {
        String sql = "SELECT ISNULL(CanBypassCheck, 0) AS CanBypassCheck, " +
                     "ISNULL(BypassQC, 0) AS BypassQC, ISNULL(BypassRelax, 0) AS BypassRelax, " +
                     "ISNULL(BypassLabTest, 0) AS BypassLabTest, ISNULL(BypassSunrise, 0) AS BypassSunrise " +
                     "FROM dbo.Permissions WHERE EmployeeCode = ? AND PageCode = ?";
        Map<String, Boolean> result = new HashMap<>();
        result.put("canBypassCheck", false);
        result.put("bypassQC", false);
        result.put("bypassRelax", false);
        result.put("bypassLabTest", false);
        result.put("bypassSunrise", false);

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, employeeCode);
            ps.setString(2, pageCode);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    result.put("canBypassCheck", rs.getBoolean("CanBypassCheck"));
                    result.put("bypassQC", rs.getBoolean("BypassQC"));
                    result.put("bypassRelax", rs.getBoolean("BypassRelax"));
                    result.put("bypassLabTest", rs.getBoolean("BypassLabTest"));
                    result.put("bypassSunrise", rs.getBoolean("BypassSunrise"));
                }
            }
        } catch (SQLException e) {
            logger.error("Error checking individual bypass permission for {} on {}: {}", employeeCode, pageCode, e.getMessage());
        }
        return result;
    }

    /**
     * Get all available pages from dbo.Pages table.
     * Auto-creates the table and seeds defaults if not exists.
     */
    public List<Map<String, String>> getAvailablePages() {
        String sql = "SELECT PageCode, PageName, ISNULL(AppCode, '') AS AppCode FROM dbo.Pages WITH(NOLOCK) WHERE IsActive = 1 ORDER BY AppCode, SortOrder, PageCode";
        List<Map<String, String>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, String> page = new LinkedHashMap<>();
                page.put("code", rs.getString("PageCode"));
                page.put("label", rs.getString("PageName"));
                page.put("appCode", rs.getString("AppCode"));
                result.add(page);
            }
        } catch (SQLException e) {
            logger.error("Error getting available pages: {}", e.getMessage(), e);
        }
        return result;
    }

    /**
     * Get emails of all users who have access to TCC app
     */
    public List<String> getTccUsersEmails() {
        String sql = "SELECT DISTINCT a.Email FROM dbo.Accounts a " +
                     "INNER JOIN dbo.Permissions p ON a.EmployeeCode = p.EmployeeCode " +
                     "WHERE p.PageCode = 'tcc_receive_email' AND p.CanView = 1 " +
                     "AND a.IsActive = 1 AND a.Email IS NOT NULL AND a.Email <> ''";
        List<String> emails = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                emails.add(rs.getString("Email").trim());
            }
        } catch (SQLException e) {
            logger.error("Error getting TCC users emails: {}", e.getMessage(), e);
        }
        return emails;
    }

    public String getUserEmail(String employeeCode) {
        if (employeeCode == null || employeeCode.trim().isEmpty()) return null;
        String code = employeeCode;
        if (code.contains(" - ")) {
            code = code.split(" - ")[0].trim();
        }
        String sql = "SELECT Email FROM dbo.Accounts WHERE EmployeeCode = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, code);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    String email = rs.getString("Email");
                    return (email != null && !email.trim().isEmpty()) ? email.trim() : null;
                }
            }
        } catch (SQLException e) {
            logger.error("Error getting user email for {}: {}", code, e.getMessage());
        }
        return null;
    }

    @jakarta.annotation.PostConstruct
    public void initPagesTable() {
        try (Connection conn = dataSource.getConnection();
             Statement st = conn.createStatement()) {
            st.execute("""
                IF NOT EXISTS (SELECT * FROM sys.objects WHERE object_id = OBJECT_ID(N'[dbo].[Pages]') AND type in (N'U'))
                BEGIN
                    CREATE TABLE [dbo].[Pages](
                        [PageCode] [varchar](50) NOT NULL PRIMARY KEY,
                        [PageName] [nvarchar](100) NOT NULL,
                        [AppCode] [varchar](50) NOT NULL,
                        [SortOrder] [int] NOT NULL DEFAULT 0,
                        [IsActive] [bit] NOT NULL DEFAULT 1
                    )
                END
            """);
        } catch (SQLException e) {
            logger.error("Could not init Pages table", e);
        }

        String sql = "IF NOT EXISTS (SELECT 1 FROM dbo.Pages WHERE PageCode = 'fb_dashboard') INSERT INTO dbo.Pages (PageCode, PageName, AppCode, SortOrder, IsActive) VALUES ('fb_dashboard', 'Fabric Dashboard', 'FABRIC_WH', 10, 1);" +
                     "IF NOT EXISTS (SELECT 1 FROM dbo.Pages WHERE PageCode = 'fb_pklist') INSERT INTO dbo.Pages (PageCode, PageName, AppCode, SortOrder, IsActive) VALUES ('fb_pklist', 'Packing List', 'FABRIC_WH', 11, 1);" +
                     "IF NOT EXISTS (SELECT 1 FROM dbo.Pages WHERE PageCode = 'fb_upload_pklist') INSERT INTO dbo.Pages (PageCode, PageName, AppCode, SortOrder, IsActive) VALUES ('fb_upload_pklist', 'Upload PKList', 'FABRIC_WH', 12, 1);" +
                     "IF NOT EXISTS (SELECT 1 FROM dbo.Pages WHERE PageCode = 'fb_print_qr') INSERT INTO dbo.Pages (PageCode, PageName, AppCode, SortOrder, IsActive) VALUES ('fb_print_qr', 'Print QR Code', 'FABRIC_WH', 13, 1);" +
                     "IF NOT EXISTS (SELECT 1 FROM dbo.Pages WHERE PageCode = 'fb_inventory') INSERT INTO dbo.Pages (PageCode, PageName, AppCode, SortOrder, IsActive) VALUES ('fb_inventory', 'Inventory', 'FABRIC_WH', 14, 1);" +
                     "IF NOT EXISTS (SELECT 1 FROM dbo.Pages WHERE PageCode = 'fb_putaway') INSERT INTO dbo.Pages (PageCode, PageName, AppCode, SortOrder, IsActive) VALUES ('fb_putaway', 'Putaway / Location', 'FABRIC_WH', 14, 1);" +
                     "IF NOT EXISTS (SELECT 1 FROM dbo.Pages WHERE PageCode = 'fb_issue') INSERT INTO dbo.Pages (PageCode, PageName, AppCode, SortOrder, IsActive) VALUES ('fb_issue', 'Issue Fabric', 'FABRIC_WH', 15, 1);" +
                     "IF NOT EXISTS (SELECT 1 FROM dbo.Pages WHERE PageCode = 'fb_relax') INSERT INTO dbo.Pages (PageCode, PageName, AppCode, SortOrder, IsActive) VALUES ('fb_relax', N'Xả Vải', 'FABRIC_WH', 16, 1) ELSE UPDATE dbo.Pages SET PageName = N'Xả Vải' WHERE PageCode = 'fb_relax';" +
                     "IF NOT EXISTS (SELECT 1 FROM dbo.Pages WHERE PageCode = 'fb_relax_report') INSERT INTO dbo.Pages (PageCode, PageName, AppCode, SortOrder, IsActive) VALUES ('fb_relax_report', N'Báo Cáo Xả Vải', 'FABRIC_WH', 16, 1) ELSE UPDATE dbo.Pages SET PageName = N'Báo Cáo Xả Vải' WHERE PageCode = 'fb_relax_report';" +
                     "DELETE FROM dbo.Permissions WHERE PageCode = 'fb_scan_relax';" +
                     "DELETE FROM dbo.Pages WHERE PageCode = 'fb_scan_relax';" +
                     "IF NOT EXISTS (SELECT 1 FROM dbo.Pages WHERE PageCode = 'fb_report') INSERT INTO dbo.Pages (PageCode, PageName, AppCode, SortOrder, IsActive) VALUES ('fb_report', 'Issue Report', 'FABRIC_WH', 17, 1);" +
                     "IF NOT EXISTS (SELECT 1 FROM dbo.Pages WHERE PageCode = 'fb_tracking') INSERT INTO dbo.Pages (PageCode, PageName, AppCode, SortOrder, IsActive) VALUES ('fb_tracking', 'Tracking Logs', 'FABRIC_WH', 18, 1);" +
                     "IF NOT EXISTS (SELECT 1 FROM dbo.Pages WHERE PageCode = 'fb_admin') INSERT INTO dbo.Pages (PageCode, PageName, AppCode, SortOrder, IsActive) VALUES ('fb_admin', 'Admin', 'FABRIC_WH', 19, 1);" +
                     "IF NOT EXISTS (SELECT 1 FROM dbo.Pages WHERE PageCode = 'coo_dashboard') INSERT INTO dbo.Pages (PageCode, PageName, AppCode, SortOrder, IsActive) VALUES ('coo_dashboard', 'Dashboard', 'COO', 10, 1);" +
                     "IF NOT EXISTS (SELECT 1 FROM dbo.Pages WHERE PageCode = 'coo_import') INSERT INTO dbo.Pages (PageCode, PageName, AppCode, SortOrder, IsActive) VALUES ('coo_import', 'Data Sync', 'COO', 20, 1);" +
                     "IF NOT EXISTS (SELECT 1 FROM dbo.Pages WHERE PageCode = 'coo_admin') INSERT INTO dbo.Pages (PageCode, PageName, AppCode, SortOrder, IsActive) VALUES ('coo_admin', 'Admin', 'COO', 90, 1);";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.executeUpdate();
            logger.info("Successfully seeded Fabric WH pages into dbo.Pages");
        } catch (SQLException e) {
            logger.error("Failed to seed config pages", e);
        }

        // Ensure CanBypassCheck column exists in dbo.Permissions
        String alterSql = "IF NOT EXISTS (SELECT 1 FROM sys.columns WHERE object_id = OBJECT_ID('dbo.Permissions') AND name = 'CanBypassCheck') " +
                          "ALTER TABLE dbo.Permissions ADD CanBypassCheck BIT NOT NULL DEFAULT 0; " +
                          "IF NOT EXISTS (SELECT 1 FROM sys.columns WHERE object_id = OBJECT_ID('dbo.Permissions') AND name = 'BypassQC') " +
                          "ALTER TABLE dbo.Permissions ADD BypassQC BIT NOT NULL DEFAULT 0; " +
                          "IF NOT EXISTS (SELECT 1 FROM sys.columns WHERE object_id = OBJECT_ID('dbo.Permissions') AND name = 'BypassRelax') " +
                          "ALTER TABLE dbo.Permissions ADD BypassRelax BIT NOT NULL DEFAULT 0; " +
                          "IF NOT EXISTS (SELECT 1 FROM sys.columns WHERE object_id = OBJECT_ID('dbo.Permissions') AND name = 'BypassLabTest') " +
                          "ALTER TABLE dbo.Permissions ADD BypassLabTest BIT NOT NULL DEFAULT 0; " +
                          "IF NOT EXISTS (SELECT 1 FROM sys.columns WHERE object_id = OBJECT_ID('dbo.Permissions') AND name = 'BypassSunrise') " +
                          "ALTER TABLE dbo.Permissions ADD BypassSunrise BIT NOT NULL DEFAULT 0;";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(alterSql)) {
            ps.executeUpdate();
            logger.info("Ensured all Bypass columns exist in dbo.Permissions");
        } catch (SQLException e) {
            logger.error("Failed to add Bypass columns", e);
        }
    }

    private String capitalize(String s) {
        if (s == null || s.isEmpty()) return s;
        return s.substring(0, 1).toUpperCase() + s.substring(1);
    }
}
