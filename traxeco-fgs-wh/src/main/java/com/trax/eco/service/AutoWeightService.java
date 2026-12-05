package com.trax.eco.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CompletableFuture;

@Service
public class AutoWeightService {

    private static final Logger log = LoggerFactory.getLogger(AutoWeightService.class);

    private static final String TPRO_CONFIG_KEY = "TPRO_WEIGH_API";
    private static final String DEFAULT_TPRO_WEIGH_API_URL = "http://172.17.100.191/a1a-pro/api/v1/fgwh/weigh";
    private static final String DEFAULT_TPRO_API_KEY = "tpro_sec_key_610c4a7c331cfc2d80cbd5981e0e201e";
    private static final DateTimeFormatter SQL_DT_FMT = DateTimeFormatter.ofPattern("yyyyMMdd HH:mm:ss");
    private static final DateTimeFormatter DISPLAY_DT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final HttpClient tproHttpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private FgsAuditTracker auditTracker;

    public static class TProConfig {
        public String apiUrl = DEFAULT_TPRO_WEIGH_API_URL;
        public String apiKey = DEFAULT_TPRO_API_KEY;
        public boolean isActive = true;
    }

    public TProConfig loadTProConfig() {
        TProConfig cfg = new TProConfig();
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT TOP 1 IPSERVER, DetailDescpt, ForceUpdate FROM dbo.InlineQCSystem WITH (NOLOCK) WHERE Descpt = ?",
                    TPRO_CONFIG_KEY
            );
            if (!rows.isEmpty()) {
                Map<String, Object> r = rows.get(0);
                String dbUrl = r.get("IPSERVER") != null ? r.get("IPSERVER").toString().trim() : "";
                String dbKey = r.get("DetailDescpt") != null ? r.get("DetailDescpt").toString().trim() : "";
                String dbAct = r.get("ForceUpdate") != null ? r.get("ForceUpdate").toString().trim() : "1";

                if (!dbUrl.isEmpty()) cfg.apiUrl = dbUrl;
                if (!dbKey.isEmpty()) cfg.apiKey = dbKey;
                cfg.isActive = !("0".equals(dbAct) || "false".equalsIgnoreCase(dbAct));
            }
        } catch (Exception e) {
            log.warn("Failed to load TPRO_WEIGH_API config from InlineQCSystem, using defaults: {}", e.getMessage());
        }
        return cfg;
    }

    public Map<String, Object> getPublicTProConfig() {
        TProConfig cfg = loadTProConfig();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("apiUrl", cfg.apiUrl);
        result.put("isActive", cfg.isActive);
        result.put("hasApiKey", cfg.apiKey != null && !cfg.apiKey.isBlank());
        return result;
    }

    public Map<String, Object> recordWeight(Map<String, Object> payload, String username) {
        String ctnBarCode = getStr(payload.get("ctnBarCode")).trim();
        String wghtUnit = getStr(payload.get("wghtUnit")).trim();
        if (wghtUnit.isEmpty()) wghtUnit = "KG";
        String facNm = getStr(payload.get("facNm")).trim();
        boolean chkScanMD = payload.get("chkScanMD") == null || Boolean.parseBoolean(payload.get("chkScanMD").toString());
        int cusStrCutPos = getInt(payload.get("cusStrCutPos"), 0);
        int cusCTNSerLn = getInt(payload.get("cusCTNSerLn"), 0);

        if (ctnBarCode.isEmpty()) {
            throw new IllegalArgumentException("CTNBarCode is required");
        }

        String weightRaw = getStr(payload.get("actualWght")).replace(",", ".").trim();
        double weightVal;
        try {
            weightVal = Double.parseDouble(weightRaw);
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid weight value: " + weightRaw);
        }
        if (weightVal <= 0) {
            throw new IllegalArgumentException("Weight must be greater than 0");
        }

        LocalDateTime now = LocalDateTime.now();
        String sysCreateDate = now.format(SQL_DT_FMT);
        String weightStr = String.format(Locale.US, "%.3f", weightVal).replaceAll("0+$", "").replaceAll("\\.$", "");

        // 1. Insert into InlineFGsWHCTNActWght (matching WeighAuto_TPRO, explicit VARCHAR avoids NVARCHAR conversion)
        jdbcTemplate.update(
                "INSERT INTO dbo.InlineFGsWHCTNActWght (CTNBarCode, ActualWght, WghtUnit, FacNm, CreatedBy, SysCreateDate, Remark1) " +
                        "VALUES (CAST(? AS VARCHAR(100)), CAST(? AS VARCHAR(50)), CAST(? AS VARCHAR(20)), CAST(? AS VARCHAR(20)), CAST(? AS VARCHAR(50)), ?, NULL)",
                ctnBarCode, weightStr, wghtUnit, facNm, username, sysCreateDate
        );

        // 2. Lookup in InlineFGsWHCTNMaster for PONo, CTNSeriNo and MD scan check
        // IMPORTANT: CAST(? AS VARCHAR(100)) prevents SQL Server NVARCHAR->VARCHAR implicit conversion (index scan!)
        String poNo = "";
        String uccCode = "";
        boolean foundInMaster = false;
        try {
            List<Map<String, Object>> masterRows = jdbcTemplate.queryForList(
                    "SELECT TOP 1 RecNo, PONo, CTNSeriNo FROM dbo.InlineFGsWHCTNMaster WITH (NOLOCK) WHERE CTNBarCode = CAST(? AS VARCHAR(100))",
                    ctnBarCode
            );
            if (!masterRows.isEmpty()) {
                foundInMaster = true;
                Map<String, Object> rMaster = masterRows.get(0);
                poNo = rMaster.get("PONo") != null ? rMaster.get("PONo").toString().trim() : "";
                uccCode = rMaster.get("CTNSeriNo") != null ? rMaster.get("CTNSeriNo").toString().trim() : "";
            }
        } catch (Exception e) {
            log.warn("Error querying InlineFGsWHCTNMaster for {}: {}", ctnBarCode, e.getMessage());
        }

        boolean warningNotScannedMD = chkScanMD && !foundInMaster;

        // 3. Fallback for uccCode if not found in InlineFGsWHCTNMaster
        if (uccCode.isEmpty() && !ctnBarCode.isEmpty()) {
            if (cusStrCutPos > 0 && cusCTNSerLn > 0 && ctnBarCode.length() >= (cusStrCutPos - 1 + cusCTNSerLn)) {
                uccCode = ctnBarCode.substring(cusStrCutPos - 1, cusStrCutPos - 1 + cusCTNSerLn);
            } else {
                uccCode = ctnBarCode;
            }
        }

        // 4. Push weight data to T-PRO API asynchronously (non-blocking)
        pushWeightToTProAsync(ctnBarCode, poNo, uccCode, weightVal, facNm, username);

        // 5. Audit log asynchronously so response returns immediately
        final String auditDetail = String.format(Locale.US,
                "AutoWeight CTN=%s, Weight=%s %s, PO=%s, UCC=%s, Fac=%s, MD=%s",
                ctnBarCode, weightStr, wghtUnit, poNo, uccCode, facNm,
                warningNotScannedMD ? "NOT_SCANNED" : "OK");
        CompletableFuture.runAsync(() -> auditTracker.log(username, "WEIGHT", auditDetail));

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", true);
        resp.put("ctnBarCode", ctnBarCode);
        resp.put("actualWght", weightVal);
        resp.put("weightStr", weightStr);
        resp.put("wghtUnit", wghtUnit);
        resp.put("facNm", facNm);
        resp.put("poNo", poNo);
        resp.put("uccCode", uccCode);
        resp.put("foundInMaster", foundInMaster);
        resp.put("warningNotScannedMD", warningNotScannedMD);
        resp.put("createdBy", username);
        resp.put("timestamp", now.format(DISPLAY_DT_FMT));
        return resp;
    }

    public Map<String, Object> retryTProSync(Map<String, Object> payload, String username) {
        String ctnBarCode = getStr(payload.get("ctnBarCode")).trim();
        String poNo = getStr(payload.get("poNo")).trim();
        String uccCode = getStr(payload.get("uccCode")).trim();
        String facNm = getStr(payload.get("facNm")).trim();
        double weightVal = Double.parseDouble(getStr(payload.get("actualWght")).replace(",", ".").trim());

        if (poNo.isEmpty() || uccCode.isEmpty()) {
            List<Map<String, Object>> masterRows = jdbcTemplate.queryForList(
                    "SELECT TOP 1 PONo, CTNSeriNo FROM dbo.InlineFGsWHCTNMaster WITH (NOLOCK) WHERE CTNBarCode = CAST(? AS VARCHAR(100))",
                    ctnBarCode
            );
            if (!masterRows.isEmpty()) {
                if (poNo.isEmpty() && masterRows.get(0).get("PONo") != null) {
                    poNo = masterRows.get(0).get("PONo").toString().trim();
                }
                if (uccCode.isEmpty() && masterRows.get(0).get("CTNSeriNo") != null) {
                    uccCode = masterRows.get(0).get("CTNSeriNo").toString().trim();
                }
            }
        }

        return pushWeightToTProSync(ctnBarCode, poNo, uccCode, weightVal, facNm, username);
    }

    private void pushWeightToTProAsync(String ctnBarCode, String poNo, String uccCode, double weight, String facNm, String createdBy) {
        CompletableFuture.runAsync(() -> pushWeightToTProSync(ctnBarCode, poNo, uccCode, weight, facNm, createdBy));
    }

    private Map<String, Object> pushWeightToTProSync(String ctnBarCode, String poNo, String uccCode, double weight, String facNm, String createdBy) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (poNo == null || poNo.isBlank() || uccCode == null || uccCode.isBlank()) {
            logTProApiToSql(ctnBarCode, poNo, uccCode, weight, "SKIP", 0, "", "Missing poNo or uccCode", facNm, createdBy);
            result.put("status", "SKIP");
            result.put("httpCode", 0);
            result.put("message", "Missing poNo or uccCode");
            return result;
        }

        String json = "{\"poNo\":\"" + escapeJson(poNo) + "\",\"uccCode\":\"" + escapeJson(uccCode) + "\",\"weight\":" + String.format(Locale.US, "%s", weight) + "}";
        try {
            TProConfig cfg = loadTProConfig();
            if (!cfg.isActive) {
                result.put("status", "DISABLED");
                result.put("httpCode", 0);
                result.put("message", "T-PRO sync is disabled in InlineQCSystem");
                return result;
            }

            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(cfg.apiUrl))
                    .timeout(Duration.ofSeconds(5))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json));

            if (cfg.apiKey != null && !cfg.apiKey.isBlank()) {
                reqBuilder.header("X-API-KEY", cfg.apiKey);
            }

            HttpResponse<String> resp = tproHttpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofString());
            int code = resp.statusCode();
            String respBody = resp.body() != null ? resp.body() : "";
            String st = (code >= 200 && code < 300) ? "OK" : "FAIL";
            logTProApiToSql(ctnBarCode, poNo, uccCode, weight, st, code, json, respBody, facNm, createdBy);

            result.put("status", st);
            result.put("httpCode", code);
            result.put("message", respBody);
            return result;
        } catch (Exception ex) {
            String msg = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
            logTProApiToSql(ctnBarCode, poNo, uccCode, weight, "ERROR", 0, json, msg, facNm, createdBy);
            result.put("status", "ERROR");
            result.put("httpCode", 0);
            result.put("message", msg);
            return result;
        }
    }

    private void logTProApiToSql(String ctnBarCode, String poNo, String uccCode, double weight,
                                 String status, int httpCode, String requestJson, String responseText,
                                 String facNm, String createdBy) {
        try {
            jdbcTemplate.update(
                    "INSERT INTO dbo.InlineFGsWHCTNActWght_TProApiLog " +
                            "(CTNBarCode, PONo, UccCode, Weight, Status, HttpCode, RequestJson, ResponseText, FacNm, CreatedBy, CreatedDate) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, GETDATE())",
                    ctnBarCode,
                    poNo != null ? poNo : "",
                    uccCode != null ? uccCode : "",
                    weight,
                    status,
                    httpCode,
                    requestJson != null ? requestJson : "",
                    responseText != null ? responseText : "",
                    facNm != null ? facNm : "",
                    createdBy != null ? createdBy : ""
            );
        } catch (Exception e) {
            log.error("Failed to insert InlineFGsWHCTNActWght_TProApiLog for {}: {}", ctnBarCode, e.getMessage());
        }
    }

    public List<Map<String, Object>> getTodayHistory(String dateStr, String facNm, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 500));
        LocalDate targetDate;
        try {
            targetDate = (dateStr != null && !dateStr.isBlank()) ? LocalDate.parse(dateStr.trim()) : LocalDate.now();
        } catch (Exception e) {
            targetDate = LocalDate.now();
        }
        String dayStart = targetDate.format(DateTimeFormatter.ofPattern("yyyyMMdd")) + " 00:00:00";
        String nextDayStart = targetDate.plusDays(1).format(DateTimeFormatter.ofPattern("yyyyMMdd")) + " 00:00:00";

        // SQL Server 2008 compatible (NO TRY_CONVERT!) & sargable range filter on SysCreateDate
        StringBuilder sql = new StringBuilder();
        sql.append("SELECT TOP ").append(safeLimit).append(" ");
        sql.append("w.CTNBarCode, w.ActualWght, w.WghtUnit, w.FacNm, w.CreatedBy, ");
        sql.append("CONVERT(VARCHAR(19), w.SysCreateDate, 120) AS SysCreateDate, ");
        sql.append("ISNULL(l.PONo, m.PONo) AS PONo, ");
        sql.append("ISNULL(l.UccCode, m.CTNSeriNo) AS UccCode, ");
        sql.append("l.Status AS TProStatus, l.HttpCode AS TProHttpCode, l.ResponseText AS TProResponse, ");
        sql.append("CASE WHEN m.RecNo IS NOT NULL THEN 1 ELSE 0 END AS FoundInMaster ");
        sql.append("FROM dbo.InlineFGsWHCTNActWght w WITH (NOLOCK) ");
        sql.append("OUTER APPLY (SELECT TOP 1 RecNo, PONo, CTNSeriNo FROM dbo.InlineFGsWHCTNMaster WITH (NOLOCK) WHERE CTNBarCode = w.CTNBarCode) m ");
        sql.append("OUTER APPLY (SELECT TOP 1 PONo, UccCode, Status, HttpCode, ResponseText FROM dbo.InlineFGsWHCTNActWght_TProApiLog WITH (NOLOCK) WHERE CTNBarCode = w.CTNBarCode ORDER BY CreatedDate DESC) l ");
        sql.append("WHERE w.SysCreateDate >= ? AND w.SysCreateDate < ? ");

        List<Object> params = new ArrayList<>();
        params.add(dayStart);
        params.add(nextDayStart);

        if (facNm != null && !facNm.isBlank() && !"ALL".equalsIgnoreCase(facNm.trim())) {
            sql.append("AND w.FacNm = CAST(? AS VARCHAR(20)) ");
            params.add(facNm.trim());
        }

        sql.append("ORDER BY w.SysCreateDate DESC");

        return jdbcTemplate.queryForList(sql.toString(), params.toArray());
    }

    private String getStr(Object obj) {
        return obj == null ? "" : obj.toString();
    }

    private int getInt(Object obj, int fallback) {
        if (obj == null) return fallback;
        try {
            return Integer.parseInt(obj.toString().trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private String escapeJson(String s) {
        if (s == null || s.isEmpty()) return "";
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\r", "")
                .replace("\n", "");
    }
}
