package com.trax.eco.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.*;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class AccessoryWHService {

    private static final Logger logger = LoggerFactory.getLogger(AccessoryWHService.class);
    private static final DateTimeFormatter YYMMDD_FMT = DateTimeFormatter.ofPattern("yyMMdd");

    /**
     * Factory/company placeholders stored in InlineAccWHBarCode.Site when a package has NOT been placed on a shelf yet.
     * Any other non-empty value in Site (e.g., AB-4142, 2A-0018, A1-01) represents an actual physical shelf/pallet location
     * (updated by both Web Putaway and AutoWarehouse InlineFBWH_AutoPushLocation).
     */
    private static final Set<String> NON_SHELF_SITES = Set.of(
            "", "F1", "F2", "F3", "F4", "F5", "A1A", "TAN", "TANS", "TRAXGROUP", "RD", "UNLOCATED", "VOID_DELETED", "DELETED"
    );

    @Autowired
    private DataSource dataSource;

    private volatile boolean seqTableChecked = false;

    public static class ResourceNotFoundException extends RuntimeException {
        public ResourceNotFoundException(String message) {
            super(message);
        }
    }

    private void ensureSequenceTable(Connection conn) throws SQLException {
        if (seqTableChecked) return;
        String sql = "IF OBJECT_ID('dbo.AccWH_BarCodeSeq', 'U') IS NULL " +
                "CREATE TABLE dbo.AccWH_BarCodeSeq (" +
                "  SeqId BIGINT IDENTITY(100001, 1) NOT NULL PRIMARY KEY, " +
                "  CreatedBy NVARCHAR(50) NULL, " +
                "  CreatedAt DATETIME NOT NULL DEFAULT GETDATE()" +
                ")";
        try (Statement st = conn.createStatement()) {
            st.execute(sql);
            seqTableChecked = true;
        }
    }

    /**
     * Generates N strictly unique 15-digit pure-numeric QR codes (YYMMDD + 9-digit atomic sequence).
     * Pure numeric (ISNUMERIC = 1) is mandatory for 100% compatibility with Legacy WinForms/PDA
     * and AutoWarehouse (InlineAPIGetInforFBRoll & InlineFBWH_AutoPushLocation).
     */
    private List<String> generateUniqueBarCodes(Connection conn, int count, String createdBy) throws SQLException {
        ensureSequenceTable(conn);
        int safeCount = Math.max(1, Math.min(count, 500));
        String datePrefix = LocalDate.now().format(YYMMDD_FMT);
        List<String> codes = new ArrayList<>(safeCount);
        String insertSql = "INSERT INTO dbo.AccWH_BarCodeSeq (CreatedBy) OUTPUT INSERTED.SeqId VALUES (?)";
        try (PreparedStatement ps = conn.prepareStatement(insertSql)) {
            for (int i = 0; i < safeCount; i++) {
                ps.setString(1, trimToNull(createdBy, 45));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        long seq = rs.getLong(1) % 1_000_000_000L;
                        codes.add(datePrefix + String.format("%09d", seq));
                    }
                }
            }
        }
        return codes;
    }

    public static String extractCleanBarCode(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.toUpperCase(Locale.ROOT).startsWith("QR:")) {
            s = s.substring(3).trim();
        }
        if (s.contains("|")) {
            String[] parts = s.split("\\|");
            for (String p : parts) {
                String token = p.trim();
                if (!token.isEmpty() && !"ACC".equalsIgnoreCase(token)) {
                    return token;
                }
            }
        }
        return s;
    }

    public static boolean looksLikePackageQrCode(String raw) {
        if (raw == null) return false;
        String s = raw.trim();
        if (s.isEmpty()) return false;
        String upper = s.toUpperCase(Locale.ROOT);
        if (upper.startsWith("QR:") || upper.startsWith("ACC|")) {
            return true;
        }
        return s.matches("^\\d{10,}$");
    }

    public static String resolveEffectiveLocation(String site, String locationCode) {
        String s = site == null ? "" : site.trim();
        if (!s.isEmpty() && !NON_SHELF_SITES.contains(s.toUpperCase(Locale.ROOT)) && !looksLikePackageQrCode(s)) {
            return s;
        }
        String loc = locationCode == null ? "" : locationCode.trim();
        if (!loc.isEmpty() && !NON_SHELF_SITES.contains(loc.toUpperCase(Locale.ROOT)) && !looksLikePackageQrCode(loc)) {
            return loc;
        }
        return "";
    }

    public static boolean isValidShelfLocation(String loc) {
        if (loc == null) return false;
        String clean = loc.trim();
        if (clean.isEmpty() || clean.length() > 40) return false;
        if (NON_SHELF_SITES.contains(clean.toUpperCase(Locale.ROOT))) return false;
        if (looksLikePackageQrCode(clean)) return false;
        return !clean.contains("|") && !clean.contains("^") && !clean.contains("~");
    }

    public static String validateShelfLocationOrThrow(String rawLoc) {
        String clean = rawLoc == null ? "" : rawLoc.trim();
        if (clean.isEmpty()) {
            throw new IllegalArgumentException("Mã vị trí kệ không được để trống (VD: AB-4106, A1-01).");
        }
        if (looksLikePackageQrCode(clean)) {
            throw new IllegalArgumentException(
                    "Mã [" + clean + "] là Mã QR kiện phụ liệu (dãy số định danh), KHÔNG phải Mã Vị Trí Kệ! Vui lòng quét đúng tem kệ (VD: AB-4106, A1-01)."
            );
        }
        if (NON_SHELF_SITES.contains(clean.toUpperCase(Locale.ROOT))) {
            throw new IllegalArgumentException(
                    "[" + clean + "] là mã xưởng/trạng thái kho, không phải vị trí kệ vật lý! Vui lòng nhập mã kệ cụ thể (VD: AB-4106, A1-01)."
            );
        }
        if (!isValidShelfLocation(clean)) {
            throw new IllegalArgumentException("Mã vị trí kệ [" + clean + "] chứa ký tự không hợp lệ hoặc quá dài.");
        }
        return clean.toUpperCase(Locale.ROOT);
    }

    private static String fmtQty(BigDecimal bd) {
        if (bd == null) return "0";
        BigDecimal stripped = bd.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0).toPlainString() : stripped.toPlainString();
    }

    public static String deriveFactory(String warehouse, String fallbackFactory) {
        String wh = warehouse == null ? "" : warehouse.trim().toUpperCase(Locale.ROOT);
        if (wh.contains("F1")) return "F1";
        if (wh.contains("F2")) return "F2";
        if (wh.contains("F3")) return "F3";
        if (wh.contains("F4")) return "F4";
        if (wh.contains("F5")) return "F5";
        if (wh.startsWith("RD")) return "RD";
        if (wh.startsWith("TAN")) return "F1";
        String fb = fallbackFactory == null ? "" : fallbackFactory.trim().toUpperCase(Locale.ROOT);
        if (!fb.isEmpty() && NON_SHELF_SITES.contains(fb)) {
            return fb;
        }
        return "A1A";
    }

    private static String normDim(String val) {
        if (val == null) return "";
        String v = val.trim();
        if (v.isEmpty() || "NO".equalsIgnoreCase(v)) return "";
        return v.toUpperCase(Locale.ROOT);
    }

    private static String trimToNull(String val, int maxLen) {
        if (val == null) return null;
        String t = val.trim();
        if (t.isEmpty()) return null;
        return t.length() > maxLen ? t.substring(0, maxLen) : t;
    }

    private static String trimOrEmpty(String val, int maxLen) {
        if (val == null) return "";
        String t = val.trim();
        return t.length() > maxLen ? t.substring(0, maxLen) : t;
    }

    private static List<String> splitFilterTokens(String raw) {
        if (raw == null || raw.isBlank()) return Collections.emptyList();
        String[] parts = raw.split("[,;\\r\\n]+");
        List<String> out = new ArrayList<>();
        for (String p : parts) {
            String t = p.trim();
            if (!t.isEmpty() && !out.contains(t)) {
                out.add(t);
            }
        }
        return out;
    }

    private static void appendMultiLikeClause(StringBuilder where, List<Object> params, String rawFilter, String... columns) {
        List<String> tokens = splitFilterTokens(rawFilter);
        if (tokens.isEmpty() || columns == null || columns.length == 0) return;
        where.append(" AND (");
        for (int i = 0; i < tokens.size(); i++) {
            if (i > 0) where.append(" OR ");
            String pat = "%" + tokens.get(i) + "%";
            if (columns.length == 1) {
                where.append(columns[0]).append(" LIKE ?");
                params.add(pat);
            } else {
                where.append("(");
                for (int c = 0; c < columns.length; c++) {
                    if (c > 0) where.append(" OR ");
                    where.append(columns[c]).append(" LIKE ?");
                    params.add(pat);
                }
                where.append(")");
            }
        }
        where.append(") ");
    }

    private static BigDecimal toDecimal(Object val) {
        if (val == null) return BigDecimal.ZERO;
        if (val instanceof BigDecimal bd) return bd.setScale(2, RoundingMode.HALF_UP);
        if (val instanceof Number n) return BigDecimal.valueOf(n.doubleValue()).setScale(2, RoundingMode.HALF_UP);
        try {
            return new BigDecimal(val.toString().trim()).setScale(2, RoundingMode.HALF_UP);
        } catch (Exception e) {
            return BigDecimal.ZERO;
        }
    }

    /**
     * Existing endpoint compatibility: GET /api/accessory-wh/check-result
     */
    public Map<String, Object> checkResult(String itemNumber, String color, String batchNumber) {
        boolean hasItem = itemNumber != null && !itemNumber.trim().isEmpty();
        boolean hasColor = color != null && !color.trim().isEmpty();
        boolean hasBatch = batchNumber != null && !batchNumber.trim().isEmpty();

        if (!hasItem && !hasColor && !hasBatch) {
            throw new IllegalArgumentException("At least one of itemNumber, color, or batchNumber is required");
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("result", "Pass");
        if (hasItem) response.put("itemNumber", itemNumber.trim());
        if (hasColor) response.put("color", color.trim());
        if (hasBatch) response.put("batchNumber", batchNumber.trim());
        return response;
    }

    /**
     * Search New ERP [172.17.70.131] via dbo.InlineAccWHGetDataItem_New and enrich each ERP line
     * with live shelf locations & located/unlocated package quantities from dbo.InlineAccWHBarCode.
     */
    public List<Map<String, Object>> searchItems(
            String company,
            String keyword,
            String item,
            String po,
            String color,
            String size,
            String style,
            String config,
            String warehouse,
            String location,
            boolean onlyAccessory) {

        String cleanKeyword = trimOrEmpty(keyword, 500);
        String cleanItem = trimOrEmpty(item, 1000);
        String cleanPo = trimOrEmpty(po, 1000);
        String cleanColor = trimOrEmpty(color, 500);
        String cleanSize = trimOrEmpty(size, 500);
        String cleanStyle = trimOrEmpty(style, 500);
        String cleanConfig = trimOrEmpty(config, 500);
        String cleanWh = trimOrEmpty(warehouse, 500);
        String cleanLoc = trimOrEmpty(location, 500);
        String rawComp = trimOrEmpty(company, 15).toUpperCase(Locale.ROOT);
        String cleanCompany = ("TAN".equals(rawComp) || "TANS".equals(rawComp))
                ? "TAN"
                : ("A1A".equals(rawComp) ? "A1A" : "ALL");

        boolean hasErpFilter = !cleanKeyword.isEmpty() || !cleanItem.isEmpty() || !cleanPo.isEmpty()
                || !cleanColor.isEmpty() || !cleanSize.isEmpty() || !cleanStyle.isEmpty()
                || !cleanConfig.isEmpty() || !cleanWh.isEmpty();

        if (!hasErpFilter && cleanLoc.isEmpty()) {
            throw new IllegalArgumentException("Vui lòng nhập ít nhất 1 điều kiện tìm kiếm (Mã phụ liệu, PO, Màu, Kho hoặc Mã kệ).");
        }

        List<Map<String, Object>> erpRows = new ArrayList<>();

        try (Connection conn = dataSource.getConnection()) {
            if (!hasErpFilter && !cleanLoc.isEmpty()) {
                // Fast Location-first lookup: find distinct items/batches on this shelf locally, then query ERP for them
                List<String> locTokens = splitFilterTokens(cleanLoc);
                Set<String> shelfItems = new LinkedHashSet<>();
                StringBuilder locWhere = new StringBuilder(
                        "SELECT DISTINCT TOP 40 ItemNumber FROM dbo.InlineAccWHBarCode WITH (NOLOCK) " +
                        "WHERE AvailablePhysical > 0 AND ItemNumber IS NOT NULL AND ItemNumber <> '' "
                );
                List<Object> locParams = new ArrayList<>();
                appendMultiLikeClause(locWhere, locParams, cleanLoc, "Site", "LocationCode");
                try (PreparedStatement ps = conn.prepareStatement(locWhere.toString())) {
                    for (int i = 0; i < locParams.size(); i++) {
                        ps.setObject(i + 1, locParams.get(i));
                    }
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            String it = rs.getString(1);
                            if (it != null && !it.trim().isEmpty()) shelfItems.add(it.trim());
                        }
                    }
                }
                if (shelfItems.isEmpty() || locTokens.isEmpty()) {
                    return Collections.emptyList();
                }
                String joinedItems = String.join(",", shelfItems);
                erpRows = execErpSearchProc(conn, joinedItems, "", "", "", "", "", "", cleanCompany, onlyAccessory, "");
            } else {
                erpRows = execErpSearchProc(conn, cleanItem, cleanPo, cleanColor, cleanSize, cleanStyle, cleanConfig, cleanWh, cleanCompany, onlyAccessory, cleanKeyword);
                // If user typed a Shelf Location or 15-digit QR code in the quick search box, also lookup matching items from InlineAccWHBarCode
                if (erpRows.isEmpty() && !cleanKeyword.isEmpty()) {
                    Set<String> shelfItems = new LinkedHashSet<>();
                    StringBuilder locWhere = new StringBuilder(
                            "SELECT DISTINCT TOP 40 ItemNumber FROM dbo.InlineAccWHBarCode WITH (NOLOCK) " +
                            "WHERE AvailablePhysical > 0 AND ItemNumber IS NOT NULL AND ItemNumber <> '' "
                    );
                    List<Object> locParams = new ArrayList<>();
                    appendMultiLikeClause(locWhere, locParams, cleanKeyword, "Site", "LocationCode", "BarCode");
                    try (PreparedStatement ps = conn.prepareStatement(locWhere.toString())) {
                        for (int i = 0; i < locParams.size(); i++) {
                            ps.setObject(i + 1, locParams.get(i));
                        }
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                String it = rs.getString(1);
                                if (it != null && !it.trim().isEmpty()) shelfItems.add(it.trim());
                            }
                        }
                    }
                    if (!shelfItems.isEmpty()) {
                        String joinedItems = String.join(",", shelfItems);
                        erpRows = execErpSearchProc(conn, joinedItems, "", "", "", "", "", "", cleanCompany, onlyAccessory, "");
                        enrichWithShelfLocations(conn, erpRows);
                        List<String> kwTokens = splitFilterTokens(cleanKeyword.toUpperCase(Locale.ROOT));
                        erpRows.removeIf(r -> {
                            String locs = String.valueOf(r.getOrDefault("Locations", "")).toUpperCase(Locale.ROOT);
                            return kwTokens.stream().noneMatch(locs::contains);
                        });
                        return erpRows;
                    }
                }
            }

            if (erpRows.isEmpty()) {
                return Collections.emptyList();
            }

            enrichWithShelfLocations(conn, erpRows);

            if (!cleanLoc.isEmpty()) {
                List<String> locTokens = splitFilterTokens(cleanLoc.toUpperCase(Locale.ROOT));
                if (!locTokens.isEmpty()) {
                    erpRows.removeIf(r -> {
                        String locs = String.valueOf(r.getOrDefault("Locations", "")).toUpperCase(Locale.ROOT);
                        return locTokens.stream().noneMatch(locs::contains);
                    });
                }
            }

            return erpRows;
        } catch (SQLException e) {
            logger.error("Error searching Accessory ERP items: {}", e.getMessage(), e);
            throw new RuntimeException("Lỗi truy vấn dữ liệu tồn kho: " + e.getMessage(), e);
        }
    }

    private List<Map<String, Object>> execErpSearchProc(
            Connection conn,
            String item,
            String po,
            String color,
            String size,
            String style,
            String config,
            String warehouse,
            String company,
            boolean onlyAccessory,
            String keyword) throws SQLException {

        try {
            return execErpSearchProcOnce(conn, item, po, color, size, style, config, warehouse, company, onlyAccessory, keyword);
        } catch (SQLException ex) {
            logger.warn("ERP query on [172.17.70.131] failed on first attempt ({}), retrying once...", ex.getMessage());
            return execErpSearchProcOnce(conn, item, po, color, size, style, config, warehouse, company, onlyAccessory, keyword);
        }
    }

    private List<Map<String, Object>> execErpSearchProcOnce(
            Connection conn,
            String item,
            String po,
            String color,
            String size,
            String style,
            String config,
            String warehouse,
            String company,
            boolean onlyAccessory,
            String keyword) throws SQLException {

        String sql = "EXEC dbo.InlineAccWHGetDataItem_New " +
                "@pItem = ?, @pPO = ?, @pColor = ?, @pSize = ?, @pStyle = ?, @pConfig = ?, " +
                "@pSite = ?, @pWarehouse = ?, @pOnlyAccessory = ?, @pKeyword = ?";

        List<Map<String, Object>> list = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setQueryTimeout(45);
            ps.setString(1, item.isEmpty() ? null : item);
            ps.setString(2, po.isEmpty() ? null : po);
            ps.setString(3, color.isEmpty() ? null : color);
            ps.setString(4, size.isEmpty() ? null : size);
            ps.setString(5, style.isEmpty() ? null : style);
            ps.setString(6, config.isEmpty() ? null : config);
            ps.setString(7, company);
            ps.setString(8, warehouse.isEmpty() ? null : warehouse);
            ps.setBoolean(9, onlyAccessory);
            ps.setString(10, (keyword == null || keyword.isEmpty()) ? null : keyword);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("ItemNumber", trimOrEmpty(rs.getString("ItemNumber"), 200));
                    row.put("Configuaration", rs.getString("Configuaration"));
                    row.put("Size", rs.getString("Size"));
                    row.put("Color", rs.getString("Color"));
                    row.put("Style", rs.getString("Style"));
                    row.put("BatchNumber", rs.getString("BatchNumber"));
                    row.put("Warehouse", rs.getString("Warehouse"));
                    row.put("Site", rs.getString("Site"));
                    row.put("PhysicalInventory", toDecimal(rs.getBigDecimal("PhysicalInventory")));
                    row.put("ReservedPhysical", toDecimal(rs.getBigDecimal("ReservedPhysical")));
                    row.put("AvailablePhysical", toDecimal(rs.getBigDecimal("AvailablePhysical")));
                    row.put("SearchName", rs.getString("SearchName"));
                    row.put("ItemGroup", rs.getString("ItemGroup"));
                    row.put("Unit", rs.getString("Unit"));
                    row.put("Company", company);
                    list.add(row);
                }
            }
        }
        return list;
    }

    private static class BarcodeAgg {
        int labelCount = 0;
        BigDecimal locatedQty = BigDecimal.ZERO;
        BigDecimal unlocatedLabelQty = BigDecimal.ZERO;
        Map<String, BigDecimal> qtyByLoc = new LinkedHashMap<>();
        Map<String, Integer> cntByLoc = new LinkedHashMap<>();
    }

    private void enrichWithShelfLocations(Connection conn, List<Map<String, Object>> erpRows) throws SQLException {
        Set<String> itemNumbers = new LinkedHashSet<>();
        for (Map<String, Object> r : erpRows) {
            String it = (String) r.get("ItemNumber");
            if (it != null && !it.isBlank()) itemNumbers.add(it.trim());
        }
        if (itemNumbers.isEmpty()) return;

        List<String> allItems = new ArrayList<>(itemNumbers);
        List<Map<String, Object>> bcRows = new ArrayList<>();
        int chunkSize = 100;

        for (int start = 0; start < allItems.size(); start += chunkSize) {
            List<String> chunk = allItems.subList(start, Math.min(start + chunkSize, allItems.size()));
            StringBuilder placeholders = new StringBuilder();
            for (int i = 0; i < chunk.size(); i++) {
                if (i > 0) placeholders.append(",");
                placeholders.append("?");
            }
            String sql = "SELECT ItemNumber, BatchNumber, Color, Size, Style, Configuaration, Warehouse, Site, LocationCode, AvailablePhysical " +
                    "FROM dbo.InlineAccWHBarCode WITH (NOLOCK) " +
                    "WHERE AvailablePhysical > 0 AND ItemNumber IN (" + placeholders + ")";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                for (int i = 0; i < chunk.size(); i++) {
                    ps.setString(i + 1, chunk.get(i));
                }
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Map<String, Object> b = new HashMap<>();
                        b.put("ItemNumber", trimOrEmpty(rs.getString("ItemNumber"), 200).toUpperCase(Locale.ROOT));
                        b.put("BatchNumber", normDim(rs.getString("BatchNumber")));
                        b.put("Color", normDim(rs.getString("Color")));
                        b.put("Size", normDim(rs.getString("Size")));
                        b.put("Style", normDim(rs.getString("Style")));
                        b.put("Configuaration", normDim(rs.getString("Configuaration")));
                        b.put("Warehouse", trimOrEmpty(rs.getString("Warehouse"), 50).toUpperCase(Locale.ROOT));
                        b.put("Factory", deriveFactory(rs.getString("Warehouse"), rs.getString("Site")));
                        b.put("EffectiveLoc", resolveEffectiveLocation(rs.getString("Site"), rs.getString("LocationCode")));
                        b.put("AvailQty", toDecimal(rs.getBigDecimal("AvailablePhysical")));
                        bcRows.add(b);
                    }
                }
            }
        }

        // Index barcode rows by (ItemNumber|BatchNumber|Color|Size)
        Map<String, List<Map<String, Object>>> bcByKey = new HashMap<>();
        for (Map<String, Object> b : bcRows) {
            String key = b.get("ItemNumber") + "|" + b.get("BatchNumber") + "|" + b.get("Color") + "|" + b.get("Size");
            bcByKey.computeIfAbsent(key, k -> new ArrayList<>()).add(b);
        }

        // Count how many ERP rows share the same (ItemNumber|BatchNumber|Color|Size) across different warehouses or styles
        Map<String, Set<String>> erpFactoriesByKey = new HashMap<>();
        Map<String, Set<String>> erpStylesByKey = new HashMap<>();
        for (Map<String, Object> erp : erpRows) {
            String key = trimOrEmpty((String) erp.get("ItemNumber"), 200).toUpperCase(Locale.ROOT) + "|"
                    + normDim((String) erp.get("BatchNumber")) + "|"
                    + normDim((String) erp.get("Color")) + "|"
                    + normDim((String) erp.get("Size"));
            String fac = deriveFactory((String) erp.get("Warehouse"), "");
            erpFactoriesByKey.computeIfAbsent(key, k -> new HashSet<>()).add(fac);
            erpStylesByKey.computeIfAbsent(key, k -> new HashSet<>()).add(normDim((String) erp.get("Style")));
        }

        for (Map<String, Object> erp : erpRows) {
            String key = trimOrEmpty((String) erp.get("ItemNumber"), 200).toUpperCase(Locale.ROOT) + "|"
                    + normDim((String) erp.get("BatchNumber")) + "|"
                    + normDim((String) erp.get("Color")) + "|"
                    + normDim((String) erp.get("Size"));
            String erpStyle = normDim((String) erp.get("Style"));
            String erpConfig = normDim((String) erp.get("Configuaration"));
            String erpWh = trimOrEmpty((String) erp.get("Warehouse"), 50).toUpperCase(Locale.ROOT);
            String erpFac = deriveFactory(erpWh, "");
            boolean multiFac = erpFactoriesByKey.getOrDefault(key, Collections.emptySet()).size() > 1;
            boolean multiStyle = erpStylesByKey.getOrDefault(key, Collections.emptySet()).size() > 1;

            BarcodeAgg agg = new BarcodeAgg();
            List<Map<String, Object>> candidates = bcByKey.getOrDefault(key, Collections.emptyList());
            for (Map<String, Object> b : candidates) {
                String bStyle = (String) b.get("Style");
                String bConfig = (String) b.get("Configuaration");
                if (!bStyle.isEmpty() || multiStyle) {
                    if (!bStyle.equals(erpStyle)) continue;
                }
                if (!bConfig.isEmpty() && !erpConfig.isEmpty() && !bConfig.equals(erpConfig)) {
                    continue;
                }

                String bWh = (String) b.get("Warehouse");
                String bFac = (String) b.get("Factory");
                if (!bWh.isEmpty() && bWh.equals(erpWh)) {
                    // Exact warehouse match
                } else if (multiFac && !bFac.isEmpty() && !"A1A".equals(bFac) && !bFac.equals(erpFac)) {
                    continue;
                }

                BigDecimal q = (BigDecimal) b.get("AvailQty");
                String loc = (String) b.get("EffectiveLoc");
                agg.labelCount++;
                if (loc != null && !loc.isEmpty()) {
                    agg.locatedQty = agg.locatedQty.add(q);
                    agg.qtyByLoc.merge(loc, q, BigDecimal::add);
                    agg.cntByLoc.merge(loc, 1, Integer::sum);
                } else {
                    agg.unlocatedLabelQty = agg.unlocatedLabelQty.add(q);
                }
            }

            List<Map<String, Object>> locList = new ArrayList<>();
            StringBuilder locSummary = new StringBuilder();
            for (Map.Entry<String, BigDecimal> entry : agg.qtyByLoc.entrySet()) {
                String loc = entry.getKey();
                BigDecimal q = entry.getValue().stripTrailingZeros();
                String qStr = q.scale() < 0 ? q.setScale(0).toPlainString() : q.toPlainString();
                if (locSummary.length() > 0) locSummary.append(", ");
                locSummary.append(loc).append(" (").append(qStr).append(")");

                Map<String, Object> lm = new LinkedHashMap<>();
                lm.put("location", loc);
                lm.put("qty", entry.getValue());
                lm.put("count", agg.cntByLoc.getOrDefault(loc, 1));
                locList.add(lm);
            }

            erp.put("LabelCount", agg.labelCount);
            erp.put("LocatedQty", agg.locatedQty);
            erp.put("UnlocatedLabelQty", agg.unlocatedLabelQty);
            erp.put("Locations", locSummary.toString());
            erp.put("LocationList", locList);
        }
    }

    /**
     * Instant lookup of a single 2D QR / BarCode for Putaway and Issue screens.
     */
    public Map<String, Object> getByBarCode(String rawBarCode) {
        String code = extractCleanBarCode(rawBarCode);
        if (code.isEmpty()) {
            throw new IllegalArgumentException("Mã QR không được để trống.");
        }

        String sql = "SELECT TOP 1 RecNo, BarCode, ItemNumber, SearchName, Configuaration, Size, Color, Style, " +
                "Site, Warehouse, LocationCode, BatchNumber, SerialNumber, PhysicalInventory, AvailablePhysical, " +
                "ProductIdentification, ItemGroup, CreatedBy, SysCreateDate " +
                "FROM dbo.InlineAccWHBarCode WITH (NOLOCK) " +
                "WHERE BarCode = ? " +
                "ORDER BY AvailablePhysical DESC, RecNo DESC";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, code);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new ResourceNotFoundException("Không tìm thấy mã QR [" + code + "] trong hệ thống Kho Phụ Liệu.");
                }
                return mapPackageRow(rs);
            }
        } catch (SQLException e) {
            logger.error("Error looking up barcode {}: {}", code, e.getMessage(), e);
            throw new RuntimeException("Lỗi tra cứu mã QR: " + e.getMessage(), e);
        }
    }

    private Map<String, Object> mapPackageRow(ResultSet rs) throws SQLException {
        String site = rs.getString("Site");
        String locCode = rs.getString("LocationCode");
        String warehouse = rs.getString("Warehouse");
        String effectiveLoc = resolveEffectiveLocation(site, locCode);
        String factory = deriveFactory(warehouse, site);

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("recNo", rs.getInt("RecNo"));
        m.put("barCode", trimOrEmpty(rs.getString("BarCode"), 40));
        m.put("itemNumber", trimOrEmpty(rs.getString("ItemNumber"), 200));
        m.put("searchName", rs.getString("SearchName"));
        m.put("configuration", rs.getString("Configuaration"));
        m.put("size", rs.getString("Size"));
        m.put("color", rs.getString("Color"));
        m.put("style", rs.getString("Style"));
        m.put("batchNumber", rs.getString("BatchNumber"));
        m.put("warehouse", warehouse);
        m.put("factory", factory);
        m.put("site", site);
        m.put("locationCode", effectiveLoc);
        m.put("isLocated", !effectiveLoc.isEmpty());
        m.put("physicalInventory", toDecimal(rs.getBigDecimal("PhysicalInventory")));
        m.put("availablePhysical", toDecimal(rs.getBigDecimal("AvailablePhysical")));
        m.put("unit", rs.getString("ProductIdentification"));
        m.put("itemGroup", rs.getString("ItemGroup"));
        m.put("createdBy", rs.getString("CreatedBy"));
        Timestamp ts = rs.getTimestamp("SysCreateDate");
        m.put("createdDate", ts != null ? ts.toInstant().toString() : null);
        return m;
    }

    /**
     * Shelf Inventory & Package Lookup (Tab 3: Tồn Kệ & Vị Trí + Reprint Modal + FIFO Pick Helper).
     */
    public Map<String, Object> getPackages(
            String keyword,
            String location,
            String barCode,
            String item,
            String po,
            String color,
            String size,
            String style,
            String config,
            String warehouse,
            String factory,
            String status,
            boolean exactMatch,
            boolean includeEmpty,
            String sort,
            int limit) {

        int safeLimit = Math.max(1, Math.min(limit <= 0 ? 300 : limit, 1000));
        String cleanKeyword = trimOrEmpty(keyword, 500);
        String cleanLoc = trimOrEmpty(location, 500);
        String cleanCode = exactMatch ? extractCleanBarCode(barCode) : trimOrEmpty(barCode, 500);
        String cleanItem = trimOrEmpty(item, 1000);
        String cleanPo = trimOrEmpty(po, 1000);
        String cleanColor = trimOrEmpty(color, 500);
        String cleanSize = trimOrEmpty(size, 500);
        String cleanStyle = trimOrEmpty(style, 500);
        String cleanConfig = trimOrEmpty(config, 500);
        String cleanWh = trimOrEmpty(warehouse, 500);
        String cleanFac = trimOrEmpty(factory, 20);
        String cleanStatus = trimOrEmpty(status, 20).toUpperCase(Locale.ROOT);

        StringBuilder where = new StringBuilder(" WHERE 1=1 ");
        List<Object> params = new ArrayList<>();

        if (!includeEmpty) {
            where.append(" AND AvailablePhysical > 0 ");
        }
        if (!cleanKeyword.isEmpty()) {
            appendMultiLikeClause(
                    where,
                    params,
                    cleanKeyword,
                    "BarCode", "ItemNumber", "SearchName", "BatchNumber", "Color", "Size", "Warehouse", "Site", "LocationCode"
            );
        }
        if (!cleanCode.isEmpty()) {
            if (exactMatch) {
                where.append(" AND BarCode = ? ");
                params.add(cleanCode);
            } else {
                List<String> codeTokens = splitFilterTokens(cleanCode);
                if (!codeTokens.isEmpty()) {
                    where.append(" AND (");
                    for (int i = 0; i < codeTokens.size(); i++) {
                        if (i > 0) where.append(" OR ");
                        where.append("BarCode LIKE ?");
                        params.add("%" + extractCleanBarCode(codeTokens.get(i)) + "%");
                    }
                    where.append(") ");
                }
            }
        }
        if (!cleanItem.isEmpty()) {
            if (exactMatch) {
                where.append(" AND ItemNumber = ? ");
                params.add(cleanItem);
            } else {
                appendMultiLikeClause(where, params, cleanItem, "ItemNumber");
            }
        }
        if (!cleanPo.isEmpty()) {
            if (exactMatch) {
                where.append(" AND ISNULL(BatchNumber, '') = ? ");
                params.add(cleanPo);
            } else {
                appendMultiLikeClause(where, params, cleanPo, "BatchNumber");
            }
        }
        if (!cleanColor.isEmpty()) {
            if (exactMatch) {
                where.append(" AND (ISNULL(Color, '') = ? OR (? = 'NO' AND ISNULL(Color, '') = '')) ");
                params.add(cleanColor);
                params.add(cleanColor);
            } else {
                appendMultiLikeClause(where, params, cleanColor, "Color");
            }
        }
        if (!cleanSize.isEmpty()) {
            if (exactMatch) {
                where.append(" AND (ISNULL(Size, '') = ? OR (? = 'NO' AND ISNULL(Size, '') = '')) ");
                params.add(cleanSize);
                params.add(cleanSize);
            } else {
                appendMultiLikeClause(where, params, cleanSize, "Size");
            }
        }
        if (!cleanStyle.isEmpty()) {
            if (exactMatch) {
                where.append(" AND (ISNULL(Style, '') = ? OR (? = 'NO' AND ISNULL(Style, '') = '')) ");
                params.add(cleanStyle);
                params.add(cleanStyle);
            } else {
                appendMultiLikeClause(where, params, cleanStyle, "Style");
            }
        }
        if (!cleanConfig.isEmpty()) {
            if (exactMatch) {
                where.append(" AND (ISNULL(Configuaration, '') = ? OR (? = 'NO' AND ISNULL(Configuaration, '') = '')) ");
                params.add(cleanConfig);
                params.add(cleanConfig);
            } else {
                appendMultiLikeClause(where, params, cleanConfig, "Configuaration");
            }
        }
        if (!cleanWh.isEmpty()) {
            appendMultiLikeClause(where, params, cleanWh, "Warehouse");
        }
        if (!cleanFac.isEmpty() && !"ALL".equalsIgnoreCase(cleanFac)) {
            where.append(" AND (Warehouse LIKE ? OR Site = ?) ");
            params.add("%" + cleanFac + "%");
            params.add(cleanFac);
        }
        if (!cleanLoc.isEmpty()) {
            List<String> locTokens = splitFilterTokens(cleanLoc);
            if (!locTokens.isEmpty()) {
                where.append(" AND (");
                for (int i = 0; i < locTokens.size(); i++) {
                    if (i > 0) where.append(" OR ");
                    where.append("((ISNULL(Site, '') NOT IN ('', 'F1', 'F2', 'F3', 'F4', 'F5', 'A1A', 'TAN', 'TANS', 'TRAXGROUP', 'RD') AND Site LIKE ?) " +
                            "OR (ISNULL(LocationCode, '') <> '' AND LocationCode LIKE ?))");
                    String locPat = "%" + locTokens.get(i) + "%";
                    params.add(locPat);
                    params.add(locPat);
                }
                where.append(") ");
            }
        }
        if ("LOCATED".equals(cleanStatus)) {
            where.append(" AND (ISNULL(Site, '') NOT IN ('', 'F1', 'F2', 'F3', 'F4', 'F5', 'A1A', 'TAN', 'TANS', 'TRAXGROUP', 'RD') " +
                    "OR ISNULL(LocationCode, '') NOT IN ('', 'F1', 'F2', 'F3', 'F4', 'F5', 'A1A', 'TAN', 'TANS', 'TRAXGROUP', 'RD')) ");
        } else if ("UNLOCATED".equals(cleanStatus)) {
            where.append(" AND ISNULL(Site, '') IN ('', 'F1', 'F2', 'F3', 'F4', 'F5', 'A1A', 'TAN', 'TANS', 'TRAXGROUP', 'RD') " +
                    "AND ISNULL(LocationCode, '') IN ('', 'F1', 'F2', 'F3', 'F4', 'F5', 'A1A', 'TAN', 'TANS', 'TRAXGROUP', 'RD') ");
        }

        String orderClause = "FIFO".equalsIgnoreCase(sort)
                ? " ORDER BY CASE WHEN ISNULL(Site, '') NOT IN ('', 'F1', 'F2', 'F3', 'F4', 'F5', 'A1A', 'TAN', 'TANS', 'TRAXGROUP', 'RD') THEN 0 ELSE 1 END, SysCreateDate ASC, RecNo ASC "
                : " ORDER BY RecNo DESC ";

        String sql = "SELECT TOP " + safeLimit + " RecNo, BarCode, ItemNumber, SearchName, Configuaration, Size, Color, Style, " +
                "Site, Warehouse, LocationCode, BatchNumber, SerialNumber, PhysicalInventory, AvailablePhysical, " +
                "ProductIdentification, ItemGroup, CreatedBy, SysCreateDate " +
                "FROM dbo.InlineAccWHBarCode WITH (NOLOCK) " + where + orderClause;

        List<Map<String, Object>> items = new ArrayList<>();
        BigDecimal totalAvail = BigDecimal.ZERO;
        int locatedCount = 0;
        int unlocatedCount = 0;
        Set<String> distinctLocs = new HashSet<>();
        Set<String> distinctItems = new HashSet<>();

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < params.size(); i++) {
                ps.setObject(i + 1, params.get(i));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = mapPackageRow(rs);
                    items.add(row);
                    BigDecimal q = (BigDecimal) row.get("availablePhysical");
                    totalAvail = totalAvail.add(q);
                    String loc = (String) row.get("locationCode");
                    if (loc != null && !loc.isEmpty()) {
                        locatedCount++;
                        distinctLocs.add(loc.toUpperCase(Locale.ROOT));
                    } else {
                        unlocatedCount++;
                    }
                    String it = (String) row.get("itemNumber");
                    if (it != null && !it.isEmpty()) distinctItems.add(it.toUpperCase(Locale.ROOT));
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching packages: {}", e.getMessage(), e);
            throw new RuntimeException("Lỗi truy vấn danh sách kiện/tồn kệ: " + e.getMessage(), e);
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalPackages", items.size());
        summary.put("totalAvailableQty", totalAvail);
        summary.put("locatedPackages", locatedCount);
        summary.put("unlocatedPackages", unlocatedCount);
        summary.put("distinctLocations", distinctLocs.size());
        summary.put("distinctItems", distinctItems.size());

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("items", items);
        res.put("summary", summary);
        return res;
    }

    private static class ActivePkgRow {
        int recNo;
        String barCode;
        String site;
        String locationCode;
        String effectiveLoc;
        BigDecimal physicalInventory;
        BigDecimal availablePhysical;
    }

    private List<ActivePkgRow> findMatchingActivePackages(
            Connection conn,
            String itemNumber,
            String batchNumber,
            String color,
            String size,
            String style,
            String configuration,
            String warehouse,
            String actorFactory,
            boolean forUpdate) throws SQLException {

        String lockHint = forUpdate ? "WITH (UPDLOCK, ROWLOCK)" : "WITH (NOLOCK)";
        String sql = "SELECT RecNo, BarCode, BatchNumber, Color, Size, Style, Configuaration, Warehouse, Site, LocationCode, PhysicalInventory, AvailablePhysical " +
                "FROM dbo.InlineAccWHBarCode " + lockHint + " " +
                "WHERE AvailablePhysical > 0 AND ItemNumber = ? ORDER BY SysCreateDate ASC, RecNo ASC";

        String targetBatch = normDim(batchNumber);
        String targetColor = normDim(color);
        String targetSize = normDim(size);
        String targetStyle = normDim(style);
        String targetConfig = normDim(configuration);
        String targetWh = trimOrEmpty(warehouse, 50).toUpperCase(Locale.ROOT);
        String targetFac = deriveFactory(warehouse, actorFactory);

        List<ActivePkgRow> matches = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, itemNumber);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    if (!normDim(rs.getString("BatchNumber")).equals(targetBatch)) continue;
                    if (!normDim(rs.getString("Color")).equals(targetColor)) continue;
                    if (!normDim(rs.getString("Size")).equals(targetSize)) continue;

                    String rowStyle = normDim(rs.getString("Style"));
                    if (!targetStyle.isEmpty() || !rowStyle.isEmpty()) {
                        if (!rowStyle.equals(targetStyle)) continue;
                    }
                    String rowConfig = normDim(rs.getString("Configuaration"));
                    if (!targetConfig.isEmpty() && !rowConfig.isEmpty() && !rowConfig.equals(targetConfig)) {
                        continue;
                    }

                    String rowWh = trimOrEmpty(rs.getString("Warehouse"), 50).toUpperCase(Locale.ROOT);
                    String rowFac = deriveFactory(rowWh, rs.getString("Site"));
                    if (!targetWh.isEmpty() && !rowWh.isEmpty()) {
                        if (!rowWh.equals(targetWh)) continue;
                    } else if (!"A1A".equals(targetFac) && !"A1A".equals(rowFac) && !rowFac.equals(targetFac)) {
                        continue;
                    }

                    ActivePkgRow p = new ActivePkgRow();
                    p.recNo = rs.getInt("RecNo");
                    p.barCode = trimOrEmpty(rs.getString("BarCode"), 40);
                    p.site = rs.getString("Site");
                    p.locationCode = rs.getString("LocationCode");
                    p.effectiveLoc = resolveEffectiveLocation(p.site, p.locationCode);
                    p.physicalInventory = toDecimal(rs.getBigDecimal("PhysicalInventory"));
                    p.availablePhysical = toDecimal(rs.getBigDecimal("AvailablePhysical"));
                    matches.add(p);
                }
            }
        }
        return matches;
    }

    /**
     * Create 1 or N split 2D QR package labels atomically, with optional immediate shelf location assignment
     * and ERP PhysicalInventory over-labeling guard.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> createPrintLabels(Map<String, Object> payload, String actorEmployee, String actorFactory) {
        String itemNumber = trimOrEmpty((String) payload.get("itemNumber"), 100);
        if (itemNumber.isEmpty()) {
            throw new IllegalArgumentException("Mã phụ liệu (itemNumber) không được để trống.");
        }

        String searchName = trimToNull((String) payload.get("searchName"), 50);
        String configuration = trimToNull((String) payload.get("configuration"), 15);
        String size = trimToNull((String) payload.get("size"), 50);
        String color = trimToNull((String) payload.get("color"), 50);
        String style = trimToNull((String) payload.get("style"), 50);
        String warehouse = trimToNull((String) payload.get("warehouse"), 20);
        String batchNumber = trimToNull((String) payload.get("batchNumber"), 30);
        String itemGroup = trimToNull((String) payload.get("itemGroup"), 10);
        String unit = trimToNull((String) payload.get("unit"), 50);
        String rawLoc = trimOrEmpty((String) payload.get("locationCode"), 50);
        String cleanLoc = rawLoc.isEmpty() ? null : validateShelfLocationOrThrow(rawLoc);

        BigDecimal erpPhysicalQty = toDecimal(payload.get("erpPhysicalQty"));
        boolean allowExceedErp = Boolean.TRUE.equals(payload.get("allowExceedErp"));

        List<BigDecimal> quantities = new ArrayList<>();
        Object rawQtys = payload.get("quantities");
        if (rawQtys instanceof List<?> list && !list.isEmpty()) {
            for (Object qObj : list) {
                BigDecimal q = toDecimal(qObj);
                if (q.compareTo(BigDecimal.ZERO) <= 0) {
                    throw new IllegalArgumentException("Số lượng trên mỗi tem QR phải lớn hơn 0.");
                }
                quantities.add(q);
            }
        } else {
            BigDecimal singleQty = toDecimal(payload.get("quantity"));
            if (singleQty.compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalArgumentException("Số lượng tem in phải lớn hơn 0.");
            }
            quantities.add(singleQty);
        }

        if (quantities.size() > 200) {
            throw new IllegalArgumentException("Tối đa tách 200 tem QR trong một lần in.");
        }

        BigDecimal requestedTotal = BigDecimal.ZERO;
        for (BigDecimal q : quantities) {
            requestedTotal = requestedTotal.add(q);
        }

        String derivedFactory = deriveFactory(warehouse, actorFactory);
        String siteToStore = cleanLoc != null ? cleanLoc : derivedFactory;
        String createdBy = trimOrEmpty(actorEmployee, 20);
        if (createdBy.isEmpty()) createdBy = "WEB";

        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                if (!allowExceedErp && erpPhysicalQty.compareTo(BigDecimal.ZERO) > 0) {
                    List<ActivePkgRow> existingPkgs = findMatchingActivePackages(
                            conn, itemNumber, batchNumber, color, size, style, configuration, warehouse, actorFactory, true);
                    BigDecimal existingTotal = BigDecimal.ZERO;
                    for (ActivePkgRow p : existingPkgs) {
                        existingTotal = existingTotal.add(p.availablePhysical);
                    }
                    if (existingTotal.add(requestedTotal).compareTo(erpPhysicalQty.add(new BigDecimal("0.01"))) > 0) {
                        BigDecimal remaining = erpPhysicalQty.subtract(existingTotal).max(BigDecimal.ZERO);
                        String unitSuffix = unit != null ? " " + unit : "";
                        throw new IllegalArgumentException(
                                "Lô [" + itemNumber + "] (PO: " + (batchNumber != null ? batchNumber : "—") + ") đã định danh QR "
                                        + fmtQty(existingTotal) + " / " + fmtQty(erpPhysicalQty) + unitSuffix
                                        + " (Còn chưa tạo QR: " + fmtQty(remaining) + unitSuffix
                                        + "). Không thể tạo thêm " + fmtQty(requestedTotal) + unitSuffix + " vượt tồn thực tế ERP!"
                        );
                    }
                }

                List<String> barCodes = generateUniqueBarCodes(conn, quantities.size(), createdBy);
                String insertSql = "INSERT INTO dbo.InlineAccWHBarCode (" +
                        "ItemNumber, SearchName, Configuaration, Size, Color, Style, Site, Warehouse, " +
                        "BatchNumber, SerialNumber, PhysicalInventory, AvailablePhysical, ProductIdentification, " +
                        "BarCode, CreatedBy, SysCreateDate, ItemGroup, LocationCode" +
                        ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, ?, ?, ?, ?, ?, GETDATE(), ?, ?)";

                List<Map<String, Object>> createdLabels = new ArrayList<>(quantities.size());

                try (PreparedStatement ps = conn.prepareStatement(insertSql)) {
                    for (int i = 0; i < quantities.size(); i++) {
                        BigDecimal qty = quantities.get(i);
                        String code = barCodes.get(i);

                        ps.setString(1, itemNumber);
                        ps.setString(2, searchName);
                        ps.setString(3, configuration);
                        ps.setString(4, size);
                        ps.setString(5, color);
                        ps.setString(6, style);
                        ps.setString(7, siteToStore);
                        ps.setString(8, warehouse);
                        ps.setString(9, batchNumber);
                        ps.setBigDecimal(10, qty);
                        ps.setBigDecimal(11, qty);
                        ps.setString(12, unit);
                        ps.setString(13, code);
                        ps.setString(14, createdBy);
                        ps.setString(15, itemGroup);
                        ps.setString(16, cleanLoc);
                        ps.addBatch();

                        Map<String, Object> lbl = new LinkedHashMap<>();
                        lbl.put("barCode", code);
                        lbl.put("quantity", qty);
                        lbl.put("locationCode", cleanLoc != null ? cleanLoc : "");
                        createdLabels.add(lbl);
                    }
                    ps.executeBatch();
                }

                if (cleanLoc != null) {
                    insertLocationHistoryBatch(conn, createdLabels, batchNumber, itemNumber, color, size, cleanLoc, null, createdBy, derivedFactory);
                }

                conn.commit();

                Map<String, Object> res = new LinkedHashMap<>();
                res.put("barCode", barCodes.get(0));
                res.put("count", createdLabels.size());
                res.put("labels", createdLabels);
                return res;
            } catch (Exception ex) {
                conn.rollback();
                throw ex;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            logger.error("Error creating print labels: {}", e.getMessage(), e);
            throw new RuntimeException("Lỗi tạo mã QR phụ liệu: " + e.getMessage(), e);
        }
    }

    private void insertLocationHistoryBatch(
            Connection conn,
            List<Map<String, Object>> labels,
            String batchNumber,
            String itemNumber,
            String color,
            String size,
            String newLocation,
            String prevLocation,
            String createdBy,
            String factory) throws SQLException {

        String hisSql = "INSERT INTO dbo.InlineAccWHLocHis " +
                "(BatchNumber, ItemNumber, Color, Size, Qty, Location, Comment, CreatedBy, SysCreateDate, Factory, ID) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, GETDATE(), ?, ?)";

        try (PreparedStatement ps = conn.prepareStatement(hisSql)) {
            for (Map<String, Object> lbl : labels) {
                BigDecimal q = toDecimal(lbl.get("quantity"));
                String code = (String) lbl.get("barCode");
                ps.setString(1, trimToNull(batchNumber, 50));
                ps.setString(2, trimToNull(itemNumber, 250));
                ps.setString(3, trimToNull(color, 50));
                ps.setString(4, trimToNull(size, 30));
                ps.setDouble(5, q.doubleValue());
                ps.setString(6, trimToNull(newLocation, 250));
                ps.setString(7, trimToNull(prevLocation, 20));
                ps.setString(8, trimToNull(createdBy, 20));
                ps.setString(9, trimToNull(factory, 10));
                ps.setString(10, trimToNull(code, 300));
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    /**
     * Scan Putaway / Shelf Transfer for 1 or multiple QR codes.
     * Synchronizes BOTH InlineAccWHBarCode.Site and InlineAccWHBarCode.LocationCode + logs InlineAccWHLocHis.
     * Skips redundant history writes if package is already at the exact same shelf.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> putawayByBarCodes(Map<String, Object> payload, String actorEmployee, String actorFactory) {
        String rawLocation = trimOrEmpty((String) payload.get("locationCode"), 50);
        String cleanLocation = validateShelfLocationOrThrow(rawLocation);

        List<String> targetCodes = new ArrayList<>();
        Object listObj = payload.get("barCodes");
        if (listObj instanceof List<?> list && !list.isEmpty()) {
            for (Object c : list) {
                String clean = extractCleanBarCode(c == null ? "" : c.toString());
                if (!clean.isEmpty() && !targetCodes.contains(clean)) {
                    targetCodes.add(clean);
                }
            }
        } else {
            String single = extractCleanBarCode((String) payload.get("barCode"));
            if (!single.isEmpty()) targetCodes.add(single);
        }

        if (targetCodes.isEmpty()) {
            throw new IllegalArgumentException("Vui lòng quét ít nhất 1 mã QR phụ liệu.");
        }

        String createdBy = trimOrEmpty(actorEmployee, 20);
        if (createdBy.isEmpty()) createdBy = "WEB";

        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                List<Map<String, Object>> updatedItems = new ArrayList<>(targetCodes.size());
                int movedCount = 0;
                int skippedSameCount = 0;

                String selectSql = "SELECT TOP 1 RecNo, BarCode, ItemNumber, SearchName, Configuaration, Size, Color, Style, " +
                        "Site, Warehouse, LocationCode, BatchNumber, PhysicalInventory, AvailablePhysical, ProductIdentification, ItemGroup " +
                        "FROM dbo.InlineAccWHBarCode WITH (UPDLOCK, ROWLOCK) " +
                        "WHERE BarCode = ? ORDER BY AvailablePhysical DESC, RecNo DESC";
                String updateSql = "UPDATE dbo.InlineAccWHBarCode SET Site = ?, LocationCode = ? WHERE RecNo = ?";
                String hisSql = "INSERT INTO dbo.InlineAccWHLocHis " +
                        "(BatchNumber, ItemNumber, Color, Size, Qty, Location, Comment, CreatedBy, SysCreateDate, Factory, ID) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, GETDATE(), ?, ?)";

                try (PreparedStatement selPs = conn.prepareStatement(selectSql);
                     PreparedStatement updPs = conn.prepareStatement(updateSql);
                     PreparedStatement hisPs = conn.prepareStatement(hisSql)) {

                    for (String code : targetCodes) {
                        selPs.setString(1, code);
                        try (ResultSet rs = selPs.executeQuery()) {
                            if (!rs.next()) {
                                throw new ResourceNotFoundException("Không tìm thấy mã QR [" + code + "] trong hệ thống Kho Phụ Liệu.");
                            }
                            int recNo = rs.getInt("RecNo");
                            String curSite = trimOrEmpty(rs.getString("Site"), 50);
                            String curLocCol = trimOrEmpty(rs.getString("LocationCode"), 50);
                            String prevLoc = resolveEffectiveLocation(curSite, curLocCol);
                            String itemNumber = trimOrEmpty(rs.getString("ItemNumber"), 200);
                            String searchName = rs.getString("SearchName");
                            String batchNumber = rs.getString("BatchNumber");
                            String color = rs.getString("Color");
                            String size = rs.getString("Size");
                            String style = rs.getString("Style");
                            String config = rs.getString("Configuaration");
                            String warehouse = rs.getString("Warehouse");
                            String unit = rs.getString("ProductIdentification");
                            BigDecimal avail = toDecimal(rs.getBigDecimal("AvailablePhysical"));
                            String fac = deriveFactory(warehouse, actorFactory);

                            boolean alreadySyncedSame = prevLoc.equalsIgnoreCase(cleanLocation)
                                    && curSite.equalsIgnoreCase(cleanLocation)
                                    && curLocCol.equalsIgnoreCase(cleanLocation);

                            if (!alreadySyncedSame) {
                                updPs.setString(1, cleanLocation);
                                updPs.setString(2, cleanLocation);
                                updPs.setInt(3, recNo);
                                updPs.addBatch();

                                if (!prevLoc.equalsIgnoreCase(cleanLocation)) {
                                    hisPs.setString(1, trimToNull(batchNumber, 50));
                                    hisPs.setString(2, trimToNull(itemNumber, 250));
                                    hisPs.setString(3, trimToNull(color, 50));
                                    hisPs.setString(4, trimToNull(size, 30));
                                    hisPs.setDouble(5, avail.doubleValue());
                                    hisPs.setString(6, trimToNull(cleanLocation, 250));
                                    hisPs.setString(7, trimToNull(prevLoc, 20));
                                    hisPs.setString(8, trimToNull(createdBy, 20));
                                    hisPs.setString(9, trimToNull(fac, 10));
                                    hisPs.setString(10, trimToNull(code, 300));
                                    hisPs.addBatch();
                                }
                                movedCount++;
                            } else {
                                skippedSameCount++;
                            }

                            Map<String, Object> itemMap = new LinkedHashMap<>();
                            itemMap.put("recNo", recNo);
                            itemMap.put("barCode", code);
                            itemMap.put("itemNumber", itemNumber);
                            itemMap.put("searchName", searchName);
                            itemMap.put("batchNumber", batchNumber);
                            itemMap.put("color", color);
                            itemMap.put("size", size);
                            itemMap.put("style", style);
                            itemMap.put("configuration", config);
                            itemMap.put("warehouse", warehouse);
                            itemMap.put("unit", unit);
                            itemMap.put("availablePhysical", avail);
                            itemMap.put("previousLocation", prevLoc);
                            itemMap.put("locationCode", cleanLocation);
                            itemMap.put("alreadyAtLocation", prevLoc.equalsIgnoreCase(cleanLocation));
                            updatedItems.add(itemMap);
                        }
                    }

                    if (movedCount > 0) {
                        updPs.executeBatch();
                        hisPs.executeBatch();
                    }
                }

                conn.commit();

                Map<String, Object> res = new LinkedHashMap<>();
                res.put("success", true);
                res.put("locationCode", cleanLocation);
                res.put("count", updatedItems.size());
                res.put("movedCount", movedCount);
                res.put("skippedSameCount", skippedSameCount);
                res.put("items", updatedItems);
                res.put("item", updatedItems.get(0));
                return res;
            } catch (Exception ex) {
                conn.rollback();
                throw ex;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            logger.error("Error in putawayByBarCodes: {}", e.getMessage(), e);
            throw new RuntimeException("Lỗi cập nhật vị trí kệ: " + e.getMessage(), e);
        }
    }

    /**
     * Smart Idempotent Direct Putaway for a single ERP line:
     * - Moves any existing active QR packages of this batch to cleanLoc (zero duplicate inflation!).
     * - Mints a new QR package ONLY for the remaining unlabeled ERP quantity (if > 0).
     */
    private Map<String, Object> putawayErpLineInternal(
            Connection conn,
            Map<String, Object> item,
            String cleanLoc,
            String createdBy,
            String actorFactory) throws SQLException {

        String itemNumber = trimOrEmpty((String) item.get("itemNumber"), 100);
        if (itemNumber.isEmpty()) {
            throw new IllegalArgumentException("Mã phụ liệu (itemNumber) không được để trống.");
        }
        String searchName = trimToNull((String) item.get("searchName"), 50);
        String configuration = trimToNull((String) item.get("configuration"), 15);
        String size = trimToNull((String) item.get("size"), 50);
        String color = trimToNull((String) item.get("color"), 50);
        String style = trimToNull((String) item.get("style"), 50);
        String warehouse = trimToNull((String) item.get("warehouse"), 20);
        String batchNumber = trimToNull((String) item.get("batchNumber"), 30);
        String itemGroup = trimToNull((String) item.get("itemGroup"), 10);
        String unit = trimToNull((String) item.get("unit"), 50);
        BigDecimal erpQty = toDecimal(item.get("quantity"));
        if (erpQty.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Số lượng tồn của mã [" + itemNumber + "] phải lớn hơn 0.");
        }
        String fac = deriveFactory(warehouse, actorFactory);

        List<ActivePkgRow> existingPkgs = findMatchingActivePackages(
                conn, itemNumber, batchNumber, color, size, style, configuration, warehouse, actorFactory, true);

        String mode = trimOrEmpty((String) item.get("mode"), 20).toUpperCase(Locale.ROOT);
        String targetBarCode = extractCleanBarCode((String) item.get("targetBarCode"));
        BigDecimal requestedAssignQty = toDecimal(item.get("assignQty"));

        BigDecimal existingTotal = BigDecimal.ZERO;
        for (ActivePkgRow pkg : existingPkgs) {
            existingTotal = existingTotal.add(pkg.availablePhysical);
        }

        int movedCount = 0;
        int alreadyAtShelfCount = 0;
        int createdCount = 0;
        List<Map<String, Object>> resultLabels = new ArrayList<>();

        // If user selected a specific existing shelf allocation (or is splitting from the single existing shelf allocation)
        ActivePkgRow specificTarget = null;
        if (!targetBarCode.isEmpty()) {
            for (ActivePkgRow pkg : existingPkgs) {
                if (pkg.barCode.equalsIgnoreCase(targetBarCode)) {
                    specificTarget = pkg;
                    break;
                }
            }
            if (specificTarget == null) {
                throw new IllegalArgumentException("Không tìm thấy phần tồn trên kệ cần chuyển [" + targetBarCode + "].");
            }
        } else if (existingPkgs.size() == 1
                && erpQty.subtract(existingTotal).compareTo(new BigDecimal("0.009")) <= 0
                && requestedAssignQty.compareTo(BigDecimal.ZERO) > 0
                && requestedAssignQty.compareTo(existingPkgs.get(0).availablePhysical.subtract(new BigDecimal("0.009"))) < 0) {
            specificTarget = existingPkgs.get(0);
        }

        if (specificTarget != null) {
            boolean sameShelf = specificTarget.effectiveLoc.equalsIgnoreCase(cleanLoc)
                    && cleanLoc.equalsIgnoreCase(trimOrEmpty(specificTarget.site, 50))
                    && cleanLoc.equalsIgnoreCase(trimOrEmpty(specificTarget.locationCode, 50));

            if (sameShelf) {
                alreadyAtShelfCount = 1;
                Map<String, Object> lbl = new LinkedHashMap<>();
                lbl.put("barCode", specificTarget.barCode);
                lbl.put("itemNumber", itemNumber);
                lbl.put("batchNumber", batchNumber);
                lbl.put("quantity", specificTarget.availablePhysical);
                lbl.put("locationCode", cleanLoc);
                lbl.put("action", "UNCHANGED");
                resultLabels.add(lbl);
            } else if (requestedAssignQty.compareTo(BigDecimal.ZERO) > 0
                    && requestedAssignQty.compareTo(specificTarget.availablePhysical.subtract(new BigDecimal("0.009"))) < 0) {
                // Split partial quantity from specificTarget onto cleanLoc
                BigDecimal remainOnOld = specificTarget.availablePhysical.subtract(requestedAssignQty);
                BigDecimal newInitOnOld = specificTarget.physicalInventory.compareTo(requestedAssignQty) > 0
                        ? specificTarget.physicalInventory.subtract(requestedAssignQty)
                        : remainOnOld;
                try (PreparedStatement decPs = conn.prepareStatement(
                        "UPDATE dbo.InlineAccWHBarCode SET PhysicalInventory = ?, AvailablePhysical = ? WHERE RecNo = ?")) {
                    decPs.setBigDecimal(1, newInitOnOld);
                    decPs.setBigDecimal(2, remainOnOld);
                    decPs.setInt(3, specificTarget.recNo);
                    decPs.executeUpdate();
                }

                String newCode = generateUniqueBarCodes(conn, 1, createdBy).get(0);
                String insertSql = "INSERT INTO dbo.InlineAccWHBarCode (" +
                        "ItemNumber, SearchName, Configuaration, Size, Color, Style, Site, Warehouse, " +
                        "BatchNumber, SerialNumber, PhysicalInventory, AvailablePhysical, ProductIdentification, " +
                        "BarCode, CreatedBy, SysCreateDate, ItemGroup, LocationCode" +
                        ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, ?, ?, ?, ?, ?, GETDATE(), ?, ?)";
                try (PreparedStatement insPs = conn.prepareStatement(insertSql)) {
                    insPs.setString(1, itemNumber);
                    insPs.setString(2, searchName);
                    insPs.setString(3, configuration);
                    insPs.setString(4, size);
                    insPs.setString(5, color);
                    insPs.setString(6, style);
                    insPs.setString(7, cleanLoc);
                    insPs.setString(8, warehouse);
                    insPs.setString(9, batchNumber);
                    insPs.setBigDecimal(10, requestedAssignQty);
                    insPs.setBigDecimal(11, requestedAssignQty);
                    insPs.setString(12, unit);
                    insPs.setString(13, newCode);
                    insPs.setString(14, createdBy);
                    insPs.setString(15, itemGroup);
                    insPs.setString(16, cleanLoc);
                    insPs.executeUpdate();
                }

                Map<String, Object> newLbl = new LinkedHashMap<>();
                newLbl.put("barCode", newCode);
                newLbl.put("itemNumber", itemNumber);
                newLbl.put("batchNumber", batchNumber);
                newLbl.put("quantity", requestedAssignQty);
                newLbl.put("locationCode", cleanLoc);
                newLbl.put("action", "CREATED");
                resultLabels.add(newLbl);

                insertLocationHistoryBatch(
                        conn, List.of(newLbl), batchNumber, itemNumber, color, size, cleanLoc, specificTarget.effectiveLoc, createdBy, fac);
                movedCount = 1;
                createdCount = 1;
            } else {
                // Check if another active package of this same ERP line ALREADY sits on cleanLoc -> if so, merge them!
                List<ActivePkgRow> sameDestPkgs = new ArrayList<>();
                for (ActivePkgRow pkg : existingPkgs) {
                    if (pkg.recNo != specificTarget.recNo && pkg.effectiveLoc.equalsIgnoreCase(cleanLoc)) {
                        sameDestPkgs.add(pkg);
                    }
                }

                if (!sameDestPkgs.isEmpty()) {
                    List<ActivePkgRow> toMerge = new ArrayList<>(sameDestPkgs);
                    toMerge.add(specificTarget);
                    BigDecimal mergedQty = BigDecimal.ZERO;
                    for (ActivePkgRow p : toMerge) {
                        mergedQty = mergedQty.add(p.availablePhysical);
                    }

                    String newCode = generateUniqueBarCodes(conn, 1, createdBy).get(0);
                    try (PreparedStatement deactPs = conn.prepareStatement(
                            "UPDATE dbo.InlineAccWHBarCode SET AvailablePhysical = 0, Site = 'MERGED', LocationCode = 'MERGED' WHERE RecNo = ?");
                         PreparedStatement hisPs = conn.prepareStatement(
                                 "INSERT INTO dbo.InlineAccWHLocHis (BatchNumber, ItemNumber, Color, Size, Qty, Location, Comment, CreatedBy, SysCreateDate, Factory, ID) " +
                                         "VALUES (?, ?, ?, ?, ?, ?, ?, ?, GETDATE(), ?, ?)")) {
                        for (ActivePkgRow p : toMerge) {
                            deactPs.setInt(1, p.recNo);
                            deactPs.addBatch();

                            hisPs.setString(1, trimToNull(batchNumber, 50));
                            hisPs.setString(2, trimToNull(itemNumber, 250));
                            hisPs.setString(3, trimToNull(color, 50));
                            hisPs.setString(4, trimToNull(size, 30));
                            hisPs.setDouble(5, p.availablePhysical.doubleValue());
                            hisPs.setString(6, trimToNull("MERGED->" + newCode, 250));
                            hisPs.setString(7, trimToNull(p.effectiveLoc, 20));
                            hisPs.setString(8, trimToNull(createdBy, 20));
                            hisPs.setString(9, trimToNull(fac, 10));
                            hisPs.setString(10, trimToNull(p.barCode, 300));
                            hisPs.addBatch();
                        }
                        deactPs.executeBatch();
                        hisPs.executeBatch();
                    }

                    String insertSql = "INSERT INTO dbo.InlineAccWHBarCode (" +
                            "ItemNumber, SearchName, Configuaration, Size, Color, Style, Site, Warehouse, " +
                            "BatchNumber, SerialNumber, PhysicalInventory, AvailablePhysical, ProductIdentification, " +
                            "BarCode, CreatedBy, SysCreateDate, ItemGroup, LocationCode" +
                            ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, ?, ?, ?, ?, ?, GETDATE(), ?, ?)";
                    try (PreparedStatement insPs = conn.prepareStatement(insertSql)) {
                        insPs.setString(1, itemNumber);
                        insPs.setString(2, searchName);
                        insPs.setString(3, configuration);
                        insPs.setString(4, size);
                        insPs.setString(5, color);
                        insPs.setString(6, style);
                        insPs.setString(7, cleanLoc);
                        insPs.setString(8, warehouse);
                        insPs.setString(9, batchNumber);
                        insPs.setBigDecimal(10, mergedQty);
                        insPs.setBigDecimal(11, mergedQty);
                        insPs.setString(12, unit);
                        insPs.setString(13, newCode);
                        insPs.setString(14, createdBy);
                        insPs.setString(15, itemGroup);
                        insPs.setString(16, cleanLoc);
                        insPs.executeUpdate();
                    }

                    Map<String, Object> newLbl = new LinkedHashMap<>();
                    newLbl.put("barCode", newCode);
                    newLbl.put("itemNumber", itemNumber);
                    newLbl.put("batchNumber", batchNumber);
                    newLbl.put("quantity", mergedQty);
                    newLbl.put("locationCode", cleanLoc);
                    newLbl.put("action", "MERGED");
                    resultLabels.add(newLbl);

                    insertLocationHistoryBatch(conn, List.of(newLbl), batchNumber, itemNumber, color, size, cleanLoc, "MERGED", createdBy, fac);
                    movedCount = toMerge.size();
                    createdCount = 1;
                } else {
                    // Move the entire specificTarget package to cleanLoc
                    try (PreparedStatement updPs = conn.prepareStatement(
                            "UPDATE dbo.InlineAccWHBarCode SET Site = ?, LocationCode = ? WHERE RecNo = ?");
                         PreparedStatement hisPs = conn.prepareStatement(
                                 "INSERT INTO dbo.InlineAccWHLocHis (BatchNumber, ItemNumber, Color, Size, Qty, Location, Comment, CreatedBy, SysCreateDate, Factory, ID) " +
                                         "VALUES (?, ?, ?, ?, ?, ?, ?, ?, GETDATE(), ?, ?)")) {
                        updPs.setString(1, cleanLoc);
                        updPs.setString(2, cleanLoc);
                        updPs.setInt(3, specificTarget.recNo);
                        updPs.executeUpdate();

                        hisPs.setString(1, trimToNull(batchNumber, 50));
                        hisPs.setString(2, trimToNull(itemNumber, 250));
                        hisPs.setString(3, trimToNull(color, 50));
                        hisPs.setString(4, trimToNull(size, 30));
                        hisPs.setDouble(5, specificTarget.availablePhysical.doubleValue());
                        hisPs.setString(6, trimToNull(cleanLoc, 250));
                        hisPs.setString(7, trimToNull(specificTarget.effectiveLoc, 20));
                        hisPs.setString(8, trimToNull(createdBy, 20));
                        hisPs.setString(9, trimToNull(fac, 10));
                        hisPs.setString(10, trimToNull(specificTarget.barCode, 300));
                        hisPs.executeUpdate();
                    }
                    movedCount = 1;

                    Map<String, Object> lbl = new LinkedHashMap<>();
                    lbl.put("barCode", specificTarget.barCode);
                    lbl.put("itemNumber", itemNumber);
                    lbl.put("batchNumber", batchNumber);
                    lbl.put("quantity", specificTarget.availablePhysical);
                    lbl.put("locationCode", cleanLoc);
                    lbl.put("action", "MOVED");
                    resultLabels.add(lbl);
                }
            }

            Map<String, Object> out = new LinkedHashMap<>();
            out.put("barCode", resultLabels.isEmpty() ? "" : resultLabels.get(0).get("barCode"));
            out.put("count", resultLabels.size());
            out.put("createdCount", createdCount);
            out.put("movedCount", movedCount);
            out.put("alreadyAtShelfCount", alreadyAtShelfCount);
            out.put("locationCode", cleanLoc);
            out.put("labels", resultLabels);
            return out;
        }

        // Partial/Add-to-Shelf mode: user wants to assign a specific quantity (e.g. 40 out of 100) to cleanLoc without moving existing shelves
        boolean isPartialAddMode = "ADD_QTY".equals(mode)
                || (requestedAssignQty.compareTo(BigDecimal.ZERO) > 0
                && requestedAssignQty.compareTo(erpQty.subtract(new BigDecimal("0.009"))) < 0
                && !"MOVE_ALL".equals(mode));

        if (isPartialAddMode) {
            BigDecimal maxRemain = erpQty.subtract(existingTotal).max(BigDecimal.ZERO);
            if (requestedAssignQty.compareTo(maxRemain.add(new BigDecimal("0.01"))) > 0) {
                throw new IllegalArgumentException(
                        "Số lượng gán kệ (" + fmtQty(requestedAssignQty) + ") vượt quá phần tồn chưa gán kệ (" + fmtQty(maxRemain) + "). " +
                                "Nếu muốn chuyển toàn bộ lô sang kệ mới, hãy chọn chế độ Chuyển toàn bộ."
                );
            }
            BigDecimal qtyToCreate = requestedAssignQty.min(maxRemain);
            if (qtyToCreate.compareTo(new BigDecimal("0.009")) > 0) {
                String newCode = generateUniqueBarCodes(conn, 1, createdBy).get(0);
                String insertSql = "INSERT INTO dbo.InlineAccWHBarCode (" +
                        "ItemNumber, SearchName, Configuaration, Size, Color, Style, Site, Warehouse, " +
                        "BatchNumber, SerialNumber, PhysicalInventory, AvailablePhysical, ProductIdentification, " +
                        "BarCode, CreatedBy, SysCreateDate, ItemGroup, LocationCode" +
                        ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, ?, ?, ?, ?, ?, GETDATE(), ?, ?)";
                try (PreparedStatement insPs = conn.prepareStatement(insertSql)) {
                    insPs.setString(1, itemNumber);
                    insPs.setString(2, searchName);
                    insPs.setString(3, configuration);
                    insPs.setString(4, size);
                    insPs.setString(5, color);
                    insPs.setString(6, style);
                    insPs.setString(7, cleanLoc);
                    insPs.setString(8, warehouse);
                    insPs.setString(9, batchNumber);
                    insPs.setBigDecimal(10, qtyToCreate);
                    insPs.setBigDecimal(11, qtyToCreate);
                    insPs.setString(12, unit);
                    insPs.setString(13, newCode);
                    insPs.setString(14, createdBy);
                    insPs.setString(15, itemGroup);
                    insPs.setString(16, cleanLoc);
                    insPs.executeUpdate();
                }

                Map<String, Object> newLbl = new LinkedHashMap<>();
                newLbl.put("barCode", newCode);
                newLbl.put("itemNumber", itemNumber);
                newLbl.put("batchNumber", batchNumber);
                newLbl.put("quantity", qtyToCreate);
                newLbl.put("locationCode", cleanLoc);
                newLbl.put("action", "CREATED");
                resultLabels.add(newLbl);

                insertLocationHistoryBatch(conn, List.of(newLbl), batchNumber, itemNumber, color, size, cleanLoc, null, createdBy, fac);
                createdCount = 1;
            }
        } else {
            BigDecimal unlabeledRemain = erpQty.subtract(existingTotal).max(BigDecimal.ZERO);
            boolean needConsolidateMerge = existingPkgs.size() > 1
                    || (existingPkgs.size() == 1 && unlabeledRemain.compareTo(new BigDecimal("0.009")) > 0);

            if (needConsolidateMerge) {
                // Consolidate/merge all partial codes (e.g. 3pcs + 2pcs -> 5pcs):
                // 1. Unactive old partial codes (AvailablePhysical = 0, LocationCode = 'MERGED')
                // 2. Create 1 new merged code with total quantity (existingTotal + unlabeledRemain) at cleanLoc
                BigDecimal mergedTotalQty = existingTotal.add(unlabeledRemain);
                String newCode = generateUniqueBarCodes(conn, 1, createdBy).get(0);

                try (PreparedStatement deactPs = conn.prepareStatement(
                        "UPDATE dbo.InlineAccWHBarCode SET AvailablePhysical = 0, Site = 'MERGED', LocationCode = 'MERGED' WHERE RecNo = ?");
                     PreparedStatement hisPs = conn.prepareStatement(
                             "INSERT INTO dbo.InlineAccWHLocHis (BatchNumber, ItemNumber, Color, Size, Qty, Location, Comment, CreatedBy, SysCreateDate, Factory, ID) " +
                                     "VALUES (?, ?, ?, ?, ?, ?, ?, ?, GETDATE(), ?, ?)")) {
                    for (ActivePkgRow pkg : existingPkgs) {
                        deactPs.setInt(1, pkg.recNo);
                        deactPs.addBatch();

                        hisPs.setString(1, trimToNull(batchNumber, 50));
                        hisPs.setString(2, trimToNull(itemNumber, 250));
                        hisPs.setString(3, trimToNull(color, 50));
                        hisPs.setString(4, trimToNull(size, 30));
                        hisPs.setDouble(5, pkg.availablePhysical.doubleValue());
                        hisPs.setString(6, trimToNull("MERGED->" + newCode, 250));
                        hisPs.setString(7, trimToNull(pkg.effectiveLoc, 20));
                        hisPs.setString(8, trimToNull(createdBy, 20));
                        hisPs.setString(9, trimToNull(fac, 10));
                        hisPs.setString(10, trimToNull(pkg.barCode, 300));
                        hisPs.addBatch();
                    }
                    deactPs.executeBatch();
                    hisPs.executeBatch();
                }

                String insertSql = "INSERT INTO dbo.InlineAccWHBarCode (" +
                        "ItemNumber, SearchName, Configuaration, Size, Color, Style, Site, Warehouse, " +
                        "BatchNumber, SerialNumber, PhysicalInventory, AvailablePhysical, ProductIdentification, " +
                        "BarCode, CreatedBy, SysCreateDate, ItemGroup, LocationCode" +
                        ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, ?, ?, ?, ?, ?, GETDATE(), ?, ?)";
                try (PreparedStatement insPs = conn.prepareStatement(insertSql)) {
                    insPs.setString(1, itemNumber);
                    insPs.setString(2, searchName);
                    insPs.setString(3, configuration);
                    insPs.setString(4, size);
                    insPs.setString(5, color);
                    insPs.setString(6, style);
                    insPs.setString(7, cleanLoc);
                    insPs.setString(8, warehouse);
                    insPs.setString(9, batchNumber);
                    insPs.setBigDecimal(10, mergedTotalQty);
                    insPs.setBigDecimal(11, mergedTotalQty);
                    insPs.setString(12, unit);
                    insPs.setString(13, newCode);
                    insPs.setString(14, createdBy);
                    insPs.setString(15, itemGroup);
                    insPs.setString(16, cleanLoc);
                    insPs.executeUpdate();
                }

                Map<String, Object> newLbl = new LinkedHashMap<>();
                newLbl.put("barCode", newCode);
                newLbl.put("itemNumber", itemNumber);
                newLbl.put("batchNumber", batchNumber);
                newLbl.put("quantity", mergedTotalQty);
                newLbl.put("locationCode", cleanLoc);
                newLbl.put("action", "MERGED");
                resultLabels.add(newLbl);

                insertLocationHistoryBatch(conn, List.of(newLbl), batchNumber, itemNumber, color, size, cleanLoc, "MERGED", createdBy, fac);
                movedCount = existingPkgs.size();
                createdCount = 1;
            } else if (!existingPkgs.isEmpty()) {
                // Single existing package with 0 unlabeled remainder -> simply move that 1 package to cleanLoc
                ActivePkgRow pkg = existingPkgs.get(0);
                boolean sameShelf = pkg.effectiveLoc.equalsIgnoreCase(cleanLoc)
                        && cleanLoc.equalsIgnoreCase(trimOrEmpty(pkg.site, 50))
                        && cleanLoc.equalsIgnoreCase(trimOrEmpty(pkg.locationCode, 50));

                if (!sameShelf) {
                    try (PreparedStatement updPs = conn.prepareStatement(
                            "UPDATE dbo.InlineAccWHBarCode SET Site = ?, LocationCode = ? WHERE RecNo = ?");
                         PreparedStatement hisPs = conn.prepareStatement(
                                 "INSERT INTO dbo.InlineAccWHLocHis (BatchNumber, ItemNumber, Color, Size, Qty, Location, Comment, CreatedBy, SysCreateDate, Factory, ID) " +
                                         "VALUES (?, ?, ?, ?, ?, ?, ?, ?, GETDATE(), ?, ?)")) {
                        updPs.setString(1, cleanLoc);
                        updPs.setString(2, cleanLoc);
                        updPs.setInt(3, pkg.recNo);
                        updPs.executeUpdate();

                        hisPs.setString(1, trimToNull(batchNumber, 50));
                        hisPs.setString(2, trimToNull(itemNumber, 250));
                        hisPs.setString(3, trimToNull(color, 50));
                        hisPs.setString(4, trimToNull(size, 30));
                        hisPs.setDouble(5, pkg.availablePhysical.doubleValue());
                        hisPs.setString(6, trimToNull(cleanLoc, 250));
                        hisPs.setString(7, trimToNull(pkg.effectiveLoc, 20));
                        hisPs.setString(8, trimToNull(createdBy, 20));
                        hisPs.setString(9, trimToNull(fac, 10));
                        hisPs.setString(10, trimToNull(pkg.barCode, 300));
                        hisPs.executeUpdate();
                    }
                    movedCount = 1;
                } else {
                    alreadyAtShelfCount = 1;
                }

                Map<String, Object> lbl = new LinkedHashMap<>();
                lbl.put("barCode", pkg.barCode);
                lbl.put("itemNumber", itemNumber);
                lbl.put("batchNumber", batchNumber);
                lbl.put("quantity", pkg.availablePhysical);
                lbl.put("locationCode", cleanLoc);
                lbl.put("action", sameShelf ? "UNCHANGED" : "MOVED");
                resultLabels.add(lbl);
            } else if (unlabeledRemain.compareTo(new BigDecimal("0.009")) > 0) {
                String newCode = generateUniqueBarCodes(conn, 1, createdBy).get(0);
                String insertSql = "INSERT INTO dbo.InlineAccWHBarCode (" +
                        "ItemNumber, SearchName, Configuaration, Size, Color, Style, Site, Warehouse, " +
                        "BatchNumber, SerialNumber, PhysicalInventory, AvailablePhysical, ProductIdentification, " +
                        "BarCode, CreatedBy, SysCreateDate, ItemGroup, LocationCode" +
                        ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, ?, ?, ?, ?, ?, GETDATE(), ?, ?)";
                try (PreparedStatement insPs = conn.prepareStatement(insertSql)) {
                    insPs.setString(1, itemNumber);
                    insPs.setString(2, searchName);
                    insPs.setString(3, configuration);
                    insPs.setString(4, size);
                    insPs.setString(5, color);
                    insPs.setString(6, style);
                    insPs.setString(7, cleanLoc);
                    insPs.setString(8, warehouse);
                    insPs.setString(9, batchNumber);
                    insPs.setBigDecimal(10, unlabeledRemain);
                    insPs.setBigDecimal(11, unlabeledRemain);
                    insPs.setString(12, unit);
                    insPs.setString(13, newCode);
                    insPs.setString(14, createdBy);
                    insPs.setString(15, itemGroup);
                    insPs.setString(16, cleanLoc);
                    insPs.executeUpdate();
                }

                Map<String, Object> newLbl = new LinkedHashMap<>();
                newLbl.put("barCode", newCode);
                newLbl.put("itemNumber", itemNumber);
                newLbl.put("batchNumber", batchNumber);
                newLbl.put("quantity", unlabeledRemain);
                newLbl.put("locationCode", cleanLoc);
                newLbl.put("action", "CREATED");
                resultLabels.add(newLbl);

                insertLocationHistoryBatch(conn, List.of(newLbl), batchNumber, itemNumber, color, size, cleanLoc, null, createdBy, fac);
                createdCount = 1;
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("barCode", resultLabels.isEmpty() ? "" : resultLabels.get(0).get("barCode"));
        out.put("count", resultLabels.size());
        out.put("createdCount", createdCount);
        out.put("movedCount", movedCount);
        out.put("alreadyAtShelfCount", alreadyAtShelfCount);
        out.put("locationCode", cleanLoc);
        out.put("labels", resultLabels);
        return out;
    }

    /**
     * Clear shelf location directly for an ERP line (without requiring QR codes).
     * Unissued shelf records are cleanly removed so the ERP line returns to Unlocated status;
     * partially issued records have their shelf cleared to factory floor.
     */
    public Map<String, Object> unassignManualByErpLine(Map<String, Object> payload, String actorEmployee, String actorFactory) {
        String itemNumber = trimOrEmpty((String) payload.get("itemNumber"), 100);
        if (itemNumber.isEmpty()) {
            throw new IllegalArgumentException("Mã phụ liệu (itemNumber) không được để trống.");
        }
        String configuration = trimToNull((String) payload.get("configuration"), 15);
        String size = trimToNull((String) payload.get("size"), 50);
        String color = trimToNull((String) payload.get("color"), 50);
        String style = trimToNull((String) payload.get("style"), 50);
        String warehouse = trimToNull((String) payload.get("warehouse"), 20);
        String batchNumber = trimToNull((String) payload.get("batchNumber"), 30);
        String targetBarCode = extractCleanBarCode((String) payload.get("targetBarCode"));
        String createdBy = trimOrEmpty(actorEmployee, 20);
        if (createdBy.isEmpty()) createdBy = "WEB";
        String fac = deriveFactory(warehouse, actorFactory);

        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                List<ActivePkgRow> existingPkgs = findMatchingActivePackages(
                        conn, itemNumber, batchNumber, color, size, style, configuration, warehouse, actorFactory, true);
                if (!targetBarCode.isEmpty()) {
                    existingPkgs.removeIf(p -> !p.barCode.equalsIgnoreCase(targetBarCode));
                }

                int clearedCount = 0;
                if (!existingPkgs.isEmpty()) {
                    String delSql = "DELETE FROM dbo.InlineAccWHBarCode WHERE RecNo = ?";
                    String updSql = "UPDATE dbo.InlineAccWHBarCode SET Site = ?, LocationCode = NULL WHERE RecNo = ?";
                    String hisSql = "INSERT INTO dbo.InlineAccWHLocHis " +
                            "(BatchNumber, ItemNumber, Color, Size, Qty, Location, Comment, CreatedBy, SysCreateDate, Factory, ID) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, GETDATE(), ?, ?)";

                    try (PreparedStatement delPs = conn.prepareStatement(delSql);
                         PreparedStatement updPs = conn.prepareStatement(updSql);
                         PreparedStatement hisPs = conn.prepareStatement(hisSql)) {
                        for (ActivePkgRow pkg : existingPkgs) {
                            boolean isUnissued = pkg.physicalInventory.compareTo(BigDecimal.ZERO) <= 0
                                    || pkg.availablePhysical.compareTo(pkg.physicalInventory.subtract(new BigDecimal("0.01"))) >= 0;
                            if (isUnissued) {
                                delPs.setInt(1, pkg.recNo);
                                delPs.addBatch();
                            } else {
                                updPs.setString(1, fac);
                                updPs.setInt(2, pkg.recNo);
                                updPs.addBatch();
                            }
                            if (!pkg.effectiveLoc.isEmpty()) {
                                hisPs.setString(1, trimToNull(batchNumber, 50));
                                hisPs.setString(2, trimToNull(itemNumber, 250));
                                hisPs.setString(3, trimToNull(color, 50));
                                hisPs.setString(4, trimToNull(size, 30));
                                hisPs.setDouble(5, pkg.availablePhysical.doubleValue());
                                hisPs.setString(6, "UNLOCATED");
                                hisPs.setString(7, trimToNull(pkg.effectiveLoc, 20));
                                hisPs.setString(8, trimToNull(createdBy, 20));
                                hisPs.setString(9, trimToNull(fac, 10));
                                hisPs.setString(10, trimToNull(pkg.barCode, 300));
                                hisPs.addBatch();
                            }
                            clearedCount++;
                        }
                        delPs.executeBatch();
                        updPs.executeBatch();
                        hisPs.executeBatch();
                    }
                }
                conn.commit();

                Map<String, Object> res = new LinkedHashMap<>();
                res.put("success", true);
                res.put("clearedCount", clearedCount);
                return res;
            } catch (Exception ex) {
                conn.rollback();
                throw ex;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            logger.error("Error in unassignManualByErpLine: {}", e.getMessage(), e);
            throw new RuntimeException("Lỗi gỡ vị trí kệ: " + e.getMessage(), e);
        }
    }

    /**
     * Direct Manual Putaway (single item from ERP Search screen).
     */
    public Map<String, Object> putawayManual(Map<String, Object> payload, String actorEmployee, String actorFactory) {
        String rawLocation = trimOrEmpty((String) payload.get("locationCode"), 50);
        String cleanLoc = validateShelfLocationOrThrow(rawLocation);
        String createdBy = trimOrEmpty(actorEmployee, 20);
        if (createdBy.isEmpty()) createdBy = "WEB";

        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                Map<String, Object> res = putawayErpLineInternal(conn, payload, cleanLoc, createdBy, actorFactory);
                conn.commit();
                return res;
            } catch (Exception ex) {
                conn.rollback();
                throw ex;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            logger.error("Error in putawayManual: {}", e.getMessage(), e);
            throw new RuntimeException("Lỗi cất kệ trực tiếp: " + e.getMessage(), e);
        }
    }

    /**
     * Bulk Direct Manual Putaway (multiple ERP lines assigned to 1 shelf location, idempotent & inflation-safe).
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> putawayManualBulk(Map<String, Object> payload, String actorEmployee, String actorFactory) {
        String rawLocation = trimOrEmpty((String) payload.get("locationCode"), 50);
        String cleanLoc = validateShelfLocationOrThrow(rawLocation);

        Object rawItems = payload.get("items");
        if (!(rawItems instanceof List<?> itemsList) || itemsList.isEmpty()) {
            throw new IllegalArgumentException("Danh sách mặt hàng cất kệ không được để trống.");
        }
        if (itemsList.size() > 200) {
            throw new IllegalArgumentException("Tối đa cất kệ hàng loạt 200 dòng mỗi lần.");
        }

        String createdBy = trimOrEmpty(actorEmployee, 20);
        if (createdBy.isEmpty()) createdBy = "WEB";

        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                List<Map<String, Object>> allLabels = new ArrayList<>();
                int totalCreated = 0;
                int totalMoved = 0;
                int totalUnchanged = 0;

                for (Object rawObj : itemsList) {
                    Map<String, Object> item = (Map<String, Object>) rawObj;
                    Map<String, Object> lineRes = putawayErpLineInternal(conn, item, cleanLoc, createdBy, actorFactory);
                    totalCreated += ((Number) lineRes.get("createdCount")).intValue();
                    totalMoved += ((Number) lineRes.get("movedCount")).intValue();
                    totalUnchanged += ((Number) lineRes.get("alreadyAtShelfCount")).intValue();
                    List<Map<String, Object>> lineLabels = (List<Map<String, Object>>) lineRes.get("labels");
                    allLabels.addAll(lineLabels);
                }

                conn.commit();

                Map<String, Object> res = new LinkedHashMap<>();
                res.put("success", true);
                res.put("count", allLabels.size());
                res.put("createdCount", totalCreated);
                res.put("movedCount", totalMoved);
                res.put("alreadyAtShelfCount", totalUnchanged);
                res.put("locationCode", cleanLoc);
                res.put("labels", allLabels);
                return res;
            } catch (Exception ex) {
                conn.rollback();
                throw ex;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            logger.error("Error in putawayManualBulk: {}", e.getMessage(), e);
            throw new RuntimeException("Lỗi cất kệ hàng loạt: " + e.getMessage(), e);
        }
    }

    /**
     * Issue / Pick & Deduct Accessory QR packages (Phát hàng phụ liệu trừ tồn kệ).
     * Atomically locks rows, validates AvailablePhysical >= issueQty, deducts AvailablePhysical,
     * and records full audit details in dbo.InlineAccWHIssue.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> issuePackages(Map<String, Object> payload, String actorEmployee, String actorFactory) {
        String job = trimOrEmpty((String) payload.get("job"), 250);
        if (job.isEmpty()) {
            throw new IllegalArgumentException("Vui lòng nhập Mã Job (Lệnh sản xuất) khi phát hàng.");
        }
        String pono = trimToNull((String) payload.get("pono"), 20);
        String facLine = trimToNull((String) payload.get("facLine"), 10);
        String reqFactory = trimToNull((String) payload.get("factory"), 10);
        String rcvEmployee = trimToNull((String) payload.get("rcvEmployee"), 30);

        Object rawItems = payload.get("items");
        if (!(rawItems instanceof List<?> itemsList) || itemsList.isEmpty()) {
            throw new IllegalArgumentException("Danh sách kiện QR phát hàng không được để trống.");
        }

        String createdBy = trimOrEmpty(actorEmployee, 30);
        if (createdBy.isEmpty()) createdBy = "WEB";

        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                String selSql = "SELECT TOP 1 RecNo, BarCode, ItemNumber, SearchName, Configuaration, Size, Color, Style, " +
                        "Site, Warehouse, LocationCode, BatchNumber, AvailablePhysical, ProductIdentification, ItemGroup " +
                        "FROM dbo.InlineAccWHBarCode WITH (UPDLOCK, ROWLOCK) " +
                        "WHERE BarCode = ? ORDER BY AvailablePhysical DESC, RecNo DESC";
                String updSql = "UPDATE dbo.InlineAccWHBarCode SET AvailablePhysical = AvailablePhysical - ? WHERE RecNo = ?";
                String insIssueSql = "INSERT INTO dbo.InlineAccWHIssue (" +
                        "Job, PONo, FacLine, BatchNumber, ItemNumber, Size, Color, Unit, ItemGroup, " +
                        "Qty, CreatedBy, SysCreateDate, RcvEmployee, SysIssueDate, IssueBy, Factory, BarCode" +
                        ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, GETDATE(), ?, GETDATE(), ?, ?, ?)";

                List<Map<String, Object>> issuedResults = new ArrayList<>(itemsList.size());
                BigDecimal totalIssuedQty = BigDecimal.ZERO;

                try (PreparedStatement selPs = conn.prepareStatement(selSql);
                     PreparedStatement updPs = conn.prepareStatement(updSql);
                     PreparedStatement insPs = conn.prepareStatement(insIssueSql)) {

                    for (Object obj : itemsList) {
                        Map<String, Object> reqItem = (Map<String, Object>) obj;
                        String code = extractCleanBarCode((String) reqItem.get("barCode"));
                        BigDecimal issueQty = toDecimal(reqItem.get("issueQty"));
                        if (code.isEmpty()) {
                            throw new IllegalArgumentException("Mã QR kiện hàng không được để trống.");
                        }
                        if (issueQty.compareTo(BigDecimal.ZERO) <= 0) {
                            throw new IllegalArgumentException("Số lượng xuất của mã QR [" + code + "] phải lớn hơn 0.");
                        }

                        selPs.setString(1, code);
                        try (ResultSet rs = selPs.executeQuery()) {
                            if (!rs.next()) {
                                throw new ResourceNotFoundException("Không tìm thấy mã QR [" + code + "] trong kho.");
                            }
                            int recNo = rs.getInt("RecNo");
                            BigDecimal avail = toDecimal(rs.getBigDecimal("AvailablePhysical"));
                            String itemNumber = trimOrEmpty(rs.getString("ItemNumber"), 100);
                            if (avail.compareTo(issueQty) < 0) {
                                throw new IllegalArgumentException(
                                        "Mã QR [" + code + "] (" + itemNumber + ") chỉ còn tồn khả dụng "
                                                + avail.stripTrailingZeros().toPlainString()
                                                + ", không đủ để phát " + issueQty.stripTrailingZeros().toPlainString() + "!"
                                );
                            }

                            String batchNumber = rs.getString("BatchNumber");
                            String size = rs.getString("Size");
                            String color = rs.getString("Color");
                            String unit = rs.getString("ProductIdentification");
                            String itemGroup = rs.getString("ItemGroup");
                            String warehouse = rs.getString("Warehouse");
                            String shelf = resolveEffectiveLocation(rs.getString("Site"), rs.getString("LocationCode"));
                            String effectiveFac = reqFactory != null ? reqFactory : deriveFactory(warehouse, actorFactory);
                            BigDecimal remaining = avail.subtract(issueQty);

                            updPs.setBigDecimal(1, issueQty);
                            updPs.setInt(2, recNo);
                            updPs.addBatch();

                            insPs.setString(1, job);
                            insPs.setString(2, pono);
                            insPs.setString(3, facLine);
                            insPs.setString(4, trimToNull(batchNumber, 100));
                            insPs.setString(5, trimToNull(itemNumber, 100));
                            insPs.setString(6, trimToNull(size, 100));
                            insPs.setString(7, trimToNull(color, 50));
                            insPs.setString(8, trimToNull(unit, 50));
                            insPs.setString(9, trimToNull(itemGroup, 15));
                            insPs.setBigDecimal(10, issueQty);
                            insPs.setString(11, createdBy);
                            insPs.setString(12, rcvEmployee);
                            insPs.setString(13, createdBy);
                            insPs.setString(14, trimToNull(effectiveFac, 10));
                            insPs.setString(15, code);
                            insPs.addBatch();

                            totalIssuedQty = totalIssuedQty.add(issueQty);

                            Map<String, Object> out = new LinkedHashMap<>();
                            out.put("barCode", code);
                            out.put("itemNumber", itemNumber);
                            out.put("batchNumber", batchNumber);
                            out.put("locationCode", shelf);
                            out.put("issuedQty", issueQty);
                            out.put("remainingQty", remaining);
                            issuedResults.add(out);
                        }
                    }

                    updPs.executeBatch();
                    insPs.executeBatch();
                }

                conn.commit();

                Map<String, Object> res = new LinkedHashMap<>();
                res.put("success", true);
                res.put("job", job);
                res.put("facLine", facLine);
                res.put("issuedCount", issuedResults.size());
                res.put("totalIssuedQty", totalIssuedQty);
                res.put("items", issuedResults);
                return res;
            } catch (Exception ex) {
                conn.rollback();
                throw ex;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            logger.error("Error issuing accessory packages: {}", e.getMessage(), e);
            throw new RuntimeException("Lỗi phát hàng phụ liệu: " + e.getMessage(), e);
        }
    }

    /**
     * Issue History query (Tab 2 of AccessoryIssuePage).
     * Uses OUTER APPLY TOP 1 against InlineAccWHBarCode so legacy rows missing ItemNumber/BatchNumber
     * still show full item metadata without row fan-out.
     */
    public Map<String, Object> getIssueHistory(
            String keyword,
            String dateFrom,
            String dateTo,
            String job,
            String item,
            String po,
            String facLine,
            String factory,
            String barCode,
            int limit) {

        int safeLimit = Math.max(1, Math.min(limit <= 0 ? 300 : limit, 1000));
        String cleanKeyword = trimOrEmpty(keyword, 500);
        String cleanFrom = trimOrEmpty(dateFrom, 20);
        String cleanTo = trimOrEmpty(dateTo, 20);
        String cleanJob = trimOrEmpty(job, 500);
        String cleanItem = trimOrEmpty(item, 1000);
        String cleanPo = trimOrEmpty(po, 1000);
        String cleanLine = trimOrEmpty(facLine, 200);
        String cleanFac = trimOrEmpty(factory, 20);
        String cleanCode = trimOrEmpty(barCode, 500);

        StringBuilder where = new StringBuilder(" WHERE 1=1 ");
        List<Object> params = new ArrayList<>();

        if (!cleanKeyword.isEmpty()) {
            appendMultiLikeClause(
                    where,
                    params,
                    cleanKeyword,
                    "i.Job", "i.FacLine", "i.BarCode", "i.ItemNumber", "b.ItemNumber", "i.BatchNumber", "i.PONo", "b.BatchNumber", "b.LocationCode", "b.Site"
            );
        }

        if (!cleanFrom.isEmpty()) {
            where.append(" AND i.SysCreateDate >= CAST(? AS DATETIME) ");
            params.add(cleanFrom + " 00:00:00");
        }
        if (!cleanTo.isEmpty()) {
            where.append(" AND i.SysCreateDate <= CAST(? AS DATETIME) ");
            params.add(cleanTo + " 23:59:59.997");
        }
        if (!cleanJob.isEmpty()) {
            appendMultiLikeClause(where, params, cleanJob, "i.Job");
        }
        if (!cleanLine.isEmpty()) {
            appendMultiLikeClause(where, params, cleanLine, "i.FacLine");
        }
        if (!cleanFac.isEmpty() && !"ALL".equalsIgnoreCase(cleanFac)) {
            where.append(" AND i.Factory = ? ");
            params.add(cleanFac);
        }
        if (!cleanCode.isEmpty()) {
            List<String> codeTokens = splitFilterTokens(cleanCode);
            if (!codeTokens.isEmpty()) {
                where.append(" AND (");
                for (int i = 0; i < codeTokens.size(); i++) {
                    if (i > 0) where.append(" OR ");
                    where.append("i.BarCode LIKE ?");
                    params.add("%" + extractCleanBarCode(codeTokens.get(i)) + "%");
                }
                where.append(") ");
            }
        }
        if (!cleanItem.isEmpty()) {
            appendMultiLikeClause(where, params, cleanItem, "i.ItemNumber", "b.ItemNumber");
        }
        if (!cleanPo.isEmpty()) {
            appendMultiLikeClause(where, params, cleanPo, "i.BatchNumber", "i.PONo", "b.BatchNumber");
        }

        String sql = "SELECT TOP " + safeLimit + " " +
                "i.RecNo, i.BarCode, i.Job, i.PONo, i.FacLine, i.Factory, " +
                "COALESCE(NULLIF(i.ItemNumber, ''), b.ItemNumber) AS ItemNumber, " +
                "b.SearchName, " +
                "COALESCE(NULLIF(i.BatchNumber, ''), b.BatchNumber) AS BatchNumber, " +
                "COALESCE(NULLIF(i.Color, ''), b.Color) AS Color, " +
                "COALESCE(NULLIF(i.Size, ''), b.Size) AS Size, " +
                "COALESCE(NULLIF(i.Unit, ''), b.ProductIdentification) AS Unit, " +
                "COALESCE(NULLIF(i.ItemGroup, ''), b.ItemGroup) AS ItemGroup, " +
                "b.Warehouse, b.Site, b.LocationCode, b.AvailablePhysical AS RemainingOnLabel, " +
                "i.Qty, i.RcvEmployee, i.CreatedBy, i.SysCreateDate " +
                "FROM dbo.InlineAccWHIssue i WITH (NOLOCK) " +
                "OUTER APPLY (" +
                "  SELECT TOP 1 ItemNumber, SearchName, BatchNumber, Color, Size, ProductIdentification, ItemGroup, Warehouse, Site, LocationCode, AvailablePhysical " +
                "  FROM dbo.InlineAccWHBarCode bc WITH (NOLOCK) " +
                "  WHERE bc.BarCode = i.BarCode ORDER BY bc.RecNo DESC" +
                ") b " +
                where +
                " ORDER BY i.RecNo DESC";

        List<Map<String, Object>> items = new ArrayList<>();
        BigDecimal totalQty = BigDecimal.ZERO;

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int idx = 0; idx < params.size(); idx++) {
                ps.setObject(idx + 1, params.get(idx));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    BigDecimal q = toDecimal(rs.getBigDecimal("Qty"));
                    totalQty = totalQty.add(q);
                    String shelf = resolveEffectiveLocation(rs.getString("Site"), rs.getString("LocationCode"));

                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("recNo", rs.getInt("RecNo"));
                    m.put("barCode", rs.getString("BarCode"));
                    m.put("job", rs.getString("Job"));
                    m.put("pono", rs.getString("PONo"));
                    m.put("facLine", rs.getString("FacLine"));
                    m.put("factory", rs.getString("Factory"));
                    m.put("itemNumber", rs.getString("ItemNumber"));
                    m.put("searchName", rs.getString("SearchName"));
                    m.put("batchNumber", rs.getString("BatchNumber"));
                    m.put("color", rs.getString("Color"));
                    m.put("size", rs.getString("Size"));
                    m.put("unit", rs.getString("Unit"));
                    m.put("itemGroup", rs.getString("ItemGroup"));
                    m.put("warehouse", rs.getString("Warehouse"));
                    m.put("locationCode", shelf);
                    m.put("qty", q);
                    m.put("remainingQty", toDecimal(rs.getBigDecimal("RemainingOnLabel")));
                    m.put("rcvEmployee", rs.getString("RcvEmployee"));
                    m.put("createdBy", rs.getString("CreatedBy"));
                    Timestamp ts = rs.getTimestamp("SysCreateDate");
                    m.put("createdDate", ts != null ? ts.toInstant().toString() : null);
                    items.add(m);
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching issue history: {}", e.getMessage(), e);
            throw new RuntimeException("Lỗi truy vấn lịch sử phát hàng: " + e.getMessage(), e);
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("items", items);
        res.put("totalRecords", items.size());
        res.put("totalIssuedQty", totalQty);
        return res;
    }

    /**
     * Unassign / Clear Shelf Location for 1 or multiple QR codes (return packages to "Chờ lên kệ" warehouse floor).
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> unassignShelfByBarCodes(Map<String, Object> payload, String actorEmployee, String actorFactory) {
        List<String> targetCodes = new ArrayList<>();
        Object listObj = payload.get("barCodes");
        if (listObj instanceof List<?> list && !list.isEmpty()) {
            for (Object c : list) {
                String clean = extractCleanBarCode(c == null ? "" : c.toString());
                if (!clean.isEmpty() && !targetCodes.contains(clean)) {
                    targetCodes.add(clean);
                }
            }
        } else {
            String single = extractCleanBarCode((String) payload.get("barCode"));
            if (!single.isEmpty()) targetCodes.add(single);
        }

        if (targetCodes.isEmpty()) {
            throw new IllegalArgumentException("Vui lòng chọn ít nhất 1 mã QR kiện hàng để gỡ khỏi kệ.");
        }

        String createdBy = trimOrEmpty(actorEmployee, 20);
        if (createdBy.isEmpty()) createdBy = "WEB";

        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                String selSql = "SELECT TOP 1 RecNo, BarCode, ItemNumber, BatchNumber, Color, Size, Warehouse, Site, LocationCode, AvailablePhysical " +
                        "FROM dbo.InlineAccWHBarCode WITH (UPDLOCK, ROWLOCK) WHERE BarCode = ? ORDER BY AvailablePhysical DESC, RecNo DESC";
                String updSql = "UPDATE dbo.InlineAccWHBarCode SET Site = ?, LocationCode = NULL WHERE RecNo = ?";
                String hisSql = "INSERT INTO dbo.InlineAccWHLocHis " +
                        "(BatchNumber, ItemNumber, Color, Size, Qty, Location, Comment, CreatedBy, SysCreateDate, Factory, ID) " +
                        "VALUES (?, ?, ?, ?, ?, 'UNLOCATED', ?, ?, GETDATE(), ?, ?)";

                int unassignedCount = 0;
                try (PreparedStatement selPs = conn.prepareStatement(selSql);
                     PreparedStatement updPs = conn.prepareStatement(updSql);
                     PreparedStatement hisPs = conn.prepareStatement(hisSql)) {

                    for (String code : targetCodes) {
                        selPs.setString(1, code);
                        try (ResultSet rs = selPs.executeQuery()) {
                            if (!rs.next()) {
                                throw new ResourceNotFoundException("Không tìm thấy mã QR [" + code + "].");
                            }
                            int recNo = rs.getInt("RecNo");
                            String prevLoc = resolveEffectiveLocation(rs.getString("Site"), rs.getString("LocationCode"));
                            String warehouse = rs.getString("Warehouse");
                            String fac = deriveFactory(warehouse, actorFactory);
                            BigDecimal avail = toDecimal(rs.getBigDecimal("AvailablePhysical"));

                            if (!prevLoc.isEmpty()) {
                                updPs.setString(1, fac);
                                updPs.setInt(2, recNo);
                                updPs.addBatch();

                                hisPs.setString(1, trimToNull(rs.getString("BatchNumber"), 50));
                                hisPs.setString(2, trimToNull(rs.getString("ItemNumber"), 250));
                                hisPs.setString(3, trimToNull(rs.getString("Color"), 50));
                                hisPs.setString(4, trimToNull(rs.getString("Size"), 30));
                                hisPs.setDouble(5, avail.doubleValue());
                                hisPs.setString(6, trimToNull(prevLoc, 20));
                                hisPs.setString(7, trimToNull(createdBy, 20));
                                hisPs.setString(8, trimToNull(fac, 10));
                                hisPs.setString(9, trimToNull(code, 300));
                                hisPs.addBatch();
                                unassignedCount++;
                            }
                        }
                    }

                    if (unassignedCount > 0) {
                        updPs.executeBatch();
                        hisPs.executeBatch();
                    }
                }

                conn.commit();
                Map<String, Object> res = new LinkedHashMap<>();
                res.put("success", true);
                res.put("count", targetCodes.size());
                res.put("unassignedCount", unassignedCount);
                return res;
            } catch (Exception ex) {
                conn.rollback();
                throw ex;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            logger.error("Error unassigning shelf: {}", e.getMessage(), e);
            throw new RuntimeException("Lỗi gỡ vị trí kệ: " + e.getMessage(), e);
        }
    }

    /**
     * Safely void / delete a mistakenly created QR package (only allowed when NEVER issued).
     */
    public Map<String, Object> deleteMistakenBarCode(String rawBarCode, String actorEmployee, String actorFactory) {
        String code = extractCleanBarCode(rawBarCode);
        if (code.isEmpty()) {
            throw new IllegalArgumentException("Mã QR cần xóa không được để trống.");
        }

        String createdBy = trimOrEmpty(actorEmployee, 20);
        if (createdBy.isEmpty()) createdBy = "WEB";

        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                String selSql = "SELECT TOP 1 RecNo, BarCode, ItemNumber, BatchNumber, Color, Size, Warehouse, Site, LocationCode, PhysicalInventory, AvailablePhysical " +
                        "FROM dbo.InlineAccWHBarCode WITH (UPDLOCK, ROWLOCK) WHERE BarCode = ? ORDER BY RecNo DESC";
                int recNo;
                String itemNumber;
                String batchNumber;
                String color;
                String size;
                String warehouse;
                String prevLoc;
                BigDecimal phys;
                BigDecimal avail;

                try (PreparedStatement selPs = conn.prepareStatement(selSql)) {
                    selPs.setString(1, code);
                    try (ResultSet rs = selPs.executeQuery()) {
                        if (!rs.next()) {
                            throw new ResourceNotFoundException("Không tìm thấy tem QR [" + code + "] để xóa.");
                        }
                        recNo = rs.getInt("RecNo");
                        itemNumber = trimOrEmpty(rs.getString("ItemNumber"), 200);
                        batchNumber = rs.getString("BatchNumber");
                        color = rs.getString("Color");
                        size = rs.getString("Size");
                        warehouse = rs.getString("Warehouse");
                        prevLoc = resolveEffectiveLocation(rs.getString("Site"), rs.getString("LocationCode"));
                        phys = toDecimal(rs.getBigDecimal("PhysicalInventory"));
                        avail = toDecimal(rs.getBigDecimal("AvailablePhysical"));
                    }
                }

                String checkIssueSql = "SELECT COUNT(1) FROM dbo.InlineAccWHIssue WITH (NOLOCK) WHERE BarCode = ?";
                int issueCount = 0;
                try (PreparedStatement chkPs = conn.prepareStatement(checkIssueSql)) {
                    chkPs.setString(1, code);
                    try (ResultSet rs = chkPs.executeQuery()) {
                        if (rs.next()) issueCount = rs.getInt(1);
                    }
                }

                if (issueCount > 0 || (phys.compareTo(BigDecimal.ZERO) > 0 && avail.compareTo(phys.subtract(new BigDecimal("0.01"))) < 0)) {
                    throw new IllegalArgumentException(
                            "Tem QR [" + code + "] đã phát sinh giao dịch xuất kho nên KHÔNG thể xóa để bảo toàn đối soát!"
                    );
                }

                try (PreparedStatement delPs = conn.prepareStatement("DELETE FROM dbo.InlineAccWHBarCode WHERE RecNo = ?")) {
                    delPs.setInt(1, recNo);
                    delPs.executeUpdate();
                }

                String fac = deriveFactory(warehouse, actorFactory);
                String hisSql = "INSERT INTO dbo.InlineAccWHLocHis " +
                        "(BatchNumber, ItemNumber, Color, Size, Qty, Location, Comment, CreatedBy, SysCreateDate, Factory, ID) " +
                        "VALUES (?, ?, ?, ?, ?, 'VOID_DELETED', ?, ?, GETDATE(), ?, ?)";
                try (PreparedStatement hisPs = conn.prepareStatement(hisSql)) {
                    hisPs.setString(1, trimToNull(batchNumber, 50));
                    hisPs.setString(2, trimToNull(itemNumber, 250));
                    hisPs.setString(3, trimToNull(color, 50));
                    hisPs.setString(4, trimToNull(size, 30));
                    hisPs.setDouble(5, avail.doubleValue());
                    hisPs.setString(6, trimToNull(prevLoc, 20));
                    hisPs.setString(7, trimToNull(createdBy, 20));
                    hisPs.setString(8, trimToNull(fac, 10));
                    hisPs.setString(9, trimToNull(code, 300));
                    hisPs.executeUpdate();
                }

                conn.commit();

                Map<String, Object> res = new LinkedHashMap<>();
                res.put("success", true);
                res.put("barCode", code);
                res.put("itemNumber", itemNumber);
                res.put("deletedQty", avail);
                return res;
            } catch (Exception ex) {
                conn.rollback();
                throw ex;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            logger.error("Error deleting barcode {}: {}", code, e.getMessage(), e);
            throw new RuntimeException("Lỗi xóa tem QR: " + e.getMessage(), e);
        }
    }

    /**
     * Get Shelf Location Movement History for a QR package from dbo.InlineAccWHLocHis.
     */
    public List<Map<String, Object>> getLocationHistory(String rawBarCode) {
        String code = extractCleanBarCode(rawBarCode);
        if (code.isEmpty()) {
            throw new IllegalArgumentException("Mã QR không được để trống.");
        }

        String sql = "SELECT TOP 150 h.RecNo, h.ID AS BarCode, h.ItemNumber, h.BatchNumber, h.Color, h.Size, " +
                "h.Qty, h.Location, h.Comment AS PreviousLocation, h.Factory, h.CreatedBy, u.EmployeeName, h.SysCreateDate " +
                "FROM dbo.InlineAccWHLocHis h WITH (NOLOCK) " +
                "OUTER APPLY ( " +
                "    SELECT TOP 1 EmployeeName " +
                "    FROM dbo.InLineQcUserDetail ud WITH (NOLOCK) " +
                "    WHERE ud.EmployeeCode = h.CreatedBy COLLATE DATABASE_DEFAULT " +
                ") u " +
                "WHERE h.ID = ? " +
                "ORDER BY h.RecNo DESC";

        List<Map<String, Object>> list = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, code);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("recNo", rs.getInt("RecNo"));
                    row.put("barCode", rs.getString("BarCode"));
                    row.put("itemNumber", rs.getString("ItemNumber"));
                    row.put("batchNumber", rs.getString("BatchNumber"));
                    row.put("color", rs.getString("Color"));
                    row.put("size", rs.getString("Size"));
                    row.put("qty", toDecimal(rs.getObject("Qty")));
                    row.put("location", rs.getString("Location"));
                    row.put("previousLocation", rs.getString("PreviousLocation"));
                    row.put("factory", rs.getString("Factory"));
                    row.put("createdBy", rs.getString("CreatedBy"));
                    row.put("employeeName", rs.getString("EmployeeName"));
                    Timestamp ts = rs.getTimestamp("SysCreateDate");
                    row.put("createdDate", ts != null ? ts.toInstant().toString() : null);
                    list.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching location history for {}: {}", code, e.getMessage(), e);
            throw new RuntimeException("Lỗi tải lịch sử vị trí kệ: " + e.getMessage(), e);
        }
        return list;
    }

    /**
     * Send ZPL directly to a Network Zebra Printer over TCP (default Port 9100).
     */
    public Map<String, Object> printZplNetwork(Map<String, Object> payload) {
        String rawIp = trimOrEmpty((String) payload.get("printerIp"), 100);
        String zpl = payload.get("zpl") == null ? "" : payload.get("zpl").toString().trim();
        if (rawIp.isEmpty()) {
            throw new IllegalArgumentException("Vui lòng nhập địa chỉ IP máy in Zebra mạng LAN (VD: 192.168.1.50).");
        }
        if (zpl.isEmpty()) {
            throw new IllegalArgumentException("Nội dung lệnh in ZPL không được để trống.");
        }

        String host = rawIp;
        int port = 9100;
        if (host.contains(":")) {
            String[] parts = host.split(":", 2);
            host = parts[0].trim();
            try {
                port = Integer.parseInt(parts[1].trim());
            } catch (NumberFormatException ignored) {
                port = 9100;
            }
        }
        if (port < 1024 || port > 65535) {
            throw new IllegalArgumentException("Cổng máy in Zebra không hợp lệ (mặc định 9100).");
        }
        if (!host.matches("^[0-9a-zA-Z._-]+$") || host.startsWith("127.") || "localhost".equalsIgnoreCase(host) || host.startsWith("169.254.")) {
            throw new IllegalArgumentException("Địa chỉ IP máy in mạng LAN [" + host + "] không hợp lệ.");
        }

        try (java.net.Socket socket = new java.net.Socket()) {
            socket.connect(new java.net.InetSocketAddress(host, port), 4000);
            socket.setSoTimeout(5000);
            try (java.io.OutputStream out = socket.getOutputStream()) {
                out.write(zpl.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                out.flush();
            }
        } catch (java.io.IOException e) {
            throw new IllegalArgumentException("Không thể kết nối máy in Zebra tại " + host + ":" + port + " (" + e.getMessage() + ")");
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("success", true);
        res.put("printerIp", host + ":" + port);
        res.put("message", "Đã gửi lệnh in ZPL tới máy in Zebra " + host + ":" + port);
        return res;
    }

    /**
     * Live ERP Job BOM Auto-Pivot, Consumption Calculator (for N requested garments, e.g. 100 pcs)
     * & Warehouse Readiness Check (ERP On-Hand + QR Shelf Stock + Issued History).
     */
    public Map<String, Object> getJobReadiness(
            String rawJob,
            String rawSelectedJob,
            String rawCompany,
            double rawReqQty,
            String rawPoFilter,
            String rawFgColorFilter,
            boolean onlyAccessory) {

        String cleanJob = trimOrEmpty(rawJob, 200);
        String cleanSelectedJob = trimOrEmpty(rawSelectedJob, 100);
        if (cleanJob.isEmpty() && cleanSelectedJob.isEmpty()) {
            throw new IllegalArgumentException("Vui lòng nhập Mã Job (hoặc Mã SO / PO Khách hàng) cần kiểm tra định mức & độ sẵn sàng phụ liệu.");
        }

        String compUpper = trimOrEmpty(rawCompany, 20).toUpperCase(Locale.ROOT);
        String cleanCompany = ("TAN".equals(compUpper) || "TANS".equals(compUpper))
                ? "TAN"
                : ("A1A".equals(compUpper) ? "A1A" : "ALL");

        BigDecimal reqQty = BigDecimal.valueOf(Math.max(1.0, rawReqQty)).setScale(2, RoundingMode.HALF_UP);
        List<String> poTokens = splitFilterTokens(rawPoFilter);
        List<String> fgColorTokens = splitFilterTokens(rawFgColorFilter);

        List<Map<String, Object>> matchedJobs = new ArrayList<>();
        List<Map<String, Object>> rawBomLines = new ArrayList<>();
        Map<String, Set<String>> firmedPoByProdItem = new HashMap<>();
        Map<String, Set<String>> firmedPoByItem = new HashMap<>();
        List<Map<String, Object>> erpStockRows = new ArrayList<>();

        String spSql = "EXEC dbo.InlineAccWHGetJobReadiness @pJob = ?, @pSelectedJob = ?, @pCompany = ?, @pOnlyAccessory = ?";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(spSql)) {

            ps.setQueryTimeout(45);
            ps.setString(1, cleanJob.isEmpty() ? cleanSelectedJob : cleanJob);
            ps.setString(2, cleanSelectedJob.isEmpty() ? null : cleanSelectedJob);
            ps.setString(3, cleanCompany);
            ps.setBoolean(4, onlyAccessory);

            boolean hasRs = ps.execute();
            int rsIdx = 0;

            while (true) {
                if (hasRs) {
                    try (ResultSet rs = ps.getResultSet()) {
                        rsIdx++;
                        if (rsIdx == 1) {
                            while (rs.next()) {
                                Map<String, Object> jb = new LinkedHashMap<>();
                                jb.put("jobNumber", trimOrEmpty(rs.getString("JobNumber"), 100));
                                jb.put("company", trimOrEmpty(rs.getString("Company"), 20));
                                jb.put("factory", trimOrEmpty(rs.getString("Factory"), 50));
                                jb.put("fgStyle", trimOrEmpty(rs.getString("FGStyle"), 100));
                                jb.put("totalOrderQty", toDecimal(rs.getObject("TotalOrderQty")));
                                jb.put("prodCount", rs.getInt("ProdCount"));
                                Timestamp ts = rs.getTimestamp("LatestCreated");
                                jb.put("latestCreated", ts != null ? ts.toInstant().toString() : null);
                                matchedJobs.add(jb);
                            }
                        } else if (rsIdx == 2) {
                            while (rs.next()) {
                                Map<String, Object> line = new LinkedHashMap<>();
                                line.put("jobNumber", trimOrEmpty(rs.getString("JobNumber"), 100));
                                line.put("prodId", trimOrEmpty(rs.getString("PRODID"), 100));
                                line.put("customerPO", trimOrEmpty(rs.getString("CustomerPO"), 100));
                                line.put("fgStyle", trimOrEmpty(rs.getString("FGStyle"), 100));
                                line.put("fgColor", trimOrEmpty(rs.getString("FGColor"), 50));
                                line.put("fgSeason", trimOrEmpty(rs.getString("FGSeason"), 50));
                                line.put("factory", trimOrEmpty(rs.getString("Factory"), 50));
                                line.put("orderQty", toDecimal(rs.getObject("OrderQty")));
                                line.put("itemNumber", trimOrEmpty(rs.getString("ItemNumber"), 100));
                                line.put("itemGroup", trimOrEmpty(rs.getString("ItemGroup"), 50));
                                line.put("partName", trimOrEmpty(rs.getString("PartName"), 255));
                                line.put("searchName", trimOrEmpty(rs.getString("SearchName"), 255));
                                line.put("config", trimOrEmpty(rs.getString("Config"), 50));
                                line.put("color", trimOrEmpty(rs.getString("Color"), 50));
                                line.put("size", trimOrEmpty(rs.getString("Size"), 50));
                                line.put("style", trimOrEmpty(rs.getString("Style"), 50));
                                line.put("bomBatch", trimOrEmpty(rs.getString("BomBatch"), 100));
                                line.put("warehouse", trimOrEmpty(rs.getString("Warehouse"), 50));
                                line.put("bomUnit", trimOrEmpty(rs.getString("BomUnit"), 30));
                                line.put("invUnit", trimOrEmpty(rs.getString("InvUnit"), 30));
                                BigDecimal tbq = rs.getBigDecimal("TotalBomQty");
                                BigDecimal tiq = rs.getBigDecimal("TotalInvQty");
                                BigDecimal muc = rs.getBigDecimal("MaxUnitConsGar");
                                line.put("totalBomQty", tbq != null ? tbq.setScale(4, RoundingMode.HALF_UP) : BigDecimal.ZERO);
                                line.put("totalInvQty", tiq != null ? tiq.setScale(4, RoundingMode.HALF_UP) : BigDecimal.ZERO);
                                line.put("maxUnitConsGar", muc != null ? muc.setScale(6, RoundingMode.HALF_UP) : BigDecimal.ZERO);
                                line.put("rawLineCount", rs.getInt("RawLineCount"));
                                rawBomLines.add(line);
                            }
                        } else if (rsIdx == 3) {
                            while (rs.next()) {
                                String prodId = trimOrEmpty(rs.getString("PRODID"), 100).toUpperCase(Locale.ROOT);
                                String itemNum = trimOrEmpty(rs.getString("ItemNumber"), 100).toUpperCase(Locale.ROOT);
                                String purchId = trimOrEmpty(rs.getString("PurchId"), 100);
                                if (!itemNum.isEmpty() && !purchId.isEmpty()) {
                                    firmedPoByProdItem.computeIfAbsent(prodId + "|" + itemNum, k -> new LinkedHashSet<>()).add(purchId);
                                    firmedPoByItem.computeIfAbsent(itemNum, k -> new LinkedHashSet<>()).add(purchId);
                                }
                            }
                        } else if (rsIdx == 4) {
                            while (rs.next()) {
                                Map<String, Object> st = new LinkedHashMap<>();
                                st.put("itemNumber", trimOrEmpty(rs.getString("ItemNumber"), 100));
                                st.put("config", trimOrEmpty(rs.getString("Config"), 50));
                                st.put("color", trimOrEmpty(rs.getString("Color"), 50));
                                st.put("size", trimOrEmpty(rs.getString("Size"), 50));
                                st.put("style", trimOrEmpty(rs.getString("Style"), 50));
                                st.put("batchNumber", trimOrEmpty(rs.getString("BatchNumber"), 100));
                                st.put("warehouse", trimOrEmpty(rs.getString("Warehouse"), 50));
                                st.put("site", trimOrEmpty(rs.getString("Site"), 50));
                                st.put("physicalInventory", toDecimal(rs.getObject("PhysicalInventory")));
                                st.put("reservedPhysical", toDecimal(rs.getObject("ReservedPhysical")));
                                st.put("availablePhysical", toDecimal(rs.getObject("AvailablePhysical")));
                                erpStockRows.add(st);
                            }
                        }
                    }
                } else {
                    int updateCount = ps.getUpdateCount();
                    if (updateCount == -1) {
                        break;
                    }
                }
                hasRs = ps.getMoreResults();
            }

            if (matchedJobs.isEmpty() || rawBomLines.isEmpty()) {
                Map<String, Object> emptyRes = new LinkedHashMap<>();
                emptyRes.put("matchedJobs", matchedJobs);
                emptyRes.put("selectedJob", null);
                emptyRes.put("poList", Collections.emptyList());
                emptyRes.put("fgColors", Collections.emptyList());
                emptyRes.put("items", Collections.emptyList());
                emptyRes.put("rawProdBomLines", Collections.emptyList());
                emptyRes.put("summary", Map.of(
                        "totalItems", 0,
                        "rawErpLinesMerged", 0,
                        "readyCount", 0,
                        "partialCount", 0,
                        "missingCount", 0,
                        "readinessPercent", 0
                ));
                return emptyRes;
            }

            String activeJob = (String) rawBomLines.get(0).get("jobNumber");
            String activeStyle = (String) rawBomLines.get(0).get("fgStyle");
            String activeSeason = (String) rawBomLines.get(0).get("fgSeason");
            String activeFactory = (String) rawBomLines.get(0).get("factory");

            // Collect distinct ItemNumbers for QR stock and Issued history lookup in DtradeProduction
            Set<String> distinctItems = new LinkedHashSet<>();
            for (Map<String, Object> line : rawBomLines) {
                String it = (String) line.get("itemNumber");
                if (it != null && !it.isEmpty()) {
                    distinctItems.add(it);
                }
            }

            // Query QR Packages in dbo.InlineAccWHBarCode for these ItemNumbers
            Map<String, List<Map<String, Object>>> qrByItemDim = new HashMap<>();
            if (!distinctItems.isEmpty()) {
                List<String> itemList = new ArrayList<>(distinctItems);
                String placeholders = String.join(",", Collections.nCopies(itemList.size(), "?"));
                String qrSql = "SELECT b.BarCode, b.ItemNumber, b.Color, b.Size, b.Style, b.Configuaration, " +
                        "b.BatchNumber, b.Warehouse, b.Site, b.AvailablePhysical, b.PhysicalInventory, " +
                        "loc.Location AS HisLocation " +
                        "FROM dbo.InlineAccWHBarCode b WITH (NOLOCK) " +
                        "OUTER APPLY ( " +
                        "    SELECT TOP 1 h.Location " +
                        "    FROM dbo.InlineAccWHLocHis h WITH (NOLOCK) " +
                        "    WHERE h.ID = b.BarCode AND h.Location <> 'VOID_DELETED' " +
                        "    ORDER BY h.RecNo DESC " +
                        ") loc " +
                        "WHERE b.ItemNumber IN (" + placeholders + ") " +
                        "  AND ISNULL(b.AvailablePhysical, 0) > 0 " +
                        "  AND ISNULL(b.Site, '') NOT IN ('VOID_DELETED', 'DELETED')";

                try (PreparedStatement qrPs = conn.prepareStatement(qrSql)) {
                    for (int i = 0; i < itemList.size(); i++) {
                        qrPs.setString(i + 1, itemList.get(i));
                    }
                    try (ResultSet rs = qrPs.executeQuery()) {
                        while (rs.next()) {
                            String itm = trimOrEmpty(rs.getString("ItemNumber"), 100).toUpperCase(Locale.ROOT);
                            String col = normDim(rs.getString("Color"));
                            String sz = normDim(rs.getString("Size"));
                            String key = itm + "|" + col + "|" + sz;
                            BigDecimal avail = toDecimal(rs.getObject("AvailablePhysical"));
                            String effLoc = resolveEffectiveLocation(rs.getString("Site"), rs.getString("HisLocation"));
                            Map<String, Object> pkg = new LinkedHashMap<>();
                            pkg.put("barCode", trimOrEmpty(rs.getString("BarCode"), 50));
                            pkg.put("batchNumber", trimOrEmpty(rs.getString("BatchNumber"), 80));
                            pkg.put("warehouse", trimOrEmpty(rs.getString("Warehouse"), 50));
                            pkg.put("availablePhysical", avail);
                            pkg.put("location", effLoc);
                            qrByItemDim.computeIfAbsent(key, k -> new ArrayList<>()).add(pkg);
                        }
                    }
                }
            }

            // Query Issued History for this Job in dbo.InlineAccWHIssue
            Map<String, BigDecimal> issuedByItemDim = new HashMap<>();
            String issSql = "SELECT ISNULL(i.ItemNumber, b.ItemNumber) AS ItemNumber, " +
                    "ISNULL(i.Color, b.Color) AS Color, " +
                    "ISNULL(i.Size, b.Size) AS Size, " +
                    "SUM(ISNULL(i.Qty, 0)) AS IssuedQty " +
                    "FROM dbo.InlineAccWHIssue i WITH (NOLOCK) " +
                    "LEFT JOIN dbo.InlineAccWHBarCode b WITH (NOLOCK) ON i.BarCode = b.BarCode " +
                    "WHERE i.Job = ? " +
                    "GROUP BY ISNULL(i.ItemNumber, b.ItemNumber), ISNULL(i.Color, b.Color), ISNULL(i.Size, b.Size)";
            try (PreparedStatement issPs = conn.prepareStatement(issSql)) {
                issPs.setString(1, activeJob);
                try (ResultSet rs = issPs.executeQuery()) {
                    while (rs.next()) {
                        String itm = trimOrEmpty(rs.getString("ItemNumber"), 100).toUpperCase(Locale.ROOT);
                        if (itm.isEmpty()) continue;
                        String col = normDim(rs.getString("Color"));
                        String sz = normDim(rs.getString("Size"));
                        BigDecimal iQty = toDecimal(rs.getObject("IssuedQty"));
                        String key = itm + "|" + col + "|" + sz;
                        issuedByItemDim.merge(key, iQty, BigDecimal::add);
                    }
                }
            }

            // Index ERP Stock by (ItemNumber | Color | Size | Style)
            Map<String, List<Map<String, Object>>> erpByItemDim = new HashMap<>();
            for (Map<String, Object> st : erpStockRows) {
                String itm = ((String) st.get("itemNumber")).toUpperCase(Locale.ROOT);
                String col = normDim((String) st.get("color"));
                String sz = normDim((String) st.get("size"));
                String sty = normDim((String) st.get("style"));
                String key = itm + "|" + col + "|" + sz + "|" + sty;
                erpByItemDim.computeIfAbsent(key, k -> new ArrayList<>()).add(st);
            }

            // Build PO List & FGColor List across the entire Job
            Map<String, Map<String, Object>> poMap = new LinkedHashMap<>();
            for (Map<String, Object> line : rawBomLines) {
                String prodId = (String) line.get("prodId");
                if (!poMap.containsKey(prodId)) {
                    Map<String, Object> poInfo = new LinkedHashMap<>();
                    poInfo.put("prodId", prodId);
                    poInfo.put("customerPO", line.get("customerPO"));
                    poInfo.put("fgColor", line.get("fgColor"));
                    poInfo.put("fgStyle", line.get("fgStyle"));
                    poInfo.put("orderQty", line.get("orderQty"));
                    poMap.put(prodId, poInfo);
                }
                // Also attach firmedPOs to each rawBomLine so frontend client-side re-pivoting has it
                String itemUpper = ((String) line.get("itemNumber")).toUpperCase(Locale.ROOT);
                Set<String> fpos = new LinkedHashSet<>();
                String bomBatch = (String) line.get("bomBatch");
                if (bomBatch != null && !bomBatch.isEmpty()) {
                    fpos.add(bomBatch);
                }
                Set<String> prodFpos = firmedPoByProdItem.get(prodId.toUpperCase(Locale.ROOT) + "|" + itemUpper);
                if (prodFpos != null) fpos.addAll(prodFpos);
                else if (firmedPoByItem.containsKey(itemUpper)) fpos.addAll(firmedPoByItem.get(itemUpper));
                line.put("firmedPOs", new ArrayList<>(fpos));
            }

            BigDecimal totalJobOrderQty = BigDecimal.ZERO;
            Map<String, BigDecimal> fgColorQtyMap = new LinkedHashMap<>();
            Map<String, Integer> fgColorPoCountMap = new LinkedHashMap<>();
            for (Map<String, Object> poInfo : poMap.values()) {
                BigDecimal oq = (BigDecimal) poInfo.get("orderQty");
                totalJobOrderQty = totalJobOrderQty.add(oq);
                String fgc = (String) poInfo.get("fgColor");
                if (fgc == null || fgc.isEmpty()) fgc = "ALL";
                fgColorQtyMap.merge(fgc, oq, BigDecimal::add);
                fgColorPoCountMap.merge(fgc, 1, Integer::sum);
            }

            List<Map<String, Object>> fgColorList = new ArrayList<>();
            for (Map.Entry<String, BigDecimal> entry : fgColorQtyMap.entrySet()) {
                Map<String, Object> cObj = new LinkedHashMap<>();
                cObj.put("fgColor", entry.getKey());
                cObj.put("orderQty", entry.getValue());
                cObj.put("poCount", fgColorPoCountMap.getOrDefault(entry.getKey(), 1));
                fgColorList.add(cObj);
            }

            // Filter rawBomLines by poTokens and fgColorTokens if provided
            List<Map<String, Object>> filteredLines = new ArrayList<>();
            Set<String> activeProdIds = new LinkedHashSet<>();
            for (Map<String, Object> line : rawBomLines) {
                String prodId = (String) line.get("prodId");
                String custPo = (String) line.get("customerPO");
                String fgCol = (String) line.get("fgColor");

                if (!poTokens.isEmpty()) {
                    boolean matchPo = false;
                    for (String tok : poTokens) {
                        if (prodId.equalsIgnoreCase(tok) || custPo.equalsIgnoreCase(tok)
                                || prodId.toUpperCase(Locale.ROOT).contains(tok.toUpperCase(Locale.ROOT))
                                || custPo.toUpperCase(Locale.ROOT).contains(tok.toUpperCase(Locale.ROOT))) {
                            matchPo = true;
                            break;
                        }
                    }
                    if (!matchPo) continue;
                }

                if (!fgColorTokens.isEmpty()) {
                    boolean matchCol = false;
                    for (String tok : fgColorTokens) {
                        if (fgCol.equalsIgnoreCase(tok) || fgCol.toUpperCase(Locale.ROOT).contains(tok.toUpperCase(Locale.ROOT))) {
                            matchCol = true;
                            break;
                        }
                    }
                    if (!matchCol) continue;
                }

                filteredLines.add(line);
                activeProdIds.add(prodId);
            }

            BigDecimal filteredOrderQty = BigDecimal.ZERO;
            for (String pid : activeProdIds) {
                Map<String, Object> poInfo = poMap.get(pid);
                if (poInfo != null) {
                    filteredOrderQty = filteredOrderQty.add((BigDecimal) poInfo.get("orderQty"));
                }
            }

            // Pivot filteredLines by (ItemNumber | ItemGroup | Config | Color | Size | Style | BomUnit | InvUnit)
            Map<String, Map<String, Object>> pivotMap = new LinkedHashMap<>();
            Map<String, Set<String>> pivotProdIds = new HashMap<>();
            Map<String, Set<String>> pivotCustPOs = new HashMap<>();
            Map<String, Set<String>> pivotFgColors = new HashMap<>();
            Map<String, Set<String>> pivotFirmedPOs = new HashMap<>();

            int totalRawLinesMerged = 0;

            for (Map<String, Object> line : filteredLines) {
                String itemNum = (String) line.get("itemNumber");
                String itemGrp = (String) line.get("itemGroup");
                String cfg = (String) line.get("config");
                String col = (String) line.get("color");
                String sz = (String) line.get("size");
                String sty = (String) line.get("style");
                String bUnit = (String) line.get("bomUnit");
                String iUnit = (String) line.get("invUnit");

                String pKey = itemNum.toUpperCase(Locale.ROOT) + "|"
                        + itemGrp.toUpperCase(Locale.ROOT) + "|"
                        + normDim(cfg) + "|"
                        + normDim(col) + "|"
                        + normDim(sz) + "|"
                        + normDim(sty) + "|"
                        + bUnit.toUpperCase(Locale.ROOT) + "|"
                        + iUnit.toUpperCase(Locale.ROOT);

                BigDecimal lineBomQty = (BigDecimal) line.get("totalBomQty");
                BigDecimal lineInvQty = (BigDecimal) line.get("totalInvQty");
                int rawCnt = (Integer) line.get("rawLineCount");
                totalRawLinesMerged += rawCnt;

                Map<String, Object> agg = pivotMap.get(pKey);
                if (agg == null) {
                    agg = new LinkedHashMap<>();
                    agg.put("pivotKey", pKey);
                    agg.put("itemNumber", itemNum);
                    agg.put("itemGroup", itemGrp);
                    agg.put("partName", line.get("partName"));
                    agg.put("searchName", line.get("searchName"));
                    agg.put("config", cfg);
                    agg.put("color", col);
                    agg.put("size", sz);
                    agg.put("style", sty);
                    agg.put("warehouse", line.get("warehouse"));
                    agg.put("bomUnit", bUnit);
                    agg.put("invUnit", iUnit);
                    agg.put("totalBomQty", lineBomQty);
                    agg.put("totalInvQty", lineInvQty);
                    agg.put("rawLineCount", rawCnt);
                    pivotMap.put(pKey, agg);
                } else {
                    agg.put("totalBomQty", ((BigDecimal) agg.get("totalBomQty")).add(lineBomQty));
                    agg.put("totalInvQty", ((BigDecimal) agg.get("totalInvQty")).add(lineInvQty));
                    agg.put("rawLineCount", ((Integer) agg.get("rawLineCount")) + rawCnt);
                    String existingPart = (String) agg.get("partName");
                    String newPart = (String) line.get("partName");
                    if ((existingPart == null || existingPart.isEmpty()) && newPart != null && !newPart.isEmpty()) {
                        agg.put("partName", newPart);
                    }
                    String existingWh = (String) agg.get("warehouse");
                    String newWh = (String) line.get("warehouse");
                    if ((existingWh == null || existingWh.isEmpty()) && newWh != null && !newWh.isEmpty()) {
                        agg.put("warehouse", newWh);
                    }
                }

                String prodId = (String) line.get("prodId");
                String custPo = (String) line.get("customerPO");
                String fgCol = (String) line.get("fgColor");
                pivotProdIds.computeIfAbsent(pKey, k -> new LinkedHashSet<>()).add(prodId);
                if (custPo != null && !custPo.isEmpty()) {
                    pivotCustPOs.computeIfAbsent(pKey, k -> new LinkedHashSet<>()).add(custPo);
                }
                if (fgCol != null && !fgCol.isEmpty()) {
                    pivotFgColors.computeIfAbsent(pKey, k -> new LinkedHashSet<>()).add(fgCol);
                }
                @SuppressWarnings("unchecked")
                List<String> lineFpos = (List<String>) line.get("firmedPOs");
                if (lineFpos != null && !lineFpos.isEmpty()) {
                    pivotFirmedPOs.computeIfAbsent(pKey, k -> new LinkedHashSet<>()).addAll(lineFpos);
                }
            }

            List<Map<String, Object>> pivotedItems = new ArrayList<>();
            int readyCount = 0;
            int partialCount = 0;
            int missingCount = 0;

            for (Map.Entry<String, Map<String, Object>> entry : pivotMap.entrySet()) {
                String pKey = entry.getKey();
                Map<String, Object> item = entry.getValue();

                Set<String> usedProds = pivotProdIds.getOrDefault(pKey, Collections.emptySet());
                BigDecimal applicableOrderQty = BigDecimal.ZERO;
                for (String pid : usedProds) {
                    Map<String, Object> poInfo = poMap.get(pid);
                    if (poInfo != null) {
                        applicableOrderQty = applicableOrderQty.add((BigDecimal) poInfo.get("orderQty"));
                    }
                }
                if (applicableOrderQty.compareTo(BigDecimal.ZERO) <= 0) {
                    applicableOrderQty = filteredOrderQty.compareTo(BigDecimal.ZERO) > 0 ? filteredOrderQty : BigDecimal.ONE;
                }

                BigDecimal totalBomQty = ((BigDecimal) item.get("totalBomQty")).setScale(2, RoundingMode.HALF_UP);
                BigDecimal totalInvQty = ((BigDecimal) item.get("totalInvQty")).setScale(4, RoundingMode.HALF_UP);

                BigDecimal bomConsPerPcs = ((BigDecimal) item.get("totalBomQty"))
                        .divide(applicableOrderQty, 6, RoundingMode.HALF_UP);
                BigDecimal invConsPerPcs = ((BigDecimal) item.get("totalInvQty"))
                        .divide(applicableOrderQty, 6, RoundingMode.HALF_UP);

                BigDecimal reqBomQty = reqQty.multiply(bomConsPerPcs).setScale(2, RoundingMode.HALF_UP);
                BigDecimal reqInvQty = reqQty.multiply(invConsPerPcs).setScale(2, RoundingMode.HALF_UP);
                BigDecimal reqInvQtyCeil = reqQty.multiply(invConsPerPcs).setScale(0, RoundingMode.CEILING);

                String itemUpper = ((String) item.get("itemNumber")).toUpperCase(Locale.ROOT);
                String colNorm = normDim((String) item.get("color"));
                String szNorm = normDim((String) item.get("size"));
                String styNorm = normDim((String) item.get("style"));

                // Lookup ERP Stock
                String erpKey = itemUpper + "|" + colNorm + "|" + szNorm + "|" + styNorm;
                List<Map<String, Object>> matchingErpRows = erpByItemDim.getOrDefault(erpKey, Collections.emptyList());
                BigDecimal erpPhysicalQty = BigDecimal.ZERO;
                BigDecimal erpAvailableQty = BigDecimal.ZERO;
                Set<String> erpBatchSet = new LinkedHashSet<>();
                Set<String> erpWhSet = new LinkedHashSet<>();
                for (Map<String, Object> st : matchingErpRows) {
                    erpPhysicalQty = erpPhysicalQty.add((BigDecimal) st.get("physicalInventory"));
                    erpAvailableQty = erpAvailableQty.add((BigDecimal) st.get("availablePhysical"));
                    String bn = (String) st.get("batchNumber");
                    if (bn != null && !bn.isEmpty()) erpBatchSet.add(bn);
                    String wh = (String) st.get("warehouse");
                    if (wh != null && !wh.isEmpty()) erpWhSet.add(wh);
                }

                // Lookup QR Stock & Shelf Locations
                String qrKey = itemUpper + "|" + colNorm + "|" + szNorm;
                List<Map<String, Object>> matchingQrPkgs = qrByItemDim.getOrDefault(qrKey, Collections.emptyList());
                BigDecimal qrStockQty = BigDecimal.ZERO;
                BigDecimal qrLocatedQty = BigDecimal.ZERO;
                Set<String> shelfLocSet = new LinkedHashSet<>();
                for (Map<String, Object> pkg : matchingQrPkgs) {
                    BigDecimal av = (BigDecimal) pkg.get("availablePhysical");
                    qrStockQty = qrStockQty.add(av);
                    String loc = (String) pkg.get("location");
                    if (loc != null && !loc.isEmpty()) {
                        qrLocatedQty = qrLocatedQty.add(av);
                        shelfLocSet.add(loc);
                    }
                }

                // Lookup Issued History for this Job
                BigDecimal issuedQty = issuedByItemDim.getOrDefault(qrKey, BigDecimal.ZERO);

                // Effective Stock for Readiness Comparison
                BigDecimal effectiveStock = erpPhysicalQty.max(qrStockQty);
                String readinessStatus;
                BigDecimal shortageQty = BigDecimal.ZERO;
                if (effectiveStock.compareTo(reqInvQty) >= 0 && reqInvQty.compareTo(BigDecimal.ZERO) > 0) {
                    readinessStatus = "READY";
                    readyCount++;
                } else if (effectiveStock.compareTo(BigDecimal.ZERO) > 0) {
                    readinessStatus = "PARTIAL";
                    shortageQty = reqInvQty.subtract(effectiveStock).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
                    partialCount++;
                } else {
                    readinessStatus = "MISSING";
                    shortageQty = reqInvQty;
                    missingCount++;
                }

                item.put("totalJobOrderQty", filteredOrderQty);
                item.put("applicableOrderQty", applicableOrderQty);
                item.put("totalBomQty", totalBomQty);
                item.put("totalInvQty", totalInvQty.setScale(2, RoundingMode.HALF_UP));
                item.put("bomConsPerPcs", bomConsPerPcs);
                item.put("invConsPerPcs", invConsPerPcs);
                item.put("reqQtyInput", reqQty);
                item.put("reqBomQty", reqBomQty);
                item.put("reqInvQty", reqInvQty);
                item.put("reqInvQtyCeil", reqInvQtyCeil);
                item.put("prodCount", usedProds.size());
                item.put("customerPOsUsed", new ArrayList<>(pivotCustPOs.getOrDefault(pKey, Collections.emptySet())));
                item.put("fgColorsUsed", new ArrayList<>(pivotFgColors.getOrDefault(pKey, Collections.emptySet())));
                item.put("firmedPOs", new ArrayList<>(pivotFirmedPOs.getOrDefault(pKey, Collections.emptySet())));
                item.put("erpPhysicalQty", erpPhysicalQty.setScale(2, RoundingMode.HALF_UP));
                item.put("erpAvailableQty", erpAvailableQty.setScale(2, RoundingMode.HALF_UP));
                item.put("erpBatches", new ArrayList<>(erpBatchSet));
                item.put("erpWarehouses", new ArrayList<>(erpWhSet));
                item.put("erpBatchDetails", matchingErpRows);
                item.put("qrStockQty", qrStockQty.setScale(2, RoundingMode.HALF_UP));
                item.put("qrLocatedQty", qrLocatedQty.setScale(2, RoundingMode.HALF_UP));
                item.put("qrPackagesCount", matchingQrPkgs.size());
                item.put("shelfLocations", new ArrayList<>(shelfLocSet));
                item.put("issuedToJobQty", issuedQty.setScale(2, RoundingMode.HALF_UP));
                item.put("readinessStatus", readinessStatus);
                item.put("shortageQty", shortageQty);

                pivotedItems.add(item);
            }

            // Sort pivotedItems by ItemGroup, then ItemNumber, Color, Size
            pivotedItems.sort(Comparator
                    .comparing((Map<String, Object> m) -> (String) m.getOrDefault("itemGroup", ""))
                    .thenComparing(m -> (String) m.getOrDefault("itemNumber", ""))
                    .thenComparing(m -> (String) m.getOrDefault("color", ""))
                    .thenComparing(m -> (String) m.getOrDefault("size", "")));

            int totalItems = pivotedItems.size();
            int readinessPct = totalItems > 0 ? Math.round((readyCount * 100.0f) / totalItems) : 0;

            Map<String, Object> selectedJobMeta = new LinkedHashMap<>();
            selectedJobMeta.put("jobNumber", activeJob);
            selectedJobMeta.put("fgStyle", activeStyle);
            selectedJobMeta.put("fgSeason", activeSeason);
            selectedJobMeta.put("factory", activeFactory);
            selectedJobMeta.put("totalOrderQty", totalJobOrderQty);
            selectedJobMeta.put("filteredOrderQty", filteredOrderQty);
            selectedJobMeta.put("prodCount", poMap.size());
            selectedJobMeta.put("filteredProdCount", activeProdIds.size());
            selectedJobMeta.put("rawErpLinesCount", totalRawLinesMerged);
            selectedJobMeta.put("pivotedItemsCount", totalItems);
            selectedJobMeta.put("reqQty", reqQty);

            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("totalItems", totalItems);
            summary.put("rawErpLinesMerged", totalRawLinesMerged);
            summary.put("readyCount", readyCount);
            summary.put("partialCount", partialCount);
            summary.put("missingCount", missingCount);
            summary.put("readinessPercent", readinessPct);

            Map<String, Object> res = new LinkedHashMap<>();
            res.put("matchedJobs", matchedJobs);
            res.put("selectedJob", selectedJobMeta);
            res.put("poList", new ArrayList<>(poMap.values()));
            res.put("fgColors", fgColorList);
            res.put("items", pivotedItems);
            res.put("rawProdBomLines", rawBomLines);
            res.put("summary", summary);
            return res;

        } catch (SQLException e) {
            logger.error("Error computing Job readiness for {}: {}", cleanJob, e.getMessage(), e);
            throw new RuntimeException("Lỗi truy vấn định mức BOM & tồn kho ERP theo Job: " + e.getMessage(), e);
        }
    }
}
