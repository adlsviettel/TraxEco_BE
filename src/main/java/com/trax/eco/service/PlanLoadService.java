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
        String sql = "EXEC InlineFGsWHPlanLoad_Cust ?, ?";
        List<Map<String, Object>> result = new ArrayList<>();

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setString(1, date);
            ps.setString(2, customer);

            ResultSet rs = ps.executeQuery();
            ResultSetMetaData meta = rs.getMetaData();
            int colCount = meta.getColumnCount();

            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                for (int i = 1; i <= colCount; i++) {
                    String colName = meta.getColumnLabel(i);
                    Object value = rs.getObject(i);
                    row.put(colName, value);
                }
                result.add(row);
            }

            logger.info("getPlanLoad: {} rows, date={}, customer={}", result.size(), date, customer);

        } catch (SQLException e) {
            logger.error("Error executing PlanLoad: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to get plan load data: " + e.getMessage(), e);
        }

        return result;
    }
}
