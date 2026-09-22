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
    public List<Map<String, Object>> getStockOpnameData(String category, String targetDateStr) {
        if (targetDateStr == null || targetDateStr.trim().isEmpty()) {
            targetDateStr = LocalDate.now().toString();
        }
        if (category == null || category.trim().isEmpty()) {
            category = "wip";
        }

        // 1. Try calling Stored Procedure dbo.SP_INSW_GetErpData
        try (Connection conn = dataSource.getConnection();
             CallableStatement cstmt = conn.prepareCall("{call dbo.SP_INSW_GetErpData(?, ?)}")) {
            cstmt.setString(1, category);
            cstmt.setString(2, targetDateStr);
            try (ResultSet rs = cstmt.executeQuery()) {
                List<Map<String, Object>> result = parseResultSet(rs);
                if (result != null && !result.isEmpty()) {
                    logger.info("Successfully fetched {} ERP records via Stored Procedure dbo.SP_INSW_GetErpData", result.size());
                    return result;
                }
            }
        } catch (SQLException e) {
            logger.warn("Stored Procedure dbo.SP_INSW_GetErpData not available or failed: {}. Falling back to direct OPENQUERY.", e.getMessage());
        }

        // 2. Direct OPENQUERY fallback using dynamically resolved linked server
        String categoryFilter = buildCategoryFilter(category);
        String fromStr = LocalDate.parse(targetDateStr).minusDays(1).toString() + " 22:00:00";
        String toStr = targetDateStr + " 22:00:00";
        String linkedServer = resolveLinkedServer();

        String openQuerySql = String.format(
            "SELECT * FROM OPENQUERY(" + linkedServer + ", '" +
            "    SELECT " +
            "        o.REFERENCEID                                       AS nomorDokKegiatan, " +
            "        CONVERT(VARCHAR(19), DATEADD(hour, 7, t.MODIFIEDDATETIME), 120) AS thoiGianThucTe, " +
            "        CONVERT(VARCHAR(10), DATEADD(hour, 2, t.MODIFIEDDATETIME), 120) AS ngayBaoCaoCutoff5AM, " +
            "        CASE o.REFERENCECATEGORY " +
            "            WHEN 0 THEN ''Xuất hàng bán (Sales)'' " +
            "            WHEN 2 THEN ''Nhập kho Thành phẩm (Production)'' " +
            "            WHEN 3 THEN ''Nhập mua hàng (Purchase)'' " +
            "            WHEN 4 THEN ''Điều chỉnh kho (Movement)'' " +
            "            WHEN 6 THEN ''Báo phế & Kiểm kê (Scrap / LossProfit)'' " +
            "            WHEN 7 THEN ''Chuyển kho (InventTransfer)'' " +
            "            WHEN 8 THEN ''Xuất NVL Sản xuất (ProdLine / WIP)'' " +
            "            ELSE CAST(o.REFERENCECATEGORY AS VARCHAR(10)) " +
            "        END                                                 AS loaiGiaoDichAX, " +
            "        t.ITEMID                                            AS kdBarang, " +
            "        COALESCE(NULLIF(tr.NAME, ''''), NULLIF(tr.DESCRIPTION, ''''), NULLIF(i.NAMEALIAS, ''''), t.ITEMID) AS uraianBarang, " +
            "        i.ECCITEMCUSTOMCODE                                 AS hsCode, " +
            "        ABS(t.QTY)                                          AS jumlah, " +
            "        COALESCE(NULLIF(m.UNITID, ''''), NULLIF(i.ECCITEMCUSTOMUNITID, ''''), 'PCS') AS kdSatuan, " +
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
            "')", fromStr, toStr, categoryFilter
        );

        return executeQuery(openQuerySql);
    }

    /**
     * Get Inventory Adjustment records (AXDB Reference Category 4 Movement Journal)
     */
    public List<Map<String, Object>> getAdjustmentData(String targetDateStr) {
        return getStockOpnameData("adjustment", targetDateStr);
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
                return "AND (i.ITEMGROUPID LIKE ''%MESIN%'' OR i.ITEMGROUPID LIKE ''%ASSET%'')";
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
            row.put("kdBarang", rs.getString("kdBarang"));
            row.put("uraianBarang", rs.getString("uraianBarang") != null ? rs.getString("uraianBarang") : rs.getString("kdBarang"));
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

    private List<Map<String, Object>> executeQuery(String sql) {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {
            return parseResultSet(rs);
        } catch (SQLException e) {
            logger.error("Error executing AXDB ERP query: {}", e.getMessage(), e);
        }
        return new ArrayList<>();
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
