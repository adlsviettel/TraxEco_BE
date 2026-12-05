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
    @org.springframework.beans.factory.annotation.Autowired
    private com.trax.eco.service.FgsAuditTracker auditTracker;

    private static final Logger logger = LoggerFactory.getLogger(PackAndPrintService.class);

    @Autowired
    private DataSource dataSource;

    private boolean isCTNExists(Connection conn, String ctnSeriNo, String poNo) throws SQLException {
        String sql = "EXEC sp_FGS_CheckCTNExists ?, ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, ctnSeriNo);
            ps.setString(2, poNo);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) {
                return rs.getInt("ExistsCount") > 0;
            }
        }
        return false;
    }

    private void updateCTNMasterForRescan(Connection conn, String ctnSeriNo, String poNo, String userName) throws SQLException {
        String sql = "EXEC sp_FGS_UpdateCTNMasterForRescan ?, ?, ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, ctnSeriNo);
            ps.setString(2, poNo);
            ps.setString(3, userName);
            int rows = ps.executeUpdate();
            logger.info("Updated {} old row(s) in CTNMaster for rescan: CTN={}, PO={}", rows, ctnSeriNo, poNo);
        }
    }

    private void updateWHScanForRescan(Connection conn, String ctnSeriNo, String poNo, String userName) throws SQLException {
        String sql = "EXEC sp_FGS_UpdateWHScanForRescan ?, ?, ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, ctnSeriNo);
            ps.setString(2, poNo);
            ps.setString(3, userName);
            int rows = ps.executeUpdate();
            logger.info("Updated {} old row(s) in WHScan for rescan: CTN={}, PO={}", rows, ctnSeriNo, poNo);
        }
    }

    private void insertCTNMaster(Connection conn, PackAndPrintRequest req, String createdBy, String factory) throws SQLException {
        String sql = "EXEC sp_FGS_InsertCTNMaster ?, ?, ?, ?, ?, ?, ?, ?, ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, req.getPoNo());
            ps.setString(2, req.getCtnBarCode());
            ps.setInt(3, req.getCtnNo());
            ps.setInt(4, req.getPackedQty());
            ps.setInt(5, req.getPackedQty());
            ps.setString(6, req.getFacLine() != null ? req.getFacLine() : "F1A00");
            ps.setString(7, createdBy);
            ps.setString(8, factory);
            ps.setString(9, req.getCtnSeriNo());
            int rows = ps.executeUpdate();
            logger.info("Inserted {} row(s) into CTNMaster for PO={}, CTN={}", rows, req.getPoNo(), req.getCtnNo());
        }
    }

    private void insertScannedItems(Connection conn, PackAndPrintRequest req, String createdBy, String factory) throws SQLException {
        String sql = "EXEC sp_FGS_InsertScannedItem ?, ?, ?, ?, ?, ?, ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            if (req.getScannedItems() != null) {
                for (PackAndPrintRequest.ScannedItem item : req.getScannedItems()) {
                    ps.setString(1, req.getCtnBarCode());
                    ps.setString(2, item.getGarmentBarcode());
                    ps.setString(3, req.getPoNo());
                    ps.setInt(4, item.getQty());
                    ps.setString(5, createdBy);
                    ps.setString(6, factory);
                    ps.setString(7, req.getCtnSeriNo());
                    ps.addBatch();
                }
                int[] results = ps.executeBatch();
                logger.info("Inserted {} row(s) into WHScan for PO={}, CTN={}", results.length, req.getPoNo(), req.getCtnNo());
            }
        }
    }

    public void packAndPrint(PackAndPrintRequest req, String createdBy, String factory) {
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                boolean isRescan = isCTNExists(conn, req.getCtnSeriNo(), req.getPoNo());

                if (isRescan) {
                    logger.info("Rescan detected for CTN={}, PO={}. Updating old rows...", req.getCtnSeriNo(), req.getPoNo());
                    updateCTNMasterForRescan(conn, req.getCtnSeriNo(), req.getPoNo(), createdBy);
                    updateWHScanForRescan(conn, req.getCtnSeriNo(), req.getPoNo(), createdBy);
                }

                insertCTNMaster(conn, req, createdBy, factory);
                insertScannedItems(conn, req, createdBy, factory);

                conn.commit();
                logger.info("packAndPrint completed for CTN={}, rescan={}", req.getCtnSeriNo(), isRescan);
                auditTracker.log(createdBy, "PACK", String.format("%s thùng PO=%s, CTN=%d, Barcode=%s, Qty=%d, Fac=%s", isRescan ? "Quét lại (ReScan)" : "Đóng gói", req.getPoNo(), req.getCtnNo(), req.getCtnBarCode(), req.getPackedQty(), factory));
            } catch (Exception e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException e) {
            logger.error("Error in packAndPrint: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to pack and print: " + e.getMessage(), e);
        }
    }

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
                auditTracker.log(createdBy, "PACK", String.format("In nhãn thùng PO=%s, CTN=%d, Barcode=%s, Qty=%d, Fac=%s", req.getPoNo(), req.getCtnNo(), req.getCtnBarCode(), req.getPackedQty(), factory));
            } catch (Exception e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException e) {
            logger.error("Error in printOnly: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to print: " + e.getMessage(), e);
        }
    }

    public List<Map<String, Object>> getScanHistory(String ctnBarCode, String poNo) {
        String sql = "EXEC sp_FGS_GetScanHistoryByPO ?, ?";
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

    public List<Map<String, Object>> getTodayHistory(String userName) {
        String sql = "EXEC sp_FGS_GetTodayHistory ?";
        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, userName);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("PONo", rs.getString("PONo"));
                row.put("OrderNo", rs.getString("OrderNo"));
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

    public List<Map<String, Object>> getHistoryByFactory(String factory, String poNo, String fromDate, String toDate) {
        String sql = "EXEC sp_FGS_GetHistoryByFactory ?, ?, ?, ?";
        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, factory);
            if (poNo != null && !poNo.isEmpty()) { ps.setString(2, poNo); } else { ps.setNull(2, Types.NVARCHAR); }
            if (fromDate != null && !fromDate.isEmpty()) { ps.setString(3, fromDate + " 00:00:00"); } else { ps.setNull(3, Types.NVARCHAR); }
            if (toDate != null && !toDate.isEmpty()) { ps.setString(4, toDate + " 23:59:59"); } else { ps.setNull(4, Types.NVARCHAR); }
            
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("PONo", rs.getString("PONo"));
                row.put("OrderNo", rs.getString("OrderNo"));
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
            logger.info("getHistoryByFactory: found {} rows for factory={}, po={}, from={}, to={}", result.size(), factory, poNo, fromDate, toDate);
        } catch (SQLException e) {
            logger.error("Error getting history by factory: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to get history: " + e.getMessage(), e);
        }
        return result;
    }

    public List<String> getDistinctFacLines() {
        String sql = "EXEC sp_FGS_GetDistinctFacLines";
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

    public Map<String, Object> getCartonInfo(String ctnSeriNo) {
        String sql = "EXEC sp_FGS_GetCartonInfo ?";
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
