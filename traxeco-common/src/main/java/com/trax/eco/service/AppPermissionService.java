package com.trax.eco.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.*;
import java.util.*;

@Service
public class AppPermissionService {

    private static final Logger logger = LoggerFactory.getLogger(AppPermissionService.class);

    @Autowired
    private DataSource dataSource;

    // initTables removed per request

    public boolean hasAppAccess(String employeeCode, String appCode) {
        if (appCode == null || appCode.isBlank()) return true;
        String sql = "SELECT COUNT(*) FROM dbo.AppPermissions WHERE EmployeeCode = ? AND AppCode = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, employeeCode);
            ps.setString(2, appCode.trim());
            ResultSet rs = ps.executeQuery();
            if (rs.next()) return rs.getInt(1) > 0;
        } catch (SQLException e) {
            logger.error("Error checking app access: {}", e.getMessage());
        }
        return false;
    }

    public List<Map<String, Object>> getAllApps() {
        String sql = "SELECT Id, AppCode, AppName, IsActive FROM dbo.Apps ORDER BY AppName";
        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> app = new LinkedHashMap<>();
                app.put("id", rs.getInt("Id"));
                app.put("appCode", rs.getString("AppCode"));
                app.put("appName", rs.getString("AppName"));
                app.put("isActive", rs.getBoolean("IsActive"));
                result.add(app);
            }
        } catch (SQLException e) {
            logger.error("Error getting apps: {}", e.getMessage());
        }
        return result;
    }

    public void upsertApp(String appCode, String appName, boolean isActive, String createdBy) throws SQLException {
        // Check if exists
        String checkSql = "SELECT COUNT(*) FROM dbo.Apps WHERE AppCode = ?";
        try (Connection conn = dataSource.getConnection()) {
            boolean exists = false;
            try (PreparedStatement ps = conn.prepareStatement(checkSql)) {
                ps.setString(1, appCode.trim());
                ResultSet rs = ps.executeQuery();
                if (rs.next()) exists = rs.getInt(1) > 0;
            }
            if (exists) {
                try (PreparedStatement ps = conn.prepareStatement("UPDATE dbo.Apps SET AppName = ?, IsActive = ? WHERE AppCode = ?")) {
                    ps.setString(1, appName.trim());
                    ps.setBoolean(2, isActive);
                    ps.setString(3, appCode.trim());
                    ps.executeUpdate();
                }
            } else {
                try (PreparedStatement ps = conn.prepareStatement("INSERT INTO dbo.Apps (AppCode, AppName, IsActive) VALUES (?, ?, ?)")) {
                    ps.setString(1, appCode.trim());
                    ps.setString(2, appName.trim());
                    ps.setBoolean(3, isActive);
                    ps.executeUpdate();
                }
            }
        }
    }

    public void deleteApp(String appCode) throws SQLException {
        try (Connection conn = dataSource.getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM dbo.AppPermissions WHERE AppCode = ?")) {
                ps.setString(1, appCode.trim());
                ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM dbo.Apps WHERE AppCode = ?")) {
                ps.setString(1, appCode.trim());
                ps.executeUpdate();
            }
        }
    }

    public List<String> getUserAppCodes(String employeeCode) {
        String sql = "SELECT DISTINCT AppCode FROM (" +
                "SELECT AppCode FROM dbo.AppPermissions WHERE EmployeeCode = ? " +
                "UNION " +
                "SELECT pg.AppCode FROM dbo.Permissions p INNER JOIN dbo.Pages pg ON pg.PageCode = p.PageCode WHERE p.EmployeeCode = ? AND p.CanView = 1 AND pg.AppCode IS NOT NULL AND pg.AppCode <> ''" +
                ") t";
        List<String> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, employeeCode);
            ps.setString(2, employeeCode);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                result.add(rs.getString("AppCode"));
            }
        } catch (SQLException e) {
            logger.error("Error getting user app codes: {}", e.getMessage());
        }
        return result;
    }

    public void grantAppAccess(String employeeCode, String appCode, String grantedBy) throws SQLException {
        String sql = "IF NOT EXISTS (SELECT 1 FROM dbo.AppPermissions WHERE EmployeeCode = ? AND AppCode = ?) " +
                "INSERT INTO dbo.AppPermissions (EmployeeCode, AppCode, GrantedBy) VALUES (?, ?, ?)";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, employeeCode);
            ps.setString(2, appCode.trim());
            ps.setString(3, employeeCode);
            ps.setString(4, appCode.trim());
            ps.setString(5, grantedBy);
            ps.executeUpdate();
        }
    }

    public void revokeAppAccess(String employeeCode, String appCode) throws SQLException {
        String sql = "DELETE FROM dbo.AppPermissions WHERE EmployeeCode = ? AND AppCode = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, employeeCode);
            ps.setString(2, appCode.trim());
            ps.executeUpdate();
        }
    }

    public record AppDiff(Set<String> added, Set<String> removed, int revokedPageCount) {}

    public Set<String> getAllAppCodes() {
        return getAllApps().stream()
                .map(a -> (String) a.get("appCode"))
                .collect(java.util.stream.Collectors.toSet());
    }

    public AppDiff setUserAppsSafe(String employeeCode, Set<String> desired, Set<String> manageableByActor, String grantedBy) throws SQLException {
        List<String> currentList = getUserAppCodes(employeeCode);
        Set<String> current = new HashSet<>(currentList);

        Set<String> toAdd = new HashSet<>(desired);
        toAdd.retainAll(manageableByActor);
        toAdd.removeAll(current);

        Set<String> toRemove = new HashSet<>(current);
        toRemove.retainAll(manageableByActor);
        toRemove.removeAll(desired);

        int revokedPageCount = 0;

        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                if (!toRemove.isEmpty()) {
                    String deleteAppSql = "DELETE FROM dbo.AppPermissions WHERE EmployeeCode = ? AND AppCode = ?";
                    try (PreparedStatement ps = conn.prepareStatement(deleteAppSql)) {
                        for (String code : toRemove) {
                            ps.setString(1, employeeCode);
                            ps.setString(2, code.trim());
                            ps.addBatch();
                        }
                        ps.executeBatch();
                    }

                    String deletePagesSql = "DELETE p FROM dbo.Permissions p INNER JOIN dbo.Pages pg ON pg.PageCode = p.PageCode " +
                            "WHERE p.EmployeeCode = ? AND pg.AppCode = ?";
                    try (PreparedStatement ps = conn.prepareStatement(deletePagesSql)) {
                        for (String code : toRemove) {
                            ps.setString(1, employeeCode);
                            ps.setString(2, code.trim());
                            ps.addBatch();
                        }
                        int[] counts = ps.executeBatch();
                        for (int c : counts) {
                            if (c > 0) revokedPageCount += c;
                        }
                    }
                }

                if (!toAdd.isEmpty()) {
                    String insertSql = "INSERT INTO dbo.AppPermissions (EmployeeCode, AppCode, GrantedBy) VALUES (?, ?, ?)";
                    try (PreparedStatement ps = conn.prepareStatement(insertSql)) {
                        for (String code : toAdd) {
                            ps.setString(1, employeeCode);
                            ps.setString(2, code.trim());
                            ps.setString(3, grantedBy);
                            ps.addBatch();
                        }
                        ps.executeBatch();
                    }
                }

                conn.commit();
                logger.info("setUserAppsSafe for {}: added {}, removed {}, revoked {} page perms by {}",
                        employeeCode, toAdd, toRemove, revokedPageCount, grantedBy);
                return new AppDiff(toAdd, toRemove, revokedPageCount);
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        }
    }

    public void setUserApps(String employeeCode, List<String> appCodes, String grantedBy) throws SQLException {
        Set<String> desired = appCodes != null ? new HashSet<>(appCodes) : Collections.emptySet();
        setUserAppsSafe(employeeCode, desired, getAllAppCodes(), grantedBy);
    }
}
