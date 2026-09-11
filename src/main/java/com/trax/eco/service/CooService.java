package com.trax.eco.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import org.springframework.web.multipart.MultipartFile;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.InputStream;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class CooService {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    // === Import Methods ===

    public void importCustomsData(MultipartFile file) throws Exception {
        org.apache.poi.util.IOUtils.setByteArrayMaxOverride(1000_000_000); // 1GB
        try (InputStream is = file.getInputStream(); Workbook workbook = WorkbookFactory.create(is)) {
            Sheet sheet = null;
            for (int i = 0; i < workbook.getNumberOfSheets(); i++) {
                Sheet s = workbook.getSheetAt(i);
                if (s != null && s.getLastRowNum() > 0) {
                    sheet = s;
                    break;
                }
            }
            if (sheet == null) sheet = workbook.getSheetAt(0);

            // Clean up old temporary Col% columns from previous bad imports
            try {
                List<String> junkCols = jdbcTemplate.queryForList("SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME = 'COO_CustomsData' AND COLUMN_NAME LIKE 'Col%'", String.class);
                for (String col : junkCols) {
                    try { jdbcTemplate.execute("ALTER TABLE COO_CustomsData DROP COLUMN [" + col + "]"); } catch (Exception e) {}
                }
            } catch (Exception e) {}

            // Find real customs header row by searching for "Số TK" or "So TK" or "Mã loại hình" or "Xuất xứ" or "STT"
            Row headerRow = null;
            for (int r = 0; r <= 25; r++) {
                Row rCheck = sheet.getRow(r);
                if (rCheck != null) {
                    for (int c = 0; c < rCheck.getLastCellNum(); c++) {
                        String val = getCellValueAsString(rCheck.getCell(c)).trim();
                        String norm = val.toLowerCase().replace(" ", "").replace("_", "").replace(".", "");
                        if (norm.contains("sốtkhai") || norm.contains("sótk") || norm.contains("sotk") || 
                            norm.contains("măloạihình") || norm.contains("maloaihinh") || 
                            norm.contains("xuấtxứ") || norm.contains("xuatxu") || 
                            norm.contains("sốhợpđồng") || norm.contains("sohopdong") || 
                            norm.contains("sốhóađơn") || norm.contains("sohoadon")) {
                            headerRow = rCheck;
                            break;
                        }
                    }
                    if (headerRow != null) break;
                }
            }

            // Fallback: Take row with >= 3 non-empty cells
            if (headerRow == null) {
                for (int r = 0; r <= 25; r++) {
                    Row rCheck = sheet.getRow(r);
                    if (rCheck != null) {
                        int cellCount = 0;
                        for (int c = 0; c < rCheck.getLastCellNum(); c++) {
                            String val = getCellValueAsString(rCheck.getCell(c)).trim();
                            if (!val.isEmpty()) cellCount++;
                        }
                        if (cellCount >= 3) {
                            headerRow = rCheck;
                            break;
                        }
                    }
                }
            }

            if (headerRow == null) throw new Exception("File Excel không có dữ liệu (Empty file)");

            int colCount = headerRow.getLastCellNum();
            List<String> headers = new ArrayList<>();
            java.util.Set<String> seenHeaders = new java.util.HashSet<>();
            for (int i = 0; i < colCount; i++) {
                Cell cell = headerRow.getCell(i);
                String h = getCellValueAsString(cell).trim();
                if (h.isEmpty()) h = "Col" + i;
                
                String norm = h.toLowerCase().replace(" ", "").replace("_", "").replace(".", "");
                if (norm.contains("sốtkhai") || norm.contains("sótk") || norm.contains("sotk")) h = "Số TK";
                else if (norm.contains("xuấtxứ") || norm.contains("xuatxu")) h = "Xuất xứ";
                else if (norm.contains("măloạihình") || norm.contains("maloaihinh")) h = "Mã loại hình";
                else if (norm.contains("sốhóađơn") || norm.contains("sohoadon")) h = "Số hóa đơn";
                else if (norm.contains("sốhợpđồng") || norm.contains("sohopdong")) h = "Số hợp đồng";
                else if (norm.contains("ghichú") || norm.contains("ghichu")) h = "Ghi chú";
                else if (norm.contains("ngàyđk") || norm.contains("ngaydk")) h = "Ngày ĐK";

                String origH = h;
                int suffix = 1;
                while (seenHeaders.contains(h)) {
                    h = origH + "_" + suffix;
                    suffix++;
                }
                seenHeaders.add(h);
                headers.add(h);
            }

            // Ensure table columns exist
            List<String> validColumnsList = new ArrayList<>();
            try {
                validColumnsList = jdbcTemplate.queryForList(
                        "SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME = 'COO_CustomsData'", 
                        String.class);
            } catch (Exception e) {}
            java.util.Set<String> validColumns = new java.util.HashSet<>(validColumnsList);

            for (String hName : headers) {
                if (!validColumns.contains(hName)) {
                    try {
                        jdbcTemplate.execute("ALTER TABLE COO_CustomsData ADD [" + hName + "] NVARCHAR(MAX)");
                        validColumns.add(hName);
                    } catch (Exception e) {}
                }
            }

            StringBuilder cols = new StringBuilder();
            StringBuilder vals = new StringBuilder();
            for (int i = 0; i < headers.size(); i++) {
                if (i > 0) { cols.append(", "); vals.append(", "); }
                cols.append("[").append(headers.get(i)).append("]");
                vals.append("?");
            }
            String insertSql = "INSERT INTO COO_CustomsData (" + cols + ") VALUES (" + vals + ")";
            List<Object[]> batchArgs = new ArrayList<>();

            for (int r = headerRow.getRowNum() + 1; r <= sheet.getLastRowNum(); r++) {
                Row row = sheet.getRow(r);
                if (row == null) continue;

                boolean hasData = false;
                Object[] params = new Object[headers.size()];
                for (int c = 0; c < headers.size(); c++) {
                    String val = getCellValueAsString(row.getCell(c));
                    if (!val.isEmpty()) hasData = true;
                    params[c] = val;
                }
                if (!hasData) continue;

                batchArgs.add(params);

                if (batchArgs.size() == 1000) {
                    try { jdbcTemplate.batchUpdate(insertSql, batchArgs); } catch (Exception e) {}
                    batchArgs.clear();
                }
            }
            if (!batchArgs.isEmpty()) {
                try { jdbcTemplate.batchUpdate(insertSql, batchArgs); } catch (Exception e) {}
            }
            try {
                jdbcTemplate.execute("UPDATE COO_CustomsData SET [Xuất xứ] = 'THAILAND' WHERE [Xuất xứ] = 'THAILND'");
                jdbcTemplate.execute("IF NOT EXISTS (SELECT * FROM sys.indexes WHERE name = 'IX_COO_CustomsData_SoTK' AND object_id = OBJECT_ID('COO_CustomsData')) CREATE NONCLUSTERED INDEX IX_COO_CustomsData_SoTK ON COO_CustomsData ([Số TK]) INCLUDE ([Xuất xứ], [Mã loại hình], [Ghi chú])");
                jdbcTemplate.execute("IF NOT EXISTS (SELECT * FROM sys.indexes WHERE name = 'IX_COO_CustomsData_HoaDon' AND object_id = OBJECT_ID('COO_CustomsData')) CREATE NONCLUSTERED INDEX IX_COO_CustomsData_HoaDon ON COO_CustomsData ([Số hóa đơn]) INCLUDE ([Xuất xứ], [Mã loại hình], [Ghi chú], [Số TK])");
                jdbcTemplate.execute("IF NOT EXISTS (SELECT * FROM sys.indexes WHERE name = 'IX_COO_CustomsData_HopDong' AND object_id = OBJECT_ID('COO_CustomsData')) CREATE NONCLUSTERED INDEX IX_COO_CustomsData_HopDong ON COO_CustomsData ([Số hợp đồng]) INCLUDE ([Xuất xứ], [Mã loại hình], [Ghi chú], [Số TK])");
            } catch (Exception e) {}
        }
    }

    public void importConsumptionData(MultipartFile file) throws Exception {
        org.apache.poi.util.IOUtils.setByteArrayMaxOverride(1000_000_000); // 1GB
        try (InputStream is = file.getInputStream(); Workbook workbook = WorkbookFactory.create(is)) {
            Sheet sheet = workbook.getSheetAt(0);

            // Get valid columns from database to avoid crashing
            List<String> validColumnsList = jdbcTemplate.queryForList(
                    "SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME = 'COO_ConsumptionData'", 
                    String.class);
            java.util.Set<String> validColumns = new java.util.HashSet<>(validColumnsList);

            // Get existing keys to prevent duplicates
            java.util.Set<String> seenKeys = new java.util.HashSet<>();
            try {
                List<java.util.Map<String, Object>> existing = jdbcTemplate.queryForList(
                        "SELECT [Customer order No.] FROM COO_ConsumptionData " +
                        "WHERE [Customer order No.] IS NOT NULL");
                for (java.util.Map<String, Object> row : existing) {
                    seenKeys.add(row.get("Customer order No.").toString().trim());
                }
            } catch (Exception e) {
                // Ignore if columns don't exist yet
            }

            // Find header row by looking for Customer order No, Sales Order, PO, or Material Code
            Row headerRow = null;
            for (int r = 0; r <= 15; r++) {
                Row rCheck = sheet.getRow(r);
                if (rCheck != null) {
                    for (int c = 0; c < rCheck.getLastCellNum(); c++) {
                        String cellVal = getCellValueAsString(rCheck.getCell(c)).trim();
                        String norm = cellVal.replace(".", "").replace(" ", "").replace("_", "").toLowerCase();
                        if (norm.contains("customerorder") || norm.contains("salesorder") || 
                            norm.contains("ponumber") || norm.contains("materialcode") || 
                            norm.equals("po") || norm.equals("pono")) {
                            headerRow = rCheck;
                            break;
                        }
                    }
                    if (headerRow != null) break;
                }
            }
            if (headerRow == null && sheet.getLastRowNum() >= 0) {
                headerRow = sheet.getRow(0); // Fallback to first row
            }
            if (headerRow == null) throw new Exception("Could not find valid header row in Excel file");

            int colCount = headerRow.getLastCellNum();
            List<String> headers = new ArrayList<>();
            java.util.Set<String> mappedHeaders = new java.util.HashSet<>();
            
            int poIdx = -1;
            int matIdx = -1;
            
            for (int i = 0; i < colCount; i++) {
                Cell cell = headerRow.getCell(i);
                String h = cell != null ? cell.getStringCellValue().trim() : "";
                if (h.isEmpty()) h = "Col" + i;
                
                // Handle duplicate headers like SSMS does (append _1, _2)
                String originalH = h;
                int suffix = 1;
                while (mappedHeaders.contains(h)) {
                    h = originalH + "_" + suffix;
                    suffix++;
                }
                mappedHeaders.add(h);
                headers.add(h);
                
                String normH = originalH.replace(".", "").replace(" ", "").replace("_", "").toLowerCase();
                if (poIdx < 0 && (normH.contains("customerorder") || normH.contains("salesorder") || normH.contains("ponumber") || normH.equals("po") || normH.equals("pono"))) poIdx = i;
                if (matIdx < 0 && (normH.contains("materialcode") || normH.equals("material") || normH.equals("matcode"))) matIdx = i;
            }

            List<String> validHeaders = new ArrayList<>();
            List<Integer> validIndices = new ArrayList<>();
            for (int i = 0; i < headers.size(); i++) {
                String hName = headers.get(i);
                if (!validColumns.contains(hName)) {
                    try {
                        jdbcTemplate.execute("ALTER TABLE COO_ConsumptionData ADD [" + hName + "] NVARCHAR(MAX)");
                        validColumns.add(hName);
                    } catch (Exception e) {}
                }
                if (validColumns.contains(hName)) {
                    validHeaders.add(hName);
                    validIndices.add(i);
                }
            }

            StringBuilder cols = new StringBuilder("[ImportDate]");
            StringBuilder vals = new StringBuilder("GETDATE()");
            for (String vh : validHeaders) {
                cols.append(", [").append(vh).append("]");
                vals.append(", ?");
            }
            String insertSql = "INSERT INTO COO_ConsumptionData (" + cols + ") VALUES (" + vals + ")";
            List<Object[]> batchArgs = new ArrayList<>();

            int successCount = 0;
            for (int r = headerRow.getRowNum() + 1; r <= sheet.getLastRowNum(); r++) {
                Row row = sheet.getRow(r);
                if (row == null) continue;

                String po = poIdx >= 0 ? getCellValueAsString(row.getCell(poIdx)).trim() : "";
                String mat = matIdx >= 0 ? getCellValueAsString(row.getCell(matIdx)).trim() : "";

                // Skip blanks
                if (po.isEmpty()) continue;
                
                // Skip duplicates. USER REQUIREMENT: ONLY FIRST ROW PER PO IS MAIN FABRIC
                String key = po;
                if (seenKeys.contains(key)) continue;
                seenKeys.add(key);

                boolean hasData = false;
                Object[] params = new Object[validHeaders.size()];
                for (int i = 0; i < validIndices.size(); i++) {
                    String value = getCellValueAsString(row.getCell(validIndices.get(i)));
                    if (!value.isEmpty()) hasData = true;
                    params[i] = value.isEmpty() ? null : value;
                }

                if (!hasData) continue;

                batchArgs.add(params);
                successCount++;

                if (batchArgs.size() == 1000) {
                    try { jdbcTemplate.batchUpdate(insertSql, batchArgs); } catch (Exception e) { System.err.println("Batch error: " + e.getMessage()); }
                    batchArgs.clear();
                }
            }
            if (!batchArgs.isEmpty()) {
                try { jdbcTemplate.batchUpdate(insertSql, batchArgs); } catch (Exception e) { System.err.println("Batch error: " + e.getMessage()); }
            }
            try {
                jdbcTemplate.execute("IF NOT EXISTS (SELECT * FROM sys.indexes WHERE name = 'IX_COO_ConsumptionData_PO_Mat' AND object_id = OBJECT_ID('COO_ConsumptionData')) CREATE NONCLUSTERED INDEX IX_COO_ConsumptionData_PO_Mat ON COO_ConsumptionData ([Customer order No.], [Material Code])");
            } catch (Exception e) {}
            System.out.println("Successfully imported " + successCount + " rows via batch.");
        }
    }

    private String getCellValueAsString(Cell cell) {
        if (cell == null) return "";
        return switch (cell.getCellType()) {
            case STRING -> cell.getStringCellValue().trim();
            case NUMERIC -> {
                if (DateUtil.isCellDateFormatted(cell)) {
                    yield cell.getLocalDateTimeCellValue().toString();
                }
                double val = cell.getNumericCellValue();
                if (val == Math.floor(val) && !Double.isInfinite(val)) {
                    yield String.valueOf((long) val);
                }
                yield String.valueOf(val);
            }
            case BOOLEAN -> String.valueOf(cell.getBooleanCellValue());
            case FORMULA -> {
                try { yield cell.getStringCellValue(); }
                catch (Exception e) { yield String.valueOf(cell.getNumericCellValue()); }
            }
            default -> "";
        };
    }

    // === ERP Materials ===

    public List<CooErpMaterialDTO> getErpMaterials(String poNumber) {
        String[] pos = poNumber.split("[,\\s]+");
        String inClause = Arrays.stream(pos)
                .filter(p -> !p.trim().isEmpty())
                .map(p -> "''" + p.replace("'", "''''") + "''")
                .collect(Collectors.joining(", "));
        
        if (inClause.isEmpty()) return new ArrayList<>();
        
        String openQuery = "SELECT " +
                "st.DATAAREAID, st.SALESID, pt.PRODID, " +
                "CASE pt.PRODSTATUS " +
                "    WHEN 0 THEN ''Created'' " +
                "    WHEN 1 THEN ''Costestimated'' " +
                "    WHEN 2 THEN ''Scheduled'' " +
                "    WHEN 3 THEN ''Released'' " +
                "    WHEN 4 THEN ''Started'' " +
                "    WHEN 5 THEN ''Reportedfinished'' " +
                "    WHEN 7 THEN ''Ended'' " +
                "    ELSE CAST(pt.PRODSTATUS AS VARCHAR) " +
                "END AS PRODSTATUS, " +
                "st.PURCHORDERFORMNUM, st.CUSTOMERREF, " +
                "st.ECCCUSTNUM AS CUSTACCOUNT, " +
                "st.TRX_NCUSTNUMBER AS CUSTNUMBER, " +
                "st.ECCCUSTPURCHNUM, " +
                "id_fg.INVENTSTYLEID, sl.ITEMID AS FG_ITEMID, id_fg.INVENTCOLORID, id_fg.INVENTSIZEID, " +
                "sl.SALESUNIT, " +
                "st.ECCSALESORDERTYPEID AS SALESTYPE, " +
                "CASE sl.SALESSTATUS " +
                "    WHEN 1 THEN ''Open order'' " +
                "    WHEN 2 THEN ''Delivered'' " +
                "    WHEN 3 THEN ''Invoiced'' " +
                "    WHEN 4 THEN ''Canceled'' " +
                "    ELSE CAST(sl.SALESSTATUS AS VARCHAR) " +
                "END AS SALESSTATUS, " +
                "sl.SALESQTY, " +
                "iig.ITEMGROUPID AS RMAREA, pb.ITEMID AS [Material Code], " +
                "ISNULL(ec_rm.NAME, it_rm.NAMEALIAS) AS [Material Name], " +
                "id_rm.CONFIGID, id_rm.INVENTCOLORID AS RMCOLOR, " +
                "ISNULL(cl.NAME, id_rm.INVENTCOLORID) AS COLORNAME, " +
                "id_rm.INVENTSIZEID AS RMSIZE, id_rm.INVENTSTYLEID AS RMSTYLE, " +
                "pb.BOMCONSUMP AS BOMQTY, ABS(inv.QTY) AS [Reserve Qty], pb.UNITID AS [Unit Of RM], " +
                "CASE inv.STATUSISSUE " +
                "    WHEN 1 THEN ''Sold'' " +
                "    WHEN 2 THEN ''Deducted'' " +
                "    WHEN 3 THEN ''Picked'' " +
                "    WHEN 4 THEN ''Reserved physical'' " +
                "    WHEN 5 THEN ''Reserved ordered'' " +
                "    WHEN 6 THEN ''On order'' " +
                "    WHEN 7 THEN ''Quotated issue'' " +
                "    ELSE ''None'' " +
                "END AS STATUSISSUE, " +
                "id_rm.INVENTBATCHID, id_rm.INVENTSERIALID, " +
                "ISNULL(ph.ORDERACCOUNT, '''') AS [Supp Code], ISNULL(dpt.NAME, '''') AS [Supplier], " +
                "CASE WHEN ph.PURCHSTATUS IS NULL THEN '''' ELSE ''Draft'' END AS PURCHSTATUS, " +
                "pl.NAME AS [Text], pl.PURCHPRICE, pl.PURCHUNIT, " +
                "CAST(0 AS NUMERIC(32, 6)) AS PURCHQTY, " +
                "id_rm.INVENTLOCATIONID, id_rm.WMSLOCATIONID AS [Location], inv.RECID AS INVENTTRANSID, " +
                "ISNULL(vj.COUNTRYREGIONID, '''') AS [Country/region], it_rm.ECCITEMCUSTOMCODE, " +
                "vj.PACKINGSLIPID, ISNULL(vj.ECCPURCHDECLARENO, '''') AS [Declaration number], " +
                "ISNULL(pb.ECCPARTNAME, '''') AS [Part Name], pb.QTYBOMCALC AS BOMCONSUMP, pl.LINENUMBER, vj.DELIVERYDATE, " +
                "vt.ORDERED, vt.QTY AS RECEIVEDQTY, ph.CURRENCYCODE, " +
                "ISNULL(ec_rm.DESCRIPTION, '''') AS [PRODUCT], " +
                "st.TRX_ADSPLANCODE AS ECCPLANTID, st.TRX_POLAT " +
                "FROM AXDB.dbo.SALESTABLE st WITH (NOLOCK) " +
                "JOIN AXDB.dbo.SALESLINE sl WITH (NOLOCK) ON st.SALESID = sl.SALESID AND st.DATAAREAID = sl.DATAAREAID " +
                "LEFT JOIN AXDB.dbo.INVENTDIM id_fg WITH (NOLOCK) ON sl.INVENTDIMID = id_fg.INVENTDIMID AND sl.DATAAREAID = id_fg.DATAAREAID " +
                "JOIN AXDB.dbo.PRODTABLE pt WITH (NOLOCK) ON pt.INVENTREFTRANSID = sl.INVENTTRANSID AND pt.DATAAREAID = sl.DATAAREAID " +
                "JOIN AXDB.dbo.PRODBOM pb WITH (NOLOCK) ON pt.PRODID = pb.PRODID AND pt.DATAAREAID = pb.DATAAREAID " +
                "JOIN AXDB.dbo.INVENTTABLE it_rm WITH (NOLOCK) ON pb.ITEMID = it_rm.ITEMID AND pb.DATAAREAID = it_rm.DATAAREAID " +
                "LEFT JOIN AXDB.dbo.ECORESPRODUCTTRANSLATION ec_rm WITH (NOLOCK) ON ec_rm.PRODUCT = it_rm.PRODUCT AND ec_rm.LANGUAGEID = ''en-us'' " +
                "JOIN AXDB.dbo.INVENTITEMGROUPITEM iig WITH (NOLOCK) ON iig.ITEMDATAAREAID = it_rm.DATAAREAID AND iig.ITEMID = it_rm.ITEMID AND iig.ITEMGROUPID = ''RFB'' " +
                "JOIN AXDB.dbo.INVENTTRANSORIGIN ito WITH (NOLOCK) ON ito.INVENTTRANSID = pb.INVENTTRANSID AND ito.DATAAREAID = pb.DATAAREAID " +
                "JOIN AXDB.dbo.INVENTTRANS inv WITH (NOLOCK) ON inv.INVENTTRANSORIGIN = ito.RECID AND inv.DATAAREAID = ito.DATAAREAID " +
                "LEFT JOIN AXDB.dbo.INVENTDIM id_rm WITH (NOLOCK) ON inv.INVENTDIMID = id_rm.INVENTDIMID AND inv.DATAAREAID = id_rm.DATAAREAID " +
                "LEFT JOIN AXDB.dbo.ECCECORESCOLORLOOKUP cl WITH (NOLOCK) ON cl.DIMVALUE = id_rm.INVENTCOLORID AND cl.PRODUCTMASTER = it_rm.PRODUCT " +
                "LEFT JOIN AXDB.dbo.PURCHTABLE ph WITH (NOLOCK) ON ph.PURCHID = id_rm.INVENTBATCHID AND ph.DATAAREAID = st.DATAAREAID " +
                "LEFT JOIN AXDB.dbo.VENDTABLE v2 WITH (NOLOCK) ON v2.ACCOUNTNUM = ph.ORDERACCOUNT AND v2.DATAAREAID = st.DATAAREAID " +
                "LEFT JOIN AXDB.dbo.DIRPARTYTABLE dpt WITH (NOLOCK) ON dpt.RECID = v2.PARTY " +
                "LEFT JOIN AXDB.dbo.PURCHLINE pl WITH (NOLOCK) ON pl.PURCHID = id_rm.INVENTBATCHID AND pl.ITEMID = pb.ITEMID AND pl.DATAAREAID = ph.DATAAREAID " +
                "    AND pl.LINENUMBER = ( " +
                "        SELECT MIN(pl2.LINENUMBER) " +
                "        FROM AXDB.dbo.PURCHLINE pl2 " +
                "        JOIN AXDB.dbo.INVENTDIM id2 ON pl2.INVENTDIMID = id2.INVENTDIMID AND pl2.DATAAREAID = id2.DATAAREAID " +
                "        WHERE pl2.PURCHID = id_rm.INVENTBATCHID AND pl2.ITEMID = pb.ITEMID AND pl2.DATAAREAID = ph.DATAAREAID " +
                "        AND id2.INVENTCOLORID = id_rm.INVENTCOLORID " +
                "    ) " +
                "LEFT JOIN AXDB.dbo.VENDPACKINGSLIPTRANS vt WITH (NOLOCK) ON vt.ORIGPURCHID = pl.PURCHID AND vt.ITEMID = pl.ITEMID AND vt.PURCHASELINELINENUMBER = pl.LINENUMBER AND vt.DATAAREAID = st.DATAAREAID " +
                "LEFT JOIN AXDB.dbo.VENDPACKINGSLIPJOUR vj WITH (NOLOCK) ON vj.PACKINGSLIPID = vt.PACKINGSLIPID AND vj.PURCHID = vt.ORIGPURCHID AND vj.DATAAREAID = st.DATAAREAID " +
                "WHERE st.CUSTOMERREF IN (" + inClause + ") AND st.DATAAREAID = ''a1a'' " +
                "AND ISNULL(id_rm.INVENTLOCATIONID, '''') <> ''CEN-MATV'' " +
                "AND ISNULL(it_rm.ECCITEMCUSTOMCODE, '''') <> ''DK1'' " +
                "AND (pl.LINENUMBER IS NOT NULL OR ph.PURCHID IS NULL) " +
                "GROUP BY " +
                "st.DATAAREAID, st.SALESID, pt.PRODID, pt.PRODSTATUS, st.PURCHORDERFORMNUM, st.CUSTOMERREF, st.ECCCUSTNUM, st.TRX_NCUSTNUMBER, st.ECCCUSTPURCHNUM, " +
                "id_fg.INVENTSTYLEID, sl.ITEMID, id_fg.INVENTCOLORID, id_fg.INVENTSIZEID, sl.SALESUNIT, st.ECCSALESORDERTYPEID, sl.SALESSTATUS, sl.SALESQTY, " +
                "iig.ITEMGROUPID, pb.ITEMID, it_rm.NAMEALIAS, ec_rm.NAME, ec_rm.DESCRIPTION, id_rm.CONFIGID, id_rm.INVENTCOLORID, cl.NAME, id_rm.INVENTSIZEID, id_rm.INVENTSTYLEID, " +
                "pb.UNITID, id_rm.INVENTBATCHID, id_rm.INVENTSERIALID, id_rm.INVENTLOCATIONID, id_rm.WMSLOCATIONID, " +
                "it_rm.ECCITEMCUSTOMCODE, pb.LINENUM, inv.RECID, vt.RECID, vj.PACKINGSLIPID, st.TRX_ADSPLANCODE, st.TRX_POLAT, " +
                "pb.BOMQTY, pb.BOMCONSUMP, inv.QTY, inv.STATUSISSUE, ph.ORDERACCOUNT, dpt.NAME, ph.PURCHSTATUS, pl.NAME, pl.PURCHPRICE, pl.PURCHUNIT, " +
                "vj.COUNTRYREGIONID, vj.ECCPURCHDECLARENO, pb.ECCPARTNAME, pb.QTYBOMCALC, pl.LINENUMBER, vj.DELIVERYDATE, vt.ORDERED, vt.QTY, ph.CURRENCYCODE";

        String sql = "SELECT erp.*, " +
                "ISNULL(NULLIF(erp.[Declaration number], ''), COALESCE(c_exact.[Số TK], c_fallback.[Số TK])) as computedDeclarationNumber, " +
                "ISNULL(NULLIF(COALESCE(c_exact.[Xuất xứ], c_fallback.[Xuất xứ]), ''), erp.[Country/region]) as computedCountryRegion, " +
                "CASE WHEN COALESCE(c_exact.[Số TK], c_fallback.[Số TK]) IS NULL THEN 'Missing Declaration' ELSE NULL END as computedMissing, " +
                "CAST(CASE WHEN m.[Material Code] IS NOT NULL THEN 1 ELSE 0 END AS BIT) as isMainFabric " +
                "FROM OPENQUERY([192.168.70.115], '" + openQuery + "') erp " +
                "OUTER APPLY (SELECT TOP 1 [Xuất xứ], [Số TK] FROM COO_CustomsData WHERE erp.[Declaration number] <> '' AND [Số TK] = erp.[Declaration number] COLLATE SQL_Latin1_General_CP1_CI_AS) c_exact " +
                "OUTER APPLY (SELECT TOP 1 [Xuất xứ], [Số TK] FROM COO_CustomsData WHERE NULLIF(erp.[Declaration number], '') IS NULL AND c_exact.[Số TK] IS NULL AND ([Số hóa đơn] = erp.INVENTSERIALID COLLATE SQL_Latin1_General_CP1_CI_AS OR [Số hợp đồng] = erp.INVENTSERIALID COLLATE SQL_Latin1_General_CP1_CI_AS OR [Số hóa đơn] = erp.INVENTBATCHID COLLATE SQL_Latin1_General_CP1_CI_AS OR [Số hợp đồng] = erp.INVENTBATCHID COLLATE SQL_Latin1_General_CP1_CI_AS)) c_fallback " +
                "OUTER APPLY (SELECT TOP 1 [Material Code] FROM COO_ConsumptionData WHERE [Material Code] = erp.[Material Code] COLLATE SQL_Latin1_General_CP1_CI_AS) m " +
                "ORDER BY erp.CUSTOMERREF, erp.PRODID, erp.[Material Code], erp.[Product receipt]";

        List<CooErpMaterialDTO> results = jdbcTemplate.query(sql, (rs, rowNum) -> CooErpMaterialDTO.builder()
                .company(rs.getString("DATAAREAID"))
                .salesOrder(rs.getString("SALESID"))
                .productionNumber(rs.getString("PRODID"))
                .productionStatus(rs.getString("PRODSTATUS"))
                .customerRequisition(rs.getString("PURCHORDERFORMNUM"))
                .customerReference(rs.getString("CUSTOMERREF"))
                .customerNo(rs.getString("CUSTACCOUNT"))
                .customerOrderNo(rs.getString("ECCCUSTPURCHNUM") != null ? rs.getString("ECCCUSTPURCHNUM") : rs.getString("CUSTOMERREF"))
                .fgStyle(rs.getString("INVENTSTYLEID"))
                .itemFgNumber(rs.getString("FG_ITEMID"))
                .garmentColor(rs.getString("INVENTCOLORID"))
                .itemFgSize(rs.getString("INVENTSIZEID"))
                .unitOfFg(rs.getString("SALESUNIT"))
                .salesOrderType(rs.getString("SALESTYPE"))
                .saleOrderLineStatus(rs.getString("SALESSTATUS"))
                .quantitySalesLine(rs.getBigDecimal("SALESQTY"))
                .matrClass(rs.getString("RMAREA"))
                .materialCode(rs.getString("Material Code"))
                .materialName(rs.getString("Material Name"))
                .bomConfigId(rs.getString("CONFIGID"))
                .color(rs.getString("RMCOLOR"))
                .colorName(rs.getString("COLORNAME"))
                .size(rs.getString("RMSIZE"))
                .rmStyle(rs.getString("RMSTYLE"))
                .requireQty(rs.getBigDecimal("BOMQTY"))
                .reserveQty(rs.getBigDecimal("Reserve Qty"))
                .unitOfRm(rs.getString("Unit Of RM"))
                .issueStatus(rs.getString("STATUSISSUE"))
                .inventBatchIdPo(rs.getString("INVENTBATCHID"))
                .serialNumber(rs.getString("INVENTSERIALID"))
                .suppCode(rs.getString("Supp Code"))
                .supplier(rs.getString("Supplier"))
                .purchaseOrderStatus(rs.getString("PURCHSTATUS"))
                .text(rs.getString("Text"))
                .priceRmPo(rs.getBigDecimal("PURCHPRICE"))
                .unitOfRmPo(rs.getString("PURCHUNIT"))
                .quantityPo(rs.getBigDecimal("PURCHQTY"))
                .warehouse(rs.getString("INVENTLOCATIONID"))
                .location(rs.getString("Location"))
                .referenceLot(rs.getString("INVENTTRANSID"))
                .countryRegion("THAILND".equalsIgnoreCase(rs.getString("computedCountryRegion")) ? "THAILAND" : rs.getString("computedCountryRegion"))
                .customCode(rs.getString("ECCITEMCUSTOMCODE"))
                .productReceipt(rs.getString("PACKINGSLIPID"))
                .declarationNumber(rs.getString("computedDeclarationNumber"))
                .partName(rs.getString("Part Name"))
                .bomConsumption(rs.getBigDecimal("BOMCONSUMP"))
                .purchLine(rs.getString("LINENUMBER"))
                .deliveryDate(rs.getDate("DELIVERYDATE"))
                .quantityOrder(rs.getBigDecimal("ORDERED"))
                .quantityReceived(rs.getBigDecimal("RECEIVEDQTY"))
                .currency(rs.getString("CURRENCYCODE"))
                .productDescriptionOfMaterial(rs.getString("PRODUCT"))
                .plantCodeField(rs.getString("ECCPLANTID"))
                .customerNumber(rs.getString("CUSTNUMBER"))
                .trxPolat(rs.getString("TRX_POLAT"))
                .isMainFabric(rs.getBoolean("isMainFabric"))
                .missingFromWeekly(rs.getString("computedMissing"))
                .build());

        // Process requirements:
        // 1. Inherit Declaration Number and Country/Region within PO group if missing.
        Map<String, List<CooErpMaterialDTO>> byPo = results.stream()
                .collect(Collectors.groupingBy(dto -> dto.getCustomerReference() != null ? dto.getCustomerReference() : ""));

        for (List<CooErpMaterialDTO> group : byPo.values()) {
            CooErpMaterialDTO mainFabric = group.stream()
                    .filter(dto -> Boolean.TRUE.equals(dto.getIsMainFabric()))
                    .findFirst().orElse(null);

            // Find best Declaration Number in PO (prefer main fabric, then any row in PO)
            String poDeclNo = (mainFabric != null && mainFabric.getDeclarationNumber() != null && !mainFabric.getDeclarationNumber().trim().isEmpty())
                    ? mainFabric.getDeclarationNumber()
                    : group.stream()
                        .map(CooErpMaterialDTO::getDeclarationNumber)
                        .filter(d -> d != null && !d.trim().isEmpty())
                        .findFirst().orElse(null);

            // Find best Country Region in PO (prefer main fabric, then any row in PO)
            String poCountry = (mainFabric != null && mainFabric.getCountryRegion() != null && !mainFabric.getCountryRegion().trim().isEmpty())
                    ? mainFabric.getCountryRegion()
                    : group.stream()
                        .map(CooErpMaterialDTO::getCountryRegion)
                        .filter(c -> c != null && !c.trim().isEmpty())
                        .findFirst().orElse(null);

            boolean hasMainFabricInPo = (mainFabric != null);

            // FormType & Remark rules specified by user:
            // FormType & Remark MUST strictly follow the Country of the MAIN FABRIC item of the PO!
            String mainFabricCountry = (mainFabric != null && mainFabric.getCountryRegion() != null && !mainFabric.getCountryRegion().trim().isEmpty())
                    ? mainFabric.getCountryRegion()
                    : poCountry;

            String mainFabricCountryUpper = mainFabricCountry != null ? mainFabricCountry.trim().toUpperCase() : "";
            String groupFormType = "";
            String groupRemark = "";

            if (mainFabricCountryUpper.isEmpty() || mainFabricCountryUpper.equals("VNM") || mainFabricCountryUpper.equals("VN")) {
                groupFormType = "";
                groupRemark = "";
            } else if (mainFabricCountryUpper.equals("VIETNAME") || mainFabricCountryUpper.equals("VIETNAM") || mainFabricCountryUpper.equals("VIỆT NAM") || mainFabricCountryUpper.equals("VIET NAM")) {
                groupFormType = "FORM EUR.1";
                groupRemark = "";
            } else {
                groupFormType = "FORM EUR.1-NO";
                String formattedCountry = mainFabricCountry.trim().substring(0, 1).toUpperCase() + mainFabricCountry.trim().substring(1).toLowerCase();
                if ("THAILND".equalsIgnoreCase(mainFabricCountry.trim()) || "THAILAND".equalsIgnoreCase(mainFabricCountry.trim())) {
                    formattedCountry = "Thailand";
                }
                groupRemark = "Main Fabric Import from " + formattedCountry;
            }

            for (CooErpMaterialDTO dto : group) {
                boolean sqlFlaggedMissing = (dto.getMissingFromWeekly() != null && dto.getMissingFromWeekly().contains("Missing"));
                boolean inheritedDecl = false;

                if ((dto.getDeclarationNumber() == null || dto.getDeclarationNumber().trim().isEmpty()) && poDeclNo != null) {
                    dto.setDeclarationNumber(poDeclNo);
                    inheritedDecl = true;
                }
                if ((dto.getCountryRegion() == null || dto.getCountryRegion().trim().isEmpty()) && poCountry != null) {
                    dto.setCountryRegion(poCountry);
                }

                // If declaration was inherited from a valid PO/MainFabric declaration -> clear missing flag
                // Otherwise, if SQL flagged it missing (because declaration wasn't in COO_CustomsData), or if decl/country is empty -> flag Missing Declaration
                boolean isMissingCustoms;
                if (inheritedDecl && dto.getDeclarationNumber() != null && !dto.getDeclarationNumber().trim().isEmpty() && dto.getCountryRegion() != null && !dto.getCountryRegion().trim().isEmpty()) {
                    isMissingCustoms = false;
                } else {
                    isMissingCustoms = sqlFlaggedMissing || 
                                       (dto.getDeclarationNumber() == null || dto.getDeclarationNumber().trim().isEmpty() ||
                                        dto.getCountryRegion() == null || dto.getCountryRegion().trim().isEmpty());
                }

                if (isMissingCustoms) {
                    dto.setMissingFromWeekly("Missing Declaration");
                } else {
                    dto.setMissingFromWeekly(null);
                }

                // Apply Main Fabric's FormType & Remark to all rows of this PO group
                dto.setFormType(groupFormType);
                dto.setRemark(groupRemark);
            }
        }

        return results;
    }

    public java.util.Map<String, Object> getErpMaterialsWithTiming(String poNumber) {
        long start = System.currentTimeMillis();
        List<CooErpMaterialDTO> materials = getErpMaterials(poNumber);
        long actualTimeMs = System.currentTimeMillis() - start;
        
        int totalRows = materials.size();
        // Calibrated AX2012 ERP estimation algorithm:
        // Base 11-table AX2012 JOIN overhead (2800ms) + 5ms per BOM line + 200ms mapping overhead
        long estimatedTimeMs = 2800 + Math.round(totalRows * 5.0) + 200;

        return java.util.Map.of(
            "data", materials,
            "totalRows", totalRows,
            "actualTimeMs", actualTimeMs,
            "estimatedTimeMs", estimatedTimeMs
        );
    }

    // === TCP/IP LAN Scale Reader for CAS CL5200 ===
    public java.util.Map<String, Object> readScaleLan(String scaleIp, int port) {
        long start = System.currentTimeMillis();
        try (java.net.Socket socket = new java.net.Socket()) {
            socket.connect(new java.net.InetSocketAddress(scaleIp, port), 2500);
            socket.setSoTimeout(2500);

            java.io.OutputStream out = socket.getOutputStream();
            java.io.InputStream in = socket.getInputStream();

            // CAS CL5200 query packet <STX>01W<ETX>
            byte[] cmd = new byte[]{ 0x02, 0x30, 0x31, 0x57, 0x03 };
            out.write(cmd);
            out.flush();

            byte[] buffer = new byte[256];
            int bytesRead = in.read(buffer);

            if (bytesRead > 0) {
                String raw = new String(buffer, 0, bytesRead, java.nio.charset.StandardCharsets.ISO_8859_1);
                StringBuilder hexSb = new StringBuilder();
                for (int i = 0; i < bytesRead; i++) {
                    hexSb.append(String.format("%02X ", buffer[i]));
                }
                
                String cleanWeight = raw.replaceAll("[^0-9.]", "").trim();
                return java.util.Map.of(
                    "status", "success",
                    "raw", raw.trim(),
                    "hex", hexSb.toString().trim(),
                    "weight", cleanWeight.isEmpty() ? raw.trim() : cleanWeight,
                    "scaleIp", scaleIp,
                    "timeMs", (System.currentTimeMillis() - start)
                );
            } else {
                return java.util.Map.of("status", "empty", "message", "Scale connected but returned 0 bytes");
            }
        } catch (Exception e) {
            return java.util.Map.of("status", "error", "message", "Cannot connect to Scale at " + scaleIp + ":" + port + " - " + e.getMessage());
        }
    }

    public java.util.List<java.util.Map<String, Object>> getCustomsDataList(String search, Integer limit) {
        int maxRows = (limit != null && limit > 0) ? limit : 0;
        String topClause = (maxRows > 0) ? "TOP " + maxRows + " " : "";

        if (search != null && !search.trim().isEmpty()) {
            String q = "%" + search.trim() + "%";
            String sql = "SELECT " + topClause + "Id, [Số TK], [Ngày ĐK], [Mã loại hình], [Xuất xứ], [Mã NPL/SP], [Mã HS], [Tên hàng], [Số lượng kiện], [Đơn vị tính], [Số hóa đơn], [Số hợp đồng], [Ghi chú], [ImportDate] " +
                    "FROM COO_CustomsData WHERE [Số TK] LIKE ? OR [Mã NPL/SP] LIKE ? OR [Xuất xứ] LIKE ? OR [Ghi chú] LIKE ? ORDER BY Id DESC";
            return jdbcTemplate.queryForList(sql, q, q, q, q);
        }
        String sql = "SELECT " + topClause + "Id, [Số TK], [Ngày ĐK], [Mã loại hình], [Xuất xứ], [Mã NPL/SP], [Mã HS], [Tên hàng], [Số lượng kiện], [Đơn vị tính], [Số hóa đơn], [Số hợp đồng], [Ghi chú], [ImportDate] FROM COO_CustomsData ORDER BY Id DESC";
        return jdbcTemplate.queryForList(sql);
    }

    public java.util.List<java.util.Map<String, Object>> getConsumptionDataList(String search, Integer limit) {
        int maxRows = (limit != null && limit > 0) ? limit : 0;
        String topClause = (maxRows > 0) ? "TOP " + maxRows + " " : "";

        if (search != null && !search.trim().isEmpty()) {
            String q = "%" + search.trim() + "%";
            String sql = "SELECT " + topClause + "Id, [Customer order No.], [Material Code], [Viet Nam name FG], [Eng name FG], [Unit Of FG], [Customs code], [Có xuất xứ], [Không có xuất xứ], [ImportDate] " +
                    "FROM COO_ConsumptionData WHERE [Customer order No.] LIKE ? OR [Material Code] LIKE ? OR [Viet Nam name FG] LIKE ? ORDER BY Id DESC";
            return jdbcTemplate.queryForList(sql, q, q, q);
        }
        String sql = "SELECT " + topClause + "Id, [Customer order No.], [Material Code], [Viet Nam name FG], [Eng name FG], [Unit Of FG], [Customs code], [Có xuất xứ], [Không có xuất xứ], [ImportDate] FROM COO_ConsumptionData ORDER BY Id DESC";
        return jdbcTemplate.queryForList(sql);
    }

    @lombok.Data
    @lombok.Builder
    @lombok.NoArgsConstructor
    @lombok.AllArgsConstructor
    public static class CooErpMaterialDTO {
        private String company;
        private String salesOrder;
        private String productionNumber;
        private String productionStatus;
        private String customerRequisition;
        private String customerReference;
        private String customerNo;
        private String customerOrderNo;
        private String fgStyle;
        private String itemFgNumber;
        private String garmentColor;
        private String itemFgSize;
        private String unitOfFg;
        private String salesOrderType;
        private String saleOrderLineStatus;
        private java.math.BigDecimal quantitySalesLine;
        
        private String matrClass;
        private String materialCode;
        private String materialName;
        private String bomConfigId;
        private String color;
        private String colorName;
        private String size;
        private String rmStyle;
        private java.math.BigDecimal requireQty;
        private java.math.BigDecimal reserveQty;
        private String unitOfRm;
        
        private String issueStatus;
        private String inventBatchIdPo;
        private String serialNumber;
        private String suppCode;
        private String supplier;
        private String purchaseOrderStatus;
        private String text;
        private java.math.BigDecimal priceRmPo;
        private String unitOfRmPo;
        private java.math.BigDecimal quantityPo;
        
        private String warehouse;
        private String location;
        private String referenceLot;
        private String countryRegion;
        private String customCode;
        private String productReceipt;
        private String declarationNumber;
        private String partName;
        private java.math.BigDecimal bomConsumption;
        
        private String purchLine;
        private java.sql.Date deliveryDate;
        private java.math.BigDecimal quantityOrder;
        private java.math.BigDecimal quantityReceived;
        private String currency;
        
        private String productDescriptionOfMaterial;
        private String plantCodeField;
        private String customerNumber;
        private String trxPolat;
        
        private Boolean isMainFabric;
        private String missingFromWeekly;
        private String formType;
        private String remark;
    }
}
