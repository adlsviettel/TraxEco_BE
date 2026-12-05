package com.trax.eco.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.*;
import java.util.*;

@Service
public class ScanHistoryService {

    private static final Logger logger = LoggerFactory.getLogger(ScanHistoryService.class);

    @Autowired
    private DataSource dataSource;

    @Autowired
    private FactoryPermissionService factoryPermissionService;

    @Autowired
    private PermissionService permissionService;

    @Autowired
    private FgsAuditTracker auditTracker;

    public List<Map<String, Object>> getScanHistory(
            String employeeCode, Integer roleLevel, String userFactory,
            String appCode, String date, String poNo, String factory) {

        List<String> allowedFactories = null;
        boolean isSuperAdmin = permissionService.isSuperAdmin(roleLevel);

        if (!isSuperAdmin) {
            allowedFactories = factoryPermissionService.getUserFactories(employeeCode, appCode);
            if (userFactory != null && !userFactory.isBlank() && !allowedFactories.contains(userFactory)) {
                allowedFactories = new ArrayList<>(allowedFactories);
                allowedFactories.add(userFactory);
            }
            if (factory != null && !factory.isBlank()) {
                if (!allowedFactories.contains(factory)) {
                    return Collections.emptyList();
                }
                allowedFactories = List.of(factory);
            }
        } else if (factory != null && !factory.isBlank()) {
            allowedFactories = List.of(factory);
        }

        String allowedFactoriesCsv = allowedFactories != null ? String.join(",", allowedFactories) : null;
        String sql = "EXEC sp_FGS_GetScanHistoryV2 ?, ?, ?";
        
        List<Map<String, Object>> result = new ArrayList<>();

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setString(1, (date != null && !date.isBlank()) ? date : null);
            ps.setString(2, (poNo != null && !poNo.isBlank()) ? poNo.trim() : null);
            ps.setString(3, allowedFactoriesCsv);

            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("sysCreateDate", rs.getTimestamp("SysCreateDate"));
                row.put("poNo", rs.getString("PONo"));
                row.put("orderNo", rs.getString("OrderNo"));
                row.put("ctnNo", rs.getInt("CTNNo"));
                row.put("packedQty", rs.getInt("PackedQty"));
                row.put("ctnBarCode", rs.getString("CTNBarCode"));
                row.put("ctnLocation", rs.getString("CTNLocation"));
                row.put("createdBy", rs.getString("CreatedBy"));
                row.put("factory", rs.getString("Factory"));
                row.put("custSize", rs.getString("CustSize"));
                row.put("recNo", rs.getInt("RecNo"));
                row.put("actualWght", rs.getString("ActualWght"));
                result.add(row);
            }

            logger.info("getScanHistory: {} rows, user={}, app={}, date={}, factory={}",
                    result.size(), employeeCode, appCode, date, factory);

        } catch (SQLException e) {
            logger.error("Error getting scan history: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to get scan history: " + e.getMessage(), e);
        }

        return result;
    }

    public void updateFactory(int recNo, String newFactory) {
        String sql = "EXEC sp_FGS_UpdateFactory ?, ?";
        String oldFactory = "";
        String poNo = "";
        String ctnNo = "";
        String ctnBarCode = "";
        try (Connection conn = dataSource.getConnection()) {
            try (PreparedStatement checkPs = conn.prepareStatement(
                    "SELECT TOP 1 PONo, CTNNo, CTNBarCode, Factory FROM dbo.InlineFGsWHCTNMaster WITH(NOLOCK) WHERE RecNo = ?")) {
                checkPs.setInt(1, recNo);
                try (ResultSet rs = checkPs.executeQuery()) {
                    if (rs.next()) {
                        poNo = String.valueOf(rs.getObject("PONo"));
                        ctnNo = String.valueOf(rs.getObject("CTNNo"));
                        ctnBarCode = String.valueOf(rs.getObject("CTNBarCode"));
                        oldFactory = String.valueOf(rs.getObject("Factory"));
                    }
                }
            } catch (Exception ignored) {}

            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, recNo);
                ps.setString(2, newFactory);
                int rows = ps.executeUpdate();
                logger.info("updateFactory: RecNo={}, oldFactory={}, newFactory={}, affected={}", recNo, oldFactory, newFactory, rows);
            }

            auditTracker.log("UPDATE", String.format(
                "Đổi Xưởng (Update Factory) RecNo=%d (PO=%s, CTN=%s, Barcode=%s): %s -> %s",
                recNo, poNo, ctnNo, ctnBarCode, oldFactory, newFactory
            ));
        } catch (SQLException e) {
            logger.error("Error updating factory: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to update factory: " + e.getMessage(), e);
        }
    }

    public int softDeleteRows(List<Integer> recNos, String userName) {
        if (recNos == null || recNos.isEmpty()) return 0;

        String recNosCsv = String.join(",", recNos.stream().map(String::valueOf).toArray(String[]::new));
        String sql = "EXEC sp_FGS_SoftDeleteRows ?, ?";
        List<String> deletedDetails = new ArrayList<>();

        String nowStr = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"));
        String commentTag = userName + " | " + nowStr;
        if (commentTag.length() > 50) {
            commentTag = commentTag.substring(0, 50);
        }

        try (Connection conn = dataSource.getConnection()) {
            try (Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery(
                     "SELECT RecNo, PONo, CTNNo, CTNBarCode, PackedQty, Factory FROM dbo.InlineFGsWHCTNMaster WITH(NOLOCK) WHERE RecNo IN (" + recNosCsv + ")")) {
                while (rs.next()) {
                    deletedDetails.add(String.format("RecNo=%d (PO=%s, CTN=%s, Barcode=%s, Qty=%s, Fac=%s)",
                        rs.getInt("RecNo"),
                        rs.getString("PONo"),
                        rs.getObject("CTNNo"),
                        rs.getString("CTNBarCode"),
                        rs.getObject("PackedQty"),
                        rs.getString("Factory")));
                }
            } catch (Exception ignored) {}

            int rows;
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, commentTag);
                ps.setString(2, recNosCsv);
                rows = ps.executeUpdate();
                logger.info("softDeleteRows: user={}, recNos={}, affected={}", userName, recNosCsv, rows);
            }

            String summary = deletedDetails.isEmpty() ? ("RecNos=" + recNosCsv) : String.join("; ", deletedDetails);
            auditTracker.log(userName, "DELETE", String.format(
                "Xóa %d dòng Lịch sử Scan lúc %s: [%s]",
                rows > 0 ? rows : recNos.size(), nowStr, summary
            ));
            return rows;
        } catch (SQLException e) {
            logger.error("Error soft-deleting rows: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to delete rows: " + e.getMessage(), e);
        }
    }

    public List<Map<String, Object>> getSummary(
            String employeeCode, Integer roleLevel, String userFactory,
            String appCode, String date, String poNo) {

        List<String> allowedFactories = null;
        boolean isSuperAdmin = permissionService.isSuperAdmin(roleLevel);
        boolean isAdmin = permissionService.isAdminOrAbove(roleLevel);

        if (!isSuperAdmin && !isAdmin) {
            allowedFactories = factoryPermissionService.getUserFactories(employeeCode, appCode);
            if (userFactory != null && !userFactory.isBlank() && !allowedFactories.contains(userFactory)) {
                allowedFactories = new ArrayList<>(allowedFactories);
                allowedFactories.add(userFactory);
            }
        }

        String allowedFactoriesCsv = allowedFactories != null ? String.join(",", allowedFactories) : null;
        String sql = "EXEC sp_FGS_GetScanSummary ?, ?, ?";

        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setString(1, (date != null && !date.isBlank()) ? date : null);
            ps.setString(2, (poNo != null && !poNo.isBlank()) ? poNo.trim() : null);
            ps.setString(3, allowedFactoriesCsv);

            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("style", rs.getString("Style"));
                row.put("orderNo", rs.getString("OrderNo"));
                row.put("poNo", rs.getString("PONo"));
                row.put("inFGsQty", rs.getInt("InFGsQty"));
                result.add(row);
            }
            logger.info("getSummary: {} rows, user={}, role={}, date={}", result.size(), employeeCode, roleLevel, date);
        } catch (SQLException e) {
            logger.error("Error getting summary: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to get summary: " + e.getMessage(), e);
        }
        return result;
    }

    public List<Map<String, Object>> getPoSummary(
            String poNo, String employeeCode, Integer roleLevel,
            String userFactory, String appCode) {

        List<String> allowedFactories = null;
        boolean isSuperAdmin = permissionService.isSuperAdmin(roleLevel);
        boolean isAdmin = permissionService.isAdminOrAbove(roleLevel);
        if (!isSuperAdmin && !isAdmin) {
            allowedFactories = factoryPermissionService.getUserFactories(employeeCode, appCode);
            if (userFactory != null && !userFactory.isBlank() && !allowedFactories.contains(userFactory)) {
                allowedFactories = new ArrayList<>(allowedFactories);
                allowedFactories.add(userFactory);
            }
        }

        String allowedFactoriesCsv = allowedFactories != null ? String.join(",", allowedFactories) : null;
        String sql = "EXEC sp_FGS_GetPoSummary ?, ?";

        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, poNo);
            ps.setString(2, allowedFactoriesCsv);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("poNo", rs.getString("PONo"));
                row.put("reqCTN", rs.getInt("ReqCTN"));
                row.put("fgsCTN", rs.getInt("FGsCTN"));
                row.put("inFGsQty", rs.getInt("InFGsQty"));
                result.add(row);
            }
            logger.info("getPoSummary: {} rows, po={}, factories={}", result.size(), poNo, allowedFactories);
        } catch (SQLException e) {
            logger.error("Error getPoSummary: {}", e.getMessage(), e);
            throw new RuntimeException("Failed: " + e.getMessage(), e);
        }
        return result;
    }

    public List<Map<String, Object>> getPoDetail(
            String poNo, String employeeCode, Integer roleLevel,
            String userFactory, String appCode) {

        List<String> allowedFactories = null;
        boolean isSuperAdmin = permissionService.isSuperAdmin(roleLevel);
        boolean isAdmin = permissionService.isAdminOrAbove(roleLevel);
        if (!isSuperAdmin && !isAdmin) {
            allowedFactories = factoryPermissionService.getUserFactories(employeeCode, appCode);
            if (userFactory != null && !userFactory.isBlank() && !allowedFactories.contains(userFactory)) {
                allowedFactories = new ArrayList<>(allowedFactories);
                allowedFactories.add(userFactory);
            }
        }

        String allowedFactoriesCsv = allowedFactories != null ? String.join(",", allowedFactories) : null;
        String sql = "EXEC sp_FGS_GetPoDetail ?, ?";

        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, poNo);
            ps.setString(2, allowedFactoriesCsv);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("ctnNo", rs.getInt("CTNNo"));
                row.put("manuSize", rs.getString("ManuSize"));
                row.put("reqQtybySize", rs.getInt("ReqQtybySize"));
                row.put("sumQtybySize", rs.getObject("SumQtybySize"));
                row.put("createdBy", rs.getString("CreatedBy"));
                row.put("factory", rs.getString("Factory"));
                row.put("sysCreateDate", rs.getTimestamp("SysCreateDate"));
                result.add(row);
            }
            logger.info("getPoDetail: {} rows, po={}, factories={}", result.size(), poNo, allowedFactories);
        } catch (SQLException e) {
            logger.error("Error getPoDetail: {}", e.getMessage(), e);
            throw new RuntimeException("Failed: " + e.getMessage(), e);
        }
        return result;
    }
}
