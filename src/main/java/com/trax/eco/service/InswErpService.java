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
     * Get Stock Opname records from AXDB [192.168.70.115] via 5:00 AM Cutoff
     */
    public List<Map<String, Object>> getStockOpnameData(String category, String targetDateStr) {
        if (targetDateStr == null || targetDateStr.trim().isEmpty()) {
            targetDateStr = LocalDate.now().toString();
        }

        String categoryFilter = buildCategoryFilter(category);

        // Compute 5AM Cutoff Window
        // From: targetDate 05:00:00 AM -> To: targetDate+1 05:00:00 AM
        String fromStr = targetDateStr + " 05:00:00";
        String toStr = LocalDate.parse(targetDateStr).plusDays(1).toString() + " 05:00:00";

        String openQuerySql = String.format(
            "SELECT * FROM OPENQUERY([192.168.70.115], '" +
            "    SELECT " +
            "        o.REFERENCEID                                       AS nomorDokKegiatan, " +
            "        CONVERT(VARCHAR(19), t.MODIFIEDDATETIME, 120)       AS thoiGianThucTe, " +
            "        CONVERT(VARCHAR(10), DATEADD(hour, -5, t.MODIFIEDDATETIME), 120) AS ngayBaoCaoCutoff5AM, " +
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
            "        ISNULL(i.ECCITEMCUSTOMNAME, i.NAMEALIAS)            AS uraianBarang, " +
            "        i.ECCITEMCUSTOMCODE                                 AS hsCode, " +
            "        t.QTY                                               AS jumlah, " +
            "        i.ECCITEMCUSTOMUNITID                               AS kdSatuan, " +
            "        ISNULL(t.COSTAMOUNTPOSTED, t.COSTAMOUNTPHYSICAL)    AS nilai, " +
            "        d.INVENTLOCATIONID                                  AS kho " +
            "    FROM AXDB.dbo.INVENTTRANS t WITH (NOLOCK) " +
            "    INNER JOIN AXDB.dbo.INVENTTRANSORIGIN o WITH (NOLOCK) ON t.INVENTTRANSORIGIN = o.RECID AND t.DATAAREAID = o.DATAAREAID " +
            "    LEFT JOIN AXDB.dbo.INVENTTABLE i WITH (NOLOCK)         ON t.ITEMID = i.ITEMID AND t.DATAAREAID = i.DATAAREAID " +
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
                return "AND o.REFERENCECATEGORY = 8";
            case "finished":
                return "AND o.REFERENCECATEGORY = 2";
            case "scrap":
                return "AND (o.REFERENCECATEGORY = 6 OR d.INVENTLOCATIONID LIKE ''%SCRAP%'')";
            case "adjustment":
                return "AND o.REFERENCECATEGORY = 4";
            case "auxiliary":
                return "AND o.REFERENCECATEGORY = 3";
            case "machinery":
                return "AND (i.ITEMGROUPID LIKE ''%MESIN%'' OR i.ITEMGROUPID LIKE ''%ASSET%'')";
            default:
                return "";
        }
    }

    private List<Map<String, Object>> executeQuery(String sql) {
        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {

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
        } catch (SQLException e) {
            logger.error("Error executing AXDB ERP query: {}", e.getMessage(), e);
        }
        return result;
    }
}
