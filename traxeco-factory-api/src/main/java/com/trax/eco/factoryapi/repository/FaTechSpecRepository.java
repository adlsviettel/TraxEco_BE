package com.trax.eco.factoryapi.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.util.StringUtils;

/**
 * Truy cập dbo.FA_TechSpec / FA_TechSpecHistory.
 * SQL tương thích SQL Server 2008 R2 (phân trang bằng ROW_NUMBER, không dùng OFFSET/FETCH).
 */
@Repository
public class FaTechSpecRepository {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final String LIST_COLUMNS = "PoNumber, RecipeId, TechDocNumber, CustomerOrderNumber, ReferencePONumber, "
            + "ArticleNumber, WorkingNumber, CustomerPO, CustomerName, RetailerName, Destination, OrderType, PriorityType, "
            + "LeagueRule, FactoryCode, OrderDate, TechDocCreatedAt, TotalQuantity, ThumbnailUrl, SpecWarningCount, "
            + "FirstSeenAt, LastSyncedAt, LastChangedAt";

    private final NamedParameterJdbcTemplate jdbc;

    public FaTechSpecRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ------------------------------------------------------------------ write

    public record TechSpecRow(String poNumber, String recipeId, String techDocNumber, String customerOrderNumber,
            String referencePONumber, String articleNumber, String workingNumber, String customerPO,
            String customerName, String retailerName, String destination, String orderType, String priorityType,
            String leagueRule, String factoryCode, LocalDate orderDate, String techDocCreatedAt, Integer totalQuantity,
            String thumbnailUrl, int specWarningCount, String normalizedJson, String rawJson, String contentHash,
            String sourceBaseUrl, Long syncLogId) {
    }

    public Optional<String> findHash(String poNumber) {
        List<String> l = jdbc.queryForList("SELECT ContentHash FROM dbo.FA_TechSpec WHERE PoNumber = :po",
                Map.of("po", poNumber), String.class);
        return l.isEmpty() ? Optional.empty() : Optional.of(l.get(0) == null ? "" : l.get(0).trim());
    }

    public String findThumbnail(String poNumber) {
        List<String> l = jdbc.queryForList("SELECT ThumbnailUrl FROM dbo.FA_TechSpec WHERE PoNumber = :po",
                Map.of("po", poNumber), String.class);
        return l.isEmpty() ? null : l.get(0);
    }

    public void updateCachedImages(String poNumber, String thumbnailUrl, String normalizedJson, Long syncLogId) {
        jdbc.update("UPDATE dbo.FA_TechSpec SET ThumbnailUrl = :thumb, NormalizedJson = :norm, LastSyncedAt = GETDATE(), LastSyncLogId = :logId WHERE PoNumber = :po",
                new MapSqlParameterSource("po", poNumber)
                        .addValue("thumb", cut(thumbnailUrl, 1000))
                        .addValue("norm", normalizedJson)
                        .addValue("logId", syncLogId));
    }

    public void insert(TechSpecRow r) {
        jdbc.update("INSERT INTO dbo.FA_TechSpec (PoNumber, RecipeId, TechDocNumber, CustomerOrderNumber, ReferencePONumber, "
                + "ArticleNumber, WorkingNumber, CustomerPO, CustomerName, RetailerName, Destination, OrderType, PriorityType, "
                + "LeagueRule, FactoryCode, OrderDate, TechDocCreatedAt, TotalQuantity, ThumbnailUrl, SpecWarningCount, "
                + "NormalizedJson, RawJson, ContentHash, SourceBaseUrl, FirstSeenAt, LastSyncedAt, LastChangedAt, LastSyncLogId) "
                + "VALUES (:po, :recipe, :techDoc, :custOrder, :refPo, :article, :working, :custPo, :custName, :retailer, :dest, "
                + ":orderType, :priority, :league, :factory, :orderDate, :tdCreated, :qty, :thumb, :warn, :norm, :raw, :hash, "
                + ":src, GETDATE(), GETDATE(), GETDATE(), :logId)", params(r));
    }

    /** Nội dung thay đổi: lưu bản cũ vào history rồi cập nhật bản mới. */
    public void updateChanged(TechSpecRow r) {
        jdbc.update("INSERT INTO dbo.FA_TechSpecHistory (PoNumber, ContentHash, RawJson, ReplacedAt, SyncLogId) "
                + "SELECT PoNumber, ContentHash, RawJson, GETDATE(), :logId FROM dbo.FA_TechSpec WHERE PoNumber = :po",
                new MapSqlParameterSource("po", r.poNumber()).addValue("logId", r.syncLogId()));
        jdbc.update("UPDATE dbo.FA_TechSpec SET RecipeId=:recipe, TechDocNumber=:techDoc, CustomerOrderNumber=:custOrder, "
                + "ReferencePONumber=:refPo, ArticleNumber=:article, WorkingNumber=:working, CustomerPO=:custPo, "
                + "CustomerName=:custName, RetailerName=:retailer, Destination=:dest, OrderType=:orderType, "
                + "PriorityType=:priority, LeagueRule=:league, FactoryCode=:factory, OrderDate=:orderDate, "
                + "TechDocCreatedAt=:tdCreated, TotalQuantity=:qty, ThumbnailUrl=:thumb, SpecWarningCount=:warn, "
                + "NormalizedJson=:norm, RawJson=:raw, ContentHash=:hash, SourceBaseUrl=:src, LastSyncedAt=GETDATE(), "
                + "LastChangedAt=GETDATE(), LastSyncLogId=:logId WHERE PoNumber=:po", params(r));
    }

    public void touch(String poNumber, Long syncLogId) {
        jdbc.update("UPDATE dbo.FA_TechSpec SET LastSyncedAt = GETDATE(), LastSyncLogId = :logId WHERE PoNumber = :po",
                new MapSqlParameterSource("po", poNumber).addValue("logId", syncLogId));
    }

    /** Xoá dữ liệu lấy từ mock (SourceBaseUrl localhost/127.0.0.1) — dùng khi chuyển sang API thật. */
    public int purgeMockData() {
        jdbc.update("DELETE h FROM dbo.FA_TechSpecHistory h INNER JOIN dbo.FA_TechSpec t ON t.PoNumber = h.PoNumber "
                + "WHERE t.SourceBaseUrl LIKE 'http://localhost%' OR t.SourceBaseUrl LIKE 'http://127.0.0.1%'",
                new MapSqlParameterSource());
        return jdbc.update("DELETE FROM dbo.FA_TechSpec "
                + "WHERE SourceBaseUrl LIKE 'http://localhost%' OR SourceBaseUrl LIKE 'http://127.0.0.1%'",
                new MapSqlParameterSource());
    }

    private static MapSqlParameterSource params(TechSpecRow r) {
        return new MapSqlParameterSource()
                .addValue("po", cut(r.poNumber(), 35))
                .addValue("recipe", cut(r.recipeId(), 20))
                .addValue("techDoc", cut(r.techDocNumber(), 80))
                .addValue("custOrder", cut(r.customerOrderNumber(), 80))
                .addValue("refPo", cut(r.referencePONumber(), 35))
                .addValue("article", cut(r.articleNumber(), 20))
                .addValue("working", cut(r.workingNumber(), 40))
                .addValue("custPo", cut(r.customerPO(), 80))
                .addValue("custName", cut(r.customerName(), 150))
                .addValue("retailer", cut(r.retailerName(), 150))
                .addValue("dest", cut(r.destination(), 20))
                .addValue("orderType", cut(r.orderType(), 20))
                .addValue("priority", cut(r.priorityType(), 30))
                .addValue("league", cut(r.leagueRule(), 50))
                .addValue("factory", cut(r.factoryCode(), 10))
                .addValue("orderDate", r.orderDate() == null ? null : java.sql.Date.valueOf(r.orderDate()))
                .addValue("tdCreated", cut(r.techDocCreatedAt(), 40))
                .addValue("qty", r.totalQuantity())
                .addValue("thumb", cut(r.thumbnailUrl(), 1000))
                .addValue("warn", r.specWarningCount())
                .addValue("norm", r.normalizedJson())
                .addValue("raw", r.rawJson())
                .addValue("hash", r.contentHash())
                .addValue("src", cut(r.sourceBaseUrl(), 300))
                .addValue("logId", r.syncLogId());
    }

    // ------------------------------------------------------------------- read

    public record PageResult(long total, List<Map<String, Object>> items) {
    }

    public record SpecFilter(List<String> poNumbers, List<String> recipeIds, String article, String working,
            String q, LocalDate orderFrom, LocalDate orderTo, String orderType) {
    }

    public PageResult listSpecs(SpecFilter f, int page, int size) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        String where = specWhere(f, p);
        long total = jdbc.queryForObject("SELECT COUNT(*) FROM dbo.FA_TechSpec WHERE " + where, p, Long.class);
        p.addValue("rnFrom", (long) page * size + 1).addValue("rnTo", (long) (page + 1) * size);
        String sql = "WITH q AS (SELECT " + LIST_COLUMNS + ", ROW_NUMBER() OVER (ORDER BY OrderDate DESC, PoNumber DESC) AS rn "
                + "FROM dbo.FA_TechSpec WHERE " + where + ") SELECT * FROM q WHERE rn BETWEEN :rnFrom AND :rnTo ORDER BY rn";
        return new PageResult(total, jdbc.query(sql, p, (rs, i) -> mapListRow(rs)));
    }

    public record StyleFilter(String q, LocalDate orderFrom, LocalDate orderTo) {
    }

    public long countSpecs(SpecFilter f) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        String where = specWhere(f, p);
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM dbo.FA_TechSpec WHERE " + where, p, Long.class);
        return n == null ? 0 : n;
    }

    /** Callback nhận 1 dòng PO (map cột danh sách) + NormalizedJson — xử lý từng dòng để không giữ cả khối JSON trong bộ nhớ. */
    @FunctionalInterface
    public interface ExportRowHandler {
        void accept(Map<String, Object> row, String normalizedJson);
    }

    public void forEachSpecForExport(SpecFilter f, int maxRows, ExportRowHandler handler) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        String where = specWhere(f, p);
        p.addValue("maxRows", Math.max(1, maxRows));
        String sql = "SELECT TOP (:maxRows) " + LIST_COLUMNS + ", NormalizedJson FROM dbo.FA_TechSpec WHERE " + where
                + " ORDER BY OrderDate DESC, PoNumber DESC";
        jdbc.query(sql, p, (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
            Map<String, Object> row = mapListRow(rs);
            row.remove("thumbnailUrl");
            row.remove("specWarningCount");
            handler.accept(row, rs.getString("NormalizedJson"));
        });
    }

    public PageResult listStyles(StyleFilter f, int page, int size) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        StringBuilder w = new StringBuilder("1=1");
        if (StringUtils.hasText(f.q())) {
            w.append(" AND (ArticleNumber LIKE :q OR WorkingNumber LIKE :q OR CustomerPO LIKE :q OR CustomerName LIKE :q OR PoNumber LIKE :q)");
            p.addValue("q", "%" + f.q().trim() + "%");
        }
        if (f.orderFrom() != null) { w.append(" AND OrderDate >= :from"); p.addValue("from", java.sql.Date.valueOf(f.orderFrom())); }
        if (f.orderTo() != null) { w.append(" AND OrderDate <= :to"); p.addValue("to", java.sql.Date.valueOf(f.orderTo())); }

        String group = "SELECT ISNULL(ArticleNumber,'') AS ArticleNumber, ISNULL(WorkingNumber,'') AS WorkingNumber, "
                + "COUNT(*) AS PoCount, SUM(ISNULL(TotalQuantity,0)) AS TotalQty, MIN(OrderDate) AS FirstOrderDate, "
                + "MAX(OrderDate) AS LastOrderDate, MAX(ThumbnailUrl) AS ThumbnailUrl, COUNT(DISTINCT CustomerPO) AS CustomerCount, "
                + "MAX(CustomerPO) AS SampleCustomer, SUM(CASE WHEN SpecWarningCount > 0 THEN 1 ELSE 0 END) AS WarnPoCount, "
                + "MAX(LastSyncedAt) AS LastSyncedAt "
                + "FROM dbo.FA_TechSpec WHERE " + w + " GROUP BY ISNULL(ArticleNumber,''), ISNULL(WorkingNumber,'')";
        long total = jdbc.queryForObject("SELECT COUNT(*) FROM (" + group + ") g", p, Long.class);
        p.addValue("rnFrom", (long) page * size + 1).addValue("rnTo", (long) (page + 1) * size);
        String sql = "WITH g AS (" + group + "), n AS (SELECT g.*, ROW_NUMBER() OVER (ORDER BY LastOrderDate DESC, ArticleNumber) AS rn FROM g) "
                + "SELECT * FROM n WHERE rn BETWEEN :rnFrom AND :rnTo ORDER BY rn";
        List<Map<String, Object>> items = jdbc.query(sql, p, (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("articleNumber", rs.getString("ArticleNumber"));
            m.put("workingNumber", rs.getString("WorkingNumber"));
            m.put("poCount", rs.getInt("PoCount"));
            m.put("totalQuantity", rs.getLong("TotalQty"));
            m.put("firstOrderDate", date(rs, "FirstOrderDate"));
            m.put("lastOrderDate", date(rs, "LastOrderDate"));
            m.put("thumbnailUrl", rs.getString("ThumbnailUrl"));
            m.put("customerCount", rs.getInt("CustomerCount"));
            m.put("sampleCustomer", rs.getString("SampleCustomer"));
            m.put("warnPoCount", rs.getInt("WarnPoCount"));
            m.put("lastSyncedAt", ts(rs, "LastSyncedAt"));
            return m;
        });
        return new PageResult(total, items);
    }

    public Optional<Map<String, Object>> findDetail(String poNumber) {
        List<Map<String, Object>> l = jdbc.query("SELECT " + LIST_COLUMNS + ", NormalizedJson, RawJson, SourceBaseUrl, "
                + "(SELECT COUNT(*) FROM dbo.FA_TechSpecHistory h WHERE h.PoNumber = t.PoNumber) AS HistoryCount "
                + "FROM dbo.FA_TechSpec t WHERE PoNumber = :po",
                Map.of("po", poNumber), (rs, i) -> {
                    Map<String, Object> m = mapListRow(rs);
                    m.put("normalizedJson", rs.getString("NormalizedJson"));
                    m.put("rawJson", rs.getString("RawJson"));
                    m.put("sourceBaseUrl", rs.getString("SourceBaseUrl"));
                    m.put("historyCount", rs.getInt("HistoryCount"));
                    return m;
                });
        return l.isEmpty() ? Optional.empty() : Optional.of(l.get(0));
    }

    public List<Map<String, Object>> history(String poNumber) {
        return jdbc.query("SELECT Id, ContentHash, ReplacedAt, SyncLogId FROM dbo.FA_TechSpecHistory WHERE PoNumber = :po ORDER BY ReplacedAt DESC",
                Map.of("po", poNumber), (rs, i) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", rs.getLong("Id"));
                    m.put("contentHash", rs.getString("ContentHash"));
                    m.put("replacedAt", ts(rs, "ReplacedAt"));
                    m.put("syncLogId", rs.getObject("SyncLogId"));
                    return m;
                });
    }

    public Optional<String> historyRaw(String poNumber, long id) {
        List<String> l = jdbc.queryForList("SELECT RawJson FROM dbo.FA_TechSpecHistory WHERE Id = :id AND PoNumber = :po",
                new MapSqlParameterSource("id", id).addValue("po", poNumber), String.class);
        return l.isEmpty() ? Optional.empty() : Optional.ofNullable(l.get(0));
    }

    public Map<String, Object> summary() {
        return jdbc.queryForObject("SELECT COUNT(*) AS Specs, COUNT(DISTINCT ISNULL(ArticleNumber,'') + '|' + ISNULL(WorkingNumber,'')) AS Styles, "
                + "MAX(OrderDate) AS LastOrderDate, MAX(LastSyncedAt) AS LastSyncedAt, "
                + "SUM(CASE WHEN SourceBaseUrl LIKE 'http://localhost%' OR SourceBaseUrl LIKE 'http://127.0.0.1%' THEN 1 ELSE 0 END) AS MockRows "
                + "FROM dbo.FA_TechSpec", new MapSqlParameterSource(), (rs, i) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("specCount", rs.getLong("Specs"));
                    m.put("styleCount", rs.getLong("Styles"));
                    m.put("lastOrderDate", date(rs, "LastOrderDate"));
                    m.put("lastSyncedAt", ts(rs, "LastSyncedAt"));
                    m.put("mockRowCount", rs.getLong("MockRows"));
                    return m;
                });
    }

    // ---------------------------------------------------------------- helpers

    private static String specWhere(SpecFilter f, MapSqlParameterSource p) {
        StringBuilder w = new StringBuilder("1=1");
        if (f.poNumbers() != null && !f.poNumbers().isEmpty()) { w.append(" AND PoNumber IN (:pos)"); p.addValue("pos", f.poNumbers()); }
        if (f.recipeIds() != null && !f.recipeIds().isEmpty()) { w.append(" AND RecipeId IN (:recipes)"); p.addValue("recipes", f.recipeIds()); }
        if (f.article() != null) { w.append(" AND ISNULL(ArticleNumber,'') = :article"); p.addValue("article", f.article()); }
        if (f.working() != null) { w.append(" AND ISNULL(WorkingNumber,'') = :working"); p.addValue("working", f.working()); }
        if (StringUtils.hasText(f.q())) {
            w.append(" AND (PoNumber LIKE :q OR RecipeId LIKE :q OR ArticleNumber LIKE :q OR WorkingNumber LIKE :q "
                    + "OR CustomerPO LIKE :q OR CustomerName LIKE :q OR TechDocNumber LIKE :q OR CustomerOrderNumber LIKE :q)");
            p.addValue("q", "%" + f.q().trim() + "%");
        }
        if (f.orderFrom() != null) { w.append(" AND OrderDate >= :from"); p.addValue("from", java.sql.Date.valueOf(f.orderFrom())); }
        if (f.orderTo() != null) { w.append(" AND OrderDate <= :to"); p.addValue("to", java.sql.Date.valueOf(f.orderTo())); }
        if (StringUtils.hasText(f.orderType())) { w.append(" AND OrderType = :ot"); p.addValue("ot", f.orderType().trim()); }
        return w.toString();
    }

    private static Map<String, Object> mapListRow(ResultSet rs) throws SQLException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("poNumber", rs.getString("PoNumber"));
        m.put("recipeId", rs.getString("RecipeId"));
        m.put("techDocNumber", rs.getString("TechDocNumber"));
        m.put("customerOrderNumber", rs.getString("CustomerOrderNumber"));
        m.put("referencePONumber", rs.getString("ReferencePONumber"));
        m.put("articleNumber", rs.getString("ArticleNumber"));
        m.put("workingNumber", rs.getString("WorkingNumber"));
        m.put("customerPO", rs.getString("CustomerPO"));
        m.put("customerName", rs.getString("CustomerName"));
        m.put("retailerName", rs.getString("RetailerName"));
        m.put("destination", rs.getString("Destination"));
        m.put("orderType", rs.getString("OrderType"));
        m.put("priorityType", rs.getString("PriorityType"));
        m.put("leagueRule", rs.getString("LeagueRule"));
        m.put("factoryCode", rs.getString("FactoryCode"));
        m.put("orderDate", date(rs, "OrderDate"));
        m.put("techDocCreatedAt", rs.getString("TechDocCreatedAt"));
        m.put("totalQuantity", rs.getObject("TotalQuantity"));
        m.put("thumbnailUrl", rs.getString("ThumbnailUrl"));
        m.put("specWarningCount", rs.getInt("SpecWarningCount"));
        m.put("firstSeenAt", ts(rs, "FirstSeenAt"));
        m.put("lastSyncedAt", ts(rs, "LastSyncedAt"));
        m.put("lastChangedAt", ts(rs, "LastChangedAt"));
        return m;
    }

    static String date(ResultSet rs, String col) throws SQLException {
        java.sql.Date d = rs.getDate(col);
        return d == null ? null : d.toLocalDate().toString();
    }

    static String ts(ResultSet rs, String col) throws SQLException {
        Timestamp t = rs.getTimestamp(col);
        return t == null ? null : t.toLocalDateTime().format(TS);
    }

    static String cut(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }

    static List<String> nonEmpty(List<String> in) {
        List<String> out = new ArrayList<>();
        if (in != null) for (String s : in) if (StringUtils.hasText(s)) out.add(s.trim());
        return out;
    }
}
