package com.trax.eco.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.*;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class InswErpService {

    private static final Logger logger = LoggerFactory.getLogger(InswErpService.class);

    @Autowired
    private DataSource dataSource;

    /**
     * Get Stock Opname & Adjustment records from AXDB [192.168.70.115_tsiiplan] via 5:00 AM Cutoff
     * Tries executing Stored Procedure SP_INSW_GetErpData first, with fallback to direct OPENQUERY.
     */
    public List<Map<String, Object>> getStockOpnameData(String category, String fromDate, String toDate) {
        return getStockOpnameData(category, fromDate, toDate, null, null);
    }

    public List<Map<String, Object>> getStockOpnameData(String category, String fromDate, String toDate, String poNumbers, String itemCodes) {
        boolean hasSpecificFilter = (poNumbers != null && !poNumbers.trim().isEmpty()) || (itemCodes != null && !itemCodes.trim().isEmpty());
        String today = LocalDate.now().toString();
        if (!hasSpecificFilter) {
            if ((fromDate == null || fromDate.trim().isEmpty()) && (toDate == null || toDate.trim().isEmpty())) {
                fromDate = today;
                toDate = today;
            } else if (fromDate == null || fromDate.trim().isEmpty()) {
                fromDate = toDate;
            } else if (toDate == null || toDate.trim().isEmpty()) {
                toDate = fromDate;
            }
            fromDate = fromDate.trim();
            toDate = toDate.trim();
            try {
                LocalDate.parse(fromDate);
            } catch (Exception e) {
                fromDate = today;
            }
            try {
                LocalDate.parse(toDate);
            } catch (Exception e) {
                toDate = fromDate;
            }
            if (fromDate.compareTo(toDate) > 0) {
                String temp = fromDate;
                fromDate = toDate;
                toDate = temp;
            }
        }
        if (category == null || category.trim().isEmpty()) {
            category = "wip";
        }

        // 1. Try calling Stored Procedure dbo.SP_INSW_GetErpData (supports dates, poNumbers, and itemCodes)
        try (Connection conn = dataSource.getConnection();
             CallableStatement cstmt = conn.prepareCall("{call dbo.SP_INSW_GetErpData(?, ?, ?, ?, ?)}")) {
            cstmt.setString(1, category);
            cstmt.setString(2, (fromDate != null && !fromDate.trim().isEmpty()) ? fromDate.trim() : null);
            cstmt.setString(3, (toDate != null && !toDate.trim().isEmpty()) ? toDate.trim() : null);
            cstmt.setString(4, (poNumbers != null && !poNumbers.trim().isEmpty()) ? poNumbers.trim() : null);
            cstmt.setString(5, (itemCodes != null && !itemCodes.trim().isEmpty()) ? itemCodes.trim() : null);
            try (ResultSet rs = cstmt.executeQuery()) {
                List<Map<String, Object>> result = parseResultSet(rs);
                if (result != null) {
                    if (!result.isEmpty()) {
                        enrichWithImExDescriptions(conn, result);
                    }
                    logger.info("Successfully fetched {} ERP records via Stored Procedure dbo.SP_INSW_GetErpData for category={}", result.size(), category);
                    return result;
                }
            }
        } catch (SQLException e) {
            logger.warn("Stored Procedure dbo.SP_INSW_GetErpData failed: {}. Falling back to direct OPENQUERY.", e.getMessage());
        }

        // 2. Direct OPENQUERY fallback using dynamically resolved linked server
        if (fromDate == null || fromDate.trim().isEmpty() || toDate == null || toDate.trim().isEmpty()) {
            return new ArrayList<>();
        }

        String categoryFilter = buildCategoryFilter(category);
        String fromStr = LocalDate.parse(fromDate).minusDays(1).toString() + " 22:00:00";
        String toStr = toDate + " 22:00:00";
        String linkedServer = resolveLinkedServer();

        String openQuerySql = String.format(
            "SELECT " +
            "    oq.nomorDokKegiatan, " +
            "    oq.thoiGianThucTe, " +
            "    oq.ngayBaoCaoCutoff5AM, " +
            "    oq.loaiGiaoDichAX, " +
            "    oq.batchNumber, " +
            "    dbo.fn_IT_GetItemCodeWithSuffix(oq.rawItemId, oq.configId, 'I') AS kdBarang, " +
            "    oq.namaBarang, " +
            "    oq.uraianBarang, " +
            "    oq.hsCode, " +
            "    oq.jumlah, " +
            "    oq.kdSatuan, " +
            "    oq.nilai, " +
            "    oq.kho " +
            "FROM OPENQUERY(" + linkedServer + ", '" +
            "    SELECT " +
            "        o.REFERENCEID                                       AS nomorDokKegiatan, " +
            "        CONVERT(VARCHAR(19), DATEADD(hour, 7, t.MODIFIEDDATETIME), 120) AS thoiGianThucTe, " +
            "        CONVERT(VARCHAR(10), DATEADD(hour, 2, t.MODIFIEDDATETIME), 120) AS ngayBaoCaoCutoff5AM, " +
            "        CASE o.REFERENCECATEGORY " +
            "            WHEN 0 THEN ''Sales Issue (Sales Order)'' " +
            "            WHEN 2 THEN ''Production Receipt (Finished Goods)'' " +
            "            WHEN 3 THEN ''Purchase Receipt (Purchase Order)'' " +
            "            WHEN 4 THEN ''Inventory Adjustment (Movement)'' " +
            "            WHEN 6 THEN ''Scrap / Count (Loss & Profit)'' " +
            "            WHEN 7 THEN ''Transfer Order (Transit)'' " +
            "            WHEN 8 THEN ''Production Material Issue (WIP)'' " +
            "            ELSE CAST(o.REFERENCECATEGORY AS VARCHAR(10)) " +
            "        END                                                 AS loaiGiaoDichAX, " +
            "        ISNULL(d.INVENTBATCHID, '''''')                     AS batchNumber, " +
            "        t.ITEMID                                            AS rawItemId, " +
            "        d.CONFIGID                                          AS configId, " +
            "        COALESCE(NULLIF(i.NAMEALIAS, ''''), NULLIF(tr.NAME, ''''), t.ITEMID) AS namaBarang, " +
            "        COALESCE(NULLIF(tr.NAME, ''''), NULLIF(tr.DESCRIPTION, ''''), NULLIF(i.NAMEALIAS, ''''), t.ITEMID) AS uraianBarang, " +
            "        i.ECCITEMCUSTOMCODE                                 AS hsCode, " +
            "        ABS(t.QTY)                                          AS jumlah, " +
            "        COALESCE(NULLIF(m.UNITID, ''''), NULLIF(i.ECCITEMCUSTOMUNITID, ''''), ''PCS'') AS kdSatuan, " +
            "        ISNULL(t.COSTAMOUNTPOSTED, t.COSTAMOUNTPHYSICAL)    AS nilai, " +
            "        d.INVENTLOCATIONID                                  AS kho " +
            "    FROM AXDB.dbo.INVENTTRANS t WITH (NOLOCK) " +
            "    INNER JOIN AXDB.dbo.INVENTTRANSORIGIN o WITH (NOLOCK) ON t.INVENTTRANSORIGIN = o.RECID AND t.DATAAREAID = o.DATAAREAID " +
            "    LEFT JOIN AXDB.dbo.PRODTABLE pt WITH (NOLOCK)         ON pt.PRODID = o.REFERENCEID AND pt.DATAAREAID = o.DATAAREAID " +
            "    LEFT JOIN AXDB.dbo.INVENTTABLE i WITH (NOLOCK)         ON t.ITEMID = i.ITEMID AND t.DATAAREAID = i.DATAAREAID " +
            "    LEFT JOIN AXDB.dbo.ECORESPRODUCTTRANSLATION tr WITH (NOLOCK) ON tr.PRODUCT = i.PRODUCT AND tr.LANGUAGEID = ''en-US'' " +
            "    LEFT JOIN AXDB.dbo.INVENTTABLEMODULE m WITH (NOLOCK)   ON m.ITEMID = i.ITEMID AND m.DATAAREAID = i.DATAAREAID AND m.MODULETYPE = 0 " +
            "    LEFT JOIN AXDB.dbo.INVENTDIM d WITH (NOLOCK)           ON t.INVENTDIMID = d.INVENTDIMID AND t.DATAAREAID = d.DATAAREAID " +
            "    WHERE t.DATAAREAID = ''tsi'' " +
            "      AND t.MODIFIEDDATETIME >= ''%s'' " +
            "      AND t.MODIFIEDDATETIME <  ''%s'' " +
            "      %s " +
            "    ORDER BY t.MODIFIEDDATETIME DESC " +
            "') oq", fromStr, toStr, categoryFilter
        );

        return executeQuery(openQuerySql);
    }

    public List<Map<String, Object>> getStockOpnameData(String category, String targetDateStr) {
        return getStockOpnameData(category, targetDateStr, targetDateStr);
    }

    /**
     * Get Inventory Adjustment records (AXDB Reference Category 4 Movement Journal)
     */
    public List<Map<String, Object>> getAdjustmentData(String fromDate, String toDate) {
        return getAdjustmentData(fromDate, toDate, null, null);
    }

    public List<Map<String, Object>> getAdjustmentData(String fromDate, String toDate, String poNumbers, String itemCodes) {
        return getStockOpnameData("adjustment", fromDate, toDate, poNumbers, itemCodes);
    }

    public List<Map<String, Object>> getAdjustmentData(String targetDateStr) {
        return getAdjustmentData(targetDateStr, targetDateStr);
    }

    private String buildCategoryFilter(String category) {
        if (category == null) return "";
        switch (category.toLowerCase()) {
            case "wip":
                return "AND o.REFERENCECATEGORY = 8 AND t.STATUSISSUE IN (1, 2) AND pt.PRODSTATUS = 4";
            case "finished":
                return "AND o.REFERENCECATEGORY = 2 AND t.STATUSRECEIPT IN (1, 2)";
            case "scrap":
                return "AND (o.REFERENCECATEGORY = 6 OR d.INVENTLOCATIONID LIKE ''%SCRAP%'')";
            case "adjustment":
                return "AND o.REFERENCECATEGORY = 4";
            case "auxiliary":
                return "AND o.REFERENCECATEGORY = 3 AND t.STATUSRECEIPT IN (1, 2)";
            case "machinery":
                return "AND (i.ITEMID LIKE ''ZFA%'')";
            default:
                return "";
        }
    }

    private List<Map<String, Object>> parseResultSet(ResultSet rs) throws SQLException {
        List<Map<String, Object>> result = new ArrayList<>();
        int idx = 1;
        while (rs.next()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", "erp-" + (idx++));
            row.put("nomorDokKegiatan", rs.getString("nomorDokKegiatan") != null ? rs.getString("nomorDokKegiatan") : "DOC-" + idx);
            row.put("tanggalKegiatan", rs.getString("ngayBaoCaoCutoff5AM"));
            row.put("thoiGianThucTe", rs.getString("thoiGianThucTe"));
            row.put("ngayBaoCaoCutoff5AM", rs.getString("ngayBaoCaoCutoff5AM"));
            row.put("loaiGiaoDichAX", rs.getString("loaiGiaoDichAX"));
            String batchNumber = null;
            try {
                batchNumber = rs.getString("batchNumber");
            } catch (SQLException ignored) {}
            row.put("batchNumber", batchNumber != null ? batchNumber.trim() : "");
            row.put("poNumber", batchNumber != null ? batchNumber.trim() : "");

            String customsDocNo = null;
            try {
                customsDocNo = rs.getString("customsDocNo");
            } catch (SQLException ignored) {}
            row.put("customsDocNo", customsDocNo != null ? customsDocNo.trim() : "");
            row.put("declarationNo", customsDocNo != null ? customsDocNo.trim() : "");

            String customsDocType = null;
            try {
                customsDocType = rs.getString("customsDocType");
            } catch (SQLException ignored) {}
            row.put("customsDocType", customsDocType != null ? customsDocType.trim() : "");

            String packingSlipId = null;
            try {
                packingSlipId = rs.getString("packingSlipId");
            } catch (SQLException ignored) {}
            row.put("packingSlipId", packingSlipId != null ? packingSlipId.trim() : "");

            String kdBarang = rs.getString("kdBarang");
            row.put("kdBarang", kdBarang);

            // Point 4: Goods Name (English / Bahasa short name)
            String namaBarang = null;
            try {
                namaBarang = rs.getString("namaBarang");
            } catch (SQLException ignored) {}
            if (namaBarang == null || namaBarang.isBlank()) {
                namaBarang = rs.getString("uraianBarang");
            }
            row.put("namaBarang", namaBarang != null ? namaBarang : kdBarang);

            String desc = rs.getString("uraianBarang") != null ? rs.getString("uraianBarang") : kdBarang;
            row.put("uraianBarang", desc);
            row.put("keterangan", desc);
            row.put("imExDocDescription", desc);
            row.put("descriptionSource", "ERP_ENGLISH");

            row.put("hsCode", rs.getString("hsCode"));
            row.put("jumlah", rs.getDouble("jumlah"));
            row.put("kdSatuan", rs.getString("kdSatuan") != null ? rs.getString("kdSatuan") : "PCS");
            row.put("nilai", rs.getDouble("nilai"));
            row.put("kho", rs.getString("kho") != null ? rs.getString("kho") : "WH-DEFAULT");
            row.put("statusPush", "idle");
            result.add(row);
        }
        return result;
    }

    /**
     * Point 4 (Bea Cukai Stocktaking): Enrich item description taking data from Im/Ex documents (INSW_DocumentItems).
     * If matched with imported customs declaration (BC 2.3, BC 4.0, PPKEK, BC 2.5), priority is given to the Im/Ex description.
     */
    private void enrichWithImExDescriptions(Connection conn, List<Map<String, Object>> list) {
        if (list == null || list.isEmpty() || conn == null) return;
        Set<String> itemCodes = new HashSet<>();
        for (Map<String, Object> row : list) {
            String code = (String) row.get("kdBarang");
            if (code != null && !code.isBlank()) itemCodes.add(code.trim());
        }
        if (itemCodes.isEmpty()) return;

        Map<String, String> docMap = new HashMap<>();
        List<String> codeList = new ArrayList<>(itemCodes);
        int chunkSize = 500;
        for (int i = 0; i < codeList.size(); i += chunkSize) {
            List<String> chunk = codeList.subList(i, Math.min(codeList.size(), i + chunkSize));
            String placeholders = String.join(",", Collections.nCopies(chunk.size(), "?"));
            String sql = "SELECT KodeBarang, MAX(UraianBarang) FROM dbo.INSW_DocumentItems WITH (NOLOCK) " +
                    "WHERE KodeBarang IN (" + placeholders + ") AND UraianBarang IS NOT NULL AND LTRIM(RTRIM(UraianBarang)) <> '' " +
                    "GROUP BY KodeBarang";
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                for (int j = 0; j < chunk.size(); j++) {
                    stmt.setString(j + 1, chunk.get(j));
                }
                try (ResultSet rs = stmt.executeQuery()) {
                    while (rs.next()) {
                        String k = rs.getString(1);
                        String v = rs.getString(2);
                        if (k != null && v != null && !v.isBlank()) {
                            docMap.put(k.trim(), v.trim());
                        }
                    }
                }
            } catch (SQLException e) {
                logger.warn("Could not enrich Stocktaking descriptions with INSW_DocumentItems: {}", e.getMessage());
            }
        }

        for (Map<String, Object> row : list) {
            String code = (String) row.get("kdBarang");
            if (code != null && docMap.containsKey(code.trim())) {
                String docDesc = docMap.get(code.trim());
                row.put("uraianBarang", docDesc);
                row.put("keterangan", docDesc);
                row.put("imExDocDescription", docDesc);
                row.put("descriptionSource", "IM_EX_DOC");
            }
        }
    }

    private List<Map<String, Object>> executeQuery(String sql) {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {
            List<Map<String, Object>> result = parseResultSet(rs);
            enrichWithImExDescriptions(conn, result);
            return result;
        } catch (SQLException e) {
            logger.error("Error executing AXDB ERP query: {}", e.getMessage(), e);
        }
        return new ArrayList<>();
    }

    /**
     * Get ERP User Access Logs (SYSUSERLOG + USERINFO) from AXDB
     */
    public List<Map<String, Object>> getErpUserAccessLogs(String fromDate, String toDate, int limit) {
        if (limit <= 0) limit = 100;
        if (limit > 500) limit = 500;

        String linkedServer = resolveLinkedServer();
        List<String> conditions = new ArrayList<>();
        if (fromDate != null && !fromDate.trim().isEmpty()) {
            conditions.add("l.CREATEDDATETIME >= DATEADD(hour, -7, ''" + fromDate.trim() + " 00:00:00'')");
        }
        if (toDate != null && !toDate.trim().isEmpty()) {
            conditions.add("l.CREATEDDATETIME <= DATEADD(hour, -7, ''" + toDate.trim() + " 23:59:59'')");
        }
        String dateFilter = conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions) + " ";

        String sql = "SELECT * FROM OPENQUERY(" + linkedServer + ", '" +
            "SELECT TOP " + limit + " " +
            "    l.RECID AS sessionRecId, " +
            "    l.USERID AS userId, " +
            "    ISNULL(u.NAME, l.USERID) AS userName, " +
            "    ISNULL(u.COMPANY, ''TSI'') AS company, " +
            "    l.COMPUTERNAME AS workstation, " +
            "    CONVERT(VARCHAR(19), DATEADD(hour, 7, l.CREATEDDATETIME), 120) AS loginTime, " +
            "    CASE " +
            "        WHEN l.LOGOUTDATETIME > ''1901-01-01'' THEN CONVERT(VARCHAR(19), DATEADD(hour, 7, l.LOGOUTDATETIME), 120) " +
            "        ELSE ''Active'' " +
            "    END AS logoutTime, " +
            "    CASE WHEN l.ALIVE = 1 THEN ''ONLINE'' ELSE ''OFFLINE'' END AS status, " +
            "    l.SESSIONID AS sessionId " +
            "FROM AXDB.dbo.SYSUSERLOG l WITH (NOLOCK) " +
            "LEFT JOIN AXDB.dbo.USERINFO u WITH (NOLOCK) ON l.USERID = u.ID " +
            dateFilter +
            "ORDER BY l.CREATEDDATETIME DESC" +
            "')";

        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("sessionRecId", rs.getLong("sessionRecId"));
                row.put("userId", rs.getString("userId"));
                row.put("userName", rs.getString("userName"));
                row.put("company", rs.getString("company"));
                row.put("workstation", rs.getString("workstation"));
                row.put("loginTime", rs.getString("loginTime"));
                row.put("logoutTime", rs.getString("logoutTime"));
                row.put("status", rs.getString("status"));
                row.put("sessionId", rs.getString("sessionId"));
                result.add(row);
            }
        } catch (SQLException e) {
            logger.error("Error fetching ERP User Access Logs: {}", e.getMessage(), e);
        }
        return result;
    }

    public List<Map<String, Object>> getErpUserAccessLogs(String targetDate, int limit) {
        return getErpUserAccessLogs(targetDate, targetDate, limit);
    }

    /**
     * Get ERP Inventory Transaction Audit Logs (INVENTTRANS & INVENTTRANSORIGIN) from AXDB
     * Complies with Customs (Bea Cukai) audit requirements:
     * Document No (Nomor Dokumen Kegiatan), Transaction Type (Jenis Transaksi),
     * Item Code (Kode Barang), Item Description (Uraian Barang), Quantity (Jumlah),
     * UOM (Satuan), Warehouse (Gudang), User ID / Name (ID Pengguna), Timestamp (Waktu Transaksi), Status.
     */
    public List<Map<String, Object>> getErpTransactionAuditLogs(String fromDate, String toDate, int limit) {
        if (limit <= 0) limit = 200;
        if (limit > 1000) limit = 1000;

        String linkedServer = resolveLinkedServer();
        List<String> conditions = new ArrayList<>();
        conditions.add("t.DATAAREAID = ''tsi''");
        if (fromDate != null && !fromDate.trim().isEmpty()) {
            conditions.add("t.MODIFIEDDATETIME >= DATEADD(hour, -7, ''" + fromDate.trim() + " 00:00:00'')");
        }
        if (toDate != null && !toDate.trim().isEmpty()) {
            conditions.add("t.MODIFIEDDATETIME <= DATEADD(hour, -7, ''" + toDate.trim() + " 23:59:59'')");
        }
        String whereClause = " WHERE " + String.join(" AND ", conditions) + " ";

        String sql = "SELECT * FROM OPENQUERY(" + linkedServer + ", '" +
            "SELECT TOP " + limit + " " +
            "    t.RECID AS transRecId, " +
            "    o.REFERENCEID AS docNo, " +
            "    CASE o.REFERENCECATEGORY " +
            "        WHEN 3 THEN ''Purchase Order (PO)'' " +
            "        WHEN 8 THEN ''Production Order (Batch)'' " +
            "        WHEN 2 THEN ''Production RAF (FG)'' " +
            "        WHEN 0 THEN ''Sales Order (SO)'' " +
            "        WHEN 4 THEN ''Inventory Movement'' " +
            "        WHEN 6 THEN ''Scrap / Count (LossProfit)'' " +
            "        WHEN 7 THEN ''Transfer Order'' " +
            "        ELSE ''Inventory Movement'' " +
            "    END AS docCategory, " +
            "    CASE " +
            "        WHEN t.QTY >= 0 THEN ''IN'' " +
            "        ELSE ''OUT'' " +
            "    END AS direction, " +
            "    CASE o.REFERENCECATEGORY " +
            "        WHEN 3 THEN ''Purchase Receipt (PO)'' " +
            "        WHEN 8 THEN ''Production Material Issue (WIP)'' " +
            "        WHEN 2 THEN ''Production Receipt (FG)'' " +
            "        WHEN 0 THEN ''Sales Order Issue'' " +
            "        WHEN 4 THEN ''Inventory Adjustment (Movement)'' " +
            "        WHEN 6 THEN ''Scrap / Count (Loss & Profit)'' " +
            "        WHEN 7 THEN ''Transfer Order (Transit)'' " +
            "        ELSE ''Inventory Movement'' " +
            "    END AS transType, " +
            "    t.ITEMID AS itemCode, " +
            "    COALESCE(NULLIF(tr.NAME, ''''), NULLIF(i.NAMEALIAS, ''''), t.ITEMID) AS itemName, " +
            "    t.QTY AS rawQty, " +
            "    ABS(t.QTY) AS qty, " +
            "    COALESCE(NULLIF(m.UNITID, ''''), ''PCS'') AS uom, " +
            "    ISNULL(d.INVENTLOCATIONID, ''WH-DEFAULT'') AS warehouse, " +
            "    COALESCE(NULLIF(pt.CREATEDBY, ''''), NULLIF(ij.POSTEDUSERID, ''''), NULLIF(st.CREATEDBY, ''''), NULLIF(pu.CREATEDBY, ''''), ''ERP_USER'') AS userId, " +
            "    COALESCE(NULLIF(u.NAME, ''''), NULLIF(pt.CREATEDBY, ''''), NULLIF(ij.POSTEDUSERID, ''''), ''ERP Operator'') AS userName, " +
            "    CONVERT(VARCHAR(19), DATEADD(hour, 7, t.MODIFIEDDATETIME), 120) AS transTime, " +
            "    CASE " +
            "        WHEN t.STATUSISSUE IN (2, 5) OR t.STATUSRECEIPT IN (2, 3) THEN ''COMPLETED'' " +
            "        ELSE ''POSTED'' " +
            "    END AS status " +
            "FROM AXDB.dbo.INVENTTRANS t WITH (NOLOCK) " +
            "INNER JOIN AXDB.dbo.INVENTTRANSORIGIN o WITH (NOLOCK) ON t.INVENTTRANSORIGIN = o.RECID AND t.DATAAREAID = o.DATAAREAID " +
            "LEFT JOIN AXDB.dbo.INVENTDIM d WITH (NOLOCK) ON t.INVENTDIMID = d.INVENTDIMID AND t.DATAAREAID = d.DATAAREAID " +
            "LEFT JOIN AXDB.dbo.INVENTTABLE i WITH (NOLOCK) ON t.ITEMID = i.ITEMID AND t.DATAAREAID = i.DATAAREAID " +
            "LEFT JOIN AXDB.dbo.ECORESPRODUCTTRANSLATION tr WITH (NOLOCK) ON tr.PRODUCT = i.PRODUCT AND tr.LANGUAGEID = ''en-US'' " +
            "LEFT JOIN AXDB.dbo.INVENTTABLEMODULE m WITH (NOLOCK) ON m.ITEMID = i.ITEMID AND m.DATAAREAID = i.DATAAREAID AND m.MODULETYPE = 0 " +
            "LEFT JOIN AXDB.dbo.PRODTABLE pt WITH (NOLOCK) ON pt.PRODID = o.REFERENCEID AND pt.DATAAREAID = o.DATAAREAID " +
            "LEFT JOIN AXDB.dbo.INVENTJOURNALTABLE ij WITH (NOLOCK) ON ij.JOURNALID = o.REFERENCEID AND ij.DATAAREAID = o.DATAAREAID " +
            "LEFT JOIN AXDB.dbo.SALESTABLE st WITH (NOLOCK) ON st.SALESID = o.REFERENCEID AND st.DATAAREAID = o.DATAAREAID " +
            "LEFT JOIN AXDB.dbo.PURCHTABLE pu WITH (NOLOCK) ON pu.PURCHID = o.REFERENCEID AND pu.DATAAREAID = o.DATAAREAID " +
            "LEFT JOIN AXDB.dbo.USERINFO u WITH (NOLOCK) ON u.ID = COALESCE(NULLIF(pt.CREATEDBY, ''''), NULLIF(ij.POSTEDUSERID, ''''), NULLIF(st.CREATEDBY, ''''), NULLIF(pu.CREATEDBY, '''')) " +
            whereClause +
            "ORDER BY t.MODIFIEDDATETIME DESC" +
            "')";

        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("transRecId", rs.getLong("transRecId"));
                row.put("docNo", rs.getString("docNo"));
                row.put("docCategory", rs.getString("docCategory"));
                row.put("direction", rs.getString("direction"));
                row.put("transType", rs.getString("transType"));
                row.put("itemCode", rs.getString("itemCode"));
                row.put("itemName", rs.getString("itemName"));
                row.put("rawQty", rs.getBigDecimal("rawQty"));
                row.put("qty", rs.getBigDecimal("qty"));
                row.put("uom", rs.getString("uom"));
                row.put("warehouse", rs.getString("warehouse"));
                row.put("userId", rs.getString("userId"));
                row.put("userName", rs.getString("userName"));
                row.put("transTime", rs.getString("transTime"));
                row.put("status", rs.getString("status"));
                row.put("description", rs.getString("itemName"));
                result.add(row);
            }
        } catch (SQLException e) {
            logger.error("Error fetching ERP Transaction Audit Logs: {}", e.getMessage(), e);
        }
        return result;
    }

    public List<Map<String, Object>> getErpTransactionAuditLogs(String targetDate, int limit) {
        return getErpTransactionAuditLogs(targetDate, targetDate, limit);
    }

    /**
     * Point 3 & 6: Goods Receipt Logs (Pemasukan / VENDPACKINGSLIP)
     * Maps to K.Mayz Excel format "Receipt(Import)":
     * receiptNo (PackingSlipId), deliveryDate, supplierCode (OrderAccount), supplierName (DeliveryName),
     * customsDeclareNo (ECCPurchDeclareNo), itemCode (ItemId), itemName (Name), uom (PurchUnit), qty, warehouse,
     * postedOn (InventDim.modifiedDateTime + 7h), postedBy (InventDim.modifiedBy).
     */
    public List<Map<String, Object>> getErpReceiptLogs(String fromDate, String toDate, int limit) {
        if (limit <= 0) limit = 200;
        if (limit > 1000) limit = 1000;

        String linkedServer = resolveLinkedServer();
        List<String> conditions = new ArrayList<>();
        conditions.add("t.DATAAREAID = ''tsi''");
        if (fromDate != null && !fromDate.trim().isEmpty()) {
            conditions.add("d.MODIFIEDDATETIME >= DATEADD(hour, -7, ''" + fromDate.trim() + " 00:00:00'')");
        }
        if (toDate != null && !toDate.trim().isEmpty()) {
            conditions.add("d.MODIFIEDDATETIME <= DATEADD(hour, -7, ''" + toDate.trim() + " 23:59:59'')");
        }
        String whereClause = " WHERE " + String.join(" AND ", conditions) + " ";

        String sql = "SELECT * FROM OPENQUERY(" + linkedServer + ", '" +
            "SELECT TOP " + limit + " " +
            "    j.PACKINGSLIPID AS receiptNo, " +
            "    CONVERT(VARCHAR(10), j.DELIVERYDATE, 120) AS deliveryDate, " +
            "    j.ORDERACCOUNT AS supplierCode, " +
            "    ISNULL(j.DELIVERYNAME, j.ORDERACCOUNT) AS supplierName, " +
            "    ISNULL(j.ECCPURCHDECLARENO, '''') AS customsDeclareNo, " +
            "    t.ITEMID AS itemCode, " +
            "    t.NAME AS itemName, " +
            "    t.PURCHUNIT AS uom, " +
            "    t.QTY AS qty, " +
            "    ISNULL(d.INVENTLOCATIONID, ''WH-DEFAULT'') AS warehouse, " +
            "    CONVERT(VARCHAR(19), DATEADD(hour, 7, d.MODIFIEDDATETIME), 120) AS postedOn, " +
            "    d.MODIFIEDBY AS postedBy " +
            "FROM AXDB.dbo.VENDPACKINGSLIPTRANS t WITH (NOLOCK) " +
            "INNER JOIN AXDB.dbo.VENDPACKINGSLIPJOUR j WITH (NOLOCK) " +
            "    ON t.PACKINGSLIPID = j.PACKINGSLIPID AND t.DELIVERYDATE = j.DELIVERYDATE AND t.DATAAREAID = j.DATAAREAID " +
            "LEFT JOIN AXDB.dbo.INVENTDIM d WITH (NOLOCK) " +
            "    ON t.INVENTDIMID = d.INVENTDIMID AND t.DATAAREAID = d.DATAAREAID " +
            whereClause +
            "ORDER BY d.MODIFIEDDATETIME DESC" +
            "')";

        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("receiptNo", rs.getString("receiptNo"));
                row.put("deliveryDate", rs.getString("deliveryDate"));
                row.put("supplierCode", rs.getString("supplierCode"));
                row.put("supplierName", rs.getString("supplierName"));
                row.put("customsDeclareNo", rs.getString("customsDeclareNo"));
                row.put("itemCode", rs.getString("itemCode"));
                row.put("itemName", rs.getString("itemName"));
                row.put("uom", rs.getString("uom"));
                row.put("qty", rs.getBigDecimal("qty"));
                row.put("warehouse", rs.getString("warehouse"));
                row.put("postedOn", rs.getString("postedOn"));
                row.put("postedBy", rs.getString("postedBy"));
                result.add(row);
            }
        } catch (SQLException e) {
            logger.error("Error fetching ERP Receipt Logs: {}", e.getMessage(), e);
        }
        return result;
    }

    /**
     * Point 3 & 6: Goods Expenditure Logs (Pengeluaran / CUSTPACKINGSLIP)
     * Maps to K.Mayz Excel format "Expenditure(Export)":
     * releaseNo (PackingSlipId), deliveryDate, recipientCode (OrderAccount), recipientName (DeliveryName),
     * itemCode (ItemId), itemName (Name), uom (SalesUnit), qty, warehouse,
     * postedOn (CustPackingSlipTrans.createdDateTime + 7h), postedBy (InventDim.modifiedBy).
     */
    public List<Map<String, Object>> getErpExpenditureLogs(String fromDate, String toDate, int limit) {
        if (limit <= 0) limit = 200;
        if (limit > 1000) limit = 1000;

        String linkedServer = resolveLinkedServer();
        List<String> conditions = new ArrayList<>();
        conditions.add("t.DATAAREAID = ''tsi''");
        if (fromDate != null && !fromDate.trim().isEmpty()) {
            conditions.add("t.CREATEDDATETIME >= DATEADD(hour, -7, ''" + fromDate.trim() + " 00:00:00'')");
        }
        if (toDate != null && !toDate.trim().isEmpty()) {
            conditions.add("t.CREATEDDATETIME <= DATEADD(hour, -7, ''" + toDate.trim() + " 23:59:59'')");
        }
        String whereClause = " WHERE " + String.join(" AND ", conditions) + " ";

        String sql = "SELECT * FROM OPENQUERY(" + linkedServer + ", '" +
            "SELECT TOP " + limit + " " +
            "    j.PACKINGSLIPID AS releaseNo, " +
            "    CONVERT(VARCHAR(10), j.DELIVERYDATE, 120) AS deliveryDate, " +
            "    j.ORDERACCOUNT AS recipientCode, " +
            "    ISNULL(j.DELIVERYNAME, j.ORDERACCOUNT) AS recipientName, " +
            "    t.ITEMID AS itemCode, " +
            "    t.NAME AS itemName, " +
            "    t.SALESUNIT AS uom, " +
            "    t.QTY AS qty, " +
            "    ISNULL(d.INVENTLOCATIONID, ''WH-DEFAULT'') AS warehouse, " +
            "    CONVERT(VARCHAR(19), DATEADD(hour, 7, t.CREATEDDATETIME), 120) AS postedOn, " +
            "    ISNULL(d.MODIFIEDBY, ''ERP_USER'') AS postedBy " +
            "FROM AXDB.dbo.CUSTPACKINGSLIPTRANS t WITH (NOLOCK) " +
            "INNER JOIN AXDB.dbo.CUSTPACKINGSLIPJOUR j WITH (NOLOCK) " +
            "    ON t.PACKINGSLIPID = j.PACKINGSLIPID AND t.DELIVERYDATE = j.DELIVERYDATE AND t.DATAAREAID = j.DATAAREAID " +
            "LEFT JOIN AXDB.dbo.INVENTDIM d WITH (NOLOCK) " +
            "    ON t.INVENTDIMID = d.INVENTDIMID AND t.DATAAREAID = d.DATAAREAID " +
            whereClause +
            "ORDER BY t.CREATEDDATETIME DESC" +
            "')";

        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("releaseNo", rs.getString("releaseNo"));
                row.put("deliveryDate", rs.getString("deliveryDate"));
                row.put("recipientCode", rs.getString("recipientCode"));
                row.put("recipientName", rs.getString("recipientName"));
                row.put("itemCode", rs.getString("itemCode"));
                row.put("itemName", rs.getString("itemName"));
                row.put("uom", rs.getString("uom"));
                row.put("qty", rs.getBigDecimal("qty"));
                row.put("warehouse", rs.getString("warehouse"));
                row.put("postedOn", rs.getString("postedOn"));
                row.put("postedBy", rs.getString("postedBy"));
                result.add(row);
            }
        } catch (SQLException e) {
            logger.error("Error fetching ERP Expenditure Logs: {}", e.getMessage(), e);
        }
        return result;
    }

    /**
     * Point 3 & 6: Stocktaking Logs (Pencacahan / Counting / INVENTJOURNAL)
     * Maps to K.Mayz Excel format "Stocktaking":
     * journalId (JournalId), transDate (TransDate / Cut-off date), itemCode (ItemId), itemName (ItemName / NameAlias),
     * uom (Unit), qtyOnHand (InventOnHand), postedOn (InventJournalTable.PostedDateTime + 7h), postedBy (InventJournalTable.PostedUserId).
     */
    public List<Map<String, Object>> getErpStocktakeLogs(String fromDate, String toDate, int limit) {
        if (limit <= 0) limit = 200;
        if (limit > 1000) limit = 1000;

        String linkedServer = resolveLinkedServer();
        List<String> conditions = new ArrayList<>();
        conditions.add("tr.DATAAREAID = ''tsi''");
        conditions.add("t.POSTED = 1");
        if (fromDate != null && !fromDate.trim().isEmpty()) {
            conditions.add("t.POSTEDDATETIME >= DATEADD(hour, -7, ''" + fromDate.trim() + " 00:00:00'')");
        }
        if (toDate != null && !toDate.trim().isEmpty()) {
            conditions.add("t.POSTEDDATETIME <= DATEADD(hour, -7, ''" + toDate.trim() + " 23:59:59'')");
        }
        String whereClause = " WHERE " + String.join(" AND ", conditions) + " ";

        String sql = "SELECT * FROM OPENQUERY(" + linkedServer + ", '" +
            "SELECT TOP " + limit + " " +
            "    t.JOURNALID AS journalId, " +
            "    CONVERT(VARCHAR(10), tr.TRANSDATE, 120) AS transDate, " +
            "    tr.ITEMID AS itemCode, " +
            "    ISNULL(i.NAMEALIAS, tr.ITEMID) AS itemName, " +
            "    tr.UNIT AS uom, " +
            "    tr.INVENTONHAND AS qtyOnHand, " +
            "    CONVERT(VARCHAR(19), DATEADD(hour, 7, t.POSTEDDATETIME), 120) AS postedOn, " +
            "    t.POSTEDUSERID AS postedBy " +
            "FROM AXDB.dbo.INVENTJOURNALTRANS tr WITH (NOLOCK) " +
            "INNER JOIN AXDB.dbo.INVENTJOURNALTABLE t WITH (NOLOCK) " +
            "    ON tr.JOURNALID = t.JOURNALID AND tr.DATAAREAID = t.DATAAREAID " +
            "LEFT JOIN AXDB.dbo.INVENTTABLE i WITH (NOLOCK) " +
            "    ON tr.ITEMID = i.ITEMID AND tr.DATAAREAID = i.DATAAREAID " +
            whereClause +
            "ORDER BY t.POSTEDDATETIME DESC" +
            "')";

        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("journalId", rs.getString("journalId"));
                row.put("transDate", rs.getString("transDate"));
                row.put("itemCode", rs.getString("itemCode"));
                row.put("itemName", rs.getString("itemName"));
                row.put("uom", rs.getString("uom"));
                row.put("qtyOnHand", rs.getBigDecimal("qtyOnHand"));
                row.put("postedOn", rs.getString("postedOn"));
                row.put("postedBy", rs.getString("postedBy"));
                result.add(row);
            }
        } catch (SQLException e) {
            logger.error("Error fetching ERP Stocktake Logs: {}", e.getMessage(), e);
        }
        return result;
    }

    private String resolveLinkedServer() {
        try (Connection conn = dataSource.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT name FROM sys.servers WHERE is_linked = 1")) {
            List<String> names = new ArrayList<>();
            while (rs.next()) {
                names.add(rs.getString("name"));
            }
            if (names.contains("192.168.70.115_tsiiplan")) {
                return "[192.168.70.115_tsiiplan]";
            }
            if (names.contains("192.168.70.115")) {
                return "[192.168.70.115]";
            }
        } catch (SQLException ignored) {}
        return "[192.168.70.115]";
    }
}
