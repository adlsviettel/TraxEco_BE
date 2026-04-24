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

    /**
     * Get scan history with:
     * - CustSize from PkList
     * - ActualWght from CTNActWght
     * - Deduplicated by CTNBarCode (latest scan only)
     * - Filtered by factory permissions per user+app
     *
     * @param employeeCode Current user's employee code
     * @param roleLevel    Current user's role level
     * @param userFactory  Current user's factory
     * @param appCode      Current app code (for factory permission scope)
     * @param date         Date filter (YYYY-MM-DD)
     * @param poNo         Optional PO filter
     * @param factory      Optional factory filter (single)
     */
    public List<Map<String, Object>> getScanHistory(
            String employeeCode, Integer roleLevel, String userFactory,
            String appCode, String date, String poNo, String factory) {

        // Determine allowed factories
        List<String> allowedFactories = null;
        boolean isSuperAdmin = permissionService.isSuperAdmin(roleLevel);

        if (!isSuperAdmin) {
            allowedFactories = factoryPermissionService.getUserFactories(employeeCode, appCode);
            // Always include own factory
            if (userFactory != null && !userFactory.isBlank() && !allowedFactories.contains(userFactory)) {
                allowedFactories = new ArrayList<>(allowedFactories);
                allowedFactories.add(userFactory);
            }
            // If specific factory requested, validate it's allowed
            if (factory != null && !factory.isBlank()) {
                if (!allowedFactories.contains(factory)) {
                    return Collections.emptyList(); // Not allowed
                }
                allowedFactories = List.of(factory); // Narrow to requested
            }
        } else if (factory != null && !factory.isBlank()) {
            // SuperAdmin with specific factory filter
            allowedFactories = List.of(factory);
        }

        // Build optimized single query (replaces temp tables approach)
        StringBuilder sql = new StringBuilder();
        sql.append("WITH RankedScans AS ( ");
        sql.append("  SELECT ");
        sql.append("    a.SysCreateDate, a.PONo, a.CTNNo, a.PackedQty, ");
        sql.append("    a.CTNBarCode, a.CTNLocation, a.CreatedBy, a.Factory, ");
        sql.append("    b.CustSize, a.RecNo, ");
        sql.append("    ROW_NUMBER() OVER(PARTITION BY a.CTNBarCode ORDER BY a.SysCreateDate DESC) AS Rnum ");
        sql.append("  FROM dbo.InlineFGsWHCTNMaster a WITH(NOLOCK) ");
        sql.append("  INNER JOIN dbo.InlineFGsWHPkList b WITH(NOLOCK) ");
        sql.append("    ON a.PONo = b.PONo AND a.CTNSeriNo = b.CTNSeriNo ");
        sql.append("  WHERE a.ReScan IS NULL ");

        List<Object> params = new ArrayList<>();

        // Date filter
        if (date != null && !date.isBlank()) {
            sql.append("  AND a.SysCreateDate BETWEEN ? AND DATEADD(DAY, 1, ?) ");
            params.add(date);
            params.add(date);
        }

        // PO filter
        if (poNo != null && !poNo.isBlank()) {
            sql.append("  AND a.PONo LIKE ? ");
            params.add("%" + poNo.trim() + "%");
        }

        // Factory filter
        if (allowedFactories != null && !allowedFactories.isEmpty()) {
            sql.append("  AND a.Factory IN (");
            for (int i = 0; i < allowedFactories.size(); i++) {
                sql.append(i == 0 ? "?" : ",?");
                params.add(allowedFactories.get(i));
            }
            sql.append(") ");
        }

        sql.append(") ");
        sql.append("SELECT r.*, ");
        sql.append("  ISNULL(( ");
        sql.append("    SELECT TOP 1 ActualWght FROM dbo.InlineFGsWHCTNActWght WITH(NOLOCK) ");
        sql.append("    WHERE CTNBarCode = r.CTNBarCode ORDER BY RecNo DESC ");
        sql.append("  ), '0') AS ActualWght ");
        sql.append("FROM RankedScans r ");
        sql.append("WHERE r.Rnum = 1 ");
        sql.append("ORDER BY r.SysCreateDate DESC");

        List<Map<String, Object>> result = new ArrayList<>();

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {

            for (int i = 0; i < params.size(); i++) {
                ps.setString(i + 1, params.get(i).toString());
            }

            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("sysCreateDate", rs.getTimestamp("SysCreateDate"));
                row.put("poNo", rs.getString("PONo"));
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

    /**
     * Update Factory for a specific row by RecNo
     */
    public void updateFactory(int recNo, String newFactory) {
        String sql = "UPDATE dbo.InlineFGsWHCTNMaster SET Factory = ? WHERE RecNo = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, newFactory);
            ps.setInt(2, recNo);
            int rows = ps.executeUpdate();
            logger.info("updateFactory: RecNo={}, newFactory={}, affected={}", recNo, newFactory, rows);
        } catch (SQLException e) {
            logger.error("Error updating factory: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to update factory: " + e.getMessage(), e);
        }
    }

    /**
     * Soft-delete rows by RecNos: SET ShipStatus = 'del', Comment1 = username
     */
    public int softDeleteRows(List<Integer> recNos, String userName) {
        if (recNos == null || recNos.isEmpty()) return 0;

        StringBuilder sql = new StringBuilder(
                "UPDATE dbo.InlineFGsWHCTNMaster SET ShipStatus = 'del', Comment1 = ? WHERE RecNo IN (");
        for (int i = 0; i < recNos.size(); i++) {
            sql.append(i == 0 ? "?" : ",?");
        }
        sql.append(")");

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            ps.setString(1, userName);
            for (int i = 0; i < recNos.size(); i++) {
                ps.setInt(i + 2, recNos.get(i));
            }
            int rows = ps.executeUpdate();
            logger.info("softDeleteRows: user={}, recNos={}, affected={}", userName, recNos, rows);
            return rows;
        } catch (SQLException e) {
            logger.error("Error soft-deleting rows: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to delete rows: " + e.getMessage(), e);
        }
    }
    /**
     * Get summary: Style, OrderNo, PONo, InFGsQty
     * Role-aware: SuperAdmin/Admin get all factories, others filtered by allowed factories
     */
    public List<Map<String, Object>> getSummary(
            String employeeCode, Integer roleLevel, String userFactory,
            String appCode, String date, String poNo) {

        // Determine allowed factories (same logic as getScanHistory)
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

        // Build query with dynamic filters
        StringBuilder sql = new StringBuilder();
        List<Object> params = new ArrayList<>();

        sql.append("WITH ValidCTN AS ( ");
        sql.append("  SELECT DISTINCT CTNSeriNo ");
        sql.append("  FROM InlineFGsWHCTNMaster WITH(NOLOCK) ");
        sql.append("  WHERE COALESCE(ShipStatus,'') <> 'del' ");
        sql.append("    AND Comment1 IS NULL ");

        // Case 1: PO provided -> filter by PO, ignore date
        // Case 2: No PO -> filter by date
        if (poNo != null && !poNo.isBlank()) {
            sql.append("    AND PONo LIKE ? ");
            params.add("%" + poNo.trim() + "%");
        } else {
            sql.append("    AND SysCreateDate BETWEEN ? AND DATEADD(DAY, 1, ?) ");
            params.add(date);
            params.add(date);
        }

        // Factory filter based on role
        if (allowedFactories != null && !allowedFactories.isEmpty()) {
            sql.append("    AND Factory IN (");
            for (int i = 0; i < allowedFactories.size(); i++) {
                sql.append(i == 0 ? "?" : ",?");
                params.add(allowedFactories.get(i));
            }
            sql.append(") ");
        }

        sql.append("), ");
        sql.append("POSummary AS ( ");
        sql.append("  SELECT p.PONo, SUM(p.PackedQty) AS InFGsQty ");
        sql.append("  FROM InlineFGsWHPkList p WITH(NOLOCK) ");
        sql.append("  INNER JOIN ValidCTN v ON p.CTNSeriNo = v.CTNSeriNo ");
        sql.append("  GROUP BY p.PONo ");
        sql.append(") ");
        sql.append("SELECT m.Itemnumber AS Style, m.Customerrequisition AS OrderNo, ");
        sql.append("  ps.PONo, ps.InFGsQty ");
        sql.append("FROM POSummary ps ");
        sql.append("LEFT JOIN saoship s WITH(NOLOCK) ON ps.PONo = s.LotRef ");
        sql.append("LEFT JOIN InlineERPWHMaterialFull m WITH(NOLOCK) ON s.LotRef = m.Customerreference ");
        sql.append("GROUP BY m.Itemnumber, m.Customerrequisition, ps.PONo, ps.InFGsQty ");
        sql.append("ORDER BY m.Itemnumber, ps.PONo");

        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {

            for (int i = 0; i < params.size(); i++) {
                ps.setString(i + 1, params.get(i).toString());
            }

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

    /**
     * PO Summary: PONo, ReqCTN, FGsCTN, InFGsQty (Yes button)
     * Role-aware: Admin/SuperAdmin get all factories, others filtered by allowed factories
     */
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

        StringBuilder sql = new StringBuilder();
        List<Object> params = new ArrayList<>();

        sql.append("WITH Tmp AS ( ");
        sql.append("  SELECT DISTINCT PONo, CTNSeriNo ");
        sql.append("  FROM InlineFGsWHPkList WITH(NOLOCK) ");
        sql.append("  WHERE PONo COLLATE Latin1_General_CI_AS = ? ");
        params.add(poNo);
        sql.append(") ");
        sql.append("SELECT d.PONo, d.ReqCTN, ");
        sql.append("  COUNT(DISTINCT b.CTNSeriNo) AS FGsCTN, ");
        sql.append("  SUM(b.PackedQty) AS InFGsQty ");
        sql.append("FROM Tmp a ");
        sql.append("LEFT JOIN InlineFGsWHCTNMaster b WITH(NOLOCK) ");
        sql.append("  ON b.CTNSeriNo = a.CTNSeriNo AND a.PONo = b.PONo ");
        sql.append("LEFT JOIN (SELECT PONo, COUNT(CTNSeriNo) AS ReqCTN FROM Tmp GROUP BY PONo) d ");
        sql.append("  ON d.PONo = a.PONo ");
        sql.append("WHERE b.Comment1 IS NULL ");

        if (allowedFactories != null && !allowedFactories.isEmpty()) {
            sql.append("AND b.Factory IN (");
            for (int i = 0; i < allowedFactories.size(); i++) {
                sql.append(i == 0 ? "?" : ",?");
                params.add(allowedFactories.get(i));
            }
            sql.append(") ");
        }

        sql.append("GROUP BY d.PONo, d.ReqCTN");

        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                ps.setString(i + 1, params.get(i).toString());
            }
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

    /**
     * PO CTN Detail: CTNNo, ManuSize, ReqQty, SumQty, CreatedBy, Factory, Date (No button)
     * Role-aware: Admin/SuperAdmin get all, others filtered by allowed factories
     */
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

        StringBuilder sql = new StringBuilder();
        List<Object> params = new ArrayList<>();

        sql.append("SELECT a.CTNNo, a.ManuSize, a.PackedQty AS ReqQtybySize, ");
        sql.append("  b.PackedQty AS SumQtybySize, b.CreatedBy, b.Factory, b.SysCreateDate ");
        sql.append("FROM ( ");
        sql.append("  SELECT PONo, CTNSeriNo, CTNNo, PackedQty, ManuSize ");
        sql.append("  FROM InlineFGsWHPkList WITH(NOLOCK) ");
        sql.append("  WHERE PONo = ? ");
        params.add(poNo);
        sql.append(") a ");
        sql.append("LEFT JOIN InlineFGsWHCTNMaster b WITH(NOLOCK) ");
        sql.append("  ON a.CTNSeriNo = b.CTNSeriNo AND a.PONo = b.PONo ");
        sql.append("  AND b.Comment1 IS NULL ");

        if (allowedFactories != null && !allowedFactories.isEmpty()) {
            sql.append("  AND b.Factory IN (");
            for (int i = 0; i < allowedFactories.size(); i++) {
                sql.append(i == 0 ? "?" : ",?");
                params.add(allowedFactories.get(i));
            }
            sql.append(") ");
        }

        sql.append("ORDER BY CAST(a.CTNNo AS INT)");

        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                ps.setString(i + 1, params.get(i).toString());
            }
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
