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
            // Clean up old temporary Col% columns from previous bad imports
            try {
                List<String> junkCols = jdbcTemplate.queryForList("SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME = 'COO_CustomsData' AND COLUMN_NAME LIKE 'Col%'", String.class);
                for (String col : junkCols) {
                    try { jdbcTemplate.execute("ALTER TABLE COO_CustomsData DROP COLUMN [" + col + "]"); } catch (Exception e) {}
                }
            } catch (Exception e) {}

            // Load existing composite keys to skip duplicate rows across all sheets
            java.util.Set<String> seenKeys = new java.util.HashSet<>();
            try {
                List<String> existingKeys = jdbcTemplate.query(
                    "SELECT ISNULL(LTRIM(RTRIM([Số TK])),'') + '|' + ISNULL(LTRIM(RTRIM([STT hàng])),'') + '|' + ISNULL(LTRIM(RTRIM([Mã NPL/SP])),'') + '|' + ISNULL(LTRIM(RTRIM([Số hóa đơn])),'') + '|' + ISNULL(LTRIM(RTRIM([Số hợp đồng])),'') FROM COO_CustomsData",
                    (rs, rowNum) -> rs.getString(1)
                );
                seenKeys.addAll(existingKeys);
            } catch (Exception e) {}

            List<String> validColumnsList = new ArrayList<>();
            try {
                validColumnsList = jdbcTemplate.queryForList(
                        "SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME = 'COO_CustomsData'", 
                        String.class);
            } catch (Exception e) {}
            java.util.Set<String> validColumns = new java.util.HashSet<>(validColumnsList);

            for (int sIdx = 0; sIdx < workbook.getNumberOfSheets(); sIdx++) {
                Sheet sheet = workbook.getSheetAt(sIdx);
                if (sheet == null || sheet.getLastRowNum() <= 0) continue;

                // Find real customs header row by searching for Vietnamese or English Import Report headers
                Row headerRow = null;
                for (int r = 0; r <= 25; r++) {
                    Row rCheck = sheet.getRow(r);
                    if (rCheck != null) {
                        for (int c = 0; c < rCheck.getLastCellNum(); c++) {
                            String val = getCellValueAsString(rCheck.getCell(c)).trim();
                            String norm = val.toLowerCase().replace(" ", "").replace("_", "").replace(".", "").replace("\n", "").replace("\r", "");
                            if (norm.contains("sốtkhai") || norm.contains("sótk") || norm.contains("sotk") || norm.equals("cdno") ||
                                norm.contains("măloạihình") || norm.contains("maloaihinh") || 
                                norm.contains("xuấtxứ") || norm.contains("xuatxu") || norm.equals("country") ||
                                norm.contains("sốhợpđồng") || norm.contains("sohopdong") || 
                                norm.contains("sốhóađơn") || norm.contains("sohoadon") || norm.contains("commercialinvoice")) {
                                headerRow = rCheck;
                                break;
                            }
                        }
                        if (headerRow != null) break;
                    }
                }

                if (headerRow == null) continue;

                int colCount = headerRow.getLastCellNum();
                List<String> headers = new ArrayList<>();
                List<Integer> validColIndices = new ArrayList<>();
                java.util.Set<String> seenHeaders = new java.util.HashSet<>();
                int tkIdx = -1, sttHangIdx = -1, maNplIdx = -1, hoaDonIdx = -1, hopDongIdx = -1;
                for (int i = 0; i < colCount; i++) {
                    Cell cell = headerRow.getCell(i);
                    String h = getCellValueAsString(cell).trim();
                    if (h.isEmpty()) continue;

                    String norm = h.toLowerCase().replace(" ", "").replace("_", "").replace(".", "").replace("\n", "").replace("\r", "");
                    if (norm.contains("sốtkhai") || norm.contains("sótk") || norm.contains("sotk") || norm.equals("cdno")) h = "Số TK";
                    else if (norm.contains("xuấtxứ") || norm.contains("xuatxu") || norm.equals("country")) h = "Xuất xứ";
                    else if (norm.contains("măloạihình") || norm.contains("maloaihinh")) h = "Mã loại hình";
                    else if (norm.contains("sốhóađơn") || norm.contains("sohoadon") || norm.contains("commercialinvoice")) h = "Số hóa đơn";
                    else if (norm.contains("sốhợpđồng") || norm.contains("sohopdong")) h = "Số hợp đồng";
                    else if (norm.contains("ghichú") || norm.contains("ghichu") || norm.equals("shipper")) h = "Ghi chú";
                    else if (norm.contains("ngàyđk") || norm.contains("ngaydk") || norm.contains("deliverydate")) h = "Ngày ĐK";
                    else if (norm.equals("materialcode")) h = "Mã NPL/SP";
                    else if (norm.equals("qty")) h = "Số lượng kiện";

                    String origH = h;
                    int suffix = 1;
                    while (seenHeaders.contains(h)) {
                        h = origH + "_" + suffix;
                        suffix++;
                    }
                    seenHeaders.add(h);
                    int mappedIdx = headers.size();
                    headers.add(h);
                    validColIndices.add(i);

                    if ("Số TK".equalsIgnoreCase(h) && tkIdx < 0) tkIdx = mappedIdx;
                    else if ("STT hàng".equalsIgnoreCase(h) && sttHangIdx < 0) sttHangIdx = mappedIdx;
                    else if ("Mã NPL/SP".equalsIgnoreCase(h) && maNplIdx < 0) maNplIdx = mappedIdx;
                    else if ("Số hóa đơn".equalsIgnoreCase(h) && hoaDonIdx < 0) hoaDonIdx = mappedIdx;
                    else if ("Số hợp đồng".equalsIgnoreCase(h) && hopDongIdx < 0) hopDongIdx = mappedIdx;
                }

                for (String hName : headers) {
                    if (!validColumns.contains(hName)) {
                        try {
                            jdbcTemplate.execute("ALTER TABLE COO_CustomsData ADD [" + hName + "] NVARCHAR(MAX)");
                            validColumns.add(hName);
                        } catch (Exception e) {}
                    }
                }

                StringBuilder cols = new StringBuilder("[ImportDate]");
                StringBuilder vals = new StringBuilder("GETDATE()");
                for (int i = 0; i < headers.size(); i++) {
                    cols.append(", [").append(headers.get(i)).append("]");
                    vals.append(", ?");
                }
                String insertSql = "INSERT INTO COO_CustomsData (" + cols + ") VALUES (" + vals + ")";
                List<Object[]> batchArgs = new ArrayList<>();

                for (int r = headerRow.getRowNum() + 1; r <= sheet.getLastRowNum(); r++) {
                    Row row = sheet.getRow(r);
                    if (row == null) continue;

                    boolean hasData = false;
                    Object[] params = new Object[headers.size()];
                    for (int c = 0; c < headers.size(); c++) {
                        String val = getCellValueAsString(row.getCell(validColIndices.get(c)));
                        if (!val.isEmpty()) hasData = true;
                        params[c] = val;
                    }
                    if (!hasData) continue;

                    String tkVal = tkIdx >= 0 ? String.valueOf(params[tkIdx]).trim() : "";
                    String sttVal = sttHangIdx >= 0 ? String.valueOf(params[sttHangIdx]).trim() : "";
                    String nplVal = maNplIdx >= 0 ? String.valueOf(params[maNplIdx]).trim() : "";
                    String hdVal = hoaDonIdx >= 0 ? String.valueOf(params[hoaDonIdx]).trim() : "";
                    String hdgVal = hopDongIdx >= 0 ? String.valueOf(params[hopDongIdx]).trim() : "";
                    String compositeKey = tkVal + "|" + sttVal + "|" + nplVal + "|" + hdVal + "|" + hdgVal;
                    if (seenKeys.contains(compositeKey)) continue;
                    seenKeys.add(compositeKey);

                    batchArgs.add(params);

                    if (batchArgs.size() == 1000) {
                        try { jdbcTemplate.batchUpdate(insertSql, batchArgs); } catch (Exception e) {}
                        batchArgs.clear();
                    }
                }
                if (!batchArgs.isEmpty()) {
                    try { jdbcTemplate.batchUpdate(insertSql, batchArgs); } catch (Exception e) {}
                }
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
                String h = cell != null ? getCellValueAsString(cell).trim() : "";
                if (h.isEmpty()) {
                    headers.add("");
                    continue;
                }
                
                String normH = h.replace(".", "").replace(" ", "").replace("_", "").toLowerCase();
                if (normH.equals("customerorderno") || normH.equals("salesorder") || normH.equals("ponumber") || normH.equals("po") || normH.equals("pono")
                        || (poIdx < 0 && !normH.contains("material") && (normH.contains("customerorder") || normH.contains("salesorder")))) {
                    h = "Customer order No.";
                    poIdx = i;
                } else if (normH.equals("materialcode") || normH.equals("material") || normH.equals("matcode")
                        || (matIdx < 0 && !normH.contains("customerorder") && normH.contains("materialcode"))) {
                    h = "Material Code";
                    matIdx = i;
                }

                // Handle duplicate headers like SSMS does (append _1, _2)
                String originalH = h;
                int suffix = 1;
                while (mappedHeaders.contains(h)) {
                    h = originalH + "_" + suffix;
                    suffix++;
                }
                mappedHeaders.add(h);
                headers.add(h);
            }

            List<String> validHeaders = new ArrayList<>();
            List<Integer> validIndices = new ArrayList<>();
            for (int i = 0; i < headers.size(); i++) {
                String hName = headers.get(i);
                if (hName == null || hName.isEmpty()) continue;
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

    private String mapProdStatus(int status) {
        return switch (status) {
            case 0 -> "Created";
            case 1 -> "Costestimated";
            case 2 -> "Scheduled";
            case 3 -> "Released";
            case 4 -> "Started";
            case 5 -> "Reportedfinished";
            case 7 -> "Ended";
            default -> String.valueOf(status);
        };
    }

    private String mapSalesStatus(int status) {
        return switch (status) {
            case 1 -> "Open order";
            case 2 -> "Delivered";
            case 3 -> "Invoiced";
            case 4 -> "Canceled";
            default -> String.valueOf(status);
        };
    }

    private String mapStatusIssue(int status) {
        return switch (status) {
            case 1 -> "Sold";
            case 2 -> "Deducted";
            case 3 -> "Picked";
            case 4 -> "Reserved physical";
            case 5 -> "Reserved ordered";
            case 6 -> "On order";
            case 7 -> "Quotated issue";
            default -> "None";
        };
    }

    private boolean isEstimatedMainFabricPartName(String partName) {
        if (partName == null || partName.trim().isEmpty()) return false;
        String normalized = partName.toLowerCase()
                .replaceAll("\\s*,\\s*", ",")
                .replaceAll("\\s+", " ")
                .trim();
        if (normalized.contains("insert")) {
            return false;
        }
        return normalized.contains("front,back") || normalized.contains("main body");
    }

    public List<CooErpMaterialDTO> getErpMaterials(String poNumber) {
        List<String> distinctPos = Arrays.stream(poNumber.split("[,\\s]+"))
                .map(String::trim)
                .filter(p -> !p.isEmpty())
                .distinct()
                .collect(Collectors.toList());

        if (distinctPos.isEmpty()) return new ArrayList<>();

        List<CooErpMaterialDTO> results = new ArrayList<>();
        // Batch at 120 POs per OPENQUERY so the inner query literal always stays under SQL Server's 8000-char limit
        int batchSize = 120;
        for (int i = 0; i < distinctPos.size(); i += batchSize) {
            List<String> batchPos = distinctPos.subList(i, Math.min(i + batchSize, distinctPos.size()));
            String inClause = batchPos.stream()
                    .map(p -> "''" + p.replace("'", "''''") + "''")
                    .collect(Collectors.joining(","));

            String openQuery = "SELECT " +
                    "st.DATAAREAID,st.SALESID,pt.PRODID,pt.PRODSTATUS,st.PURCHORDERFORMNUM,st.CUSTOMERREF," +
                    "st.ECCCUSTNUM AS CUSTACCOUNT,st.TRX_NCUSTNUMBER AS CUSTNUMBER,st.ECCCUSTPURCHNUM," +
                    "id_fg.INVENTSTYLEID,sl.ITEMID AS FG_ITEMID,id_fg.INVENTCOLORID,id_fg.INVENTSIZEID," +
                    "sl.SALESUNIT,st.ECCSALESORDERTYPEID AS SALESTYPE,sl.SALESSTATUS,sl.SALESQTY," +
                    "iig.ITEMGROUPID AS RMAREA,pb.ITEMID AS [Material Code]," +
                    "ISNULL(ec_rm.NAME,it_rm.NAMEALIAS) AS [Material Name]," +
                    "id_rm.CONFIGID,id_rm.INVENTCOLORID AS RMCOLOR," +
                    "ISNULL(cl.NAME,id_rm.INVENTCOLORID) AS COLORNAME," +
                    "id_rm.INVENTSIZEID AS RMSIZE,id_rm.INVENTSTYLEID AS RMSTYLE," +
                    "pb.BOMCONSUMP AS BOMQTY,ABS(inv.QTY) AS [Reserve Qty],pb.UNITID AS [Unit Of RM]," +
                    "inv.STATUSISSUE,id_rm.INVENTBATCHID,id_rm.INVENTSERIALID," +
                    "ISNULL(ph.ORDERACCOUNT,'''') AS [Supp Code],ISNULL(dpt.NAME,'''') AS [Supplier]," +
                    "CASE WHEN ph.PURCHSTATUS IS NULL THEN '''' ELSE ''Draft'' END AS PURCHSTATUS," +
                    "pl.NAME AS [Text],pl.PURCHPRICE,pl.PURCHUNIT,CAST(0 AS NUMERIC(32,6)) AS PURCHQTY," +
                    "id_rm.INVENTLOCATIONID,id_rm.WMSLOCATIONID AS [Location],inv.RECID AS INVENTTRANSID," +
                    "ISNULL(vj.COUNTRYREGIONID,'''') AS [Country/region],it_rm.ECCITEMCUSTOMCODE," +
                    "vj.PACKINGSLIPID,ISNULL(vj.ECCPURCHDECLARENO,'''') AS [Declaration number]," +
                    "ISNULL(pb.ECCPARTNAME,'''') AS [Part Name],pb.QTYBOMCALC AS BOMCONSUMP,pl.LINENUMBER,vj.DELIVERYDATE," +
                    "vt.ORDERED,vt.QTY AS RECEIVEDQTY,ph.CURRENCYCODE," +
                    "ISNULL(ec_rm.DESCRIPTION,'''') AS [PRODUCT]," +
                    "st.TRX_ADSPLANCODE AS ECCPLANTID,st.TRX_POLAT " +
                    "FROM AXDB.dbo.SALESTABLE st WITH(NOLOCK) " +
                    "JOIN AXDB.dbo.SALESLINE sl WITH(NOLOCK) ON st.PARTITION=sl.PARTITION AND st.DATAAREAID=sl.DATAAREAID AND st.SALESID=sl.SALESID " +
                    "LEFT JOIN AXDB.dbo.INVENTDIM id_fg WITH(NOLOCK) ON sl.PARTITION=id_fg.PARTITION AND sl.DATAAREAID=id_fg.DATAAREAID AND sl.INVENTDIMID=id_fg.INVENTDIMID " +
                    "JOIN AXDB.dbo.PRODTABLE pt WITH(NOLOCK) ON pt.PARTITION=sl.PARTITION AND pt.DATAAREAID=sl.DATAAREAID AND pt.INVENTREFTRANSID=sl.INVENTTRANSID " +
                    "JOIN AXDB.dbo.PRODBOM pb WITH(NOLOCK) ON pt.PARTITION=pb.PARTITION AND pt.DATAAREAID=pb.DATAAREAID AND pt.PRODID=pb.PRODID " +
                    "JOIN AXDB.dbo.INVENTTABLE it_rm WITH(NOLOCK) ON pb.PARTITION=it_rm.PARTITION AND pb.DATAAREAID=it_rm.DATAAREAID AND pb.ITEMID=it_rm.ITEMID " +
                    "LEFT JOIN AXDB.dbo.ECORESPRODUCTTRANSLATION ec_rm WITH(NOLOCK) ON ec_rm.PARTITION=it_rm.PARTITION AND ec_rm.PRODUCT=it_rm.PRODUCT AND ec_rm.LANGUAGEID=''en-us'' " +
                    "JOIN AXDB.dbo.INVENTITEMGROUPITEM iig WITH(NOLOCK) ON iig.PARTITION=it_rm.PARTITION AND iig.ITEMDATAAREAID=it_rm.DATAAREAID AND iig.ITEMID=it_rm.ITEMID AND iig.ITEMGROUPID=''RFB'' " +
                    "JOIN AXDB.dbo.INVENTTRANSORIGIN ito WITH(NOLOCK) ON ito.PARTITION=pb.PARTITION AND ito.DATAAREAID=pb.DATAAREAID AND ito.INVENTTRANSID=pb.INVENTTRANSID " +
                    "JOIN AXDB.dbo.INVENTTRANS inv WITH(NOLOCK) ON inv.PARTITION=ito.PARTITION AND inv.DATAAREAID=ito.DATAAREAID AND inv.INVENTTRANSORIGIN=ito.RECID " +
                    "LEFT JOIN AXDB.dbo.INVENTDIM id_rm WITH(NOLOCK) ON inv.PARTITION=id_rm.PARTITION AND inv.DATAAREAID=id_rm.DATAAREAID AND inv.INVENTDIMID=id_rm.INVENTDIMID " +
                    "LEFT JOIN AXDB.dbo.ECCECORESCOLORLOOKUP cl WITH(NOLOCK) ON cl.PARTITION=it_rm.PARTITION AND cl.DIMVALUE=id_rm.INVENTCOLORID AND cl.PRODUCTMASTER=it_rm.PRODUCT " +
                    "LEFT JOIN AXDB.dbo.PURCHTABLE ph WITH(NOLOCK) ON ph.PARTITION=st.PARTITION AND ph.DATAAREAID=st.DATAAREAID AND ph.PURCHID=id_rm.INVENTBATCHID " +
                    "LEFT JOIN AXDB.dbo.VENDTABLE v2 WITH(NOLOCK) ON v2.PARTITION=st.PARTITION AND v2.DATAAREAID=st.DATAAREAID AND v2.ACCOUNTNUM=ph.ORDERACCOUNT " +
                    "LEFT JOIN AXDB.dbo.DIRPARTYTABLE dpt WITH(NOLOCK) ON dpt.PARTITION=st.PARTITION AND dpt.RECID=v2.PARTY " +
                    "LEFT JOIN AXDB.dbo.PURCHLINE pl WITH(NOLOCK) ON pl.PARTITION=ph.PARTITION AND pl.DATAAREAID=ph.DATAAREAID AND pl.PURCHID=id_rm.INVENTBATCHID AND pl.ITEMID=pb.ITEMID " +
                    "AND pl.LINENUMBER=(SELECT MIN(pl2.LINENUMBER) FROM AXDB.dbo.PURCHLINE pl2 WITH(NOLOCK) " +
                    "JOIN AXDB.dbo.INVENTDIM id2 WITH(NOLOCK) ON pl2.PARTITION=id2.PARTITION AND pl2.DATAAREAID=id2.DATAAREAID AND pl2.INVENTDIMID=id2.INVENTDIMID " +
                    "WHERE pl2.PARTITION=ph.PARTITION AND pl2.DATAAREAID=ph.DATAAREAID AND pl2.PURCHID=id_rm.INVENTBATCHID AND pl2.ITEMID=pb.ITEMID AND id2.INVENTCOLORID=id_rm.INVENTCOLORID) " +
                    "LEFT JOIN AXDB.dbo.VENDPACKINGSLIPTRANS vt WITH(NOLOCK) ON vt.PARTITION=st.PARTITION AND vt.DATAAREAID=st.DATAAREAID AND vt.ORIGPURCHID=pl.PURCHID AND vt.PURCHASELINELINENUMBER=pl.LINENUMBER AND vt.ITEMID=pl.ITEMID " +
                    "LEFT JOIN AXDB.dbo.VENDPACKINGSLIPJOUR vj WITH(NOLOCK) ON vj.PARTITION=st.PARTITION AND vj.DATAAREAID=st.DATAAREAID AND vj.PACKINGSLIPID=vt.PACKINGSLIPID AND vj.PURCHID=vt.ORIGPURCHID " +
                    "WHERE st.PARTITION=5637144576 AND st.DATAAREAID=''a1a'' AND st.CUSTOMERREF IN (" + inClause + ") " +
                    "AND ISNULL(id_rm.INVENTLOCATIONID,'''')<>''CEN-MATV'' " +
                    "AND ISNULL(it_rm.ECCITEMCUSTOMCODE,'''')<>''DK1'' " +
                    "AND (pl.LINENUMBER IS NOT NULL OR ph.PURCHID IS NULL) " +
                    "GROUP BY " +
                    "st.DATAAREAID,st.SALESID,pt.PRODID,pt.PRODSTATUS,st.PURCHORDERFORMNUM,st.CUSTOMERREF,st.ECCCUSTNUM,st.TRX_NCUSTNUMBER,st.ECCCUSTPURCHNUM," +
                    "id_fg.INVENTSTYLEID,sl.ITEMID,id_fg.INVENTCOLORID,id_fg.INVENTSIZEID,sl.SALESUNIT,st.ECCSALESORDERTYPEID,sl.SALESSTATUS,sl.SALESQTY," +
                    "iig.ITEMGROUPID,pb.ITEMID,it_rm.NAMEALIAS,ec_rm.NAME,ec_rm.DESCRIPTION,id_rm.CONFIGID,id_rm.INVENTCOLORID,cl.NAME,id_rm.INVENTSIZEID,id_rm.INVENTSTYLEID," +
                    "pb.UNITID,id_rm.INVENTBATCHID,id_rm.INVENTSERIALID,id_rm.INVENTLOCATIONID,id_rm.WMSLOCATIONID," +
                    "it_rm.ECCITEMCUSTOMCODE,pb.LINENUM,inv.RECID,vt.RECID,vj.PACKINGSLIPID,st.TRX_ADSPLANCODE,st.TRX_POLAT," +
                    "pb.BOMQTY,pb.BOMCONSUMP,inv.QTY,inv.STATUSISSUE,ph.ORDERACCOUNT,dpt.NAME,ph.PURCHSTATUS,pl.NAME,pl.PURCHPRICE,pl.PURCHUNIT," +
                    "vj.COUNTRYREGIONID,vj.ECCPURCHDECLARENO,pb.ECCPARTNAME,pb.QTYBOMCALC,pl.LINENUMBER,vj.DELIVERYDATE,vt.ORDERED,vt.QTY,ph.CURRENCYCODE";

            String sql = "SELECT erp.*, " +
                    "ISNULL(NULLIF(erp.[Declaration number], ''), COALESCE(c_exact.[Số TK], c_fallback.[Số TK])) as computedDeclarationNumber, " +
                    "ISNULL(NULLIF(COALESCE(c_exact.[Xuất xứ], c_fallback.[Xuất xứ]), ''), erp.[Country/region]) as computedCountryRegion, " +
                    "CASE WHEN COALESCE(c_exact.[Số TK], c_fallback.[Số TK]) IS NULL THEN 'Missing Declaration' ELSE NULL END as computedMissing, " +
                    "CAST(CASE WHEN m_po.[Material Code] IS NOT NULL THEN 1 ELSE 0 END AS BIT) as isMainFabric " +
                    "FROM OPENQUERY([192.168.70.115], '" + openQuery + "') erp " +
                    "CROSS APPLY (SELECT " +
                    "    CASE WHEN CHARINDEX('.', erp.INVENTSERIALID) > 1 THEN LEFT(erp.INVENTSERIALID, CHARINDEX('.', erp.INVENTSERIALID) - 1) ELSE NULL END AS cleanSerial, " +
                    "    CASE WHEN CHARINDEX('-', erp.[Material Code]) > 1 THEN LEFT(erp.[Material Code], CHARINDEX('-', erp.[Material Code]) - 1) ELSE NULL END AS baseMat " +
                    ") norm " +
                    "OUTER APPLY (SELECT TOP 1 [Xuất xứ], [Số TK] FROM COO_CustomsData WITH (NOLOCK) WHERE erp.[Declaration number] <> '' AND [Số TK] = erp.[Declaration number] COLLATE DATABASE_DEFAULT) c_exact " +
                    "OUTER APPLY ( " +
                    "    SELECT TOP 1 [Xuất xứ], [Số TK] FROM ( " +
                    "        SELECT TOP 1 [Xuất xứ], [Số TK] FROM COO_CustomsData WITH (NOLOCK) WHERE NULLIF(erp.INVENTSERIALID, '') IS NOT NULL AND [Số hóa đơn] = erp.INVENTSERIALID COLLATE DATABASE_DEFAULT " +
                    "        UNION ALL " +
                    "        SELECT TOP 1 [Xuất xứ], [Số TK] FROM COO_CustomsData WITH (NOLOCK) WHERE norm.cleanSerial IS NOT NULL AND [Số hóa đơn] = norm.cleanSerial COLLATE DATABASE_DEFAULT " +
                    "        UNION ALL " +
                    "        SELECT TOP 1 [Xuất xứ], [Số TK] FROM COO_CustomsData WITH (NOLOCK) WHERE NULLIF(erp.INVENTSERIALID, '') IS NOT NULL AND [Số hợp đồng] = erp.INVENTSERIALID COLLATE DATABASE_DEFAULT " +
                    "        UNION ALL " +
                    "        SELECT TOP 1 [Xuất xứ], [Số TK] FROM COO_CustomsData WITH (NOLOCK) WHERE norm.cleanSerial IS NOT NULL AND [Số hợp đồng] = norm.cleanSerial COLLATE DATABASE_DEFAULT " +
                    "        UNION ALL " +
                    "        SELECT TOP 1 [Xuất xứ], [Số TK] FROM COO_CustomsData WITH (NOLOCK) WHERE NULLIF(erp.INVENTBATCHID, '') IS NOT NULL AND [Số hóa đơn] = erp.INVENTBATCHID COLLATE DATABASE_DEFAULT " +
                    "        UNION ALL " +
                    "        SELECT TOP 1 [Xuất xứ], [Số TK] FROM COO_CustomsData WITH (NOLOCK) WHERE NULLIF(erp.INVENTBATCHID, '') IS NOT NULL AND [Số hợp đồng] = erp.INVENTBATCHID COLLATE DATABASE_DEFAULT " +
                    "    ) u WHERE c_exact.[Số TK] IS NULL " +
                    ") c_fallback " +
                    "OUTER APPLY ( " +
                    "    SELECT TOP 1 [Material Code] FROM ( " +
                    "        SELECT TOP 1 [Material Code] FROM COO_ConsumptionData WITH (NOLOCK) WHERE [Customer order No.] = erp.CUSTOMERREF COLLATE DATABASE_DEFAULT AND [Material Code] = erp.[Material Code] COLLATE DATABASE_DEFAULT " +
                    "        UNION ALL " +
                    "        SELECT TOP 1 [Material Code] FROM COO_ConsumptionData WITH (NOLOCK) WHERE norm.baseMat IS NOT NULL AND [Customer order No.] = erp.CUSTOMERREF COLLATE DATABASE_DEFAULT AND [Material Code] = norm.baseMat COLLATE DATABASE_DEFAULT " +
                    "        UNION ALL " +
                    "        SELECT TOP 1 [Material Code] FROM COO_ConsumptionData WITH (NOLOCK) WHERE norm.baseMat IS NOT NULL AND [Customer order No.] = erp.CUSTOMERREF COLLATE DATABASE_DEFAULT AND [Material Code] LIKE norm.baseMat + '-%' COLLATE DATABASE_DEFAULT " +
                    "    ) mp " +
                    ") m_po " +
                    "ORDER BY erp.CUSTOMERREF, erp.PRODID, erp.[Material Code], erp.PACKINGSLIPID";

            List<CooErpMaterialDTO> batchResults = jdbcTemplate.query(sql, (rs, rowNum) -> CooErpMaterialDTO.builder()
                    .company(rs.getString("DATAAREAID"))
                    .salesOrder(rs.getString("SALESID"))
                    .productionNumber(rs.getString("PRODID"))
                    .productionStatus(mapProdStatus(rs.getInt("PRODSTATUS")))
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
                    .saleOrderLineStatus(mapSalesStatus(rs.getInt("SALESSTATUS")))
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
                    .issueStatus(mapStatusIssue(rs.getInt("STATUSISSUE")))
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

            results.addAll(batchResults);
        }

        // Process requirements:
        // 1. Inherit Declaration Number and Country/Region within PO group if missing.
        Map<String, List<CooErpMaterialDTO>> byPo = results.stream()
                .collect(Collectors.groupingBy(dto -> dto.getCustomerReference() != null ? dto.getCustomerReference() : ""));

        for (List<CooErpMaterialDTO> group : byPo.values()) {
            CooErpMaterialDTO mainFabric = group.stream()
                    .filter(dto -> Boolean.TRUE.equals(dto.getIsMainFabric())
                            && dto.getMissingFromWeekly() == null
                            && dto.getCountryRegion() != null
                            && !dto.getCountryRegion().trim().isEmpty()
                            && !"VNM".equalsIgnoreCase(dto.getCountryRegion().trim())
                            && !"VN".equalsIgnoreCase(dto.getCountryRegion().trim()))
                    .findFirst()
                    .orElseGet(() -> group.stream()
                            .filter(dto -> Boolean.TRUE.equals(dto.getIsMainFabric()) && dto.getMissingFromWeekly() == null)
                            .findFirst()
                            .orElseGet(() -> group.stream()
                                    .filter(dto -> Boolean.TRUE.equals(dto.getIsMainFabric()))
                                    .findFirst()
                                    .orElse(null)));

            // Fallback estimation using ERP Part Name when PO has no Consumption Main Fabric yet:
            // Keywords: "front,back" (any spacing around comma) or "main body", excluding rows containing "insert"
            boolean isEstimatedMainFabric = false;
            if (mainFabric == null) {
                List<CooErpMaterialDTO> estimatedRows = group.stream()
                        .filter(dto -> isEstimatedMainFabricPartName(dto.getPartName()))
                        .collect(Collectors.toList());
                if (!estimatedRows.isEmpty()) {
                    isEstimatedMainFabric = true;
                    Set<String> estMatCodes = estimatedRows.stream()
                            .map(CooErpMaterialDTO::getMaterialCode)
                            .filter(m -> m != null && !m.trim().isEmpty())
                            .collect(Collectors.toSet());
                    for (CooErpMaterialDTO dto : group) {
                        if (isEstimatedMainFabricPartName(dto.getPartName())
                                || (dto.getMaterialCode() != null && estMatCodes.contains(dto.getMaterialCode()))) {
                            dto.setIsMainFabric(true);
                        }
                    }
                    mainFabric = estimatedRows.stream()
                            .filter(dto -> dto.getMissingFromWeekly() == null
                                    && dto.getCountryRegion() != null
                                    && !dto.getCountryRegion().trim().isEmpty()
                                    && !"VNM".equalsIgnoreCase(dto.getCountryRegion().trim())
                                    && !"VN".equalsIgnoreCase(dto.getCountryRegion().trim()))
                            .findFirst()
                            .orElseGet(() -> estimatedRows.stream()
                                    .filter(dto -> dto.getMissingFromWeekly() == null)
                                    .findFirst()
                                    .orElse(estimatedRows.get(0)));
                }
            }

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
                    : "";

            String mainFabricCountryUpper = mainFabricCountry.trim().toUpperCase();
            String groupFormType = "";
            String groupRemark = "";

            if (!hasMainFabricInPo) {
                groupFormType = (poCountry == null || poCountry.trim().isEmpty()) ? "missing data in ERP" : "missing main fabric";
                groupRemark = "";
            } else if (mainFabricCountryUpper.isEmpty()) {
                groupFormType = "missing data in ERP";
                groupRemark = "";
            } else if (mainFabricCountryUpper.equals("VNM") || mainFabricCountryUpper.equals("VN")) {
                groupFormType = "";
                groupRemark = "";
            } else if (mainFabricCountryUpper.equals("VIETNAME") || mainFabricCountryUpper.equals("VIETNAM") || mainFabricCountryUpper.equals("VIỆT NAM") || mainFabricCountryUpper.equals("VIET NAM")) {
                groupFormType = isEstimatedMainFabric ? "FORM EUR.1-ESTIMATED" : "FORM EUR.1";
                groupRemark = "";
            } else {
                groupFormType = isEstimatedMainFabric ? "FORM EUR.1-NO-ESTIMATED" : "FORM EUR.1-NO";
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

                List<String> missingTags = new ArrayList<>();
                if (!hasMainFabricInPo) {
                    missingTags.add("Missing Main Fabric");
                }
                if (isMissingCustoms) {
                    missingTags.add("Missing Declaration");
                }
                dto.setMissingFromWeekly(missingTags.isEmpty() ? null : String.join(", ", missingTags));

                // Apply Main Fabric's FormType & Remark to all rows of this PO group
                dto.setFormType(groupFormType);
                dto.setRemark(groupRemark);
            }
        }

        // Add placeholder row with FormType = "missing data in ERP" for any requested PO not found on ERP
        Set<String> foundPos = byPo.keySet();
        for (String reqPo : distinctPos) {
            boolean matched = foundPos.contains(reqPo) || (reqPo.startsWith("0") && foundPos.contains(reqPo.substring(1)));
            if (!matched) {
                results.add(CooErpMaterialDTO.builder()
                        .customerReference(reqPo)
                        .customerOrderNo(reqPo)
                        .formType("missing data in ERP")
                        .remark("")
                        .missingFromWeekly("Missing Declaration")
                        .isMainFabric(false)
                        .build());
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
        int maxRows = (limit != null && limit > 0) ? Math.min(limit, 50000) : 5000;
        String topClause = (maxRows > 0) ? "TOP " + maxRows + " " : "";

        if (search != null && !search.trim().isEmpty()) {
            String q = "%" + search.trim() + "%";
            String sql = "SELECT " + topClause + "Id, [Số TK], [Ngày ĐK], [Mã loại hình], [Xuất xứ], [Mã NPL/SP], [Mã HS], [Tên hàng], [Số lượng kiện], [Đơn vị tính], [Số hóa đơn], [Số hợp đồng], [Ghi chú], [ImportDate] " +
                    "FROM COO_CustomsData WITH (NOLOCK) WHERE [Số TK] LIKE ? OR [Mã NPL/SP] LIKE ? OR [Xuất xứ] LIKE ? OR [Số hóa đơn] LIKE ? OR [Số hợp đồng] LIKE ? OR [Ghi chú] LIKE ? ORDER BY Id DESC";
            return jdbcTemplate.queryForList(sql, q, q, q, q, q, q);
        }
        String sql = "SELECT " + topClause + "Id, [Số TK], [Ngày ĐK], [Mã loại hình], [Xuất xứ], [Mã NPL/SP], [Mã HS], [Tên hàng], [Số lượng kiện], [Đơn vị tính], [Số hóa đơn], [Số hợp đồng], [Ghi chú], [ImportDate] FROM COO_CustomsData WITH (NOLOCK) ORDER BY Id DESC";
        return jdbcTemplate.queryForList(sql);
    }

    private String buildImportDateClause(String dateFilter) {
        if (dateFilter == null || dateFilter.trim().isEmpty() || "all".equalsIgnoreCase(dateFilter.trim())) {
            return null;
        }
        return switch (dateFilter.trim().toLowerCase()) {
            case "today" -> "[ImportDate] >= CAST(GETDATE() AS DATE)";
            case "7d" -> "[ImportDate] >= DATEADD(DAY, -7, CAST(GETDATE() AS DATE))";
            case "30d" -> "[ImportDate] >= DATEADD(DAY, -30, CAST(GETDATE() AS DATE))";
            default -> null;
        };
    }

    public java.util.Map<String, Object> getCustomsDataPaged(String search, int page, int size, String dateFilter) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(10, Math.min(size, 500));
        int offset = safePage * safeSize;

        List<String> conditions = new ArrayList<>();
        List<Object> params = new ArrayList<>();

        String dateClause = buildImportDateClause(dateFilter);
        if (dateClause != null) {
            conditions.add(dateClause);
        }
        if (search != null && !search.trim().isEmpty()) {
            String q = "%" + search.trim() + "%";
            conditions.add("([Số TK] LIKE ? OR [Mã NPL/SP] LIKE ? OR [Xuất xứ] LIKE ? OR [Số hóa đơn] LIKE ? OR [Số hợp đồng] LIKE ? OR [Tên hàng] LIKE ? OR [Ghi chú] LIKE ?)");
            for (int i = 0; i < 7; i++) params.add(q);
        }

        String whereSql = conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions);
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM COO_CustomsData WITH (NOLOCK)" + whereSql, Long.class, params.toArray());

        List<Object> dataParams = new ArrayList<>(params);
        dataParams.add(offset);
        dataParams.add(offset + safeSize);

        String dataSql = "SELECT Id, [Số TK], [Ngày ĐK], [Mã loại hình], [Xuất xứ], [Mã NPL/SP], [Mã HS], [Tên hàng], [Số lượng kiện], [Đơn vị tính], [Số hóa đơn], [Số hợp đồng], [Ghi chú], [ImportDate] " +
                "FROM (" +
                "  SELECT ROW_NUMBER() OVER (ORDER BY Id DESC) AS _rn, " +
                "         Id, [Số TK], [Ngày ĐK], [Mã loại hình], [Xuất xứ], [Mã NPL/SP], [Mã HS], [Tên hàng], [Số lượng kiện], [Đơn vị tính], [Số hóa đơn], [Số hợp đồng], [Ghi chú], [ImportDate] " +
                "  FROM COO_CustomsData WITH (NOLOCK)" + whereSql +
                ") t WHERE t._rn > ? AND t._rn <= ? ORDER BY t._rn";
        List<Map<String, Object>> items = jdbcTemplate.queryForList(dataSql, dataParams.toArray());

        return Map.of(
                "items", items,
                "total", total != null ? total : 0L,
                "page", safePage,
                "size", safeSize
        );
    }

    public java.util.List<java.util.Map<String, Object>> getConsumptionDataList(String search, Integer limit) {
        int maxRows = (limit != null && limit > 0) ? Math.min(limit, 50000) : 5000;
        String topClause = (maxRows > 0) ? "TOP " + maxRows + " " : "";

        if (search != null && !search.trim().isEmpty()) {
            String q = "%" + search.trim() + "%";
            String sql = "SELECT " + topClause + "Id, [Customer order No.], [Material Code], [Nguyên liệu sử dụng], [Viet Nam name FG], [Eng name FG], [Unit Of FG], [Customs code], [ĐVT], [Định mức SD  cho SP], [Có xuất xứ], [Không có xuất xứ], [ImportDate] " +
                    "FROM COO_ConsumptionData WITH (NOLOCK) WHERE [Customer order No.] LIKE ? OR [Material Code] LIKE ? OR [Viet Nam name FG] LIKE ? OR [Nguyên liệu sử dụng] LIKE ? ORDER BY Id DESC";
            return jdbcTemplate.queryForList(sql, q, q, q, q);
        }
        String sql = "SELECT " + topClause + "Id, [Customer order No.], [Material Code], [Nguyên liệu sử dụng], [Viet Nam name FG], [Eng name FG], [Unit Of FG], [Customs code], [ĐVT], [Định mức SD  cho SP], [Có xuất xứ], [Không có xuất xứ], [ImportDate] FROM COO_ConsumptionData WITH (NOLOCK) ORDER BY Id DESC";
        return jdbcTemplate.queryForList(sql);
    }

    public java.util.Map<String, Object> getConsumptionDataPaged(String search, int page, int size, String dateFilter) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(10, Math.min(size, 500));
        int offset = safePage * safeSize;

        List<String> conditions = new ArrayList<>();
        List<Object> params = new ArrayList<>();

        String dateClause = buildImportDateClause(dateFilter);
        if (dateClause != null) {
            conditions.add(dateClause);
        }
        if (search != null && !search.trim().isEmpty()) {
            String q = "%" + search.trim() + "%";
            conditions.add("([Customer order No.] LIKE ? OR [Material Code] LIKE ? OR [Nguyên liệu sử dụng] LIKE ? OR [Viet Nam name FG] LIKE ? OR [Eng name FG] LIKE ? OR [Customs code] LIKE ?)");
            for (int i = 0; i < 6; i++) params.add(q);
        }

        String whereSql = conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions);
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM COO_ConsumptionData WITH (NOLOCK)" + whereSql, Long.class, params.toArray());

        List<Object> dataParams = new ArrayList<>(params);
        dataParams.add(offset);
        dataParams.add(offset + safeSize);

        String dataSql = "SELECT Id, [Customer order No.], [Material Code], [Nguyên liệu sử dụng], [Viet Nam name FG], [Eng name FG], [Unit Of FG], [Customs code], [ĐVT], [Định mức SD  cho SP], [Có xuất xứ], [Không có xuất xứ], [ImportDate] " +
                "FROM (" +
                "  SELECT ROW_NUMBER() OVER (ORDER BY Id DESC) AS _rn, " +
                "         Id, [Customer order No.], [Material Code], [Nguyên liệu sử dụng], [Viet Nam name FG], [Eng name FG], [Unit Of FG], [Customs code], [ĐVT], [Định mức SD  cho SP], [Có xuất xứ], [Không có xuất xứ], [ImportDate] " +
                "  FROM COO_ConsumptionData WITH (NOLOCK)" + whereSql +
                ") t WHERE t._rn > ? AND t._rn <= ? ORDER BY t._rn";
        List<Map<String, Object>> items = jdbcTemplate.queryForList(dataSql, dataParams.toArray());

        return Map.of(
                "items", items,
                "total", total != null ? total : 0L,
                "page", safePage,
                "size", safeSize
        );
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
