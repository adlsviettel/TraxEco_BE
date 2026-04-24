package com.trax.eco.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class F2SDashboardService {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    public Map<String, Object> getDashboardStats(String factory) {
        Map<String, Object> response = new HashMap<>();

        // Factory filter (nếu user không phải Admin/SuperAdmin thì chỉ xem được Factory của mình)
        boolean hasFactory = factory != null && !factory.trim().isEmpty();
        String autoFactoryFilter = hasFactory ? " AND Factory LIKE '" + factory.trim() + "%'" : "";
        String manualFactoryFilter = hasFactory ? " AND FacLine LIKE '" + factory.trim() + "%'" : "";

        // 1. Tổng quan hôm nay
        // AUTO
        String sqlAutoTotal = "SELECT COUNT(Id) FROM dbo.EnlineAgvDataCapture WITH (NOLOCK) " +
                "WHERE SysCreateDate >= CONVERT(date, GETDATE()) AND IsActive = 1" + autoFactoryFilter;
        Long autoTotal = jdbcTemplate.queryForObject(sqlAutoTotal, Long.class);

        // MANUAL (Boxes & Qty)
        String sqlManual = "SELECT COUNT(RecNo) AS totalBoxes, COALESCE(SUM(Qty), 0) AS totalQty " +
                "FROM dbo.InlineFGsWHImportSewing WITH (NOLOCK) " +
                "WHERE DateCreate >= CONVERT(date, GETDATE()) AND Comment IS NULL" + manualFactoryFilter;
        
        Map<String, Object> manualStatsRow = jdbcTemplate.queryForMap(sqlManual);
        Long manualTotalBoxes = ((Number) manualStatsRow.get("totalBoxes")).longValue();
        Long manualTotalQty = ((Number) manualStatsRow.get("totalQty")).longValue();

        response.put("autoTotal", autoTotal != null ? autoTotal : 0);
        response.put("manualTotal", manualTotalBoxes);
        response.put("manualTotalQty", manualTotalQty);

        // 2. Biểu đồ Hourly
        String sqlHourlyAuto = "SELECT DATEPART(hour, SysCreateDate) AS h, COUNT(Id) AS c " +
                "FROM dbo.EnlineAgvDataCapture WITH (NOLOCK) " +
                "WHERE SysCreateDate >= CONVERT(date, GETDATE()) AND IsActive = 1" + autoFactoryFilter + " " +
                "GROUP BY DATEPART(hour, SysCreateDate)";
        
        String sqlHourlyManual = "SELECT DATEPART(hour, DateCreate) AS h, COUNT(RecNo) AS c " +
                "FROM dbo.InlineFGsWHImportSewing WITH (NOLOCK) " +
                "WHERE DateCreate >= CONVERT(date, GETDATE()) AND Comment IS NULL" + manualFactoryFilter + " " +
                "GROUP BY DATEPART(hour, DateCreate)";

        List<Map<String, Object>> autoHourlyData = jdbcTemplate.queryForList(sqlHourlyAuto);
        List<Map<String, Object>> manualHourlyData = jdbcTemplate.queryForList(sqlHourlyManual);

        // Format mảng 24 giờ cho Frontend
        List<Map<String, Object>> hourlyChart = new ArrayList<>();
        for (int i = 6; i <= 22; i++) {
            long autoC = 0;
            long manC = 0;
            for (Map<String, Object> row : autoHourlyData) {
                if (((Number) row.get("h")).intValue() == i) autoC = ((Number) row.get("c")).longValue();
            }
            for (Map<String, Object> row : manualHourlyData) {
                if (((Number) row.get("h")).intValue() == i) manC = ((Number) row.get("c")).longValue();
            }
            Map<String, Object> point = new HashMap<>();
            point.put("hour", i + ":00");
            point.put("auto", autoC);
            point.put("manual", manC);
            hourlyChart.add(point);
        }
        response.put("hourlyChart", hourlyChart);

        // 3. Top 5 Chuyền hôm nay
        String sqlTopLines = "SELECT TOP 5 LineName, COUNT(*) AS total " +
                "FROM (" +
                "  SELECT Factory AS LineName FROM dbo.EnlineAgvDataCapture WITH (NOLOCK) WHERE SysCreateDate >= CONVERT(date, GETDATE()) AND IsActive = 1" + autoFactoryFilter + " " +
                "  UNION ALL " +
                "  SELECT FacLine AS LineName FROM dbo.InlineFGsWHImportSewing WITH (NOLOCK) WHERE DateCreate >= CONVERT(date, GETDATE()) AND Comment IS NULL" + manualFactoryFilter + " " +
                ") t " +
                "WHERE LineName IS NOT NULL AND LTRIM(RTRIM(LineName)) != '' " +
                "GROUP BY LineName " +
                "ORDER BY total DESC";
        
        List<Map<String, Object>> topLines = jdbcTemplate.queryForList(sqlTopLines);
        response.put("topLines", topLines);

        return response;
    }
}
