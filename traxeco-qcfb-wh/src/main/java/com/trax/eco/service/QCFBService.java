package com.trax.eco.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.trax.eco.payload.request.BulkPassFailRequest;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.trax.eco.payload.request.PackingListRollItem;

@Service
public class QCFBService {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /**
     * Daily Report — optimized từ query gốc (bỏ temp tables, dùng CTE, SARGable date filter)
     */
    public List<Map<String, Object>> getDailyReport(
            String factory, boolean isAdmin,
            String fromDate, String toDate,
            String invoiceNo, String poNo, String itemNo,
            String color, String batch, String rollNo
    ) {
        StringBuilder sql = new StringBuilder();
        List<Object> params = new ArrayList<>();

        sql.append(
            // CTE 1: lấy inspection data + join packing list
            "WITH inspt AS ( " +
            "  SELECT b.InvoiceNo, b.SupCode, b.OrderNumber, b.RollItem, " +
            "    SUBSTRING(b.RollItem, 1, CHARINDEX('-', b.RollItem + '-') - 1) AS NewRollItem, " +
            "    b.Color, b.BatchNo, b.RollNo, b.ShipLength, " +
            "    a.InsptLenght, a.InsptWidthB, a.InsptWidthM, a.InsptWidthE, " +
            "    a.InsptReslt, a.InsptReltPer, " +
            "    CONVERT(VARCHAR(10), a.InsptDate, 120) AS RecoredDate, " +
            "    CONVERT(VARCHAR(8), a.InsptDate, 108) AS TimeCheck, " +
            "    a.RecoredDate AS DateTimeCompleted, " +
            "    a.CreatedBy, b.QrCode, a.Fac " +
            "  FROM InlineFBRollInspt a WITH(NOLOCK) " +
            "    INNER JOIN InlineFBWHPkList b WITH(NOLOCK) ON a.RollNameID = b.QrCode " +
            "  WHERE a.InsptDate >= ? AND a.InsptDate < DATEADD(DAY, 1, CAST(? AS DATE)) "
        );

        // Mutually exclusive logic: if detail filters are present, ignore date
        boolean hasDetailFilter = (invoiceNo != null && !invoiceNo.trim().isEmpty()) ||
                                  (poNo != null && !poNo.trim().isEmpty()) ||
                                  (itemNo != null && !itemNo.trim().isEmpty()) ||
                                  (color != null && !color.trim().isEmpty()) ||
                                  (batch != null && !batch.trim().isEmpty()) ||
                                  (rollNo != null && !rollNo.trim().isEmpty());

        if (hasDetailFilter) {
            // Apply HUGE date range to bypass date filter
            params.add("20000101");
            params.add("2099-12-31");
        } else {
            // Normal date filter
            params.add(fromDate != null ? fromDate.replace("-", "") : "20260101");
            params.add(toDate != null ? toDate : "2026-01-01");
        }

        // Factory filter: chỉ áp dụng khi KHÔNG phải Admin
        if (!isAdmin) {
            sql.append("AND a.Fac = ? ");
            params.add(factory != null ? factory.trim() : "NO_ACCESS_ASSIGNED"); // Nếu user thường ko set Fac -> Không ra data
        }

        sql.append(
            "), " +

            // CTE 2: join location + exception
            "inspt_loc AS ( " +
            "  SELECT DISTINCT a.InvoiceNo, a.SupCode, a.OrderNumber, a.RollItem, a.NewRollItem, " +
            "    a.Color, a.BatchNo, a.RollNo, a.ShipLength, " +
            "    a.InsptLenght, a.InsptWidthB, a.InsptWidthM, a.InsptWidthE, " +
            "    a.InsptReslt, a.InsptReltPer, a.RecoredDate, a.TimeCheck, a.DateTimeCompleted, " +
            "    a.CreatedBy, d.RollLocation, a.QrCode AS RollNameID, a.Fac, " +
            "    c.LabdipRemark AS Exception " +
            "  FROM inspt a " +
            "    LEFT JOIN InlineFBRollDataDtl d WITH(NOLOCK) ON a.QrCode = d.RollNameID " +
            "    LEFT JOIN Exception c WITH(NOLOCK) ON c.MaterialCode = a.NewRollItem " +
            "      AND CHARINDEX(c.Color, a.Color) > 0 " +
            "), " +

            // CTE 3: concatenate exceptions (FOR XML PATH)
            "inspt_agg AS ( " +
            "  SELECT DISTINCT a.InvoiceNo, a.SupCode, a.OrderNumber, a.RollItem, " +
            "    a.Color, a.BatchNo, a.RollNo, a.ShipLength, " +
            "    a.InsptLenght, a.InsptWidthB, a.InsptWidthM, a.InsptWidthE, " +
            "    a.InsptReslt, a.InsptReltPer, a.RecoredDate, a.TimeCheck, a.DateTimeCompleted, " +
            "    a.CreatedBy, a.RollLocation, a.Fac, a.RollNameID, " +
            "    STUFF(( " +
            "      SELECT '-' + CAST(b.Exception AS NVARCHAR(1000)) " +
            "      FROM inspt_loc b WHERE a.RollNameID = b.RollNameID " +
            "      FOR XML PATH('') " +
            "    ), 1, 1, '') AS Exception " +
            "  FROM inspt_loc a " +
            ") " +

            // Final: join style
            "SELECT DISTINCT a.InvoiceNo, a.SupCode, a.OrderNumber, a.RollItem, " +
            "  a.Color, a.BatchNo, a.RollNo, a.ShipLength, " +
            "  a.InsptLenght, a.InsptWidthB, a.InsptWidthM, a.InsptWidthE, " +
            "  a.InsptReslt, a.InsptReltPer, a.RecoredDate, a.TimeCheck, a.DateTimeCompleted, " +
            "  a.CreatedBy, a.RollLocation, a.Fac, a.Exception, a.RollNameID AS QrCode, " +
            "  h.Itemnumber2 AS Style " +
            "FROM inspt_agg a " +
            "  LEFT JOIN dbo.InlineERPECCReqPOFirmHistory h WITH(NOLOCK) " +
            "    ON a.OrderNumber = h.Purchaseorder AND LEFT(a.RollItem, 8) = LEFT(h.Itemnumber, 8) " +
            "WHERE 1=1 "
        );

        // Dynamic filters (only appended if hasDetailFilter is true)
        if (hasDetailFilter) {
            appendMultiLike(sql, params, "a.InvoiceNo", invoiceNo);
            appendMultiLike(sql, params, "a.OrderNumber", poNo);
            appendMultiLike(sql, params, "a.RollItem", itemNo);
            appendMultiLike(sql, params, "a.Color", color);
            appendMultiLike(sql, params, "a.BatchNo", batch);
            appendMultiLike(sql, params, "a.RollNo", rollNo);
        }

        sql.append("ORDER BY a.DateTimeCompleted");

        return jdbcTemplate.queryForList(sql.toString(), params.toArray());
    }

    private void appendMultiLike(StringBuilder sql, List<Object> params, String column, String rawValue) {
        if (rawValue == null || rawValue.isBlank()) return;
        String[] parts = rawValue.split("[,;\\r\\n]+");
        List<String> valid = Arrays.stream(parts).map(String::trim).filter(s -> !s.isEmpty()).toList();
        if (valid.isEmpty()) return;
        if (valid.size() == 1) {
            sql.append("AND ").append(column).append(" LIKE ? ");
            params.add("%" + valid.get(0) + "%");
        } else {
            sql.append("AND (");
            for (int i = 0; i < valid.size(); i++) {
                if (i > 0) sql.append(" OR ");
                sql.append(column).append(" LIKE ?");
                params.add("%" + valid.get(i) + "%");
            }
            sql.append(") ");
        }
    }

    /**
     * Lấy danh sách Defect theo QrCode (RollNameID)
     */
    public List<Map<String, Object>> getDefectList(String qrCode) {
        String sql = "SELECT a.DefectCode, b.DefectName, a.QtyDefect, a.DefectPoint, a.PicLink, a.CreatedBy " +
                     "FROM InlineFBRollInsptDefct a " +
                     "INNER JOIN InlineFBDefect b ON a.DefectCode = b.DefectCode " +
                     "WHERE a.RollNameID = ?";
        return jdbcTemplate.queryForList(sql, qrCode);
    }

    /**
     * Packing List Summary - Optimized using conditional aggregation (1 pass)
     */
    public List<Map<String, Object>> getPackingListSummary(
            String factory, boolean isSuperAdmin,
            String invoiceNo, String poNo, String itemNo, String color
    ) {
        StringBuilder sql = new StringBuilder();
        List<Object> params = new ArrayList<>();

        boolean hasFilter = (invoiceNo != null && !invoiceNo.isEmpty()) ||
                           (poNo != null && !poNo.isEmpty()) ||
                           (itemNo != null && !itemNo.isEmpty()) ||
                           (color != null && !color.isEmpty());

        sql.append("SELECT " + (hasFilter ? "" : "TOP 5000 ") + " ");
        sql.append("  a.InvoiceNo, a.SupCode, a.OrderNumber, a.Color, a.RollItem, ");
        sql.append("  COUNT(a.QrCode) AS TotalQtyRoll, ");
        sql.append("  SUM(a.ShipLength) AS TotalQtyYrds, ");
        
        if (!isSuperAdmin) {
            sql.append("  COUNT(CASE WHEN b.Fac = ? THEN 1 END) AS InspectedQtyRoll, ");
            sql.append("  SUM(CASE WHEN b.Fac = ? THEN a.ShipLength END) AS InspectedQtyYrds ");
            params.add(factory != null ? factory.trim() : "NO_ACCESS");
            params.add(factory != null ? factory.trim() : "NO_ACCESS");
        } else {
            sql.append("  COUNT(b.RollNameID) AS InspectedQtyRoll, ");
            sql.append("  SUM(CASE WHEN b.RollNameID IS NOT NULL THEN a.ShipLength END) AS InspectedQtyYrds ");
        }

        sql.append("FROM dbo.InlineFBWHPkList a WITH(NOLOCK) ");
        sql.append("LEFT JOIN dbo.InlineFBRollInspt b WITH(NOLOCK) ON a.QrCode = b.RollNameID ");
        sql.append("WHERE 1=1 ");

        if (invoiceNo != null && !invoiceNo.isEmpty()) {
            sql.append("AND a.InvoiceNo LIKE ? ");
            params.add("%" + invoiceNo + "%");
        }
        if (poNo != null && !poNo.isEmpty()) {
            sql.append("AND a.OrderNumber LIKE ? ");
            params.add("%" + poNo + "%");
        }
        if (itemNo != null && !itemNo.isEmpty()) {
            sql.append("AND a.RollItem LIKE ? ");
            params.add("%" + itemNo + "%");
        }
        if (color != null && !color.isEmpty()) {
            sql.append("AND a.Color LIKE ? ");
            params.add("%" + color + "%");
        }

        sql.append("GROUP BY a.InvoiceNo, a.SupCode, a.OrderNumber, a.Color, a.RollItem ");
        sql.append("ORDER BY a.InvoiceNo DESC, a.OrderNumber DESC ");

        return jdbcTemplate.queryForList(sql.toString(), params.toArray());
    }

    /**
     * Packing List Details (Tương đương Script của User nhưng không dùng Temp Table)
     */
    public Map<String, Object> getPackingListDetail(
            String invoiceNo, String supCode, String orderNumber, String color, String rollItem
    ) {
        String cleanInvoiceNo = invoiceNo != null ? invoiceNo.replace("'", "") : "";
        Object[] params = { cleanInvoiceNo, supCode, orderNumber, color, rollItem };

        java.util.Map<String, Object> result = new java.util.HashMap<>();

        // Kêt quả 1: Header / TempT1
        String q1 = "SELECT DISTINCT a.InvoiceNo, a.SupCode, a.OrderNumber, a.RollItem, a.Color, " +
                    "CONVERT(VARCHAR(10), b.RecoredDate, 120) AS RecoredDate, b.CreatedBy " +
                    "FROM dbo.InlineFBWHPkList a WITH (NOLOCK) " +
                    "LEFT JOIN dbo.InlineFBRollInspt b WITH (NOLOCK) ON a.QrCode = b.RollNameID " +
                    "WHERE REPLACE(a.InvoiceNo, '''', '') = ? AND a.SupCode = ? " +
                    "  AND a.OrderNumber = ? AND a.Color = ? AND a.RollItem = ?";
        result.put("header", jdbcTemplate.queryForList(q1, params));

        // Kết quả 2: Rolls details (#t)
        String q2 = "SELECT a.InvoiceNo, a.SupCode, a.OrderNumber, a.RollItem, a.BatchNo, " +
                    "a.Color, a.RollNo, a.QrCode, a.Width, a.ShipLength, a.GW, " +
                    "b.InsptWeight, b.InsptWidthB, b.InsptWidthM, b.InsptWidthE, " +
                    "b.InsptLenght, b.InsptReslt, b.InsptReltPer, b.Note, b.CicleHorizontal, " +
                    "b.CicleVertical, b.Distance_2stripes, b.Standard_Moisture, b.Actual_Measured_Moisture, " +
                    "CAST(a.SysCreateDate AS DATE) DateImport " +
                    "FROM dbo.InlineFBWHPkList a WITH (NOLOCK) " +
                    "LEFT JOIN dbo.InlineFBRollInspt b WITH (NOLOCK) ON a.QrCode = b.RollNameID " +
                    "WHERE REPLACE(a.InvoiceNo, '''', '') = ? AND a.SupCode = ? " +
                    "  AND a.OrderNumber = ? AND a.Color = ? AND a.RollItem = ?";
        result.put("rolls", jdbcTemplate.queryForList(q2, params));

        // Kết quả 3: Moisture
        String q3 = "SELECT ItemMoisture FROM dbo.InlineFBStandardMoisture WITH (NOLOCK) WHERE ItemCode = ?";
        result.put("moisture", jdbcTemplate.queryForList(q3, new Object[]{ rollItem }));

        // Kết quả 4: Defects
        String q4 = "SELECT * FROM dbo.InlineFBRollInsptDefct WITH (NOLOCK) " +
                    "WHERE RollNameID IN ( " +
                    "  SELECT DISTINCT QrCode FROM dbo.InlineFBWHPkList a WITH (NOLOCK) " +
                    "  WHERE REPLACE(a.InvoiceNo, '''', '') = ? AND a.SupCode = ? " +
                    "    AND a.OrderNumber = ? AND a.Color = ? AND a.RollItem = ? " +
                    ")";
        result.put("defects", jdbcTemplate.queryForList(q4, params));

        // Kết quả 5: Summary
        String q5 = "SELECT InvoiceNo, SupCode, OrderNumber, RollItem, BatchNo, Color, " +
                    "COUNT(QrCode) TotalRoll, SUM(ShipLength) TotalL " +
                    "FROM dbo.InlineFBWHPkList a WITH (NOLOCK) " +
                    "WHERE REPLACE(a.InvoiceNo, '''', '') = ? AND a.SupCode = ? " +
                    "  AND a.OrderNumber = ? AND a.Color = ? AND a.RollItem = ? " +
                    "GROUP BY InvoiceNo, SupCode, OrderNumber, RollItem, BatchNo, Color";
        result.put("summary", jdbcTemplate.queryForList(q5, params));

        // Kết quả 6: Lấy dữ liệu đổ ra % kiểm (CTE để thay #TempT1 và #t)
        String q6 = "WITH t AS ( " +
                    "  SELECT a.InvoiceNo, a.SupCode, a.OrderNumber, a.RollItem, a.Color, a.QrCode, a.ShipLength, b.InsptReslt, b.RecoredDate, a.Width " +
                    "  FROM dbo.InlineFBWHPkList a WITH (NOLOCK) " +
                    "  LEFT JOIN dbo.InlineFBRollInspt b WITH (NOLOCK) ON a.QrCode = b.RollNameID " +
                    "  WHERE REPLACE(a.InvoiceNo, '''', '') = ? AND a.SupCode = ? " +
                    "    AND a.OrderNumber = ? AND a.Color = ? AND a.RollItem = ? " +
                    ") " +
                    "SELECT a.*, b.productname ProductName, c.DateIns, d.Width " +
                    "FROM ( " +
                    "  SELECT a.*, b.TotalRoll RollIns, b.TotalL LIns, " +
                    "  CAST((CAST(b.TotalRoll AS DECIMAL(11,2)) / CAST(a.TotalRoll AS DECIMAL(11,2))) * 100 AS DECIMAL(11,2)) PerIns " +
                    "  FROM ( " +
                    "    SELECT InvoiceNo, SupCode, OrderNumber, RollItem, Color, COUNT(QrCode) TotalRoll, SUM(ShipLength) TotalL " +
                    "    FROM t GROUP BY InvoiceNo, SupCode, OrderNumber, RollItem, Color " +
                    "  ) a INNER JOIN ( " +
                    "    SELECT InvoiceNo, SupCode, OrderNumber, RollItem, Color, COUNT(QrCode) TotalRoll, SUM(ShipLength) TotalL " +
                    "    FROM t WHERE InsptReslt IS NOT NULL GROUP BY InvoiceNo, SupCode, OrderNumber, RollItem, Color " +
                    "  ) b ON a.InvoiceNo = b.InvoiceNo AND a.SupCode = b.SupCode AND b.OrderNumber = a.OrderNumber AND b.RollItem = a.RollItem AND b.Color = a.Color " +
                    ") a " +
                    "LEFT JOIN InlineERPReleasedProducts b WITH (NOLOCK) ON a.RollItem = LEFT(b.itemnumber, LEN(a.RollItem)) COLLATE Chinese_Taiwan_Stroke_BIN " +
                    "LEFT JOIN (SELECT MAX(RecoredDate) DateIns, InvoiceNo, SupCode, OrderNumber, RollItem, Color FROM t GROUP BY InvoiceNo, SupCode, OrderNumber, RollItem, Color) c " +
                    "  ON a.InvoiceNo = c.InvoiceNo AND c.Color = a.Color AND c.OrderNumber = a.OrderNumber AND c.RollItem = a.RollItem AND c.SupCode = a.SupCode " +
                    "LEFT JOIN (SELECT MAX(Width) Width, InvoiceNo, OrderNumber, RollItem, Color FROM t GROUP BY InvoiceNo, OrderNumber, RollItem, Color) d " +
                    "  ON d.InvoiceNo = a.InvoiceNo AND d.OrderNumber = a.OrderNumber AND d.Color = a.Color AND d.RollItem = a.RollItem";
        result.put("percentInspected", jdbcTemplate.queryForList(q6, params));

        return result;
    }

    /**
     * Report Pass Fail (Optimized logic replacing temp tables InlineFBQCReportPass)
     */
    public List<Map<String, Object>> getReportPassFail(
            String fromDate, String toDate,
            String invoiceNo, String poNo, String itemNo
    ) {
        StringBuilder sql = new StringBuilder();
        List<Object> params = new ArrayList<>();

        // Text filters to push down for performance
        StringBuilder filters = new StringBuilder();
        if (invoiceNo != null && !invoiceNo.isEmpty()) filters.append(" AND b.InvoiceNo LIKE ? ");
        if (poNo != null && !poNo.isEmpty()) filters.append(" AND b.OrderNumber LIKE ? ");
        if (itemNo != null && !itemNo.isEmpty()) filters.append(" AND b.RollItem LIKE ? ");

        Runnable addFilterParams = () -> {
            if (invoiceNo != null && !invoiceNo.isEmpty()) params.add("%" + invoiceNo + "%");
            if (poNo != null && !poNo.isEmpty()) params.add("%" + poNo + "%");
            if (itemNo != null && !itemNo.isEmpty()) params.add("%" + itemNo + "%");
        };

        boolean hasDetailFilter = (invoiceNo != null && !invoiceNo.trim().isEmpty()) ||
                                  (poNo != null && !poNo.trim().isEmpty()) ||
                                  (itemNo != null && !itemNo.trim().isEmpty());

        // CTE 1: QtyReceived
        sql.append("WITH QtyReceived AS ( ");
        sql.append("  SELECT b.InvoiceNo, b.SupCode, b.OrderNumber, b.RollItem, b.Color, b.Width, ");
        sql.append("    SUM(CAST(b.ShipLength AS FLOAT)) AS QtyReceive ");
        sql.append("  FROM dbo.InlineFBWHPkList b WITH(NOLOCK) ");
        sql.append("  INNER JOIN dbo.InlineFBRollDataDtl a WITH(NOLOCK) ON a.RollNameID = b.QrCode ");
        sql.append("  WHERE 1=1 ");
        sql.append(filters.toString());
        addFilterParams.run();
        sql.append("  GROUP BY b.InvoiceNo, b.SupCode, b.OrderNumber, b.RollItem, b.Color, b.Width ");
        sql.append("), ");

        // CTE 2: QtyInspected
        sql.append("QtyInspected AS ( ");
        sql.append("  SELECT b.InvoiceNo, b.SupCode, b.OrderNumber, b.RollItem, b.Color, ");
        sql.append("    SUM(CAST(b.ShipLength AS FLOAT)) AS QtyInspt ");
        sql.append("  FROM dbo.InlineFBWHPkList b WITH(NOLOCK) ");
        sql.append("  INNER JOIN dbo.InlineFBRollInspt a WITH(NOLOCK) ON a.RollNameID = b.QrCode ");
        sql.append("  WHERE 1=1 ");
        sql.append(filters.toString());
        addFilterParams.run();
        sql.append("  GROUP BY b.InvoiceNo, b.SupCode, b.OrderNumber, b.RollItem, b.Color ");
        sql.append("), ");

        // CTE 3: PassStatus
        sql.append("PassStatus AS ( ");
        sql.append("  SELECT b.InvoiceNo, b.SupCode, b.OrderNumber, b.RollItem, b.Color, b.Width, ");
        sql.append("    CONVERT(VARCHAR(10), a.RecoredDate, 120) AS Date, ");
        sql.append("    a.Pass, a.Remark ");
        sql.append("  FROM dbo.InlineFBWHPkList b WITH(NOLOCK) ");
        sql.append("  INNER JOIN dbo.InlineFBPassRoll a WITH(NOLOCK) ON a.RollNameID = b.QrCode ");
        sql.append("  WHERE a.Comment IS NULL ");
        sql.append(filters.toString());
        addFilterParams.run();
        sql.append("  GROUP BY b.InvoiceNo, b.SupCode, b.OrderNumber, b.RollItem, b.Color, b.Width, ");
        sql.append("           CONVERT(VARCHAR(10), a.RecoredDate, 120), a.Pass, a.Remark ");
        sql.append(") ");

        // Final SELECT
        sql.append("SELECT ps.Date, qr.SupCode, qr.InvoiceNo, qr.OrderNumber, qr.RollItem, ");
        sql.append("  qr.Color, qr.QtyReceive, ");
        sql.append("  ISNULL(CONVERT(VARCHAR(50), qi.QtyInspt), 'Not Check') AS QtyInspt, ");
        sql.append("  CASE ");
        sql.append("    WHEN ps.Pass = 'P' THEN 'OK' ");
        sql.append("    WHEN ps.Pass = 'F' THEN 'REJECT' ");
        sql.append("    WHEN ps.Pass = 'H' THEN 'HOLD' ");
        sql.append("    ELSE ps.Pass ");
        sql.append("  END AS Pass, ");
        sql.append("  qr.Width, ps.Remark ");
        sql.append("FROM QtyReceived qr ");
        sql.append("LEFT JOIN QtyInspected qi ");
        sql.append("  ON qr.InvoiceNo = qi.InvoiceNo AND qr.SupCode = qi.SupCode AND qr.OrderNumber = qi.OrderNumber ");
        sql.append("  AND qr.RollItem = qi.RollItem AND qr.Color = qi.Color ");
        sql.append("LEFT JOIN PassStatus ps ");
        sql.append("  ON qr.InvoiceNo = ps.InvoiceNo AND qr.SupCode = ps.SupCode AND qr.OrderNumber = ps.OrderNumber ");
        sql.append("  AND qr.RollItem = ps.RollItem AND qr.Color = ps.Color ");

        // Exact behavior of the C# WinForms App filtering
        if (!hasDetailFilter) {
            sql.append("WHERE CAST(ps.Date AS DATE) >= CAST(? AS DATE) AND CAST(ps.Date AS DATE) <= CAST(? AS DATE) ");
            params.add(fromDate != null && !fromDate.isEmpty() ? fromDate : "1900-01-01");
            params.add(toDate != null && !toDate.isEmpty() ? toDate : "2079-12-31");
        }

        sql.append("ORDER BY ps.Date DESC, qr.InvoiceNo DESC");

        return jdbcTemplate.queryForList(sql.toString(), params.toArray());
    }

    /**
     * Report Defect - Optimized from legacy WinForm Form14 
     */
    public List<Map<String, Object>> getReportDefect(
            String factory, boolean isAdmin,
            String fromDate, String toDate,
            String invoiceNo, String poNo, String itemNo
    ) {
        StringBuilder sql = new StringBuilder();
        List<Object> params = new ArrayList<>();

        sql.append("SET NOCOUNT ON; \n");
        sql.append("IF OBJECT_ID('tempdb..#tt') IS NOT NULL DROP TABLE #tt; \n");
        sql.append("IF OBJECT_ID('tempdb..#t1') IS NOT NULL DROP TABLE #t1; \n");
        sql.append("IF OBJECT_ID('tempdb..#t2') IS NOT NULL DROP TABLE #t2; \n");
        sql.append("IF OBJECT_ID('tempdb..#t3') IS NOT NULL DROP TABLE #t3; \n");
        sql.append("IF OBJECT_ID('tempdb..#tDefects') IS NOT NULL DROP TABLE #tDefects; \n");
        sql.append("IF OBJECT_ID('tempdb..#t5') IS NOT NULL DROP TABLE #t5; \n");
        sql.append("IF OBJECT_ID('tempdb..#t6') IS NOT NULL DROP TABLE #t6; \n");
        sql.append("IF OBJECT_ID('tempdb..#t7') IS NOT NULL DROP TABLE #t7; \n");
        sql.append("IF OBJECT_ID('tempdb..#t8') IS NOT NULL DROP TABLE #t8; \n");
        sql.append("IF OBJECT_ID('tempdb..#t9') IS NOT NULL DROP TABLE #t9; \n");
        sql.append("IF OBJECT_ID('tempdb..#t10') IS NOT NULL DROP TABLE #t10; \n");
        sql.append("IF OBJECT_ID('tempdb..#t11') IS NOT NULL DROP TABLE #t11; \n");

        // #tt
        sql.append("SELECT CAST(InvoiceDate AS VARCHAR(50)) AS InvDate, \n");
        sql.append("SupCode, InvoiceNo, OrderNumber, RollItem, Color, ShipLength, QrCode, BatchNo, Width \n");
        sql.append("INTO #tt \n");
        sql.append("FROM InlineFBWHPkList WITH(NOLOCK) \n");
        sql.append("WHERE CAST(SysCreateDate AS DATE) >= CAST(DATEADD(MONTH, -12, GETDATE()) AS DATE) \n");

        if (!isAdmin && factory != null) {
            sql.append("  AND Factory = ? \n");
            params.add(factory.trim());
        }
        if (invoiceNo != null && !invoiceNo.isEmpty()) {
            sql.append("  AND InvoiceNo LIKE ? \n");
            params.add("%" + invoiceNo + "%");
        }
        if (poNo != null && !poNo.isEmpty()) {
            sql.append("  AND OrderNumber LIKE ? \n");
            params.add("%" + poNo + "%");
        }
        if (itemNo != null && !itemNo.isEmpty()) {
            sql.append("  AND RollItem LIKE ? \n");
            params.add("%" + itemNo + "%");
        }

        boolean hasDetailFilter = (invoiceNo != null && !invoiceNo.trim().isEmpty()) ||
                                  (poNo != null && !poNo.trim().isEmpty()) ||
                                  (itemNo != null && !itemNo.trim().isEmpty());

        // #t1
        sql.append("SELECT InvDate, SupCode, InvoiceNo, OrderNumber, RollItem, Color, \n");
        sql.append("  SUM(CAST(CASE WHEN ISNUMERIC(REPLACE(ShipLength, ',', '.') + 'e0') = 1 THEN REPLACE(ShipLength, ',', '.') ELSE '0' END AS float)) YdsRcv, COUNT(QrCode) RollRcv, BatchNo, Width \n");
        sql.append("INTO #t1 \n");
        sql.append("FROM #tt GROUP BY InvDate, SupCode, InvoiceNo, OrderNumber, RollItem, Color, BatchNo, Width \n");

        // #t2
        sql.append("SELECT a.InvDate, a.SupCode, a.InvoiceNo, a.OrderNumber, a.RollItem, a.Color, a.BatchNo, \n");
        sql.append("  b.InsptWidthE Width, \n");
        sql.append("  SUM(CAST(CASE WHEN ISNUMERIC(REPLACE(b.InsptLenght, ',', '.') + 'e0') = 1 THEN REPLACE(b.InsptLenght, ',', '.') ELSE '0' END AS float)) YdsCheck, COUNT(a.QrCode) RollCheck, \n");
        sql.append("  SUM(CAST(CASE WHEN ISNUMERIC(REPLACE(COALESCE(CASE WHEN COALESCE(b.InsptReltPer,'0') = '' THEN '0' ELSE b.GSM END,'0'),',','.') + 'e0') = 1 THEN REPLACE(COALESCE(CASE WHEN COALESCE(b.InsptReltPer,'0') = '' THEN '0' ELSE b.GSM END,'0'),',','.') ELSE '0' END AS float)) Yds20PO, \n");
        sql.append("  b.Handfeel, b.ColorApp, \n");
        sql.append("  AVG(CAST(CASE WHEN ISNUMERIC(REPLACE(b.GSM, ',', '.') + 'e0') = 1 THEN REPLACE(b.GSM, ',', '.') ELSE NULL END AS float)) GSM \n");
        sql.append("INTO #t2 \n");
        sql.append("FROM #tt a INNER JOIN InlineFBRollInspt b WITH(NOLOCK) ON a.QrCode = b.RollNameID \n");
        sql.append("GROUP BY a.InvDate, a.SupCode, a.InvoiceNo, a.OrderNumber, a.RollItem, a.Color, a.BatchNo, b.InsptWidthE, b.Handfeel, b.ColorApp \n");

        // #t3
        sql.append("SELECT a.InvDate, a.SupCode, a.InvoiceNo, a.OrderNumber, a.RollItem, a.Color, \n");
        sql.append("  a.YdsRcv, a.RollRcv, \n");
        sql.append("  CASE WHEN b.YdsCheck IS NOT NULL THEN CAST(b.YdsCheck AS VARCHAR) ELSE 'Notcheck' END AS YdsCheck, \n");
        sql.append("  CASE WHEN b.RollCheck IS NOT NULL THEN CAST(b.RollCheck AS VARCHAR) ELSE 'Notcheck' END AS RollCheck, \n");
        sql.append("  a.BatchNo, a.Width, \n");
        sql.append("  CASE WHEN b.Width IS NOT NULL THEN CAST(b.Width AS VARCHAR) ELSE 'Notcheck' END AS WidthAc, \n");
        sql.append("  b.Yds20PO, \n");
        sql.append("  CASE WHEN b.Handfeel IS NOT NULL THEN (CASE WHEN b.Handfeel = '1' THEN 'P' ELSE 'F' END) ELSE NULL END AS Handfeel, \n");
        sql.append("  CASE WHEN b.ColorApp IS NOT NULL THEN (CASE WHEN b.ColorApp = '1' THEN 'P' ELSE 'F' END) ELSE NULL END AS ColorApp, \n");
        sql.append("  ROUND(b.GSM,0) as GSM \n");
        sql.append("INTO #t3 \n");
        sql.append("FROM #t1 a LEFT JOIN #t2 b ON a.SupCode = b.SupCode AND a.InvoiceNo = b.InvoiceNo AND a.OrderNumber = b.OrderNumber AND a.RollItem = b.RollItem AND a.Color = b.Color AND a.BatchNo = b.BatchNo \n");

        // #tDefects
        sql.append("SELECT InvDate, a.SupCode, a.InvoiceNo, a.OrderNumber, a.RollItem, a.Color, a.BatchNo, \n");
        sql.append("  SUM(CASE WHEN b.DefectCode = 'DF001' THEN b.SafeQty * b.SafePoint ELSE 0 END) AS DF1, \n");
        sql.append("  SUM(CASE WHEN b.DefectCode = 'DF002' THEN b.SafeQty * b.SafePoint ELSE 0 END) AS DF2, \n");
        sql.append("  SUM(CASE WHEN b.DefectCode = 'DF003' THEN b.SafeQty * b.SafePoint ELSE 0 END) AS DF3, \n");
        sql.append("  SUM(CASE WHEN b.DefectCode = 'DF004' THEN b.SafeQty * b.SafePoint ELSE 0 END) AS DF4, \n");
        sql.append("  SUM(CASE WHEN b.DefectCode = 'DF005' THEN b.SafeQty * b.SafePoint ELSE 0 END) AS DF5, \n");
        sql.append("  SUM(CASE WHEN b.DefectCode = 'DF006' THEN b.SafeQty * b.SafePoint ELSE 0 END) AS DF6, \n");
        sql.append("  SUM(CASE WHEN b.DefectCode = 'DF007' THEN b.SafeQty * b.SafePoint ELSE 0 END) AS DF7, \n");
        sql.append("  SUM(CASE WHEN b.DefectCode = 'DF008' THEN b.SafeQty * b.SafePoint ELSE 0 END) AS DF8, \n");
        sql.append("  SUM(CASE WHEN b.DefectCode = 'DF009' THEN b.SafeQty * b.SafePoint ELSE 0 END) AS DF9, \n");
        sql.append("  SUM(CASE WHEN b.DefectCode = 'DF010' THEN b.SafeQty * b.SafePoint ELSE 0 END) AS DF10, \n");
        sql.append("  SUM(CASE WHEN b.DefectCode = 'DF011' THEN b.SafeQty * b.SafePoint ELSE 0 END) AS DF11, \n");
        sql.append("  SUM(CASE WHEN b.DefectCode = 'DF012' THEN b.SafeQty * b.SafePoint ELSE 0 END) AS DF12, \n");
        sql.append("  SUM(CASE WHEN b.DefectCode = 'DF013' THEN b.SafeQty * b.SafePoint ELSE 0 END) AS DF13, \n");
        sql.append("  SUM(CASE WHEN b.DefectCode = 'DF015' THEN b.SafeQty * b.SafePoint ELSE 0 END) AS DF15, \n");
        sql.append("  SUM(CASE WHEN b.DefectCode = 'DF021' THEN b.SafeQty * b.SafePoint ELSE 0 END) AS DF21, \n");
        sql.append("  SUM(CASE WHEN b.DefectCode = 'DF023' THEN b.SafeQty * b.SafePoint ELSE 0 END) AS DF23  \n");
        sql.append("INTO #tDefects \n");
        sql.append("FROM #tt a INNER JOIN ( \n");
        sql.append("  SELECT RollNameID, DefectCode, \n");
        sql.append("    CAST(CASE WHEN ISNUMERIC(REPLACE(QtyDefect, ',', '.') + 'e0') = 1 THEN REPLACE(QtyDefect, ',', '.') ELSE '0' END AS float) AS SafeQty, \n");
        sql.append("    CAST(CASE WHEN ISNUMERIC(REPLACE(DefectPoint, ',', '.') + 'e0') = 1 THEN REPLACE(DefectPoint, ',', '.') ELSE '0' END AS float) AS SafePoint \n");
        sql.append("  FROM InlineFBRollInsptDefct WITH(NOLOCK) \n");
        sql.append(") b ON a.QrCode = b.RollNameID \n");
        sql.append("GROUP BY InvDate, a.SupCode, a.InvoiceNo, a.OrderNumber, a.RollItem, a.Color, a.BatchNo \n");

        // #t5
        sql.append("SELECT a.*, \n");
        sql.append("  d.DF1, d.DF2, d.DF3, d.DF4, d.DF5, d.DF6, d.DF7, d.DF8, d.DF9, d.DF10, d.DF11, d.DF12, d.DF13, d.DF15, d.DF21, d.DF23 \n");
        sql.append("INTO #t5 \n");
        sql.append("FROM #t3 a LEFT JOIN #tDefects d ON a.SupCode = d.SupCode AND a.InvoiceNo = d.InvoiceNo AND a.OrderNumber = d.OrderNumber AND a.RollItem = d.RollItem AND a.Color = d.Color AND a.BatchNo = d.BatchNo \n");

        // #t6
        sql.append("SELECT InvDate, a.SupCode, a.InvoiceNo, a.OrderNumber, a.RollItem, a.Color, a.BatchNo, \n");
        sql.append("  MIN(CONVERT(VARCHAR(10), b.RecoredDate, 120)) AS DateCheck \n");
        sql.append("INTO #t6 \n");
        sql.append("FROM #tt a INNER JOIN InlineFBRollInspt b WITH(NOLOCK) ON a.QrCode = b.RollNameID \n");
        sql.append("GROUP BY InvDate, a.SupCode, a.InvoiceNo, a.OrderNumber, a.RollItem, a.Color, a.BatchNo \n");

        // #t7
        sql.append("SELECT b.Job, b.Style, b.OrdQty, b.AllocateQty, a.* \n");
        sql.append("INTO #t7 \n");
        sql.append("FROM #t5 a LEFT JOIN InlineFBWHJob b WITH(NOLOCK) ON substring(b.Item,1,len(a.RollItem)) = a.RollItem AND a.Color LIKE '%'+reverse(left(reverse(b.Color)+ ' ',charindex(' ',reverse(b.Color) + ' ')))+'%' AND a.OrderNumber = b.PONo \n");

        // #t8
        sql.append("SELECT DISTINCT a.InvDate, b.DateCheck, a.Job, a.Style AS Syle, a.OrdQty, a.AllocateQty, a.SupCode, a.InvoiceNo, a.OrderNumber, a.RollItem, a.Color, a.YdsRcv, a.RollRcv, a.YdsCheck, a.RollCheck, a.BatchNo, a.Width, a.WidthAc, a.Handfeel, a.ColorApp, a.GSM, \n");
        sql.append("  CASE WHEN (COALESCE(a.DF1,0)+COALESCE(a.DF2,0)+COALESCE(a.DF3,0)+COALESCE(a.DF4,0)+COALESCE(a.DF5,0)+COALESCE(a.DF6,0)+COALESCE(a.DF7,0)+COALESCE(a.DF8,0)+COALESCE(a.DF9,0)+COALESCE(a.DF10,0)+COALESCE(a.DF11,0)+COALESCE(a.DF12,0)+COALESCE(a.DF13,0)+COALESCE(a.DF15,0)+COALESCE(a.DF21,0)+COALESCE(a.DF23,0)) = 0 THEN NULL \n");
        sql.append("  ELSE (COALESCE(a.DF1,0)+COALESCE(a.DF2,0)+COALESCE(a.DF3,0)+COALESCE(a.DF4,0)+COALESCE(a.DF5,0)+COALESCE(a.DF6,0)+COALESCE(a.DF7,0)+COALESCE(a.DF8,0)+COALESCE(a.DF9,0)+COALESCE(a.DF10,0)+COALESCE(a.DF11,0)+COALESCE(a.DF12,0)+COALESCE(a.DF13,0)+COALESCE(a.DF15,0)+COALESCE(a.DF21,0)+COALESCE(a.DF23,0)) END AS Point, \n");
        sql.append("  CASE WHEN a.Yds20PO = 0 THEN NULL ELSE CASE WHEN a.Yds20PO > 0 THEN CONVERT(VARCHAR, a.Yds20PO) ELSE '0' END END AS Yds20PO, \n");
        sql.append("  a.DF1, a.DF2, a.DF3, a.DF4, a.DF5, a.DF6, a.DF7, a.DF8, a.DF9, a.DF10, a.DF11, a.DF12, a.DF13, a.DF15, a.DF21, a.DF23 \n");
        sql.append("INTO #t8 \n");
        sql.append("FROM #t7 a LEFT JOIN #t6 b ON a.SupCode = b.SupCode AND a.InvoiceNo = b.InvoiceNo AND a.OrderNumber = b.OrderNumber AND a.RollItem = b.RollItem AND a.Color = b.Color AND a.BatchNo = b.BatchNo \n");

        // #t9
        sql.append("SELECT a.*, b.ItemMoisture AS StandardMS, b.PointAgv \n");
        sql.append("INTO #t9 \n");
        sql.append("FROM #t8 a LEFT JOIN InlineFBStandardMoisture b WITH(NOLOCK) ON CHARINDEX(b.ItemCode, a.RollItem) > 0 \n");

        // #t10
        sql.append("SELECT DISTINCT b.SupCode, b.InvoiceNo, b.OrderNumber, b.RollItem, b.Color, b.BatchNo, \n");
        sql.append("  CASE WHEN COALESCE(a.Actual_Measured_Moisture,'0') <> '0' THEN a.Actual_Measured_Moisture ELSE COALESCE(a.Actual_Measured_Moisture,'0') END AS Ms \n");
        sql.append("INTO #t10 \n");
        sql.append("FROM InlineFBRollInspt a WITH(NOLOCK) INNER JOIN InlineFBWHPkList b WITH(NOLOCK) ON a.RollNameID = b.QrCode \n");
        sql.append("WHERE 1=1 ");
        if (!isAdmin && factory != null) {
            sql.append(" AND a.Fac = ? \n");
            params.add(factory.trim());
        }

        // #t11
        sql.append("SELECT DISTINCT a.*, CAST(b.atadate AS VARCHAR(30)) AS atadate \n");
        sql.append("INTO #t11 \n");
        sql.append("FROM ( \n");
        sql.append("  SELECT a.InvDate, a.DateCheck, a.Job, a.Syle, a.OrdQty, a.AllocateQty, a.SupCode, a.InvoiceNo, a.OrderNumber, a.RollItem, a.Color, a.YdsRcv, a.RollRcv, a.YdsCheck, a.RollCheck, a.BatchNo, a.Width, a.WidthAc, a.Handfeel, a.ColorApp, a.GSM, a.Point, a.Yds20PO, a.DF1, a.DF2, a.DF3, a.DF4, a.DF5, a.DF6, a.DF7, a.DF8, a.DF9, a.DF10, a.DF11, a.DF12, a.DF13, a.DF15, a.DF21, a.DF23, a.StandardMS, \n");
        sql.append("  (SELECT TOP 1 Ms FROM #t10 WHERE SupCode = a.SupCode AND InvoiceNo = a.InvoiceNo AND OrderNumber = a.OrderNumber AND RollItem = a.RollItem AND Color = a.Color AND BatchNo = a.BatchNo) AS AcMs, \n");
        sql.append("  a.PointAgv, 0 AS FBTime \n");
        sql.append("  FROM #t9 a \n");
        sql.append(") a \n");
        sql.append("LEFT JOIN SecurityReport.dbo.purvtrx b WITH(NOLOCK) ON a.OrderNumber = b.puorderno COLLATE SQL_Latin1_General_CP1_CI_AS AND a.InvoiceNo = b.docref COLLATE SQL_Latin1_General_CP1_CI_AS \n");

        // Final Select
        sql.append("SELECT DISTINCT a.*, b.Season \n");
        sql.append("FROM ( \n");
        sql.append("  SELECT DISTINCT a.*, b.Description \n");
        sql.append("  FROM #t11 a LEFT JOIN SecurityReport.dbo.puoitem b WITH(NOLOCK) ON a.OrderNumber = b.PuOrderNo COLLATE SQL_Latin1_General_CP1_CI_AS AND b.MatrCode COLLATE SQL_Latin1_General_CP1_CI_AS LIKE a.RollItem+'%' \n");
        sql.append(") a \n");
        sql.append("LEFT JOIN acc_puomstr b WITH(NOLOCK) ON a.OrderNumber = b.PuOrderNo \n");

        if (!hasDetailFilter) {
            sql.append("WHERE CAST(a.DateCheck AS DATE) >= CAST(? AS DATE) AND CAST(a.DateCheck AS DATE) <= CAST(? AS DATE) \n");
            params.add(fromDate != null && !fromDate.isEmpty() ? fromDate : "1900-01-01");
            params.add(toDate != null && !toDate.isEmpty() ? toDate : "2079-12-31");
        }

        sql.append("ORDER BY a.DateCheck DESC, a.InvoiceNo DESC \n");

        return jdbcTemplate.queryForList(sql.toString(), params.toArray());
    }

    private String escapeSql(String s) {
        if (s == null) return "";
        return s.replace("'", "''");
    }

    /**
     * Bulk Pass/Fail using dynamic batched INSERTS to support all SQL versions and bypass 2100 parameter limit
     */
    public void bulkPassFail(BulkPassFailRequest request, String username, String factory) {
        try {
            if (request.getItems() == null || request.getItems().isEmpty()) return;

            // Generate a unique temp table name per transaction just to be safe
            String tempTable = "#TempPassFail_" + System.currentTimeMillis();
            
            StringBuilder sql = new StringBuilder();
            sql.append("CREATE TABLE ").append(tempTable).append(" (QrCode NVARCHAR(250) COLLATE DATABASE_DEFAULT, BatchNo NVARCHAR(250) COLLATE DATABASE_DEFAULT, RollItem NVARCHAR(250) COLLATE DATABASE_DEFAULT, RollNo NVARCHAR(250) COLLATE DATABASE_DEFAULT, ShipLength NVARCHAR(250) COLLATE DATABASE_DEFAULT); \n");
            
            // Chunk items into blocks of 900 for SQL Server INSERT VALUES limits
            int maxValues = 900;
            List<com.trax.eco.payload.request.RollItemDto> items = request.getItems();
            for (int i = 0; i < items.size(); i += maxValues) {
                int end = Math.min(i + maxValues, items.size());
                List<com.trax.eco.payload.request.RollItemDto> chunk = items.subList(i, end);
                
                sql.append("INSERT INTO ").append(tempTable).append(" (QrCode, BatchNo, RollItem, RollNo, ShipLength) VALUES \n");
                for (int j = 0; j < chunk.size(); j++) {
                    com.trax.eco.payload.request.RollItemDto item = chunk.get(j);
                    sql.append("(N'").append(escapeSql(item.getQrCode())).append("', ")
                       .append("N'").append(escapeSql(item.getBatchNo())).append("', ")
                       .append("N'").append(escapeSql(item.getRollItem())).append("', ")
                       .append("N'").append(escapeSql(item.getRollNo())).append("', ")
                       .append("N'").append(escapeSql(item.getShipLength())).append("')");
                    
                    if (j < chunk.size() - 1) sql.append(",\n");
                    else sql.append(";\n");
                }
            }
            
            sql.append("EXEC InlineFBQCPassRoll '").append(tempTable).append("', ?, ?, ?, ?, ?; \n");
            sql.append("IF OBJECT_ID('tempdb..").append(tempTable).append("') IS NOT NULL DROP TABLE ").append(tempTable).append("; \n");
            
            jdbcTemplate.update(sql.toString(), 
                request.getGroup(), 
                request.getRemark(), 
                username, 
                factory, 
                request.getStatus()
            );
        } catch (Exception e) {
            throw new RuntimeException("Error processing bulk pass/fail: " + e.getMessage(), e);
        }
    }

    private static final long DEFAULT_LOTS_TTL_MS = 20_000L;
    private final Object defaultLotsLock = new Object();
    private volatile List<Map<String, Object>> cachedDefaultLots = null;
    private volatile long cachedDefaultLotsAt = 0L;

    /**
     * Tra cứu danh sách Lô vải tiếp nhận (Mục 1 - Fabric Status Update)
     */
    public List<Map<String, Object>> getStatusUpdateLots(
            String po, String item, String color, String supplier, String batch, String quickSearch
    ) {
        boolean hasFilter = (po != null && !po.trim().isEmpty()) ||
                           (item != null && !item.trim().isEmpty()) ||
                           (color != null && !color.trim().isEmpty()) ||
                           (supplier != null && !supplier.trim().isEmpty()) ||
                           (batch != null && !batch.trim().isEmpty()) ||
                           (quickSearch != null && !quickSearch.trim().isEmpty());

        if (!hasFilter) {
            long now = System.currentTimeMillis();
            List<Map<String, Object>> hit = cachedDefaultLots;
            if (hit != null && (now - cachedDefaultLotsAt) < DEFAULT_LOTS_TTL_MS) {
                return hit;
            }
            synchronized (defaultLotsLock) {
                now = System.currentTimeMillis();
                if (cachedDefaultLots != null && (now - cachedDefaultLotsAt) < DEFAULT_LOTS_TTL_MS) {
                    return cachedDefaultLots;
                }
                List<Map<String, Object>> fresh = executeStatusUpdateLotsQuery(false, po, item, color, supplier, batch, quickSearch);
                cachedDefaultLots = fresh;
                cachedDefaultLotsAt = System.currentTimeMillis();
                return fresh;
            }
        }
        return executeStatusUpdateLotsQuery(true, po, item, color, supplier, batch, quickSearch);
    }

    private List<Map<String, Object>> executeStatusUpdateLotsQuery(
            boolean hasFilter, String po, String item, String color, String supplier, String batch, String quickSearch
    ) {
        StringBuilder sql = new StringBuilder();
        List<Object> params = new ArrayList<>();

        sql.append("WITH FilteredPk AS ( \n");
        sql.append("    SELECT ").append(hasFilter ? "TOP 5000 " : "TOP 3000 ").append(" \n");
        sql.append("        OrderNumber, RollItem, ColorCode, Color, InvoiceNo, SupCode, BatchNo, Factory, Width, QrCode, ShipLength, SysCreateDate \n");
        sql.append("    FROM InlineFBWHPkList WITH(NOLOCK) \n");
        sql.append("    WHERE OrderNumber IS NOT NULL AND RollItem IS NOT NULL \n");

        if (!hasFilter) {
            sql.append("      AND SysCreateDate >= DATEADD(MONTH, -6, GETDATE()) \n");
        }

        if (po != null && !po.trim().isEmpty()) {
            sql.append("      AND OrderNumber LIKE ? \n");
            params.add("%" + po.trim() + "%");
        }
        if (item != null && !item.trim().isEmpty()) {
            sql.append("      AND RollItem LIKE ? \n");
            params.add("%" + item.trim() + "%");
        }
        if (color != null && !color.trim().isEmpty()) {
            sql.append("      AND (Color LIKE ? OR ColorCode LIKE ?) \n");
            params.add("%" + color.trim() + "%");
            params.add("%" + color.trim() + "%");
        }
        if (supplier != null && !supplier.trim().isEmpty()) {
            sql.append("      AND SupCode LIKE ? \n");
            params.add("%" + supplier.trim() + "%");
        }
        if (batch != null && !batch.trim().isEmpty()) {
            sql.append("      AND BatchNo LIKE ? \n");
            params.add("%" + batch.trim() + "%");
        }
        if (quickSearch != null && !quickSearch.trim().isEmpty()) {
            String q = "%" + quickSearch.trim() + "%";
            sql.append("      AND (OrderNumber LIKE ? OR RollItem LIKE ? OR Color LIKE ? OR InvoiceNo LIKE ? OR SupCode LIKE ? OR BatchNo LIKE ?) \n");
            params.add(q);
            params.add(q);
            params.add(q);
            params.add(q);
            params.add(q);
            params.add(q);
        }

        sql.append("    ORDER BY SysCreateDate DESC \n");
        sql.append(") \n");

        sql.append("SELECT TOP 500 \n");
        sql.append("    pk.OrderNumber AS po, \n");
        sql.append("    pk.RollItem AS item, \n");
        sql.append("    ISNULL(pk.ColorCode, '') AS colorCode, \n");
        sql.append("    ISNULL(pk.Color, '') AS colorName, \n");
        sql.append("    ISNULL(pk.InvoiceNo, '') AS invoice, \n");
        sql.append("    ISNULL(pk.SupCode, '') AS supplier, \n");
        sql.append("    COUNT(DISTINCT pk.BatchNo) AS totalBatches, \n");
        sql.append("    MAX(ISNULL(pk.BatchNo, '')) AS batch, \n");
        sql.append("    MAX(pk.Factory) AS factory, \n");
        sql.append("    MAX(ISNULL(pk.Width, 0)) AS stdWidth, \n");
        sql.append("    COUNT(pk.QrCode) AS totalRolls, \n");
        sql.append("    SUM(ISNULL(pk.ShipLength, 0)) AS qtyReceive, \n");
        sql.append("    SUM(ISNULL(ins.InsptLenght, 0)) AS qtyInspection, \n");
        sql.append("    AVG(ISNULL(ins.InsptWidthM, ISNULL(pk.Width, 0))) AS actualWidthAvg, \n");
        sql.append("    MAX(CONVERT(VARCHAR(10), ins.InsptDate, 120)) AS latestInspectDate, \n");
        sql.append("    MAX(CASE WHEN su.Id IS NOT NULL THEN 1 ELSE 0 END) AS isProcessed, \n");
        sql.append("    MAX(su.Id) AS statusUpdateId, \n");
        sql.append("    MAX(su.DateApprove) AS savedDateApprove, \n");
        sql.append("    MAX(su.ActualWidth) AS savedActualWidth, \n");
        sql.append("    MAX(su.QtyInspection) AS savedQtyInspection, \n");
        sql.append("    MAX(su.JobsJson) AS savedJobsJson, \n");
        sql.append("    MAX(su.Remark) AS savedRemark \n");
        sql.append("FROM FilteredPk pk \n");
        sql.append("LEFT JOIN InlineFBRollInspt ins WITH(NOLOCK) ON pk.QrCode = ins.RollNameID \n");
        sql.append("LEFT JOIN QCFB_StatusUpdate su WITH(NOLOCK) \n");
        sql.append("    ON pk.OrderNumber = su.PO \n");
        sql.append("   AND pk.RollItem = su.Item \n");
        sql.append("   AND ISNULL(pk.ColorCode, '') = ISNULL(su.ColorCode, '') \n");
        sql.append("   AND ISNULL(pk.InvoiceNo, '') = ISNULL(su.Invoice, '') \n");
        sql.append("GROUP BY \n");
        sql.append("    pk.OrderNumber, pk.RollItem, pk.ColorCode, pk.Color, pk.InvoiceNo, pk.SupCode \n");
        sql.append("HAVING SUM(ISNULL(pk.ShipLength, 0)) > 0 \n");
        sql.append("ORDER BY MAX(pk.SysCreateDate) DESC \n");

        return jdbcTemplate.queryForList(sql.toString(), params.toArray());
    }

    /**
     * Tra cứu danh sách các cuộn vải chi tiết thuộc Lô (Phục vụ phân bổ Group tại Mục 2)
     */
    public List<Map<String, Object>> getLotRolls(
            String po, String item, String colorCode, String colorName, String batch, String invoice
    ) {
        if (po == null || po.trim().isEmpty() || item == null || item.trim().isEmpty()) {
            return new ArrayList<>();
        }

        StringBuilder sql = new StringBuilder();
        List<Object> params = new ArrayList<>();

        sql.append("SELECT \n");
        sql.append("    pk.RollNo AS rollNo, \n");
        sql.append("    pk.QrCode AS qrCode, \n");
        sql.append("    ISNULL(CAST(pk.ShipLength AS FLOAT), 0) AS shipLength, \n");
        sql.append("    ISNULL(pk.Width, '') AS width, \n");
        sql.append("    ISNULL(pk.BatchNo, '') AS batchNo, \n");
        sql.append("    ISNULL(pk.InvoiceNo, '') AS invoiceNo, \n");
        sql.append("    ISNULL(pk.ColorCode, '') AS colorCode, \n");
        sql.append("    ISNULL(pk.Color, '') AS colorName, \n");
        sql.append("    ins.InsptReslt AS insptResult, \n");
        sql.append("    ins.InsptLenght AS insptLength, \n");
        sql.append("    CONVERT(VARCHAR(10), ins.InsptDate, 120) AS inspectDate \n");
        sql.append("FROM InlineFBWHPkList pk WITH(NOLOCK) \n");
        sql.append("LEFT JOIN InlineFBRollInspt ins WITH(NOLOCK) ON pk.QrCode = ins.RollNameID \n");
        sql.append("WHERE pk.OrderNumber = ? AND pk.RollItem = ? \n");
        params.add(po.trim());
        params.add(item.trim());

        if (colorCode != null && !colorCode.trim().isEmpty()) {
            sql.append("  AND (pk.ColorCode = ? OR pk.Color LIKE ?) \n");
            params.add(colorCode.trim());
            params.add("%" + colorCode.trim() + "%");
        } else if (colorName != null && !colorName.trim().isEmpty()) {
            sql.append("  AND pk.Color LIKE ? \n");
            params.add("%" + colorName.trim() + "%");
        }

        if (batch != null && !batch.trim().isEmpty()) {
            sql.append("  AND ISNULL(pk.BatchNo, '') = ? \n");
            params.add(batch.trim());
        }

        if (invoice != null && !invoice.trim().isEmpty()) {
            sql.append("  AND ISNULL(pk.InvoiceNo, '') = ? \n");
            params.add(invoice.trim());
        }

        sql.append("ORDER BY \n");
        sql.append("    CASE WHEN ISNUMERIC(pk.RollNo) = 1 THEN CAST(pk.RollNo AS INT) ELSE 999999 END, \n");
        sql.append("    pk.RollNo \n");

        return jdbcTemplate.queryForList(sql.toString(), params.toArray());
    }

    /**
     * Cập nhật thông tin QC & Phân bổ sản xuất (Mục 2 - Fabric Status Update)
     */
    public Map<String, Object> saveStatusUpdate(Map<String, Object> payload, String username) {
        Map<String, Object> result = new HashMap<>();
        try {
            Object idObj = payload.get("id");
            Integer id = null;
            if (idObj instanceof Number) {
                id = ((Number) idObj).intValue();
            } else if (idObj instanceof String && !((String) idObj).trim().isEmpty()) {
                try {
                    id = Integer.parseInt(((String) idObj).trim());
                } catch (NumberFormatException ignored) {}
            }

            String dateApprove = (String) payload.getOrDefault("dateApprove", "");
            String po = (String) payload.getOrDefault("po", "");
            String item = (String) payload.getOrDefault("item", "");
            String colorCode = (String) payload.getOrDefault("colorCode", "");
            String colorName = (String) payload.getOrDefault("colorName", "");
            String invoice = (String) payload.getOrDefault("invoice", "");
            String supplier = (String) payload.getOrDefault("supplier", "");
            String batch = (String) payload.getOrDefault("batch", "");
            String remark = (String) payload.getOrDefault("remark", "");
            String factory = (String) payload.getOrDefault("factory", "");

            Object jobsObj = payload.get("jobs");
            String jobsJson = "";
            if (jobsObj != null) {
                if (jobsObj instanceof String) {
                    jobsJson = (String) jobsObj;
                } else {
                    jobsJson = new ObjectMapper().writeValueAsString(jobsObj);
                }
            } else if (payload.get("jobsJson") != null) {
                jobsJson = payload.get("jobsJson").toString();
            }

            Double actualWidth = toDouble(payload.get("actualWidth"));
            Double qtyInspection = toDouble(payload.get("qtyInspection"));
            Double qtyReceive = toDouble(payload.get("qtyReceive"));
            Double stdWidth = toDouble(payload.get("stdWidth"));
            Integer totalRolls = toInteger(payload.get("totalRolls"));
            if (totalRolls == null || totalRolls <= 0) totalRolls = 1;

            if (po == null || po.trim().isEmpty() || item == null || item.trim().isEmpty()) {
                result.put("success", false);
                result.put("message", "Số PO và Mã vải (Item) không được để trống!");
                return result;
            }

            if (dateApprove == null || dateApprove.trim().isEmpty()) {
                dateApprove = new java.text.SimpleDateFormat("yyyy-MM-dd").format(new java.util.Date());
            }

            List<String> batchList = new ArrayList<>();
            Object batchesObj = payload.get("batches");
            if (batchesObj instanceof List) {
                for (Object b : (List<?>) batchesObj) {
                    if (b != null && !b.toString().trim().isEmpty()) {
                        batchList.add(b.toString().trim());
                    }
                }
            } else if (batch != null && !batch.trim().isEmpty()) {
                for (String b : batch.split("[,;]+")) {
                    if (!b.trim().isEmpty()) batchList.add(b.trim());
                }
            }
            if (batchList.isEmpty()) {
                batchList.add("");
            }

            int lastId = 0;
            for (String bItem : batchList) {
                Integer recordId = id;
                if (recordId == null || recordId <= 0 || batchList.size() > 1) {
                    String findSql = "SELECT TOP 1 Id FROM QCFB_StatusUpdate WHERE PO = ? AND Item = ? AND ISNULL(ColorCode, '') = ? AND ISNULL(Batch, '') = ? AND ISNULL(Invoice, '') = ?";
                    List<Map<String, Object>> existing = jdbcTemplate.queryForList(findSql,
                            po.trim(), item.trim(),
                            colorCode != null ? colorCode.trim() : "",
                            bItem,
                            invoice != null ? invoice.trim() : ""
                    );
                    if (!existing.isEmpty()) {
                        recordId = ((Number) existing.get(0).get("Id")).intValue();
                    } else {
                        recordId = null;
                    }
                }

                if (recordId != null && recordId > 0) {
                    // UPDATE
                    String updateSql = "UPDATE QCFB_StatusUpdate SET " +
                            "DateApprove = ?, ActualWidth = ?, QtyInspection = ?, JobsJson = ?, Remark = ?, " +
                            "ColorCode = ?, ColorName = ?, Supplier = ?, Factory = ?, QtyReceive = ?, StdWidth = ?, TotalRolls = ?, " +
                            "UpdatedAt = GETDATE() WHERE Id = ?";
                    jdbcTemplate.update(updateSql,
                            dateApprove.trim(), actualWidth, qtyInspection, jobsJson, remark != null ? remark.trim() : "",
                            colorCode != null ? colorCode.trim() : "", colorName != null ? colorName.trim() : "",
                            supplier != null ? supplier.trim() : "", factory != null ? factory.trim() : "",
                            qtyReceive, stdWidth, totalRolls,
                            recordId
                    );
                    lastId = recordId;
                } else {
                    // INSERT
                    String insertSql = "INSERT INTO QCFB_StatusUpdate " +
                            "(DateApprove, PO, Item, ColorCode, ColorName, Invoice, Supplier, Batch, TotalRolls, QtyReceive, QtyInspection, StdWidth, ActualWidth, JobsJson, Remark, Factory, CreatedBy, CreatedAt, UpdatedAt) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, GETDATE(), GETDATE())";
                    jdbcTemplate.update(insertSql,
                            dateApprove.trim(), po.trim(), item.trim(),
                            colorCode != null ? colorCode.trim() : "", colorName != null ? colorName.trim() : "",
                            invoice != null ? invoice.trim() : "", supplier != null ? supplier.trim() : "",
                            bItem,
                            totalRolls, qtyReceive, qtyInspection, stdWidth, actualWidth, jobsJson,
                            remark != null ? remark.trim() : "", factory != null ? factory.trim() : "",
                            username
                    );

                    String getIdSql = "SELECT TOP 1 Id FROM QCFB_StatusUpdate WHERE PO = ? AND Item = ? AND ISNULL(ColorCode, '') = ? AND ISNULL(Batch, '') = ? AND ISNULL(Invoice, '') = ? ORDER BY Id DESC";
                    List<Map<String, Object>> created = jdbcTemplate.queryForList(getIdSql,
                            po.trim(), item.trim(),
                            colorCode != null ? colorCode.trim() : "",
                            bItem,
                            invoice != null ? invoice.trim() : ""
                    );
                    lastId = created.isEmpty() ? 0 : ((Number) created.get(0).get("Id")).intValue();
                }
            }

            cachedDefaultLots = null;
            result.put("success", true);
            result.put("message", "Lưu thành công!");
            result.put("id", lastId);
        } catch (Exception e) {
            result.put("success", false);
            result.put("message", "Lỗi lưu dữ liệu: " + e.getMessage());
        }
        return result;
    }

    /**
     * Lịch sử duyệt & Cập nhật tình trạng vải (Mục 3 - Fabric Status Update)
     */
    public List<Map<String, Object>> getStatusUpdateHistory(
            String fromDate, String toDate, String po, String item, String supplier, String keyword
    ) {
        StringBuilder sql = new StringBuilder();
        List<Object> params = new ArrayList<>();

        sql.append("SELECT \n");
        sql.append("    su.Id AS id, \n");
        sql.append("    su.DateApprove AS dateApprove, \n");
        sql.append("    su.PO AS po, \n");
        sql.append("    su.Item AS item, \n");
        sql.append("    ISNULL(su.ColorCode, '') AS colorCode, \n");
        sql.append("    ISNULL(su.ColorName, '') AS colorName, \n");
        sql.append("    ISNULL(su.Invoice, '') AS invoice, \n");
        sql.append("    ISNULL(su.Supplier, '') AS supplier, \n");
        sql.append("    ISNULL(su.Batch, '') AS batch, \n");
        sql.append("    ISNULL(su.TotalRolls, 1) AS totalRolls, \n");
        sql.append("    ISNULL(su.QtyReceive, 0) AS qtyReceive, \n");
        sql.append("    ISNULL(su.QtyInspection, 0) AS qtyInspection, \n");
        sql.append("    ISNULL(su.StdWidth, 0) AS stdWidth, \n");
        sql.append("    ISNULL(su.ActualWidth, 0) AS actualWidth, \n");
        sql.append("    ISNULL(su.JobsJson, '[]') AS jobsJson, \n");
        sql.append("    ISNULL(su.Remark, '') AS remark, \n");
        sql.append("    ISNULL(su.Factory, '') AS factory, \n");
        sql.append("    ISNULL(su.CreatedBy, '') AS createdBy, \n");
        sql.append("    CONVERT(VARCHAR(19), su.CreatedAt, 120) AS createdAt, \n");
        sql.append("    CONVERT(VARCHAR(19), su.UpdatedAt, 120) AS updatedAt \n");
        sql.append("FROM QCFB_StatusUpdate su WITH(NOLOCK) \n");
        sql.append("WHERE 1=1 \n");

        if (fromDate != null && !fromDate.trim().isEmpty()) {
            sql.append("  AND su.DateApprove >= ? \n");
            params.add(fromDate.trim());
        }
        if (toDate != null && !toDate.trim().isEmpty()) {
            sql.append("  AND su.DateApprove <= ? \n");
            params.add(toDate.trim());
        }
        if (po != null && !po.trim().isEmpty()) {
            sql.append("  AND su.PO LIKE ? \n");
            params.add("%" + po.trim() + "%");
        }
        if (item != null && !item.trim().isEmpty()) {
            sql.append("  AND su.Item LIKE ? \n");
            params.add("%" + item.trim() + "%");
        }
        if (supplier != null && !supplier.trim().isEmpty()) {
            sql.append("  AND su.Supplier = ? \n");
            params.add(supplier.trim());
        }
        if (keyword != null && !keyword.trim().isEmpty()) {
            String kw = "%" + keyword.trim() + "%";
            sql.append("  AND (su.ColorName LIKE ? OR su.Invoice LIKE ? OR su.Remark LIKE ? OR su.JobsJson LIKE ?) \n");
            params.add(kw);
            params.add(kw);
            params.add(kw);
            params.add(kw);
        }

        sql.append("ORDER BY su.UpdatedAt DESC, su.DateApprove DESC \n");

        return jdbcTemplate.queryForList(sql.toString(), params.toArray());
    }

    private Double toDouble(Object obj) {
        if (obj == null) return 0.0;
        if (obj instanceof Number) return ((Number) obj).doubleValue();
        try {
            return Double.parseDouble(obj.toString().trim());
        } catch (Exception e) {
            return 0.0;
        }
    }

    private Integer toInteger(Object obj) {
        if (obj == null) return null;
        if (obj instanceof Number) return ((Number) obj).intValue();
        try {
            return Integer.parseInt(obj.toString().trim());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Tra cứu thông tin PO, Item và cột Remarks theo PO, Item, ColorCode, ColorName, Invoice, Batch
     */
    public Map<String, Object> getRemarkAndJobs(
            String po, String item, String colorCode, String colorName, String invoice, String batch
    ) {
        return getRemarkAndJobs(po, item, colorCode, colorName, invoice, batch, null);
    }

    /**
     * Tra cứu thông tin PO, Item và cột Remarks theo PO, Item, ColorCode, ColorName, Invoice, Batch
     */
    public Map<String, Object> getRemarkAndJobs(
            String po, String item, String colorCode, String colorName, String invoice, String batch, String rollNo
    ) {
        Map<String, Object> result = new HashMap<>();

        if (po == null || po.trim().isEmpty() || item == null || item.trim().isEmpty()) {
            result.put("found", false);
            result.put("message", "PO và Item là 2 tham số bắt buộc!");
            result.put("remarks", null);
            return result;
        }

        StringBuilder sql = new StringBuilder();
        List<Object> params = new ArrayList<>();

        sql.append("SELECT TOP 1 \n");
        sql.append("    Id, PO, Item, ColorCode, ColorName, Invoice, Batch, Supplier, \n");
        sql.append("    DateApprove, ActualWidth, QtyReceive, QtyInspection, StdWidth, \n");
        sql.append("    Remark, CreatedAt, UpdatedAt \n");
        sql.append("FROM QCFB_StatusUpdate WITH(NOLOCK) \n");
        sql.append("WHERE PO = ? AND Item = ? \n");
        params.add(po.trim());
        params.add(item.trim());

        if (colorCode != null && !colorCode.trim().isEmpty()) {
            sql.append("  AND (ISNULL(ColorCode, '') = ? OR ColorCode LIKE ?) \n");
            params.add(colorCode.trim());
            params.add("%" + colorCode.trim() + "%");
        }
        if (colorName != null && !colorName.trim().isEmpty()) {
            sql.append("  AND (ISNULL(ColorName, '') = ? OR ColorName LIKE ?) \n");
            params.add(colorName.trim());
            params.add("%" + colorName.trim() + "%");
        }
        if (invoice != null && !invoice.trim().isEmpty()) {
            sql.append("  AND ISNULL(Invoice, '') = ? \n");
            params.add(invoice.trim());
        }
        if (batch != null && !batch.trim().isEmpty()) {
            sql.append("  AND ISNULL(Batch, '') = ? \n");
            params.add(batch.trim());
        }
        sql.append("ORDER BY UpdatedAt DESC, Id DESC \n");

        List<Map<String, Object>> list = jdbcTemplate.queryForList(sql.toString(), params.toArray());

        if (!list.isEmpty()) {
            populateStatusUpdateResult(result, list.get(0));
        } else {
            // Fallback tìm kiếm linh hoạt theo PO + Item nếu các thuộc tính phụ không khớp hoàn toàn
            String fallbackSql = "SELECT TOP 1 Id, PO, Item, ColorCode, ColorName, Invoice, Batch, Supplier, " +
                    "DateApprove, ActualWidth, QtyReceive, QtyInspection, StdWidth, Remark " +
                    "FROM QCFB_StatusUpdate WITH(NOLOCK) WHERE PO = ? AND Item = ? ORDER BY UpdatedAt DESC, Id DESC";
            List<Map<String, Object>> fallbackList = jdbcTemplate.queryForList(fallbackSql, po.trim(), item.trim());
            if (!fallbackList.isEmpty()) {
                populateStatusUpdateResult(result, fallbackList.get(0));
                result.put("isPartialMatch", true);
            } else {
                result.put("found", false);
                result.put("message", "Không tìm thấy dữ liệu khớp với thông tin PO: " + po + ", Item: " + item);
                result.put("po", po);
                result.put("item", item);
                result.put("remarks", null);
            }
        }

        return result;
    }

    /**
     * Điền thông tin cơ bản của Lô vải và cột Remarks
     */
    private void populateStatusUpdateResult(Map<String, Object> result, Map<String, Object> row) {
        String remarks = row.get("Remark") != null ? row.get("Remark").toString() : "";

        result.put("found", true);
        result.put("id", row.get("Id"));
        result.put("po", row.get("PO"));
        result.put("item", row.get("Item"));
        result.put("colorCode", row.get("ColorCode"));
        result.put("colorName", row.get("ColorName"));
        result.put("invoice", row.get("Invoice"));
        result.put("batch", row.get("Batch"));
        result.put("supplier", row.get("Supplier"));
        result.put("dateApprove", row.get("DateApprove"));
        result.put("qtyReceive", row.get("QtyReceive"));
        result.put("qtyInspection", row.get("QtyInspection"));
        result.put("stdWidth", row.get("StdWidth"));
        result.put("actualWidth", row.get("ActualWidth"));
        result.put("remarks", remarks);
    }

    /**
     * Bulk insert multiple rolls into InlineFBWHPkList with deduplication check.
     * Silently skips duplicates (both internal duplicates in request and existing records in DB).
     * Returns: Map with "success" (boolean) and "message" (String).
     */
    public Map<String, Object> insertBulkPackingList(List<PackingListRollItem> rawItems, String defaultFactory, String defaultCreatedBy) {
        Map<String, Object> response = new HashMap<>();
        if (rawItems == null || rawItems.isEmpty()) {
            response.put("success", true);
            response.put("message", "Success");
            return response;
        }

        try {
            // 1. In-memory deduplication & normalization
            Set<String> seenQrs = new HashSet<>();
            Set<String> seenCompositeKeys = new HashSet<>();
            List<PackingListRollItem> uniqueInputList = new ArrayList<>();

            for (PackingListRollItem item : rawItems) {
                if (item == null) continue;

                // Inherit default factory and createdBy if missing
                if ((item.getFactory() == null || item.getFactory().trim().isEmpty()) && defaultFactory != null) {
                    item.setFactory(defaultFactory.trim());
                }
                if (item.getFactory() != null && !item.getFactory().trim().isEmpty()) {
                    item.setFactory(normalizeFactoryCode(item.getFactory()));
                }
                if (item.getCreatedBy() == null || item.getCreatedBy().trim().isEmpty()) {
                    item.setCreatedBy(defaultCreatedBy != null && !defaultCreatedBy.trim().isEmpty() ? defaultCreatedBy.trim() : "TPro");
                }
                if ((item.getColorCode() == null || item.getColorCode().trim().isEmpty())
                        && item.getColor() != null && !item.getColor().trim().isEmpty()) {
                    String[] colorParts = item.getColor().trim().split("\\s+");
                    if (colorParts.length > 0 && !colorParts[0].isEmpty()) {
                        item.setColorCode(colorParts[0]);
                    }
                }

                String qr = cleanStr(item.getQrCode());
                String po = cleanStr(item.getOrderNumber());
                String inv = cleanStr(item.getInvoiceNo());
                String rollItem = cleanStr(item.getRollItem());
                String batch = cleanStr(item.getBatchNo());
                String rollNo = cleanStr(item.getRollNo());

                // Skip if both QR and composite key are missing
                if (qr.isEmpty() && (po.isEmpty() || rollNo.isEmpty())) {
                    continue;
                }

                // Check in-memory QR duplicate
                if (!qr.isEmpty()) {
                    if (seenQrs.contains(qr.toUpperCase())) {
                        continue; // Duplicate within payload, skip
                    }
                    seenQrs.add(qr.toUpperCase());
                }

                // Check in-memory Composite Key duplicate
                String compKey = buildCompositeKey(po, inv, rollItem, batch, rollNo);
                if (!compKey.isEmpty()) {
                    if (seenCompositeKeys.contains(compKey)) {
                        continue; // Duplicate within payload, skip
                    }
                    seenCompositeKeys.add(compKey);
                }

                uniqueInputList.add(item);
            }

            if (uniqueInputList.isEmpty()) {
                response.put("success", true);
                response.put("message", "Success");
                return response;
            }

            // 2. Query database to find existing QrCodes
            Set<String> existingQrsInDb = new HashSet<>();
            List<String> qrListToCheck = new ArrayList<>();
            for (PackingListRollItem it : uniqueInputList) {
                String qr = cleanStr(it.getQrCode());
                if (!qr.isEmpty()) {
                    qrListToCheck.add(qr);
                }
            }

            // Chunk QR checking in batches of 500 to avoid SQL parameter limit
            int chunkSize = 500;
            for (int i = 0; i < qrListToCheck.size(); i += chunkSize) {
                List<String> subList = qrListToCheck.subList(i, Math.min(i + chunkSize, qrListToCheck.size()));
                String inSql = String.join(",", Collections.nCopies(subList.size(), "?"));
                String checkSql = "SELECT DISTINCT QrCode FROM dbo.InlineFBWHPkList WITH (NOLOCK) WHERE QrCode IN (" + inSql + ")";
                List<String> found = jdbcTemplate.query(checkSql, (rs, rowNum) -> rs.getString("QrCode"), subList.toArray());
                for (String f : found) {
                    if (f != null) existingQrsInDb.add(f.trim().toUpperCase());
                }
            }

            // 3. Query database to find existing Composite Keys
            Set<String> existingCompositeKeysInDb = new HashSet<>();
            Set<String> uniqueInvoices = new HashSet<>();
            for (PackingListRollItem it : uniqueInputList) {
                String inv = cleanStr(it.getInvoiceNo());
                if (!inv.isEmpty()) {
                    uniqueInvoices.add(inv);
                }
            }

            if (!uniqueInvoices.isEmpty()) {
                List<String> invList = new ArrayList<>(uniqueInvoices);
                for (int i = 0; i < invList.size(); i += chunkSize) {
                    List<String> subInvs = invList.subList(i, Math.min(i + chunkSize, invList.size()));
                    String inSql = String.join(",", Collections.nCopies(subInvs.size(), "?"));
                    String checkSql = "SELECT OrderNumber, InvoiceNo, RollItem, ISNULL(BatchNo, '') AS BatchNo, RollNo " +
                                      "FROM dbo.InlineFBWHPkList WITH (NOLOCK) " +
                                      "WHERE InvoiceNo IN (" + inSql + ")";
                    jdbcTemplate.query(checkSql, rs -> {
                        String rPo = cleanStr(rs.getString("OrderNumber"));
                        String rInv = cleanStr(rs.getString("InvoiceNo"));
                        String rItem = cleanStr(rs.getString("RollItem"));
                        String rBatch = cleanStr(rs.getString("BatchNo"));
                        String rRollNo = cleanStr(rs.getString("RollNo"));
                        existingCompositeKeysInDb.add(buildCompositeKey(rPo, rInv, rItem, rBatch, rRollNo));
                    }, subInvs.toArray());
                }
            }

            // 4. Filter toInsert list
            List<PackingListRollItem> toInsert = new ArrayList<>();
            for (PackingListRollItem it : uniqueInputList) {
                String qr = cleanStr(it.getQrCode());
                if (!qr.isEmpty() && existingQrsInDb.contains(qr.toUpperCase())) {
                    continue; // Skip DB duplicate by QrCode
                }

                String compKey = buildCompositeKey(
                    cleanStr(it.getOrderNumber()),
                    cleanStr(it.getInvoiceNo()),
                    cleanStr(it.getRollItem()),
                    cleanStr(it.getBatchNo()),
                    cleanStr(it.getRollNo())
                );
                if (!compKey.isEmpty() && existingCompositeKeysInDb.contains(compKey)) {
                    continue; // Skip DB duplicate by composite key
                }

                toInsert.add(it);
            }

            // 5. Perform batch insert if there are new items
            if (!toInsert.isEmpty()) {
                String insertSql = "INSERT INTO dbo.InlineFBWHPkList (" +
                        "OrderNumber, SupCode, InvoiceNo, InvoiceDate, QrCode, RollItem, " +
                        "Color, ColorCode, BatchNo, RollNo, ShipLength, NW, GW, " +
                        "OrderNoFac, Factory, CreatedBy, SysCreateDate, Width, Qc, " +
                        "PrintStt, TranferSupp, NumPrint, BarCode, Customer, Invoice2, " +
                        "Remark2, T2Code, MaterialDescription, Location" +
                        ") VALUES (" +
                        "?, ?, ?, ?, ?, ?, " +
                        "?, ?, ?, ?, ?, ?, ?, " +
                        "?, ?, ?, GETDATE(), ?, ?, " +
                        "?, ?, ?, ?, ?, ?, " +
                        "?, ?, ?, ?" +
                        ")";

                jdbcTemplate.batchUpdate(insertSql, toInsert, 200, (ps, item) -> {
                    ps.setString(1, item.getOrderNumber());
                    ps.setString(2, item.getSupCode());
                    ps.setString(3, item.getInvoiceNo());
                    ps.setString(4, item.getInvoiceDate());
                    ps.setString(5, item.getQrCode());
                    ps.setString(6, item.getRollItem());
                    ps.setString(7, item.getColor());
                    ps.setString(8, item.getColorCode());
                    ps.setString(9, item.getBatchNo());
                    ps.setString(10, item.getRollNo());

                    if (item.getShipLength() != null) ps.setDouble(11, item.getShipLength());
                    else ps.setNull(11, java.sql.Types.FLOAT);

                    if (item.getNw() != null) ps.setDouble(12, item.getNw());
                    else ps.setNull(12, java.sql.Types.FLOAT);

                    if (item.getGw() != null) ps.setDouble(13, item.getGw());
                    else ps.setNull(13, java.sql.Types.FLOAT);

                    ps.setString(14, item.getOrderNoFac());
                    ps.setString(15, item.getFactory());
                    ps.setString(16, item.getCreatedBy());

                    if (item.getWidth() != null) ps.setDouble(17, item.getWidth());
                    else ps.setNull(17, java.sql.Types.FLOAT);

                    ps.setString(18, item.getQc());

                    if (item.getPrintStt() != null) ps.setInt(19, item.getPrintStt());
                    else ps.setInt(19, 0);

                    ps.setString(20, item.getTranferSupp());

                    if (item.getNumPrint() != null) ps.setInt(21, item.getNumPrint());
                    else ps.setInt(21, 0);

                    ps.setString(22, item.getBarCode());
                    ps.setString(23, item.getCustomer());
                    ps.setString(24, item.getInvoice2());
                    ps.setString(25, item.getRemark2());
                    ps.setString(26, item.getT2Code());
                    ps.setString(27, item.getMaterialDescription());
                    ps.setString(28, item.getLocation());
                });
            }

            response.put("success", true);
            response.put("message", "Success");
            return response;

        } catch (Exception e) {
            response.put("success", false);
            response.put("message", "Internal server error: " + (e.getMessage() != null ? e.getMessage() : e.toString()));
            return response;
        }
    }

    private String cleanStr(String val) {
        return val == null ? "" : val.trim();
    }

    private String normalizeFactoryCode(String fac) {
        if (fac == null) return null;
        String f = fac.trim();
        if (f.isEmpty()) return f;
        // Convert "A1AF1" -> "F1", "A1AF2" -> "F2", "A1A-F1" -> "F1", etc.
        if (f.toUpperCase().matches("^A1A[-_\\s]*F\\d+.*$")) {
            f = f.replaceFirst("(?i)^A1A[-_\\s]*", "").trim();
        }
        return f.length() > 5 ? f.substring(0, 5) : f;
    }

    private String buildCompositeKey(String po, String inv, String rollItem, String batch, String rollNo) {
        if (po.isEmpty() && inv.isEmpty() && rollNo.isEmpty()) return "";
        return (po + "|" + inv + "|" + rollItem + "|" + batch + "|" + rollNo).toUpperCase();
    }
}
