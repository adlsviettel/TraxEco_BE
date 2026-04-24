package com.trax.eco.service;

import com.trax.eco.payload.request.PackAndPrintRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.*;
import java.util.*;
@Service
public class PackAndPrintService {

    private static final Logger logger = LoggerFactory.getLogger(PackAndPrintService.class);

    @Autowired
    private DataSource dataSource;

    // ============================================================
    //  CHECK if carton already exists (rescan detection)
    // ============================================================
    private boolean isCTNExists(Connection conn, String ctnSeriNo, String poNo) throws SQLException {
        String sql = "SELECT COUNT(1) FROM dbo.InlineFGsWHCTNMaster WHERE CTNSeriNo = ? AND PONo = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, ctnSeriNo);
            ps.setString(2, poNo);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) {
                return rs.getInt(1) > 0;
            }
        }
        return false;
    }

    // ============================================================
    //  UPDATE old rows for rescan (table 1: CTNMaster)
    //  SET Comment1 = username, ReScan = GETDATE()
    // ============================================================
    private void updateCTNMasterForRescan(Connection conn, String ctnSeriNo, String poNo, String userName) throws SQLException {
        String sql = "UPDATE dbo.InlineFGsWHCTNMaster " +
                "SET Comment1 = ?, ReScan = GETDATE() " +
                "WHERE CTNSeriNo = ? AND PONo = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, userName);
            ps.setString(2, ctnSeriNo);
            ps.setString(3, poNo);
            int rows = ps.executeUpdate();
            logger.info("Updated {} old row(s) in InlineFGsWHCTNMaster for rescan: CTN={}, PO={}", rows, ctnSeriNo, poNo);
        }
    }

    // ============================================================
    //  UPDATE old rows for rescan (table 2: WHScan)
    //  SET Remark1 = username on the most recent scan rows
    // ============================================================
    private void updateWHScanForRescan(Connection conn, String ctnSeriNo, String poNo, String userName) throws SQLException {
        String sql = "UPDATE dbo.InlineFGsWHScan " +
                "SET Remark1 = ? " +
                "WHERE CTNSeriNo = ? AND PONo = ? AND (Remark1 IS NULL OR Remark1 = '')";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, userName);
            ps.setString(2, ctnSeriNo);
            ps.setString(3, poNo);
            int rows = ps.executeUpdate();
            logger.info("Updated {} old row(s) in InlineFGsWHScan for rescan: CTN={}, PO={}", rows, ctnSeriNo, poNo);
        }
    }

    // ============================================================
    //  INSERT into InlineFGsWHCTNMaster
    // ============================================================
    private void insertCTNMaster(Connection conn, PackAndPrintRequest req, String createdBy, String factory) throws SQLException {
        String sql = "INSERT INTO dbo.InlineFGsWHCTNMaster " +
                "(PONo, CTNBarCode, CTNNo, PLQty, PackedQty, FacLine, CreatedBy, SysCreateDate, Factory, CTNSeriNo) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, GETDATE(), ?, ?)";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, req.getPoNo());
            ps.setString(2, req.getCtnBarCode());      // CTNBarCode = full scanned barcode
            ps.setInt(3, req.getCtnNo());               // CTNNo = CartonNo
            ps.setInt(4, req.getPackedQty());           // PLQty = PackedQty
            ps.setInt(5, req.getPackedQty());           // PackedQty = PackedQty
            ps.setString(6, req.getFacLine() != null ? req.getFacLine() : "F1A00");
            ps.setString(7, createdBy);
            ps.setString(8, factory);
            ps.setString(9, req.getCtnSeriNo());

            int rows = ps.executeUpdate();
            logger.info("Inserted {} row(s) into InlineFGsWHCTNMaster for PO={}, CTN={}", rows, req.getPoNo(), req.getCtnNo());
        }
    }

    // ============================================================
    //  INSERT scanned items into InlineFGsWHScan
    // ============================================================
    private void insertScannedItems(Connection conn, PackAndPrintRequest req, String createdBy, String factory) throws SQLException {
        String sql = "INSERT INTO dbo.InlineFGsWHScan " +
                "(CTNBarCode, GarmentBarcode, PONo, ScanedQty, CreatedBy, SysCreateDate, Factory, CTNSeriNo) " +
                "VALUES (?, ?, ?, ?, ?, GETDATE(), ?, ?)";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            if (req.getScannedItems() != null) {
                for (PackAndPrintRequest.ScannedItem item : req.getScannedItems()) {
                    ps.setString(1, req.getCtnBarCode());      // CTNBarCode = full scanned barcode
                    ps.setString(2, item.getGarmentBarcode()); // GarmentBarcode
                    ps.setString(3, req.getPoNo());            // PONo
                    ps.setInt(4, item.getQty());               // ScanedQty
                    ps.setString(5, createdBy);                // CreatedBy
                    ps.setString(6, factory);                  // Factory
                    ps.setString(7, req.getCtnSeriNo());       // CTNSeriNo
                    ps.addBatch();
                }

                int[] results = ps.executeBatch();
                logger.info("Inserted {} row(s) into InlineFGsWHScan for PO={}, CTN={}", results.length, req.getPoNo(), req.getCtnNo());
            }
        }
    }

    // ============================================================
    //  PACK AND PRINT — check rescan, update old if needed, then insert new (both tables)
    // ============================================================
    public void packAndPrint(PackAndPrintRequest req, String createdBy, String factory) {
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                // Check if this carton was already scanned (rescan)
                boolean isRescan = isCTNExists(conn, req.getCtnSeriNo(), req.getPoNo());

                if (isRescan) {
                    logger.info("Rescan detected for CTN={}, PO={}. Updating old rows...", req.getCtnSeriNo(), req.getPoNo());
                    updateCTNMasterForRescan(conn, req.getCtnSeriNo(), req.getPoNo(), createdBy);
                    updateWHScanForRescan(conn, req.getCtnSeriNo(), req.getPoNo(), createdBy);
                }

                // Insert new rows
                insertCTNMaster(conn, req, createdBy, factory);
                insertScannedItems(conn, req, createdBy, factory);

                conn.commit();
                logger.info("packAndPrint completed for CTN={}, rescan={}", req.getCtnSeriNo(), isRescan);
            } catch (Exception e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException e) {
            logger.error("Error in packAndPrint: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to pack and print: " + e.getMessage(), e);
        }
    }

    // ============================================================
    //  PRINT ONLY — check rescan, update old if needed, then insert new (table 1 only)
    // ============================================================
    public void printOnly(PackAndPrintRequest req, String createdBy, String factory) {
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                boolean isRescan = isCTNExists(conn, req.getCtnSeriNo(), req.getPoNo());

                if (isRescan) {
                    logger.info("Rescan detected for CTN={}, PO={}. Updating old CTNMaster row...", req.getCtnSeriNo(), req.getPoNo());
                    updateCTNMasterForRescan(conn, req.getCtnSeriNo(), req.getPoNo(), createdBy);
                }

                insertCTNMaster(conn, req, createdBy, factory);

                conn.commit();
                logger.info("printOnly completed for CTN={}, rescan={}", req.getCtnSeriNo(), isRescan);
            } catch (Exception e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException e) {
            logger.error("Error in printOnly: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to print: " + e.getMessage(), e);
        }
    }

    // ============================================================
    //  GET scan history for packed carton (by CTNBarCode, Remark1 IS NULL)
    // ============================================================
    public List<Map<String, Object>> getScanHistory(String ctnBarCode, String poNo) {
        String sql = "SELECT GarmentBarcode, ScanedQty FROM dbo.InlineFGsWHScan " +
                "WHERE CTNBarCode = ? AND PONo = ? AND (Remark1 IS NULL OR Remark1 = '')";

        List<Map<String, Object>> result = new ArrayList<>();

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setString(1, ctnBarCode);
            ps.setString(2, poNo);
            ResultSet rs = ps.executeQuery();

            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("GarmentBarcode", rs.getString("GarmentBarcode"));
                row.put("ScanedQty", rs.getInt("ScanedQty"));
                result.add(row);
            }

            logger.info("getScanHistory: found {} rows for CTNBarCode={}", result.size(), ctnBarCode);

        } catch (SQLException e) {
            logger.error("Error getting scan history: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to get scan history: " + e.getMessage(), e);
        }

        return result;
    }

    // ============================================================
    //  GET today's pack history for current user
    // ============================================================
    public List<Map<String, Object>> getTodayHistory(String userName) {
        String sql = "SELECT PONo, CTNBarCode, CTNNo, PLQty, PackedQty, CTNSeriNo, SysCreateDate, FacLine, Comment1, ReScan " +
                "FROM dbo.InlineFGsWHCTNMaster WITH(NOLOCK) " +
                "WHERE CreatedBy = ? AND CAST(SysCreateDate AS DATE) = CAST(GETDATE() AS DATE) AND ShipStatus IS NULL " +
                "ORDER BY SysCreateDate DESC";

        List<Map<String, Object>> result = new ArrayList<>();

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setString(1, userName);
            ResultSet rs = ps.executeQuery();

            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("PONo", rs.getString("PONo"));
                row.put("CTNBarCode", rs.getString("CTNBarCode"));
                row.put("CTNNo", rs.getInt("CTNNo"));
                row.put("PLQty", rs.getInt("PLQty"));
                row.put("PackedQty", rs.getInt("PackedQty"));
                row.put("CTNSeriNo", rs.getString("CTNSeriNo"));
                row.put("SysCreateDate", rs.getTimestamp("SysCreateDate"));
                row.put("FacLine", rs.getString("FacLine"));
                row.put("Comment1", rs.getString("Comment1"));
                row.put("ReScan", rs.getObject("ReScan"));
                result.add(row);
            }

            logger.info("getTodayHistory: found {} rows for user={}", result.size(), userName);

        } catch (SQLException e) {
            logger.error("Error getting today's history: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to get history: " + e.getMessage(), e);
        }

        return result;
    }

    // ============================================================
    //  GET history by factory + optional PO + optional date range
    // ============================================================
    public List<Map<String, Object>> getHistoryByFactory(String factory, String poNo, String fromDate, String toDate) {
        StringBuilder sql = new StringBuilder(
                "SELECT PONo, CTNBarCode, CTNNo, PLQty, PackedQty, CTNSeriNo, " +
                "SysCreateDate, FacLine, Comment1, ReScan, CreatedBy " +
                "FROM dbo.InlineFGsWHCTNMaster " +
                "WHERE Factory = ? AND ReScan IS NULL ");

        List<Object> params = new ArrayList<>();
        params.add(factory);

        if (poNo != null && !poNo.isEmpty()) {
            sql.append("AND PONo = ? ");
            params.add(poNo);
        }
        if (fromDate != null && !fromDate.isEmpty()) {
            sql.append("AND SysCreateDate >= ? ");
            params.add(fromDate + " 00:00:00");
        }
        if (toDate != null && !toDate.isEmpty()) {
            sql.append("AND SysCreateDate <= ? ");
            params.add(toDate + " 23:59:59");
        }
        sql.append("ORDER BY SysCreateDate DESC");

        List<Map<String, Object>> result = new ArrayList<>();

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {

            for (int i = 0; i < params.size(); i++) {
                ps.setString(i + 1, params.get(i).toString());
            }
            ResultSet rs = ps.executeQuery();

            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("PONo", rs.getString("PONo"));
                row.put("CTNBarCode", rs.getString("CTNBarCode"));
                row.put("CTNNo", rs.getInt("CTNNo"));
                row.put("PLQty", rs.getInt("PLQty"));
                row.put("PackedQty", rs.getInt("PackedQty"));
                row.put("CTNSeriNo", rs.getString("CTNSeriNo"));
                row.put("SysCreateDate", rs.getTimestamp("SysCreateDate"));
                row.put("FacLine", rs.getString("FacLine"));
                row.put("Comment1", rs.getString("Comment1"));
                row.put("ReScan", rs.getObject("ReScan"));
                row.put("CreatedBy", rs.getString("CreatedBy"));
                result.add(row);
            }

            logger.info("getHistoryByFactory: found {} rows for factory={}, po={}, from={}, to={}",
                    result.size(), factory, poNo, fromDate, toDate);

        } catch (SQLException e) {
            logger.error("Error getting history by factory: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to get history: " + e.getMessage(), e);
        }

        return result;
    }

    /** Get distinct FacLine values from cpdtlsdays (last 40 days) */
    public List<String> getDistinctFacLines() {
        String sql = "SELECT DISTINCT FacLine FROM cpdtlsdays WITH(NOLOCK) " +
                     "WHERE ProDate > DATEADD(DAY, -40, GETDATE()) AND FacLine != '' ORDER BY FacLine";
        List<String> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(rs.getString("FacLine"));
            }
        } catch (SQLException e) {
            logger.error("Error getting distinct FacLines: {}", e.getMessage(), e);
        }
        return result;
    }

    /**
     * Look up carton info by CTNSeriNo (parsed from barcode on FE side).
     * Optimized: CTNSeriNo passed directly as param, no substring in SQL.
     */
    public Map<String, Object> getCartonInfo(String ctnSeriNo) {
        String sql =
            "SELECT a.PONo, a.CTNNo, a.PackedQty, a.CTNSeriNo, " +
            "  ISNULL(b.CTNSeriNo, 'New') AS PackStt " +
            "FROM ( " +
            "  SELECT PONo, CTNNo, SUM(PackedQty) AS PackedQty, CTNSeriNo " +
            "  FROM InlineFGsWHPkList WITH(NOLOCK) " +
            "  WHERE CTNSeriNo = ? " +
            "  GROUP BY PONo, CTNNo, CTNSeriNo " +
            ") a " +
            "LEFT JOIN dbo.InlineFGsWHCTNMaster b WITH(NOLOCK) " +
            "  ON a.PONo = b.PONo AND a.CTNSeriNo = b.CTNSeriNo AND b.ShipStatus IS NULL";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, ctnSeriNo);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) {
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("found", true);
                result.put("poNo", rs.getString("PONo"));
                result.put("ctnNo", rs.getInt("CTNNo"));
                result.put("packedQty", rs.getInt("PackedQty"));
                result.put("ctnSeriNo", rs.getString("CTNSeriNo"));
                result.put("packStt", rs.getString("PackStt"));
                logger.info("Carton info found: CTNSeriNo={}, PONo={}, CTNNo={}", ctnSeriNo, result.get("poNo"), result.get("ctnNo"));
                return result;
            }
            logger.info("Carton not found: CTNSeriNo={}", ctnSeriNo);
            return null;
        } catch (SQLException e) {
            logger.error("Error getting carton info: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to get carton info: " + e.getMessage(), e);
        }
    }
}
