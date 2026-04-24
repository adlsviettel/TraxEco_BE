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
        String sql = "SELECT AppCode FROM dbo.AppPermissions WHERE EmployeeCode = ?";
        List<String> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, employeeCode);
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

    public void setUserApps(String employeeCode, List<String> appCodes, String grantedBy) throws SQLException {
        try (Connection conn = dataSource.getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM dbo.AppPermissions WHERE EmployeeCode = ?")) {
                ps.setString(1, employeeCode);
                ps.executeUpdate();
            }
            if (appCodes != null && !appCodes.isEmpty()) {
                String insertSql = "INSERT INTO dbo.AppPermissions (EmployeeCode, AppCode, GrantedBy) VALUES (?, ?, ?)";
                try (PreparedStatement ps = conn.prepareStatement(insertSql)) {
                    for (String code : appCodes) {
                        ps.setString(1, employeeCode);
                        ps.setString(2, code.trim());
                        ps.setString(3, grantedBy);
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
            }
        }
    }
}
