package com.trax.eco.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;

@Service
public class ActivityTrackingService {

    private static final Logger logger = LoggerFactory.getLogger(ActivityTrackingService.class);

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /**
     * Tự tạo bảng nếu chưa tồn tại (an toàn cho legacy DB)
     */
    // initTable removed per request

    /**
     * Ghi log 1 activity
     */
    public void logActivity(String username, String action, String module, String details, String ipAddress, String userAgent) {
        try {
            jdbcTemplate.update(
                "INSERT INTO UserActivityLog (Username, Action, Module, Details, IpAddress, UserAgent) VALUES (?, ?, ?, ?, ?, ?)",
                username, action, module, details, ipAddress,
                userAgent != null && userAgent.length() > 500 ? userAgent.substring(0, 500) : userAgent
            );
        } catch (Exception e) {
            logger.error("Failed to log activity: {}", e.getMessage());
        }
    }

    /**
     * Lấy danh sách activities (có filter)
     */
    public List<Map<String, Object>> getActivities(String username, String action, String module, String fromDate, String toDate, int limit) {
        StringBuilder sql = new StringBuilder(
            "SELECT TOP (?) Id, Username, Action, Module, Details, IpAddress, " +
            "CONVERT(VARCHAR(19), CreatedAt, 120) AS CreatedAt FROM UserActivityLog WHERE 1=1 "
        );
        List<Object> params = new ArrayList<>();
        params.add(limit > 0 ? limit : 200);

        if (username != null && !username.isEmpty()) {
            sql.append("AND Username LIKE ? ");
            params.add("%" + username + "%");
        }
        if (action != null && !action.isEmpty()) {
            sql.append("AND Action = ? ");
            params.add(action);
        }
        if (module != null && !module.isEmpty()) {
            sql.append("AND Module = ? ");
            params.add(module);
        }
        if (fromDate != null && !fromDate.isEmpty()) {
            sql.append("AND CreatedAt >= ? ");
            params.add(fromDate + " 00:00:00");
        }
        if (toDate != null && !toDate.isEmpty()) {
            sql.append("AND CreatedAt <= ? ");
            params.add(toDate + " 23:59:59");
        }
        sql.append("ORDER BY CreatedAt DESC");

        return jdbcTemplate.queryForList(sql.toString(), params.toArray());
    }

    /**
     * Lấy danh sách user đang online (heartbeat trong vòng 2 phút)
     */
    public List<Map<String, Object>> getOnlineUsers() {
        return jdbcTemplate.queryForList(
            "SELECT Username, MAX(Details) AS CurrentPage, " +
            "CONVERT(VARCHAR(19), MAX(CreatedAt), 120) AS LastSeen " +
            "FROM UserActivityLog " +
            "WHERE Action = 'HEARTBEAT' AND CreatedAt >= DATEADD(MINUTE, -2, GETDATE()) " +
            "GROUP BY Username " +
            "ORDER BY MAX(CreatedAt) DESC"
        );
    }

    /**
     * Thống kê tổng quan
     */
    public Map<String, Object> getStats(String fromDate, String toDate) {
        Map<String, Object> stats = new HashMap<>();

        String dateFilter = "";
        List<Object> params = new ArrayList<>();
        if (fromDate != null && !fromDate.isEmpty()) {
            dateFilter = " AND CreatedAt >= ? AND CreatedAt <= ?";
            params.add(fromDate + " 00:00:00");
            params.add((toDate != null && !toDate.isEmpty() ? toDate : fromDate) + " 23:59:59");
        }

        // Tổng số hoạt động (không tính heartbeat)
        Object[] p = params.toArray();
        stats.put("totalActivities", jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM UserActivityLog WHERE Action != 'HEARTBEAT'" + dateFilter, Integer.class, p));

        // Số user unique
        stats.put("uniqueUsers", jdbcTemplate.queryForObject(
            "SELECT COUNT(DISTINCT Username) FROM UserActivityLog WHERE Action != 'HEARTBEAT'" + dateFilter, Integer.class, p));

        // Số lần login
        stats.put("totalLogins", jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM UserActivityLog WHERE Action = 'LOGIN'" + dateFilter, Integer.class, p));

        // Top active users
        stats.put("topUsers", jdbcTemplate.queryForList(
            "SELECT TOP 10 Username, COUNT(*) AS ActivityCount " +
            "FROM UserActivityLog WHERE Action != 'HEARTBEAT'" + dateFilter +
            " GROUP BY Username ORDER BY COUNT(*) DESC", p));

        // Activity by module
        stats.put("byModule", jdbcTemplate.queryForList(
            "SELECT Module, COUNT(*) AS Count FROM UserActivityLog WHERE Action != 'HEARTBEAT' AND Module IS NOT NULL" + dateFilter +
            " GROUP BY Module ORDER BY COUNT(*) DESC", p));

        // Activity by action
        stats.put("byAction", jdbcTemplate.queryForList(
            "SELECT Action, COUNT(*) AS Count FROM UserActivityLog WHERE Action != 'HEARTBEAT'" + dateFilter +
            " GROUP BY Action ORDER BY COUNT(*) DESC", p));

        return stats;
    }
}
