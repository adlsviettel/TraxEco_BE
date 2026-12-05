package com.trax.eco.scoring;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.trax.eco.exception.BadRequestException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class QCFBScoringService {

    private static final Logger log = LoggerFactory.getLogger(QCFBScoringService.class);

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    // Cache active configs: customerName (upper) -> ActiveConfig
    private final Map<String, ActiveConfig> configCache = new ConcurrentHashMap<>();
    private volatile long lastCacheTime = 0;
    private static final long CACHE_TTL_MS = 60_000; // 1 minute

    public static class ActiveConfig {
        public int id;
        public String customer;
        public String allowedPoints;
        public String yardSource;
        public String widthSource;
        public boolean isActive;
        public String scoreExpr;
        public String passExpr;
        public List<FailRule> failRules;
        public LocalDate effectiveFrom;
    }

    public static class FailRule {
        public String expr;
        public String message;

        public FailRule() {}
        public FailRule(String expr, String message) {
            this.expr = expr;
            this.message = message;
        }
    }

    public synchronized void invalidateCache() {
        configCache.clear();
        lastCacheTime = 0;
    }

    private void ensureCache() {
        long now = System.currentTimeMillis();
        if (now - lastCacheTime > CACHE_TTL_MS || configCache.isEmpty()) {
            refreshCache();
        }
    }

    private synchronized void refreshCache() {
        configCache.clear();
        String sql =
            "WITH RankedVer AS ( " +
            "    SELECT v.*, ROW_NUMBER() OVER (PARTITION BY v.CfgId ORDER BY v.EffectiveFrom DESC, v.Id DESC) as rn " +
            "    FROM InlineFBCustScoreVer v WITH(NOLOCK) " +
            "    WHERE v.EffectiveFrom <= CAST(GETDATE() AS DATE) " +
            ") " +
            "SELECT c.Id, c.Customer, c.AllowedPoints, c.YardSource, c.WidthSource, c.IsActive, " +
            "       v.ScoreExpr, v.PassExpr, v.FailRules, v.EffectiveFrom " +
            "FROM InlineFBCustScoreCfg c WITH(NOLOCK) " +
            "JOIN RankedVer v ON c.Id = v.CfgId AND v.rn = 1 " +
            "WHERE c.IsActive = 1";

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql);
        for (Map<String, Object> row : rows) {
            ActiveConfig cfg = new ActiveConfig();
            cfg.id = ((Number) row.get("Id")).intValue();
            cfg.customer = (String) row.get("Customer");
            cfg.allowedPoints = (String) row.get("AllowedPoints");
            cfg.yardSource = (String) row.get("YardSource");
            cfg.widthSource = (String) row.get("WidthSource");
            cfg.isActive = Boolean.TRUE.equals(row.get("IsActive"));
            cfg.scoreExpr = (String) row.get("ScoreExpr");
            cfg.passExpr = (String) row.get("PassExpr");
            Object eff = row.get("EffectiveFrom");
            if (eff instanceof java.sql.Date) {
                cfg.effectiveFrom = ((java.sql.Date) eff).toLocalDate();
            }

            String rulesJson = (String) row.get("FailRules");
            cfg.failRules = parseFailRules(rulesJson);

            configCache.put(cfg.customer.toUpperCase(Locale.ROOT).trim(), cfg);
        }
        lastCacheTime = System.currentTimeMillis();
    }

    private List<FailRule> parseFailRules(String json) {
        if (json == null || json.trim().isEmpty() || "[]".equals(json.trim())) {
            return new ArrayList<>();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<FailRule>>() {});
        } catch (Exception e) {
            log.warn("Failed to parse failRules JSON: {}", json, e);
            return new ArrayList<>();
        }
    }

    public ActiveConfig getConfigForCustomer(String customer) {
        ensureCache();
        if (customer != null && !customer.isBlank()) {
            ActiveConfig cfg = configCache.get(customer.toUpperCase(Locale.ROOT).trim());
            if (cfg != null) return cfg;
        }
        ActiveConfig def = configCache.get("DEFAULT");
        if (def != null) return def;

        // Fallback default if DB table was completely empty
        ActiveConfig fallback = new ActiveConfig();
        fallback.customer = "DEFAULT";
        fallback.allowedPoints = "1,2,3,4";
        fallback.yardSource = "PACKING";
        fallback.widthSource = "PACKING";
        fallback.scoreExpr = "IF(Y > 0 AND W > 0, P * 3600 / (Y * W), 0)";
        fallback.passExpr = "SCORE <= 15";
        fallback.failRules = Collections.emptyList();
        return fallback;
    }

    public EvaluationResult evaluateRoll(Map<String, Object> rollInfo, Map<String, Object> insp,
                                         List<Map<String, Object>> defects, String customer, boolean check100) {
        ActiveConfig cfg = getConfigForCustomer(customer);

        // 1. Calculate defect metrics
        int totalPoints = 0;
        int totalDefects = 0;
        int p0 = 0, p1 = 0, p2 = 0, p3 = 0, p4 = 0;
        Map<String, Integer> defectCountMap = new HashMap<>();
        Map<String, Integer> defectPointMap = new HashMap<>();

        if (defects != null) {
            for (Map<String, Object> d : defects) {
                int pt = toInt(d.get("DefectPoint"));
                int qty = toInt(d.get("QtyDefect"));
                totalPoints += pt * qty;
                totalDefects += qty;

                switch (pt) {
                    case 0 -> p0 += qty;
                    case 1 -> p1 += qty;
                    case 2 -> p2 += qty;
                    case 3 -> p3 += qty;
                    case 4 -> p4 += qty;
                }

                String code = String.valueOf(d.get("DefectCode")).trim().toUpperCase(Locale.ROOT);
                defectCountMap.put(code, defectCountMap.getOrDefault(code, 0) + qty);
                defectPointMap.put(code, defectPointMap.getOrDefault(code, 0) + (pt * qty));
            }
        }

        // 2. Dimensions & Properties
        Double ya = insp != null ? toDouble(insp.get("ya")) : null;
        Double yp = rollInfo != null ? toDouble(rollInfo.get("ShipLength")) : null;

        double y;
        String yardSourceUsed;
        if ("ACTUAL".equalsIgnoreCase(cfg.yardSource)) {
            y = (ya != null && ya > 0) ? ya : (yp != null ? yp : 0);
            yardSourceUsed = (ya != null && ya > 0) ? "ACTUAL" : "PACKING";
        } else {
            y = (yp != null && yp > 0) ? yp : (ya != null ? ya : 0);
            yardSourceUsed = (yp != null && yp > 0) ? "PACKING" : "ACTUAL";
        }

        Double wa = insp != null ? toDouble(insp.get("widthAvg")) : null;
        Double wp = rollInfo != null ? toDouble(rollInfo.get("Width")) : null;
        Double wb = insp != null ? toDouble(insp.get("wb")) : null;
        Double wm = insp != null ? toDouble(insp.get("wm")) : null;
        Double we = insp != null ? toDouble(insp.get("we")) : null;

        double w;
        String widthSourceUsed;
        if ("ACTUAL".equalsIgnoreCase(cfg.widthSource)) {
            w = (wa != null && wa > 0) ? wa : (wp != null ? wp : 0);
            widthSourceUsed = (wa != null && wa > 0) ? "ACTUAL" : "PACKING";
        } else {
            w = (wp != null && wp > 0) ? wp : (wa != null ? wa : 0);
            widthSourceUsed = (wp != null && wp > 0) ? "PACKING" : "ACTUAL";
        }

        List<Double> wList = new ArrayList<>();
        if (wb != null && wb > 0) wList.add(wb);
        if (wm != null && wm > 0) wList.add(wm);
        if (we != null && we > 0) wList.add(we);
        double wmin = wList.isEmpty() ? (wa != null && wa > 0 ? wa : (wp != null ? wp : 0)) : Collections.min(wList);
        double wmax = wList.isEmpty() ? (wa != null && wa > 0 ? wa : (wp != null ? wp : 0)) : Collections.max(wList);

        Double gsm = insp != null ? toDouble(insp.get("gsm")) : null;
        Double gsmStd = rollInfo != null ? toDouble(rollInfo.get("GsmStandard")) : null;
        Double moist = insp != null ? toDouble(insp.get("ms")) : null;
        Double moistStd = rollInfo != null ? toDouble(rollInfo.get("ItemMoisture")) : null;
        Double nw = rollInfo != null ? toDouble(rollInfo.get("NW")) : null;
        Double gw = rollInfo != null ? toDouble(rollInfo.get("GW")) : null;

        int color = insp != null && insp.get("colorApp") != null ? toInt(insp.get("colorApp")) : 1;
        int handfeel = insp != null && insp.get("handfeel") != null ? toInt(insp.get("handfeel")) : 1;
        int odor = insp != null && insp.get("odorTest") != null ? toInt(insp.get("odorTest")) : 1;

        // 3. Assemble variables
        Map<String, Object> vars = new LinkedHashMap<>();
        vars.put("P", (double) totalPoints);
        vars.put("N", (double) totalDefects);
        vars.put("P0", (double) p0);
        vars.put("P1", (double) p1);
        vars.put("P2", (double) p2);
        vars.put("P3", (double) p3);
        vars.put("P4", (double) p4);

        vars.put("Y", y);
        vars.put("YA", ya != null ? ya : 0.0);
        vars.put("YP", yp != null ? yp : 0.0);
        vars.put("Y_SOURCE", yardSourceUsed);
        vars.put("M", y * 0.9144);

        vars.put("W", w);
        vars.put("WA", wa != null ? wa : 0.0);
        vars.put("WP", wp != null ? wp : 0.0);
        vars.put("W_SOURCE", widthSourceUsed);
        vars.put("WB", wb != null ? wb : 0.0);
        vars.put("WM", wm != null ? wm : 0.0);
        vars.put("WE", we != null ? we : 0.0);
        vars.put("WMIN", wmin);
        vars.put("WMAX", wmax);

        vars.put("GSM", gsm != null ? gsm : 0.0);
        vars.put("GSMSTD", gsmStd != null ? gsmStd : 0.0);
        vars.put("MOIST", moist != null ? moist : 0.0);
        vars.put("MOISTSTD", moistStd != null ? moistStd : 0.0);
        vars.put("NW", nw != null ? nw : 0.0);
        vars.put("GW", gw != null ? gw : 0.0);

        vars.put("COLOR", (double) color);
        vars.put("HANDFEEL", (double) handfeel);
        vars.put("ODOR", (double) odor);
        vars.put("CHECK100", check100 ? 1.0 : 0.0);

        ExpressionEvaluator.FunctionResolver resolver = (name, args) -> {
            String u = name.toUpperCase(Locale.ROOT);
            if ("D".equals(u) && !args.isEmpty()) {
                String code = String.valueOf(args.get(0)).trim().toUpperCase(Locale.ROOT);
                return (double) defectCountMap.getOrDefault(code, 0);
            }
            if ("DP".equals(u) && !args.isEmpty()) {
                String code = String.valueOf(args.get(0)).trim().toUpperCase(Locale.ROOT);
                return (double) defectPointMap.getOrDefault(code, 0);
            }
            return null;
        };

        // 4. Evaluate SCORE
        double score = 0.0;
        try {
            Object sRes = ExpressionEvaluator.evaluate(cfg.scoreExpr, vars, resolver);
            score = ExpressionEvaluator.toDouble(sRes);
            score = Math.round(score * 100.0) / 100.0;
        } catch (Exception e) {
            log.warn("Error evaluating scoreExpr '{}' for customer '{}': {}", cfg.scoreExpr, cfg.customer, e.getMessage());
        }
        vars.put("SCORE", score);

        // 5. Evaluate PASS condition
        boolean pass = false;
        try {
            Object pRes = ExpressionEvaluator.evaluate(cfg.passExpr, vars, resolver);
            pass = ExpressionEvaluator.toBool(pRes);
        } catch (Exception e) {
            log.warn("Error evaluating passExpr '{}' for customer '{}': {}", cfg.passExpr, cfg.customer, e.getMessage());
        }

        // 6. Evaluate Fail Rules
        List<String> failReasons = new ArrayList<>();
        if (cfg.failRules != null) {
            for (FailRule rule : cfg.failRules) {
                if (rule.expr == null || rule.expr.isBlank()) continue;
                try {
                    Object fRes = ExpressionEvaluator.evaluate(rule.expr, vars, resolver);
                    if (ExpressionEvaluator.toBool(fRes)) {
                        pass = false;
                        failReasons.add(rule.message != null && !rule.message.isBlank() ? rule.message : "Vi phạm quy tắc: " + rule.expr);
                    }
                } catch (Exception e) {
                    log.warn("Error evaluating fail rule '{}': {}", rule.expr, e.getMessage());
                }
            }
        }

        String status = pass ? "P" : "F";
        return new EvaluationResult(
            score,
            status,
            cfg.scoreExpr,
            cfg.passExpr,
            failReasons,
            vars,
            cfg.customer,
            cfg.allowedPoints != null ? cfg.allowedPoints : "1,2,3,4"
        );
    }

    // ============================================================
    // CRUD & ADMIN API
    // ============================================================

    public List<Map<String, Object>> getAllConfigs() {
        String sql =
            "WITH RankedVer AS ( " +
            "    SELECT v.*, ROW_NUMBER() OVER (PARTITION BY v.CfgId ORDER BY v.EffectiveFrom DESC, v.Id DESC) as rn " +
            "    FROM InlineFBCustScoreVer v WITH(NOLOCK) " +
            ") " +
            "SELECT c.Id, c.Customer, c.AllowedPoints, c.YardSource, c.WidthSource, c.IsActive, " +
            "       c.CreatedBy, c.CreatedDate, c.UpdatedBy, c.UpdatedDate, " +
            "       v.ScoreExpr, v.PassExpr, v.FailRules, v.EffectiveFrom, v.Note " +
            "FROM InlineFBCustScoreCfg c WITH(NOLOCK) " +
            "LEFT JOIN RankedVer v ON c.Id = v.CfgId AND v.rn = 1 " +
            "ORDER BY CASE WHEN c.Customer = 'DEFAULT' THEN 0 ELSE 1 END, c.Customer";

        return jdbcTemplate.queryForList(sql);
    }

    public Map<String, Object> getConfig(int id) {
        List<Map<String, Object>> list = jdbcTemplate.queryForList(
            "SELECT c.*, v.ScoreExpr, v.PassExpr, v.FailRules, v.EffectiveFrom, v.Note " +
            "FROM InlineFBCustScoreCfg c WITH(NOLOCK) " +
            "OUTER APPLY ( " +
            "    SELECT TOP 1 * FROM InlineFBCustScoreVer v WITH(NOLOCK) " +
            "    WHERE v.CfgId = c.Id ORDER BY v.EffectiveFrom DESC, v.Id DESC " +
            ") v WHERE c.Id = ?", id);
        if (list.isEmpty()) throw new BadRequestException("Không tìm thấy cấu hình #" + id);
        return list.get(0);
    }

    @Transactional
    public Map<String, Object> saveConfig(Map<String, Object> req, String username) {
        String customer = req.get("customer") != null ? req.get("customer").toString().trim() : "";
        if (customer.isEmpty()) throw new BadRequestException("Tên khách hàng không được để trống");

        String scoreExpr = req.get("scoreExpr") != null ? req.get("scoreExpr").toString().trim() : "";
        String passExpr = req.get("passExpr") != null ? req.get("passExpr").toString().trim() : "";
        if (scoreExpr.isEmpty()) throw new BadRequestException("Công thức tính điểm (SCORE) không được để trống");
        if (passExpr.isEmpty()) throw new BadRequestException("Điều kiện PASS không được để trống");

        // Validate syntax
        try {
            ExpressionEvaluator.validateSyntax(scoreExpr);
        } catch (Exception e) {
            throw new BadRequestException("Lỗi cú pháp công thức tính điểm (SCORE): " + e.getMessage());
        }
        try {
            ExpressionEvaluator.validateSyntax(passExpr);
        } catch (Exception e) {
            throw new BadRequestException("Lỗi cú pháp điều kiện PASS: " + e.getMessage());
        }

        String failRulesJson = "[]";
        if (req.get("failRules") != null) {
            try {
                Object fr = req.get("failRules");
                if (fr instanceof String) {
                    failRulesJson = (String) fr;
                } else {
                    failRulesJson = objectMapper.writeValueAsString(fr);
                }
                List<FailRule> rules = parseFailRules(failRulesJson);
                for (FailRule rule : rules) {
                    if (rule.expr != null && !rule.expr.isBlank()) {
                        ExpressionEvaluator.validateSyntax(rule.expr);
                    }
                }
            } catch (BadRequestException bre) {
                throw bre;
            } catch (Exception e) {
                throw new BadRequestException("Cấu trúc luật FAIL không hợp lệ: " + e.getMessage());
            }
        }

        String allowedPoints = req.get("allowedPoints") != null ? req.get("allowedPoints").toString().trim() : "1,2,3,4";
        String yardSource = req.get("yardSource") != null ? req.get("yardSource").toString().trim() : "PACKING";
        String widthSource = req.get("widthSource") != null ? req.get("widthSource").toString().trim() : "PACKING";
        boolean isActive = req.get("isActive") == null || ExpressionEvaluator.toBool(req.get("isActive"));
        String note = req.get("note") != null ? req.get("note").toString().trim() : "";
        String effectiveFrom = req.get("effectiveFrom") != null ? req.get("effectiveFrom").toString().trim() : LocalDate.now().toString();

        Integer id = req.get("id") != null ? ((Number) req.get("id")).intValue() : null;

        if (id == null || id == 0) {
            // Check duplicate customer
            Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM InlineFBCustScoreCfg WHERE Customer = ?", Integer.class, customer);
            if (count != null && count > 0) {
                throw new BadRequestException("Khách hàng '" + customer + "' đã tồn tại");
            }
            jdbcTemplate.update(
                "INSERT INTO InlineFBCustScoreCfg (Customer, AllowedPoints, YardSource, WidthSource, IsActive, CreatedBy, CreatedDate) " +
                "VALUES (?, ?, ?, ?, ?, ?, GETDATE())",
                customer, allowedPoints, yardSource, widthSource, isActive ? 1 : 0, username);
            id = jdbcTemplate.queryForObject("SELECT SCOPE_IDENTITY()", Integer.class);
        } else {
            jdbcTemplate.update(
                "UPDATE InlineFBCustScoreCfg SET Customer = ?, AllowedPoints = ?, YardSource = ?, WidthSource = ?, IsActive = ?, UpdatedBy = ?, UpdatedDate = GETDATE() " +
                "WHERE Id = ?",
                customer, allowedPoints, yardSource, widthSource, isActive ? 1 : 0, username, id);
        }

        // Insert new version
        jdbcTemplate.update(
            "INSERT INTO InlineFBCustScoreVer (CfgId, ScoreExpr, PassExpr, FailRules, EffectiveFrom, Note, CreatedBy, CreatedDate) " +
            "VALUES (?, ?, ?, ?, ?, ?, ?, GETDATE())",
            id, scoreExpr, passExpr, failRulesJson, effectiveFrom, note, username);

        invalidateCache();
        return getConfig(id);
    }

    public List<Map<String, Object>> getConfigHistory(int cfgId) {
        return jdbcTemplate.queryForList(
            "SELECT v.*, c.Customer FROM InlineFBCustScoreVer v WITH(NOLOCK) " +
            "JOIN InlineFBCustScoreCfg c WITH(NOLOCK) ON v.CfgId = c.Id " +
            "WHERE v.CfgId = ? ORDER BY v.EffectiveFrom DESC, v.Id DESC", cfgId);
    }

    public Map<String, Object> preview(Map<String, Object> req) {
        String scoreExpr = req.get("scoreExpr") != null ? req.get("scoreExpr").toString().trim() : "";
        String passExpr = req.get("passExpr") != null ? req.get("passExpr").toString().trim() : "";

        @SuppressWarnings("unchecked")
        Map<String, Object> inputVars = (Map<String, Object>) req.get("variables");
        if (inputVars == null) inputVars = new HashMap<>();

        Map<String, Object> vars = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : inputVars.entrySet()) {
            vars.put(e.getKey().toUpperCase(Locale.ROOT), e.getValue());
        }

        // Evaluate SCORE
        double score = 0.0;
        String scoreErr = null;
        try {
            Object sRes = ExpressionEvaluator.evaluate(scoreExpr, vars, null);
            score = ExpressionEvaluator.toDouble(sRes);
            score = Math.round(score * 100.0) / 100.0;
        } catch (Exception e) {
            scoreErr = e.getMessage();
        }
        vars.put("SCORE", score);

        // Evaluate PASS
        boolean pass = false;
        String passErr = null;
        try {
            Object pRes = ExpressionEvaluator.evaluate(passExpr, vars, null);
            pass = ExpressionEvaluator.toBool(pRes);
        } catch (Exception e) {
            passErr = e.getMessage();
        }

        // Evaluate fail rules
        List<String> triggeredFailRules = new ArrayList<>();
        List<String> ruleErrors = new ArrayList<>();
        if (req.get("failRules") != null) {
            try {
                String rulesJson = req.get("failRules") instanceof String
                    ? (String) req.get("failRules")
                    : objectMapper.writeValueAsString(req.get("failRules"));
                List<FailRule> rules = parseFailRules(rulesJson);
                for (FailRule rule : rules) {
                    if (rule.expr == null || rule.expr.isBlank()) continue;
                    try {
                        Object rRes = ExpressionEvaluator.evaluate(rule.expr, vars, null);
                        if (ExpressionEvaluator.toBool(rRes)) {
                            pass = false;
                            triggeredFailRules.add(rule.message != null ? rule.message : rule.expr);
                        }
                    } catch (Exception ex) {
                        ruleErrors.add("Luật '" + rule.expr + "': " + ex.getMessage());
                    }
                }
            } catch (Exception e) {
                ruleErrors.add("Parse error: " + e.getMessage());
            }
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("score", score);
        res.put("status", pass ? "P" : "F");
        res.put("scoreError", scoreErr);
        res.put("passError", passErr);
        res.put("triggeredFailRules", triggeredFailRules);
        res.put("ruleErrors", ruleErrors);
        res.put("variables", vars);
        return res;
    }

    private static Double toDouble(Object o) {
        if (o == null) return null;
        if (o instanceof Number n) return n.doubleValue();
        String s = o.toString().trim().replace(',', '.');
        if (s.isEmpty()) return null;
        try { return Double.parseDouble(s); } catch (NumberFormatException e) { return null; }
    }

    private static int toInt(Object o) {
        Double d = toDouble(o);
        return d == null ? 0 : (int) Math.round(d);
    }
}
