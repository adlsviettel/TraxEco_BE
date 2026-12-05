package com.trax.eco.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.*;
import java.util.*;

@Service
public class FactoryPermissionService {

    private static final Logger logger = LoggerFactory.getLogger(FactoryPermissionService.class);

    @Autowired
    private DataSource dataSource;

    // initTable removed per request

    /**
     * Get list of factories a user can access for a specific app.
     * Returns empty list for SuperAdmin (caller should bypass).
     */
    public List<String> getUserFactories(String employeeCode, String appCode) {
        String sql = "SELECT Factory FROM dbo.FactoryPermissions WHERE EmployeeCode = ? AND AppCode = ?";
        List<String> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, employeeCode);
            ps.setString(2, appCode);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                result.add(rs.getString("Factory"));
            }
        } catch (SQLException e) {
            logger.error("Error getting user factories: {}", e.getMessage());
        }
        return result;
    }

    /**
     * Set factories for a user+app (batch replace)
     */
    public void setUserFactories(String employeeCode, String appCode, List<String> factories, String grantedBy) throws SQLException {
        try (Connection conn = dataSource.getConnection()) {
            // Delete existing
            try (PreparedStatement ps = conn.prepareStatement(
                    "DELETE FROM dbo.FactoryPermissions WHERE EmployeeCode = ? AND AppCode = ?")) {
                ps.setString(1, employeeCode);
                ps.setString(2, appCode);
                ps.executeUpdate();
            }
            // Insert new
            if (factories != null && !factories.isEmpty()) {
                String insertSql = "INSERT INTO dbo.FactoryPermissions (EmployeeCode, AppCode, Factory, GrantedBy) VALUES (?, ?, ?, ?)";
                try (PreparedStatement ps = conn.prepareStatement(insertSql)) {
                    for (String fac : factories) {
                        ps.setString(1, employeeCode);
                        ps.setString(2, appCode);
                        ps.setString(3, fac.trim());
                        ps.setString(4, grantedBy);
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
            }
        }
    }

    /**
     * Get all distinct factories from cpdtlsdays
     */
    public List<String> getAllFactories() {
        String sql = "SELECT * FROM (" +
                "SELECT DISTINCT SUBSTRING(FacZone, CHARINDEX('F', FacZone), 2) AS FacZone " +
                "FROM dbo.cpdtlsdays WITH(NOLOCK) " +
                "WHERE CHARINDEX('F', FacZone) > 0" +
                ") t ORDER BY FacZone";
        List<String> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                String fac = rs.getString("FacZone");
                if (fac != null && !fac.isBlank()) {
                    result.add(fac.trim());
                }
            }
        } catch (SQLException e) {
            logger.error("Error getting all factories: {}", e.getMessage());
        }
        if (result.isEmpty()) {
            return List.of("F1", "F2", "F3", "F4");
        }
        return result;
    }
}
