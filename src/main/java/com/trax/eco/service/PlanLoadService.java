package com.trax.eco.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.*;
import java.util.*;

@Service
public class PlanLoadService {

    private static final Logger logger = LoggerFactory.getLogger(PlanLoadService.class);

    @Autowired
    private DataSource dataSource;

    /**
     * Execute stored procedure InlineFGsWHPlanLoad_Cust
     * @param date Format: yyyyMMdd (e.g. 20260313)
     * @param customer e.g. "Adidas"
     */
    public List<Map<String, Object>> getPlanLoad(String date, String customer) {
        // Prevent SQL Injection when concatenating
        if (date == null || !date.matches("^[0-9]{8}$")) {
            throw new IllegalArgumentException("Invalid date format. Expected yyyyMMdd");
        }
        if (customer == null) {
            customer = "";
        }
        // Escape single quotes for SQL Server
        String safeCustomer = customer.replace("'", "''");

        // Use direct statement instead of PreparedStatement to bypass JDBC NVARCHAR translation.
        // This forces SQL Server 2008 to use Index Seek on VARCHAR columns (fixes Parameter Sniffing scan issue).
        String sql = "EXEC InlineFGsWHPlanLoad_Cust_v2 '" + date + "', '" + safeCustomer + "'";
        List<Map<String, Object>> result = new ArrayList<>(1000);

        try (Connection conn = dataSource.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {

            ResultSetMetaData meta = rs.getMetaData();
            int colCount = meta.getColumnCount();

            // Cache column names outside the loop (Huge performance boost over calling getColumnLabel inside loop)
            String[] colNames = new String[colCount + 1];
            for (int i = 1; i <= colCount; i++) {
                colNames[i] = meta.getColumnLabel(i);
            }

            // Estimate map capacity to avoid resizing
            int initialCapacity = (int) Math.ceil(colCount / 0.75);

            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>(initialCapacity);
                for (int i = 1; i <= colCount; i++) {
                    row.put(colNames[i], rs.getObject(i));
                }
                result.add(row);
            }

            logger.info("getPlanLoad: {} rows, sql={}", result.size(), sql);

        } catch (SQLException e) {
            logger.error("Error executing PlanLoad: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to get plan load data: " + e.getMessage(), e);
        }

        return result;
    }

    public Map<String, Object> getComment(String poNo) {
        Map<String, Object> result = new HashMap<>();
        if (poNo == null || poNo.trim().isEmpty()) return result;
        
        try (Connection conn = dataSource.getConnection()) {
            // First, get Full PONo, Location and Qty from ManualLoad table
            String fullPoNo = poNo;
            String sql2 = "SELECT TOP 1 PONo, POLocation, InCTNQty FROM InlineFGsManualLoad WHERE PONo LIKE '%' + ? + '%' ORDER BY PONo DESC";
            try (PreparedStatement ps = conn.prepareStatement(sql2)) {
                ps.setString(1, poNo);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        fullPoNo = rs.getString("PONo");
                        result.put("FullPONo", fullPoNo);
                        result.put("POLocation", rs.getString("POLocation"));
                        result.put("InCTNQty", rs.getObject("InCTNQty"));
                    }
                }
            }

            // Then get the latest comment using the Full PONo
            String sql1 = "SELECT TOP 1 Final, Comment1 FROM InlineFGsWHFinCMT WHERE PONo = ? ORDER BY RecNo DESC";
            try (PreparedStatement ps = conn.prepareStatement(sql1)) {
                ps.setString(1, fullPoNo);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        result.put("Final", rs.getString("Final"));
                        result.put("Comment1", rs.getString("Comment1"));
                    }
                }
            }
        } catch (SQLException e) {
            logger.error("Error getting comment: {}", e.getMessage(), e);
        }
        return result;
    }

    public void saveComment(Map<String, Object> payload) {
        String poNo = (String) payload.get("PONo");
        String finalCmt = (String) payload.get("Final");
        String comment1 = (String) payload.get("Comment1");
        String location = (String) payload.get("POLocation");
        Object inCTNQtyObj = payload.get("InCTNQty");
        
        if (poNo == null || poNo.trim().isEmpty()) {
            throw new IllegalArgumentException("PONo is required");
        }

        try (Connection conn = dataSource.getConnection()) {
            // Find full PONo
            String fullPoNo = poNo;
            String sqlFind = "SELECT TOP 1 PONo FROM InlineFGsManualLoad WHERE PONo LIKE '%' + ? + '%' ORDER BY PONo DESC";
            try (PreparedStatement ps = conn.prepareStatement(sqlFind)) {
                ps.setString(1, poNo);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        fullPoNo = rs.getString("PONo");
                    }
                }
            }

            // 1. Save Final Comment
            if (finalCmt != null && !finalCmt.isEmpty()) {
                String checkSql = "SELECT TOP 1 RecNo FROM InlineFGsWHFinCMT WHERE PONo = ? ORDER BY RecNo DESC";
                Integer recNo = null;
                try (PreparedStatement ps = conn.prepareStatement(checkSql)) {
                    ps.setString(1, fullPoNo);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) recNo = rs.getInt("RecNo");
                    }
                }
                if (recNo != null) {
                    try (PreparedStatement ps = conn.prepareStatement("UPDATE InlineFGsWHFinCMT SET Final = ?, Comment1 = ? WHERE PONo = ? AND RecNo = ?")) {
                        ps.setString(1, finalCmt);
                        ps.setString(2, comment1 != null ? comment1 : "");
                        ps.setString(3, fullPoNo);
                        ps.setInt(4, recNo);
                        ps.executeUpdate();
                    }
                } else {
                    try (PreparedStatement ps = conn.prepareStatement("INSERT INTO InlineFGsWHFinCMT (PONo, Final, Comment1) VALUES (?, ?, ?)")) {
                        ps.setString(1, fullPoNo);
                        ps.setString(2, finalCmt);
                        ps.setString(3, comment1 != null ? comment1 : "");
                        ps.executeUpdate();
                    }
                }
            }

            // 2. Update Location and InCTNQty
            float inCTNQty = 0;
            if (inCTNQtyObj != null) {
                if (inCTNQtyObj instanceof Number) inCTNQty = ((Number) inCTNQtyObj).floatValue();
                else if (inCTNQtyObj instanceof String && !((String) inCTNQtyObj).isEmpty()) inCTNQty = Float.parseFloat((String) inCTNQtyObj);
            }
            
            String updateManual = "UPDATE InlineFGsManualLoad SET POLocation = ?, Final = ?, InCTNQty = ? WHERE PONo = ?";
            try (PreparedStatement ps = conn.prepareStatement(updateManual)) {
                ps.setString(1, location != null ? location : "");
                ps.setString(2, finalCmt != null ? finalCmt : "");
                ps.setFloat(3, inCTNQty);
                ps.setString(4, fullPoNo);
                ps.executeUpdate();
            }
        } catch (SQLException e) {
            logger.error("Error saving comment: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to save comment: " + e.getMessage(), e);
        }
    }
}
