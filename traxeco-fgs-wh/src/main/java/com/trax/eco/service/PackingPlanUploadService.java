package com.trax.eco.service;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.sql.DataSource;
import java.io.InputStream;
import java.sql.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

@Service
public class PackingPlanUploadService {

    private static final Logger log = LoggerFactory.getLogger(PackingPlanUploadService.class);
    private static final DateTimeFormatter TBL_FMT = DateTimeFormatter.ofPattern("yyMMddHHmmss");
    private static final DataFormatter EXCEL_FMT = new DataFormatter();

    @Autowired
    private DataSource dataSource;

    @Autowired
    private FgsAuditTracker auditTracker;

    public Map<String, Object> previewFiles(
            MultipartFile[] files,
            String mode,
            String customer,
            String factory,
            String username) {

        if (files == null || files.length == 0) {
            throw new IllegalArgumentException("Please select at least one file.");
        }

        String normMode = (mode == null ? "PDF_TRANS4M" : mode.trim().toUpperCase(Locale.ROOT));
        String normCustomer = (customer == null ? "Adidas" : customer.trim());
        String normFactory = (factory == null ? "" : factory.trim());

        List<Map<String, Object>> allRows = new ArrayList<>();
        List<Map<String, Object>> fileReports = new ArrayList<>();

        for (MultipartFile file : files) {
            String fileName = file.getOriginalFilename() != null ? file.getOriginalFilename() : "unnamed";
            Map<String, Object> rep = new LinkedHashMap<>();
            rep.put("fileName", fileName);
            try {
                List<Map<String, Object>> parsed;
                switch (normMode) {
                    case "PDF_TRANS4M":
                        // Try stream-order extraction first (matches iTextSharp SimpleTextExtractionStrategy),
                        // then fallback to position-sorted extraction if 0 rows.
                        String pdfTextStream = extractPdfText(file, false);
                        if ("Puma".equalsIgnoreCase(normCustomer)) {
                            parsed = parsePumaPdf(pdfTextStream, fileName, normFactory, username);
                            if (parsed.isEmpty()) {
                                parsed = parsePumaPdf(extractPdfText(file, true), fileName, normFactory, username);
                            }
                        } else {
                            parsed = parseAdidasPdf(pdfTextStream, fileName, normFactory, username);
                            if (parsed.isEmpty()) {
                                parsed = parseAdidasPdf(extractPdfText(file, true), fileName, normFactory, username);
                            }
                        }
                        break;
                    case "EXCEL_TRANS4M":
                        parsed = parseExcel(file, true, normFactory, username);
                        break;
                    case "EXCEL_STD":
                        parsed = parseExcel(file, false, normFactory, username);
                        break;
                    default:
                        throw new IllegalArgumentException("Unsupported upload mode: " + normMode);
                }
                allRows.addAll(parsed);
                rep.put("status", parsed.isEmpty() ? "EMPTY" : "OK");
                rep.put("rowCount", parsed.size());
            } catch (Exception ex) {
                log.warn("Failed to parse file {}: {}", fileName, ex.getMessage());
                rep.put("status", "ERROR");
                rep.put("rowCount", 0);
                rep.put("error", ex.getMessage());
            }
            fileReports.add(rep);
        }

        Set<String> distinctPos = new LinkedHashSet<>();
        Set<String> distinctCtns = new LinkedHashSet<>();
        int totalQty = 0;
        for (Map<String, Object> r : allRows) {
            String po = str(r.get("poNo"));
            if (!po.isEmpty()) distinctPos.add(po);
            String ctnKey = po + "#" + str(r.get("ctnNo")) + "#" + str(r.get("ctnSeriNo"));
            distinctCtns.add(ctnKey);
            totalQty += parseIntSafe(str(r.get("packedQty")), 0);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("mode", normMode);
        result.put("customer", normCustomer);
        result.put("factory", normFactory);
        result.put("totalRows", allRows.size());
        result.put("totalPos", distinctPos.size());
        result.put("poList", new ArrayList<>(distinctPos));
        result.put("totalCartons", distinctCtns.size());
        result.put("totalQty", totalQty);
        result.put("files", fileReports);
        result.put("rows", allRows);
        return result;
    }

    public Map<String, Object> commitUpload(
            List<Map<String, Object>> rows,
            String mode,
            String customer,
            String factory,
            boolean reload,
            String username) {

        if (rows == null || rows.isEmpty()) {
            throw new IllegalArgumentException("No rows to upload.");
        }

        String normMode = (mode == null ? "PDF_TRANS4M" : mode.trim().toUpperCase(Locale.ROOT));
        String normCustomer = (customer == null ? "Adidas" : customer.trim());
        String normFactory = (factory == null ? "" : factory.trim());

        // Match exact temp table schema & Stored Procedure from UploadPackingPlan_V3 Form1.cs
        final boolean isPdfTrans4mAdidas = "PDF_TRANS4M".equals(normMode) && !"Puma".equalsIgnoreCase(normCustomer);
        final boolean isExcelTrans4m = "EXCEL_TRANS4M".equals(normMode);

        String spName;
        String createCols;
        String insertCols;
        String insertPlaceholders;
        int colMode; // 21 = PDF_TRANS4M_ADIDAS, 19 = EXCEL_TRANS4M, 18 = STD / PUMA_PDF

        if (isPdfTrans4mAdidas) {
            spName = "dbo.InlineFGsWHPkListUpdt_Trans4m_PDF";
            createCols = "(PlanRefNo nvarchar(15), PONo nvarchar(15), BuyerItem nvarchar(15), ModelNo nvarchar(15), "
                    + "CustSize nvarchar(10), ManuSize nvarchar(10), GPSSize nvarchar(10), CTNNo nvarchar(10), "
                    + "CTNSeriNo nvarchar(15), PackedQty nvarchar(3), SysCreateDate datetime, CreatedBy nvarchar(50), "
                    + "Factory nvarchar(5), GrssW nvarchar(8), NetW nvarchar(8), CTNL nvarchar(8), CTNW nvarchar(8), "
                    + "CTNH nvarchar(8), Line NVARCHAR(10), CustNo NVARCHAR(20), LineAggerator NVARCHAR(10))";
            insertCols = "(PlanRefNo, PONo, BuyerItem, ModelNo, CustSize, ManuSize, GPSSize, CTNNo, CTNSeriNo, "
                    + "PackedQty, SysCreateDate, CreatedBy, Factory, GrssW, NetW, CTNL, CTNW, CTNH, Line, CustNo, LineAggerator)";
            insertPlaceholders = "(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
            colMode = 21;
        } else if (isExcelTrans4m) {
            spName = "dbo.InlineFGsWHPkListUpdt_Trans4m";
            createCols = "(PlanRefNo nvarchar(15), PONo nvarchar(15), BuyerItem nvarchar(15), ModelNo nvarchar(15), "
                    + "CustSize nvarchar(10), ManuSize nvarchar(10), GPSSize nvarchar(10), CTNNo nvarchar(10), "
                    + "CTNSeriNo nvarchar(15), PackedQty nvarchar(3), SysCreateDate datetime, CreatedBy nvarchar(50), "
                    + "Factory nvarchar(5), GrssW nvarchar(8), NetW nvarchar(8), CTNL nvarchar(8), CTNW nvarchar(8), "
                    + "CTNH nvarchar(8), Line nvarchar(10))";
            insertCols = "(PlanRefNo, PONo, BuyerItem, ModelNo, CustSize, ManuSize, GPSSize, CTNNo, CTNSeriNo, "
                    + "PackedQty, SysCreateDate, CreatedBy, Factory, GrssW, NetW, CTNL, CTNW, CTNH, Line)";
            insertPlaceholders = "(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
            colMode = 19;
        } else {
            spName = "dbo.InlineFGsWHPkListUpdt";
            createCols = "(PlanRefNo nvarchar(15), PONo nvarchar(15), BuyerItem nvarchar(15), ModelNo nvarchar(15), "
                    + "CustSize nvarchar(10), ManuSize nvarchar(10), GPSSize nvarchar(10), CTNNo nvarchar(10), "
                    + "CTNSeriNo nvarchar(15), PackedQty nvarchar(3), SysCreateDate datetime, CreatedBy nvarchar(50), "
                    + "Factory nvarchar(5), GrssW nvarchar(8), NetW nvarchar(8), CTNL nvarchar(8), CTNW nvarchar(8), "
                    + "CTNH nvarchar(8))";
            insertCols = "(PlanRefNo, PONo, BuyerItem, ModelNo, CustSize, ManuSize, GPSSize, CTNNo, CTNSeriNo, "
                    + "PackedQty, SysCreateDate, CreatedBy, Factory, GrssW, NetW, CTNL, CTNW, CTNH)";
            insertPlaceholders = "(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
            colMode = 18;
        }

        // Safe unique temp table name (only alphanumeric)
        String tableName = "PL" + LocalDateTime.now().format(TBL_FMT) + String.format("%02d", new Random().nextInt(100));
        Timestamp nowTs = Timestamp.valueOf(LocalDateTime.now());
        Set<String> pos = new LinkedHashSet<>();

        try (Connection conn = dataSource.getConnection()) {
            // 1. Create temp table
            try (Statement st = conn.createStatement()) {
                st.execute("CREATE TABLE dbo." + tableName + " " + createCols);
            }

            try {
                // 2. Batch insert all rows
                String insertSql = "INSERT INTO dbo." + tableName + " " + insertCols + " VALUES " + insertPlaceholders;
                boolean prevAutoCommit = conn.getAutoCommit();
                conn.setAutoCommit(false);
                try (PreparedStatement ps = conn.prepareStatement(insertSql)) {
                    int batchCount = 0;
                    for (Map<String, Object> r : rows) {
                        String poNo = cut(str(r.get("poNo")), 15);
                        if (!poNo.isEmpty()) pos.add(poNo);
                        String rowFac = str(r.get("factory"));
                        if (rowFac.isEmpty()) rowFac = normFactory;

                        ps.setString(1, cut(str(r.get("planRefNo")), 15));
                        ps.setString(2, poNo);
                        ps.setString(3, cut(str(r.get("buyerItem")), 15));
                        ps.setString(4, cut(str(r.get("modelNo")), 15));
                        ps.setString(5, cut(str(r.get("custSize")), 10));
                        ps.setString(6, cut(str(r.get("manuSize")), 10));
                        ps.setString(7, cut(str(r.get("gpsSize")), 10));
                        ps.setString(8, cut(str(r.get("ctnNo")), 10));
                        ps.setString(9, cut(str(r.get("ctnSeriNo")), 15));
                        ps.setString(10, cut(str(r.get("packedQty")), 3));
                        ps.setTimestamp(11, nowTs);
                        ps.setString(12, cut(username != null ? username : "TraxEco", 50));
                        ps.setString(13, cut(rowFac, 5));
                        ps.setString(14, cut(str(r.get("grssW")), 8));
                        ps.setString(15, cut(str(r.get("netW")), 8));
                        ps.setString(16, cut(str(r.get("ctnL")), 8));
                        ps.setString(17, cut(str(r.get("ctnW")), 8));
                        ps.setString(18, cut(str(r.get("ctnH")), 8));

                        if (colMode >= 19) {
                            ps.setString(19, cut(str(r.get("line")), 10));
                        }
                        if (colMode == 21) {
                            ps.setString(20, cut(str(r.get("custNo")), 20));
                            ps.setString(21, cut(str(r.get("lineAggerator")), 10));
                        }
                        ps.addBatch();
                        batchCount++;
                        if (batchCount % 500 == 0) {
                            ps.executeBatch();
                        }
                    }
                    ps.executeBatch();
                    conn.commit();
                } catch (Exception ex) {
                    conn.rollback();
                    throw ex;
                } finally {
                    conn.setAutoCommit(prevAutoCommit);
                }

                // 3. Execute Stored Procedure (matching C# @TableName & @Reload)
                String reloadStr = reload ? "True" : "False";
                log.info("Executing {} @TableName={}, @Reload={}, rows={}", spName, tableName, reloadStr, rows.size());
                try (CallableStatement cs = conn.prepareCall("{CALL " + spName + "(?, ?)}")) {
                    cs.setQueryTimeout(120);
                    cs.setString(1, tableName);
                    cs.setString(2, reloadStr);
                    cs.execute();
                    // Drain any result sets/update counts cleanly
                    while (true) {
                        if (cs.getMoreResults()) {
                            try (ResultSet rs = cs.getResultSet()) {
                                // consume
                            }
                        } else if (cs.getUpdateCount() == -1) {
                            break;
                        }
                    }
                }
            } catch (Exception ex) {
                // Ensure temp table is cleaned up on error
                try (Statement dropSt = conn.createStatement()) {
                    dropSt.execute("IF OBJECT_ID('dbo." + tableName + "', 'U') IS NOT NULL DROP TABLE dbo." + tableName);
                } catch (Exception ignored) {
                }
                throw ex;
            } finally {
                // Defensive cleanup in case SP didn't drop the temp table
                try (Statement dropSt = conn.createStatement()) {
                    dropSt.execute("IF OBJECT_ID('dbo." + tableName + "', 'U') IS NOT NULL DROP TABLE dbo." + tableName);
                } catch (Exception ignored) {
                }
            }
        } catch (SQLException e) {
            log.error("PackingPlan upload SQL error: {}", e.getMessage(), e);
            throw new RuntimeException("SQL Upload Error: " + e.getMessage(), e);
        }

        // 4. Async Audit Log
        final String auditMsg = String.format(
                "Upload PackingPlan [%s | %s | Reload=%s] Fac=%s, Rows=%d, POs=%s",
                normMode, normCustomer, reload, normFactory, rows.size(), String.join(",", pos));
        CompletableFuture.runAsync(() -> auditTracker.log(username, reload ? "RELOAD" : "UPLOAD", auditMsg));

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", true);
        resp.put("uploadedRows", rows.size());
        resp.put("poCount", pos.size());
        resp.put("poList", new ArrayList<>(pos));
        resp.put("storedProcedure", spName);
        resp.put("reload", reload);
        return resp;
    }

    // ==================== PDF TEXT EXTRACTION ====================

    private String extractPdfText(MultipartFile file, boolean sortByPosition) throws Exception {
        try (InputStream is = file.getInputStream();
             PDDocument doc = PDDocument.load(is)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(sortByPosition);
            stripper.setLineSeparator("\n");
            String raw = stripper.getText(doc);
            // Normalize horizontal spaces per line so leading/double spaces never break token indexing
            StringBuilder sb = new StringBuilder(raw.length());
            for (String ln : raw.replace("\r\n", "\n").replace("\r", "\n").split("\n", -1)) {
                sb.append(ln.replaceAll("[ \\t]+", " ").trim()).append('\n');
            }
            return sb.toString();
        }
    }

    // ==================== EXCEL PARSER (STD & TRANS4M) ====================

    private List<Map<String, Object>> parseExcel(MultipartFile file, boolean isTrans4m, String factory, String username) throws Exception {
        List<Map<String, Object>> out = new ArrayList<>();
        try (InputStream is = file.getInputStream();
             Workbook wb = WorkbookFactory.create(is)) {
            if (wb.getNumberOfSheets() < 2) {
                throw new IllegalArgumentException("Excel file must have at least 2 sheets (data is on Sheet 2).");
            }
            Sheet sheet = wb.getSheetAt(1);
            int lastRow = sheet.getLastRowNum();
            if (lastRow < 15) return out;

            String pkPlanRef = cellStr(sheet.getRow(2), 9);
            int stRctn = 0;
            int fnRctn = 0;
            long serialNo = 0;

            for (int myr = 15; myr <= lastRow; myr++) {
                Row r = sheet.getRow(myr);
                if (r == null) continue;
                String col5 = cellStr(r, 5);
                String col15 = cellStr(r, 15);
                if (!col5.isEmpty() || !col15.isEmpty()) {
                    if (!col5.isEmpty()) {
                        stRctn = parseIntSafe(col5, 0);
                        fnRctn = parseIntSafe(cellStr(r, 6), 0);
                        serialNo = parseLongSafe(cellStr(r, 8), 0L);
                    }
                    if (stRctn > 0 && fnRctn > 0 && fnRctn >= stRctn) {
                        for (int i = stRctn; i <= fnRctn; i++) {
                            int incr = Math.max(0, i - stRctn);
                            Map<String, Object> row = new LinkedHashMap<>();
                            row.put("planRefNo", pkPlanRef);
                            row.put("poNo", col15);
                            if (isTrans4m) {
                                row.put("buyerItem", cellStr(r, 17));
                                row.put("modelNo", cellStr(r, 18));
                                row.put("custSize", cellStr(r, 19));
                                row.put("manuSize", cellStr(r, 22));
                                row.put("gpsSize", cellStr(r, 24));
                                row.put("ctnNo", String.valueOf(i));
                                row.put("ctnSeriNo", String.valueOf(serialNo + incr));
                                row.put("packedQty", cellStr(r, 28));
                                row.put("grssW", cellStr(r, 37));
                                row.put("netW", cellStr(r, 36));
                                row.put("ctnL", cellStr(r, 40));
                                row.put("ctnW", cellStr(r, 41));
                                row.put("ctnH", cellStr(r, 42));
                                row.put("line", cellStr(r, 13));
                            } else {
                                row.put("buyerItem", cellStr(r, 19));
                                row.put("modelNo", cellStr(r, 18));
                                String sz = cellStr(r, 21);
                                row.put("custSize", sz);
                                row.put("manuSize", sz);
                                row.put("gpsSize", sz);
                                row.put("ctnNo", String.valueOf(i));
                                row.put("ctnSeriNo", String.valueOf(serialNo + incr));
                                row.put("packedQty", cellStr(r, 26));
                                row.put("grssW", cellStr(r, 34));
                                row.put("netW", cellStr(r, 32));
                                row.put("ctnL", cellStr(r, 37));
                                row.put("ctnW", cellStr(r, 39));
                                row.put("ctnH", cellStr(r, 40));
                                row.put("line", "");
                            }
                            row.put("factory", factory);
                            row.put("createdBy", username);
                            row.put("custNo", "");
                            row.put("lineAggerator", "");
                            out.add(row);
                        }
                    }
                }
            }
        }
        return out;
    }

    // ==================== ADIDAS PDF PARSER (V3 TRANS4M) ====================

    private List<Map<String, Object>> parseAdidasPdf(String rawText, String fileName, String factory, String username) {
        List<Map<String, Object>> out = new ArrayList<>();
        String mytext = rawText.replace("\r\n", "\n").replace("\r", "\n").replace("WELLCO", "\nWELLCO");

        String strText = "";
        if (mytext.contains("Vol Wt")) strText = "Vol Wt";
        else if (mytext.contains("\nWt")) strText = "\nWt";

        String fnshText = "";
        if (mytext.contains("Sourcing Size/Manufacturing Size")) fnshText = "Sourcing Size/Manufacturing Size";
        else if (mytext.contains("Goods Description")) fnshText = "Goods Description";

        String bDetail = getBetween(mytext, strText, fnshText);
        String[] bTokens = splitWs(bDetail);
        if (bTokens.length >= 5 && bTokens[3].length() < 6 && (bTokens[3].length() + bTokens[4].length() == 6)) {
            String fixedArt = bTokens[3] + bTokens[4];
            mytext = mytext.replaceAll(Pattern.quote(bTokens[3]) + "\\s+" + Pattern.quote(bTokens[4]), fixedArt);
            bDetail = getBetween(mytext, strText, fnshText);
            bTokens = splitWs(bDetail);
        }

        String cutPO = bTokens.length > 0 ? bTokens[0] : "";
        String buyerItem = "";
        if (bTokens.length >= 4) buyerItem = bTokens[3].trim();
        else if (bTokens.length >= 3) buyerItem = bTokens[2].trim();
        if (buyerItem.length() > 6) buyerItem = buyerItem.substring(0, 6);

        String poNo = cutPO.replace("\n", "").replace("\r", "").trim();
        if (poNo.length() > 10) poNo = poNo.substring(0, 10);
        if (poNo.isEmpty()) {
            log.warn("Adidas PDF [{}]: poNo is empty! strText='{}', fnshText='{}', sample='{}'",
                    fileName, strText, fnshText, mytext.substring(0, Math.min(300, mytext.length())).replace("\n", " | "));
            return out;
        }

        String myCodeDrw = getBetween(mytext, "Log No", "Submission").replace("\n", "").trim();
        String read = getBetween(mytext, "Net Gross Unit L W H Unit", "PO Details");
        if (read.isEmpty()) {
            // Fallback if "PO Details" is absent or header has slightly different spacing
            read = getMidtoEnd(mytext, "Net Gross Unit L W H Unit");
        }
        String[] pltAfRead = read.split("\n", -1);

        for (int m = 1; m < pltAfRead.length; m++) {
            if (pltAfRead[m].contains("MR") && !pltAfRead[m].contains(poNo)) {
                pltAfRead[m] = (pltAfRead[m - 1] + " " + pltAfRead[m]).trim();
                pltAfRead[m - 1] = "";
            }
        }

        String lineAggregator = "1";
        String[] laLines = Arrays.stream(bDetail.split("\n")).map(String::trim).filter(s -> !s.isEmpty()).toArray(String[]::new);
        if (laLines.length > 0) {
            String[] laParts = splitWs(laLines[0]);
            if (laParts.length > 1) lineAggregator = laParts[1];
        }

        String modelNo = "";
        String[] bDetailLines = bDetail.split("\n");
        if (bDetailLines.length > 3) {
            String[] mParts = splitWs(bDetailLines[3]);
            if (mParts.length > 0) modelNo = mParts[0];
        } else if (bTokens.length > 5) {
            modelNo = bTokens[5];
        }

        String custNo = extractCustomerNumber(mytext);

        boolean isMsp = fileName.contains("MSP");

        if (isMsp) {
            for (int iFdata = 1; iFdata < pltAfRead.length; iFdata++) {
                String[] fParts = pltAfRead[iFdata].split(" ");
                if (fParts.length >= 21) {
                    int stRctn = parseIntSafe(fParts[1].replace(",", "").replace(".", ""), 0);
                    int frsSeriNo = parseIntSafe(fParts[3].replace(",", ""), 0);
                    int lstSeriNo = parseIntSafe(fParts[4].replace(",", ""), 0);
                    if (frsSeriNo <= 0 || lstSeriNo < frsSeriNo) continue;

                    int mi;
                    for (mi = iFdata + 1; mi < pltAfRead.length; mi++) {
                        if (pltAfRead[mi].split(" ").length >= 21) break;
                    }

                    int cCount = lstSeriNo - frsSeriNo + 1;
                    for (int ctnno = frsSeriNo; ctnno <= lstSeriNo; ctnno++) {
                        for (int it = iFdata; it < mi; it++) {
                            String lineStr = pltAfRead[it];
                            String[] itParts = lineStr.split(" ");
                            if (itParts.length > 0 && itParts[0].length() >= 4) {
                                String lstHalf = getMidtoEnd(lineStr, buyerItem).trim();
                                Map<String, Object> dtR = new LinkedHashMap<>();
                                dtR.put("planRefNo", myCodeDrw);
                                dtR.put("poNo", poNo);
                                dtR.put("buyerItem", buyerItem);
                                dtR.put("modelNo", modelNo);
                                dtR.put("ctnNo", String.valueOf(stRctn + ctnno - frsSeriNo));
                                dtR.put("ctnSeriNo", padSeriNo(ctnno));

                                resolveAdidasSizesAndQty(dtR, lstHalf, cCount, false, fileName);

                                dtR.put("factory", factory);
                                dtR.put("createdBy", username);
                                dtR.put("line", extractLineAfterPo(pltAfRead[iFdata], poNo));
                                dtR.put("custNo", custNo);
                                dtR.put("lineAggerator", lineAggregator);
                                extractAdidasWeightAndDims(dtR, lstHalf, str(dtR.get("manuSize")), true);
                                out.add(dtR);
                            } else if (!lineStr.trim().isEmpty() && !out.isEmpty() && lineStr.contains(buyerItem)) {
                                Map<String, Object> prev = out.get(out.size() - 1);
                                String lstHalf = getMidtoEnd(lineStr, buyerItem).trim();
                                Map<String, Object> dtR = new LinkedHashMap<>();
                                dtR.put("planRefNo", prev.get("planRefNo"));
                                dtR.put("poNo", poNo);
                                dtR.put("buyerItem", prev.get("buyerItem"));
                                dtR.put("modelNo", prev.get("modelNo"));
                                dtR.put("ctnNo", prev.get("ctnNo"));
                                dtR.put("ctnSeriNo", prev.get("ctnSeriNo"));

                                resolveAdidasSizesAndQty(dtR, lstHalf, cCount, true, fileName);

                                dtR.put("factory", prev.get("factory"));
                                dtR.put("createdBy", prev.get("createdBy"));
                                dtR.put("line", extractLineAfterPo(lineStr, poNo));
                                dtR.put("custNo", custNo);
                                dtR.put("lineAggerator", lineAggregator);
                                dtR.put("grssW", "");
                                dtR.put("netW", "");
                                dtR.put("ctnL", "");
                                dtR.put("ctnW", "");
                                dtR.put("ctnH", "");
                                out.add(dtR);
                            }
                        }
                    }
                }
            }
        } else {
            for (int it = 0; it < pltAfRead.length; it++) {
                String lineStr = pltAfRead[it];
                if (!lineStr.contains(poNo)) continue;
                String[] parts = lineStr.split(" ");
                if (parts.length >= 5 && parts[0].length() == 4) {
                    int stRctn = parseIntSafe(parts[1].replace(",", "").replace(".", ""), 0);
                    int frsSeriNo = parseIntSafe(parts[3].replace(",", ""), 0);
                    int lstSeriNo = parseIntSafe(parts[4].replace(",", ""), 0);
                    if (frsSeriNo <= 0 || lstSeriNo < frsSeriNo) continue;

                    int cCount = lstSeriNo - frsSeriNo + 1;
                    String lstHalf = getBetween(lineStr, buyerItem, "MR").trim();
                    for (int ctnno = frsSeriNo; ctnno <= lstSeriNo; ctnno++) {
                        Map<String, Object> dtR = new LinkedHashMap<>();
                        dtR.put("planRefNo", myCodeDrw);
                        dtR.put("poNo", poNo);
                        dtR.put("buyerItem", buyerItem);
                        dtR.put("modelNo", modelNo);
                        dtR.put("ctnNo", String.valueOf(stRctn + ctnno - frsSeriNo));
                        dtR.put("ctnSeriNo", padSeriNo(ctnno));

                        resolveAdidasSizesAndQty(dtR, lstHalf, cCount, false, fileName);

                        dtR.put("factory", factory);
                        dtR.put("createdBy", username);
                        extractAdidasWeightAndDims(dtR, lstHalf, str(dtR.get("manuSize")), false);
                        dtR.put("custNo", custNo);
                        dtR.put("line", extractLineAfterPo(lineStr, poNo));
                        dtR.put("lineAggerator", lineAggregator);
                        out.add(dtR);
                    }
                } else if (!out.isEmpty()) {
                    // Mix size in carton
                    Map<String, Object> prev = out.get(out.size() - 1);
                    int start = lineStr.indexOf(poNo) + poNo.length();
                    if (start > 0 && start < lineStr.length()) {
                        String lstHalf = lineStr.substring(start);
                        Map<String, Object> dtR = new LinkedHashMap<>();
                        String manuSize = "";
                        if (lstHalf.contains("\"")) {
                            String[] ap = lstHalf.substring(lstHalf.indexOf('"') + 1).split(" ");
                            if (ap.length > 1) manuSize = ap[1];
                        } else {
                            String[] ap = lstHalf.split(" ");
                            if (ap.length > 4) manuSize = ap[4];
                        }
                        String custSize = !manuSize.isEmpty() ? getBetween(lstHalf, buyerItem, manuSize).trim() : "";
                        String[] lp = splitWs(lstHalf);
                        dtR.put("custSize", custSize);
                        dtR.put("manuSize", manuSize);
                        dtR.put("gpsSize", manuSize);
                        dtR.put("packedQty", lp.length > 0 ? lp[lp.length - 1] : "");
                        dtR.put("planRefNo", prev.get("planRefNo"));
                        dtR.put("buyerItem", prev.get("buyerItem"));
                        dtR.put("poNo", poNo);
                        dtR.put("modelNo", prev.get("modelNo"));
                        dtR.put("ctnNo", prev.get("ctnNo"));
                        dtR.put("ctnSeriNo", prev.get("ctnSeriNo"));
                        dtR.put("factory", prev.get("factory"));
                        dtR.put("createdBy", prev.get("createdBy"));
                        dtR.put("custNo", custNo);
                        dtR.put("line", extractLineAfterPo(lineStr, poNo));
                        dtR.put("lineAggerator", lineAggregator);
                        dtR.put("grssW", "");
                        dtR.put("netW", "");
                        dtR.put("ctnL", "");
                        dtR.put("ctnW", "");
                        dtR.put("ctnH", "");
                        out.add(dtR);
                    }
                }
            }
        }
        return out;
    }

    private void resolveAdidasSizesAndQty(Map<String, Object> dtR, String lstHalf, int cCount, boolean isMspMix, String fileName) {
        if (isMspMix && (fileName.contains("MSP1") || fileName.contains("MSP2") || fileName.contains("MSP3"))) {
            String[] sp = lstHalf.split(" ");
            dtR.put("custSize", lstHalf.contains("\"") ? lstHalf.substring(0, lstHalf.indexOf('"') + 1).trim() : safeIdx(sp, 0));
            String[] afterQ = lstHalf.contains("\"") ? lstHalf.substring(lstHalf.indexOf('"') + 1).trim().split(" ") : null;
            dtR.put("manuSize", afterQ != null ? safeIdx(afterQ, 0) : safeIdx(sp, 1));
            dtR.put("gpsSize", afterQ != null ? safeIdx(afterQ, 1) : safeIdx(sp, 2));
            if (fileName.contains("MSP1")) {
                dtR.put("packedQty", afterQ != null ? safeIdx(afterQ, 4) : (sp.length > 6 ? safeIdx(sp, 6) : safeIdx(sp, 5)));
            } else if (fileName.contains("MSP2")) {
                dtR.put("packedQty", afterQ != null ? safeIdx(afterQ, 5) : safeIdx(sp, 6));
            } else {
                dtR.put("packedQty", afterQ != null ? safeIdx(afterQ, 3) : safeIdx(sp, 4));
            }
            return;
        }

        String[] tempParts = splitWs(lstHalf);
        List<String> vT = new ArrayList<>();
        for (String t : tempParts) {
            if (t.contains(".")) break;
            vT.add(t.replace(",", ""));
        }
        while (!vT.isEmpty() && !isAllDigits(vT.get(vT.size() - 1))) {
            vT.remove(vT.size() - 1);
        }

        boolean hasCtn = false;
        if (vT.size() >= 3
                && isAllDigits(vT.get(vT.size() - 1))
                && isAllDigits(vT.get(vT.size() - 2))
                && isAllDigits(vT.get(vT.size() - 3))) {
            int lastVal = parseIntSafe(vT.get(vT.size() - 1), 0);
            if (lastVal == cCount || lastVal < 50) {
                int total = parseIntSafe(vT.get(vT.size() - 2), 0);
                int packed = parseIntSafe(vT.get(vT.size() - 3), 0);
                if (packed * lastVal == total || packed == total || packed * cCount == total) {
                    hasCtn = true;
                }
            }
        }

        boolean hasInseamToken = false;
        if (vT.size() >= 4) {
            String t1 = vT.get(1);
            String t2 = vT.get(2);
            if (t1.contains("\"")) {
                hasInseamToken = true;
            } else if (hasCtn && vT.size() >= 6 && t1.length() <= 2 && !t1.isEmpty() && Character.isDigit(t1.charAt(0))
                    && t2.length() >= 3 && Character.isDigit(t2.charAt(0))) {
                hasInseamToken = true;
            } else if (!hasCtn && vT.size() >= 5 && t1.length() <= 2 && !t1.isEmpty() && Character.isDigit(t1.charAt(0))
                    && t2.length() >= 3 && Character.isDigit(t2.charAt(0)) && t2.startsWith(t1)) {
                hasInseamToken = true;
            }
        }

        String innerQty = tryResolveInnerPackQtyPerCtn(vT, cCount);
        if (hasInseamToken) {
            dtR.put("custSize", vT.get(0) + " " + vT.get(1));
            dtR.put("manuSize", vT.get(2));
            dtR.put("gpsSize", vT.get(2));
            dtR.put("packedQty", innerQty != null ? innerQty : (vT.size() >= 4 ? vT.get(3) : ""));
        } else if (vT.size() >= 3) {
            dtR.put("custSize", vT.get(0));
            dtR.put("manuSize", vT.get(1));
            dtR.put("gpsSize", vT.get(1));
            dtR.put("packedQty", innerQty != null ? innerQty : vT.get(2));
        } else if (vT.size() == 2) {
            dtR.put("custSize", vT.get(0));
            dtR.put("manuSize", vT.get(0));
            dtR.put("gpsSize", vT.get(0));
            dtR.put("packedQty", vT.get(1));
        } else if (vT.size() == 1) {
            dtR.put("custSize", vT.get(0));
            dtR.put("manuSize", vT.get(0));
            dtR.put("gpsSize", vT.get(0));
            dtR.put("packedQty", "");
        } else {
            String[] lsParts = splitWs(lstHalf);
            dtR.put("custSize", safeIdx(lsParts, 0));
            dtR.put("manuSize", lsParts.length >= 3 ? safeIdx(lsParts, 1) : safeIdx(lsParts, 0));
            dtR.put("gpsSize", lsParts.length >= 3 ? safeIdx(lsParts, 1) : safeIdx(lsParts, 0));
            dtR.put("packedQty", lsParts.length >= 3 ? safeIdx(lsParts, 2) : safeIdx(lsParts, 1));
        }
    }

    private String tryResolveInnerPackQtyPerCtn(List<String> vT, int cCount) {
        if (vT == null) return null;
        int n = vT.size();
        if (n >= 6 && isAllDigits(vT.get(n - 5)) && isAllDigits(vT.get(n - 4))
                && isAllDigits(vT.get(n - 3)) && isAllDigits(vT.get(n - 2)) && isAllDigits(vT.get(n - 1))) {
            int itemPerPack = parseIntSafe(vT.get(n - 5), 0);
            int totalQty = parseIntSafe(vT.get(n - 4), 0);
            int innerPkgCount = parseIntSafe(vT.get(n - 3), 0);
            int qPerCtn = parseIntSafe(vT.get(n - 2), 0);
            int ctnCnt = parseIntSafe(vT.get(n - 1), 0);
            if (itemPerPack > 0 && innerPkgCount > 0 && qPerCtn > 0 && ctnCnt > 0
                    && itemPerPack * innerPkgCount == qPerCtn
                    && (qPerCtn * ctnCnt == totalQty || qPerCtn * cCount == totalQty)) {
                return vT.get(n - 2);
            }
        }
        if (n >= 5 && isAllDigits(vT.get(n - 4)) && isAllDigits(vT.get(n - 3))
                && isAllDigits(vT.get(n - 2)) && isAllDigits(vT.get(n - 1))) {
            int itemPerPack2 = parseIntSafe(vT.get(n - 4), 0);
            int totalQty2 = parseIntSafe(vT.get(n - 3), 0);
            int innerPkgCount2 = parseIntSafe(vT.get(n - 2), 0);
            int qPerCtn2 = parseIntSafe(vT.get(n - 1), 0);
            if (itemPerPack2 > 0 && innerPkgCount2 > 0 && qPerCtn2 > 0
                    && itemPerPack2 * innerPkgCount2 == qPerCtn2
                    && cCount > 0 && qPerCtn2 * cCount == totalQty2) {
                return vT.get(n - 1);
            }
        }
        return null;
    }

    private void extractAdidasWeightAndDims(Map<String, Object> dtR, String lstHalf, String manuSize, boolean directAfterKg) {
        String grssW = "";
        String netW = "";
        String ctnL = "";
        String ctnW = "";
        String ctnH = "";
        int kgIdx = lstHalf.indexOf(" KG ");
        if (kgIdx != -1) {
            String[] before = splitWs(lstHalf.substring(0, kgIdx));
            if (before.length >= 2) {
                grssW = before[before.length - 1];
                netW = before[before.length - 2];
            }
            if (directAfterKg) {
                String[] after = splitWs(lstHalf.substring(kgIdx + 4));
                if (after.length >= 3) {
                    ctnL = after[0];
                    ctnW = after[1];
                    ctnH = after[2];
                }
            }
        }
        if (!directAfterKg) {
            String strGetCTN = !manuSize.isEmpty() ? getMidtoEnd(lstHalf, manuSize).trim() : lstHalf;
            String strMain = strGetCTN.contains("KG") ? getMidtoEnd(strGetCTN, "KG").trim() : "";
            if (strMain.contains("KG")) strMain = getMidtoEnd(strMain, "KG").trim();
            String[] ctnParts = splitWs(strMain);
            ctnL = safeIdx(ctnParts, 0);
            ctnW = safeIdx(ctnParts, 1);
            ctnH = safeIdx(ctnParts, 2);
        }
        dtR.put("grssW", grssW);
        dtR.put("netW", netW);
        dtR.put("ctnL", ctnL);
        dtR.put("ctnW", ctnW);
        dtR.put("ctnH", ctnH);
    }

    // ==================== PUMA PDF PARSER (V3) ====================

    private List<Map<String, Object>> parsePumaPdf(String rawText, String fileName, String factory, String username) {
        List<Map<String, Object>> out = new ArrayList<>();
        StringBuilder fmtext = new StringBuilder();
        for (String str : rawText.replace("\r\n", "\n").replace("\r", "\n").split("\n")) {
            String[] strChk = str.split(" ");
            if (strChk.length < 10 && strChk[0].length() < 10) fmtext.append(" ").append(str);
            else fmtext.append("\n").append(str);
        }
        String mytext = fmtext.toString().replace("WELLCO", "\nWELLCO");

        String strText = mytext.contains("Unit Vol Unit") ? "Unit Vol Unit" : "";
        String fnshText = mytext.contains("Totals") ? "Totals" : "";
        String between = getBetween(mytext, strText, fnshText);
        String[] bParts = splitWs(between);
        String cutPO = bParts.length > 0 ? bParts[0] : "";
        String poNo = cutPO.replace("\n", "").trim();
        if (poNo.length() > 10) poNo = poNo.substring(0, 10);
        if (poNo.isEmpty()) return out;

        String[] myLines = mytext.split("\n");
        String myCodeDrw = myLines.length > 3 ? safeIdx(splitWs(myLines[3]), 0) : "";

        String read = getMidtoEnd(mytext, "Unit L W H Unit");
        String[] arrChuoi = read.split("\n");
        StringBuilder sChuoi = new StringBuilder(" \n");
        for (String str : arrChuoi) {
            if (str.isEmpty()) continue;
            int spIdx = str.indexOf(' ');
            if (str.contains("MR")) {
                if (spIdx == 4 && isAllDigits(str.substring(0, 4))) {
                    sChuoi.append(str).append("\n");
                } else if (spIdx > 0) {
                    sChuoi.append(str, 0, spIdx - 1).append(str.substring(spIdx + 1)).append("\n");
                } else {
                    sChuoi.append(str).append("\n");
                }
            } else if (spIdx != -1) {
                if (spIdx == 4 && isAllDigits(str.substring(0, 4))) {
                    sChuoi.append(str);
                } else {
                    sChuoi.append(str).append("\n");
                }
            } else {
                sChuoi.append(str);
            }
        }
        String[] pltAfRead = sChuoi.toString().split("\n");

        for (String lineStr : pltAfRead) {
            if (!lineStr.contains(poNo)) continue;
            String[] parts = lineStr.split(" ");
            if (parts.length >= 5 && parts[0].length() == 4) {
                int stRctn = parseIntSafe(parts[1].replace(",", "").replace(".", ""), 0);
                int frsSeriNo = parseIntSafe(parts[3].replace(",", ""), 0);
                int lstSeriNo = parseIntSafe(parts[4].replace(",", ""), 0);
                if (frsSeriNo <= 0 || lstSeriNo < frsSeriNo) continue;

                String lstHalf = getBetween(lineStr, poNo, "MR").trim();
                int poIdx = Arrays.asList(parts).indexOf(poNo);
                String buyerItem = "";
                if (poIdx >= 2) {
                    buyerItem = parts[poIdx - 1].contains("-") ? parts[poIdx - 1] : parts[poIdx - 2];
                } else if (poIdx == 1) {
                    buyerItem = parts[0];
                }
                String[] lhParts = lstHalf.split(" ");
                String modelNo = safeIdx(lhParts, 1);
                String custSize = safeIdx(lhParts, 3);
                String packedQty;
                if (lstHalf.contains("\"")) {
                    String[] aq = lstHalf.substring(lstHalf.indexOf('"') + 1).trim().split(" ");
                    packedQty = safeIdx(aq, 5);
                } else {
                    packedQty = safeIdx(lhParts, 6);
                }
                String netW = "";
                String grssW = "";
                String weightBlock = getBetween(lstHalf, ".", "KG");
                String[] wParts = splitWs(weightBlock);
                for (int i = 0; i < wParts.length; i++) {
                    if (isDecimalNumber(wParts[i])) {
                        netW = wParts[i];
                        if (i + 1 < wParts.length && isDecimalNumber(wParts[i + 1])) {
                            grssW = wParts[i + 1];
                            break;
                        }
                    }
                }
                String[] afterKg = splitWs(getMidtoEnd(lstHalf, "KG"));

                for (int ctnno = frsSeriNo; ctnno <= lstSeriNo; ctnno++) {
                    Map<String, Object> dtR = new LinkedHashMap<>();
                    dtR.put("planRefNo", myCodeDrw);
                    dtR.put("poNo", poNo);
                    dtR.put("buyerItem", buyerItem);
                    dtR.put("modelNo", modelNo);
                    dtR.put("custSize", custSize);
                    dtR.put("manuSize", "");
                    dtR.put("gpsSize", "");
                    dtR.put("ctnNo", String.valueOf(stRctn + ctnno - frsSeriNo));
                    dtR.put("ctnSeriNo", padSeriNo(ctnno));
                    dtR.put("packedQty", packedQty);
                    dtR.put("factory", factory);
                    dtR.put("createdBy", username);
                    dtR.put("netW", netW);
                    dtR.put("grssW", grssW);
                    dtR.put("ctnL", safeIdx(afterKg, 0));
                    dtR.put("ctnW", safeIdx(afterKg, 1));
                    dtR.put("ctnH", safeIdx(afterKg, 2));
                    dtR.put("line", "");
                    dtR.put("custNo", "");
                    dtR.put("lineAggerator", "");
                    out.add(dtR);
                }
            } else if (!out.isEmpty()) {
                Map<String, Object> prev = out.get(out.size() - 1);
                String lstHalf = getMidtoEnd(lineStr, poNo);
                String[] lhParts = lstHalf.split(" ");
                String[] wsParts = splitWs(lstHalf);
                Map<String, Object> dtR = new LinkedHashMap<>();
                dtR.put("custSize", safeIdx(lhParts, 4));
                dtR.put("manuSize", "");
                dtR.put("gpsSize", "");
                dtR.put("packedQty", wsParts.length > 0 ? wsParts[wsParts.length - 1] : "");
                dtR.put("planRefNo", prev.get("planRefNo"));
                dtR.put("buyerItem", prev.get("buyerItem"));
                dtR.put("poNo", poNo);
                dtR.put("modelNo", prev.get("modelNo"));
                dtR.put("ctnNo", prev.get("ctnNo"));
                dtR.put("ctnSeriNo", prev.get("ctnSeriNo"));
                dtR.put("factory", prev.get("factory"));
                dtR.put("createdBy", prev.get("createdBy"));
                dtR.put("grssW", "");
                dtR.put("netW", "");
                dtR.put("ctnL", "");
                dtR.put("ctnW", "");
                dtR.put("ctnH", "");
                dtR.put("line", "");
                dtR.put("custNo", "");
                dtR.put("lineAggerator", "");
                out.add(dtR);
            }
        }
        return out;
    }

    // ==================== HELPERS ====================

    private static String extractCustomerNumber(String text) {
        if (text == null || text.isEmpty()) return "";

        // 1. Check standalone "Customer Number" (not preceded by "GPS ") between it and "Notes" (e.g. 1000628726)
        java.util.regex.Matcher mStd = Pattern.compile(
                "(?<!GPS\\s)Customer\\s+Number([\\s\\S]{0,120}?)Notes",
                Pattern.CASE_INSENSITIVE
        ).matcher(text);
        if (mStd.find()) {
            for (String tok : splitWs(mStd.group(1))) {
                if (tok.matches("[0-9]{5,20}")) {
                    return cut(tok, 20);
                }
            }
        }

        // 2. Check "GPS Customer Number" block (e.g. "GPS Customer Number Ex-Factory Date Origin From\n800187 2026-11-15 VIETNAM")
        String gpsBlock = getBetween(text, "GPS Customer Number", "Shipment Country");
        if (gpsBlock.isEmpty()) {
            gpsBlock = getBetween(text, "GPS Customer Number", "Notes");
        }
        if (!gpsBlock.isEmpty()) {
            for (String tok : splitWs(gpsBlock)) {
                // Match pure numeric customer code (5-20 digits), skip dates like 2026-11-15
                if (tok.matches("[0-9]{5,20}")) {
                    return cut(tok, 20);
                }
            }
        }

        // 3. Fallback: direct numeric token right after "Customer Number" / "Customer No"
        java.util.regex.Matcher mDirect = Pattern.compile(
                "Customer\\s+(?:Number|No\\.?)\\s*[:\\-]?\\s*([0-9]{5,20})",
                Pattern.CASE_INSENSITIVE
        ).matcher(text);
        if (mDirect.find()) {
            return cut(mDirect.group(1).trim(), 20);
        }

        return "";
    }

    private static String padSeriNo(int ctnno) {
        String s = String.valueOf(ctnno);
        if (s.length() == 6) return "000" + s;
        if (s.length() == 7) return "00" + s;
        if (s.length() == 8) return "0" + s;
        return s;
    }

    private static String extractLineAfterPo(String lineStr, String poNo) {
        int idx = lineStr.indexOf(poNo);
        if (idx < 0) return "";
        String tail = lineStr.substring(idx + poNo.length()).trim();
        String[] parts = splitWs(tail);
        return parts.length > 0 ? parts[0] : "";
    }

    private static String getBetween(String src, String start, String end) {
        if (src == null || start == null || start.isEmpty() || end == null || end.isEmpty()) return "";
        int s = src.indexOf(start);
        if (s < 0) return "";
        int sEnd = s + start.length();
        int e = src.indexOf(end, sEnd);
        if (e <= sEnd) return "";
        return src.substring(sEnd, e);
    }

    private static String getMidtoEnd(String src, String start) {
        if (src == null || start == null || start.isEmpty()) return "";
        int s = src.indexOf(start);
        if (s < 0) return "";
        return src.substring(s + start.length());
    }

    private static String[] splitWs(String s) {
        if (s == null || s.trim().isEmpty()) return new String[0];
        return s.trim().split("\\s+");
    }

    private static String safeIdx(String[] arr, int idx) {
        return (arr != null && idx >= 0 && idx < arr.length) ? arr[idx] : "";
    }

    private static boolean isAllDigits(String s) {
        if (s == null || s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            if (!Character.isDigit(s.charAt(i))) return false;
        }
        return true;
    }

    private static boolean isDecimalNumber(String s) {
        if (s == null || !s.contains(".")) return false;
        try {
            Double.parseDouble(s);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static String cellStr(Row row, int colIdx) {
        if (row == null) return "";
        Cell c = row.getCell(colIdx);
        if (c == null) return "";
        return EXCEL_FMT.formatCellValue(c).trim();
    }

    private static int parseIntSafe(String s, int def) {
        if (s == null || s.trim().isEmpty()) return def;
        try {
            return (int) Math.round(Double.parseDouble(s.trim().replace(",", "")));
        } catch (Exception e) {
            return def;
        }
    }

    private static long parseLongSafe(String s, long def) {
        if (s == null || s.trim().isEmpty()) return def;
        try {
            return Math.round(Double.parseDouble(s.trim().replace(",", "")));
        } catch (Exception e) {
            return def;
        }
    }

    private static String str(Object o) {
        return o == null ? "" : o.toString().trim();
    }

    private static String cut(String s, int maxLen) {
        if (s == null) return "";
        return s.length() > maxLen ? s.substring(0, maxLen) : s;
    }
}
