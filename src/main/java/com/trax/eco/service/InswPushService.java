package com.trax.eco.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.*;
import java.util.*;

@Service
public class InswPushService {

    private static final Logger logger = LoggerFactory.getLogger(InswPushService.class);

    @Autowired
    private DataSource dataSource;

    // ─── Save push log ──────────────────────────────────────────────────────────
    public Map<String, Object> savePushLog(int fileId, String status, int httpStatus,
                                            String requestBody, String responseBody,
                                            String errorMessage, int duration, String username) {
        String sql = "INSERT INTO dbo.INSW_PushLog (FileId, PushedBy, Status, HttpStatus, RequestBody, ResponseBody, ErrorMessage, Duration) " +
                "VALUES (?,?,?,?,?,?,?,?); SELECT SCOPE_IDENTITY();";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, fileId);
            stmt.setString(2, username);
            stmt.setString(3, status);
            stmt.setInt(4, httpStatus);
            stmt.setString(5, requestBody);
            stmt.setString(6, responseBody);
            stmt.setString(7, errorMessage);
            stmt.setInt(8, duration);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    int pushId = rs.getInt(1);
                    Map<String, Object> result = new LinkedHashMap<>();
                    result.put("pushId", pushId);
                    result.put("fileId", fileId);
                    result.put("pushedBy", username);
                    result.put("status", status);
                    result.put("httpStatus", httpStatus);
                    result.put("duration", duration);
                    return result;
                }
            }
        } catch (SQLException e) {
            logger.error("Error saving push log: {}", e.getMessage());
        }
        return null;
    }

    // ─── Get push history ───────────────────────────────────────────────────────
    public List<Map<String, Object>> getPushHistory() {
        String sql = """
            SELECT p.PushId, p.FileId, f.FileName, p.PushedBy, p.PushedAt, p.Status,
                   p.HttpStatus, p.RequestBody, p.ResponseBody, p.ErrorMessage, p.Duration
            FROM dbo.INSW_PushLog p WITH (NOLOCK)
            LEFT JOIN dbo.INSW_ImportedFiles f WITH (NOLOCK) ON p.FileId = f.FileId
            ORDER BY p.PushedAt DESC
            """;
        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("pushId", rs.getInt("PushId"));
                row.put("fileId", rs.getInt("FileId"));
                row.put("fileName", rs.getString("FileName"));
                row.put("pushedBy", rs.getString("PushedBy"));
                row.put("pushedAt", rs.getString("PushedAt"));
                row.put("status", rs.getString("Status"));
                row.put("httpStatus", rs.getInt("HttpStatus"));
                row.put("requestBody", rs.getString("RequestBody"));
                row.put("responseBody", rs.getString("ResponseBody"));
                row.put("errorMessage", rs.getString("ErrorMessage"));
                row.put("duration", rs.getInt("Duration"));
                result.add(row);
            }
        } catch (SQLException e) {
            logger.error("Error fetching push history: {}", e.getMessage());
        }
        return result;
    }

    // ─── Get INSW API config ────────────────────────────────────────────────────
    public Map<String, String> getApiConfig() {
        Map<String, String> config = new LinkedHashMap<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(
                     "SELECT ConfigKey, ConfigValue FROM dbo.INSW_ApiConfig WITH (NOLOCK)");
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                config.put(rs.getString("ConfigKey"), rs.getString("ConfigValue"));
            }
        } catch (SQLException e) {
            logger.error("Error fetching API config: {}", e.getMessage());
        }
        return config;
    }

    // ─── Update INSW API config ─────────────────────────────────────────────────
    public boolean updateApiConfig(Map<String, String> updates, String username) {
        try (Connection conn = dataSource.getConnection()) {
            String sql = "UPDATE dbo.INSW_ApiConfig SET ConfigValue = ?, UpdatedBy = ?, UpdatedAt = GETDATE() WHERE ConfigKey = ?";
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                for (Map.Entry<String, String> entry : updates.entrySet()) {
                    stmt.setString(1, entry.getValue());
                    stmt.setString(2, username);
                    stmt.setString(3, entry.getKey());
                    stmt.addBatch();
                }
                stmt.executeBatch();
            }
            // Audit
            try (PreparedStatement audit = conn.prepareStatement(
                    "INSERT INTO dbo.INSW_AuditLog (Username, Action, EntityType, Detail) VALUES (?, 'config_change', 'insw_config', ?)")) {
                audit.setString(1, username);
                audit.setString(2, "Updated keys: " + String.join(", ", updates.keySet()));
                audit.execute();
            }
            return true;
        } catch (SQLException e) {
            logger.error("Error updating API config: {}", e.getMessage());
            return false;
        }
    }

    // ─── Dashboard stats ────────────────────────────────────────────────────────
    public Map<String, Object> getDashboardStats() {
        Map<String, Object> stats = new LinkedHashMap<>();
        try (Connection conn = dataSource.getConnection()) {
            // Total files & parsed
            try (PreparedStatement stmt = conn.prepareStatement(
                    "SELECT COUNT(*) AS total, SUM(CASE WHEN ParseStatus='success' THEN 1 ELSE 0 END) AS parsed, " +
                            "SUM(TotalItems) AS items FROM dbo.INSW_ImportedFiles WHERE IsDeleted = 0");
                 ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    stats.put("totalFiles", rs.getInt("total"));
                    stats.put("totalParsed", rs.getInt("parsed"));
                    stats.put("totalItems", rs.getInt("items"));
                }
            }
            // Push stats
            try (PreparedStatement stmt = conn.prepareStatement(
                    "SELECT SUM(CASE WHEN Status='success' THEN 1 ELSE 0 END) AS ok, " +
                            "SUM(CASE WHEN Status='failed' THEN 1 ELSE 0 END) AS fail " +
                            "FROM dbo.INSW_PushLog");
                 ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    stats.put("totalPushSuccess", rs.getInt("ok"));
                    stats.put("totalPushFailed", rs.getInt("fail"));
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching dashboard stats: {}", e.getMessage());
        }
        return stats;
    }

    // ─── Audit log ──────────────────────────────────────────────────────────────
    public List<Map<String, Object>> getAuditLogs(String fromDate, String toDate) {
        StringBuilder sql = new StringBuilder("SELECT TOP 500 LogId, Username, Action, EntityType, EntityId, Detail, IpAddress, CreatedAt FROM dbo.INSW_AuditLog WITH (NOLOCK)");
        List<String> conditions = new ArrayList<>();
        if (fromDate != null && !fromDate.trim().isEmpty()) {
            conditions.add("CreatedAt >= '" + fromDate.trim() + " 00:00:00'");
        }
        if (toDate != null && !toDate.trim().isEmpty()) {
            conditions.add("CreatedAt <= '" + toDate.trim() + " 23:59:59'");
        }
        if (!conditions.isEmpty()) {
            sql.append(" WHERE ").append(String.join(" AND ", conditions));
        }
        sql.append(" ORDER BY CreatedAt DESC");

        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql.toString());
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("logId", rs.getInt("LogId"));
                row.put("username", rs.getString("Username"));
                row.put("action", rs.getString("Action"));
                row.put("entityType", rs.getString("EntityType"));
                row.put("entityId", rs.getInt("EntityId"));
                row.put("detail", rs.getString("Detail"));
                row.put("ipAddress", rs.getString("IpAddress"));
                row.put("createdAt", rs.getString("CreatedAt"));
                result.add(row);
            }
        } catch (SQLException e) {
            logger.error("Error fetching audit logs: {}", e.getMessage());
        }
        return result;
    }

    public List<Map<String, Object>> getAuditLogs() {
        return getAuditLogs(null, null);
    }

    // ─── Master Data ────────────────────────────────────────────────────────────
    public List<Map<String, Object>> getMasterData(String category) {
        String sql = "SELECT MasterId, Category, Code, Name, Description, Status FROM dbo.INSW_MasterData WITH (NOLOCK) " +
                "WHERE Category = ? ORDER BY Code";
        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, category);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("masterId", rs.getInt("MasterId"));
                    row.put("category", rs.getString("Category"));
                    row.put("code", rs.getString("Code"));
                    row.put("name", rs.getString("Name"));
                    row.put("description", rs.getString("Description"));
                    row.put("status", rs.getString("Status"));
                    result.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching master data: {}", e.getMessage());
        }
        return result;
    }

    public Map<String, Object> createMasterData(String category, String code, String name, String description) {
        String sql = "INSERT INTO dbo.INSW_MasterData (Category, Code, Name, Description) VALUES (?,?,?,?); SELECT SCOPE_IDENTITY();";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, category);
            stmt.setString(2, code);
            stmt.setString(3, name);
            stmt.setString(4, description);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    Map<String, Object> result = new LinkedHashMap<>();
                    result.put("masterId", rs.getInt(1));
                    result.put("category", category);
                    result.put("code", code);
                    result.put("name", name);
                    result.put("description", description);
                    result.put("status", "active");
                    return result;
                }
            }
        } catch (SQLException e) {
            logger.error("Error creating master data: {}", e.getMessage());
        }
        return null;
    }

    public boolean updateMasterData(int id, Map<String, Object> data) {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(
                     "UPDATE dbo.INSW_MasterData SET Code=?, Name=?, Description=?, Status=?, UpdatedAt=GETDATE() WHERE MasterId=?")) {
            stmt.setString(1, str(data.get("code")));
            stmt.setString(2, str(data.get("name")));
            stmt.setString(3, str(data.get("description")));
            stmt.setString(4, str(data.getOrDefault("status", "active")));
            stmt.setInt(5, id);
            return stmt.executeUpdate() > 0;
        } catch (SQLException e) {
            logger.error("Error updating master data id={}: {}", id, e.getMessage());
            return false;
        }
    }

    public boolean deleteMasterData(int id) {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement("DELETE FROM dbo.INSW_MasterData WHERE MasterId = ?")) {
            stmt.setInt(1, id);
            return stmt.executeUpdate() > 0;
        } catch (SQLException e) {
            logger.error("Error deleting master data id={}: {}", id, e.getMessage());
            return false;
        }
    }

    private String str(Object o) { return o == null ? null : o.toString(); }
}
