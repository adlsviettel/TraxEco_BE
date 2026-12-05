package com.trax.eco.kardex.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.trax.eco.kardex.dto.KardexInventoryRequest;
import com.trax.eco.kardex.dto.KardexSearchRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Executes Kardex PowerPick overview report stored procedures on Linked Server 192.168.1.248
 * via the primary SQL Server 192.168.1.245 connection.
 */
@Service
public class KardexReportService {

    private static final Logger log = LoggerFactory.getLogger(KardexReportService.class);
    private static final DateTimeFormatter ISO_DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
    private static final Set<String> ALLOWED_FIELDS = Set.of("FactoryCode", "MachineCode", "FromDate", "ToDate");
    private static final Pattern SAFE_IDENTIFIER = Pattern.compile("^[A-Za-z0-9._-]+$");
    private static final Pattern SAFE_VALUE_CHARS = Pattern.compile("^[A-Za-z0-9_\\-/:.+\\s]{1,100}$");
    private static final Pattern ISO_DATE = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}$");

    private final DataSource dataSource;
    private final ObjectMapper objectMapper;

    @Value("${app.kardex.linked-server:192.168.1.248}")
    private String linkedServer;

    @Value("${app.kardex.database:PowerPick}")
    private String databaseName;

    @Value("${app.kardex.schema:kar}")
    private String schemaName;

    public KardexReportService(DataSource dataSource, ObjectMapper objectMapper) {
        this.dataSource = dataSource;
        this.objectMapper = objectMapper;
    }

    public List<Map<String, Object>> getInboundOverview(KardexSearchRequest req) {
        return executeReportSp("usp_Report_Overview_Inbound", req, true);
    }

    public List<Map<String, Object>> getPickOverview(KardexSearchRequest req) {
        return executeReportSp("usp_Report_Overview_Pick", req, true);
    }

    public List<Map<String, Object>> getInventoryOverview(KardexInventoryRequest req) {
        KardexSearchRequest adapted = new KardexSearchRequest();
        if (req != null) {
            adapted.setFactoryCode(req.getFactoryCode());
            adapted.setMachineCode(req.getMachineCode());
            adapted.setJsonDataSearch(req.getJsonDataSearch());
            adapted.setSearchText(req.getSearchText());
            adapted.setPageIndex(req.getPageIndex());
            adapted.setPageSize(req.getPageSize());
        }
        return executeReportSp("usp_Report_Overview_Inventory", adapted, false);
    }

    private List<Map<String, Object>> executeReportSp(String spName, KardexSearchRequest req, boolean supportsDateRange) {
        KardexSearchRequest safeReq = req != null ? req : new KardexSearchRequest();
        String jsonDataSearch = buildSanitizedJsonDataSearch(safeReq, supportsDateRange);
        String searchText = safeReq.getSearchText() != null ? safeReq.getSearchText().trim() : "";
        if (searchText.length() > 225) {
            searchText = searchText.substring(0, 225);
        }
        int pageIndex = safeReq.getPageIndex() != null ? safeReq.getPageIndex() : 0;
        int pageSize = safeReq.getPageSize() != null ? safeReq.getPageSize() : 20;
        if (pageSize <= 0) {
            pageSize = 20;
        } else if (pageSize > 100000) {
            pageSize = 100000;
        }

        String qualifiedProc = buildQualifiedProcName(spName);
        String sql = "EXEC " + qualifiedProc + " @pJSONDataSearch = ?, @pSearchText = ?, @pPageIndex = ?, @pPageSize = ?";

        long startMs = System.currentTimeMillis();
        List<Map<String, Object>> rows = new ArrayList<>();

        try (Connection conn = dataSource.getConnection()) {
            // Linked-server RPC calls fail with MSDTC error 8501 if executed inside an implicit transaction.
            if (!conn.getAutoCommit()) {
                conn.setAutoCommit(true);
            }
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setQueryTimeout(60);
                ps.setFetchSize(500);
                ps.setNString(1, jsonDataSearch);
                ps.setNString(2, searchText);
                ps.setInt(3, pageIndex);
                ps.setInt(4, pageSize);

                boolean hasResultSet = ps.execute();
                while (!hasResultSet && ps.getUpdateCount() != -1) {
                    hasResultSet = ps.getMoreResults();
                }
                if (hasResultSet) {
                    try (ResultSet rs = ps.getResultSet()) {
                        ResultSetMetaData meta = rs.getMetaData();
                        int colCount = meta.getColumnCount();
                        String[] colNames = new String[colCount];
                        for (int i = 1; i <= colCount; i++) {
                            colNames[i - 1] = meta.getColumnLabel(i);
                        }
                        while (rs.next()) {
                            Map<String, Object> row = new LinkedHashMap<>(colCount * 2);
                            for (int i = 1; i <= colCount; i++) {
                                Object val = rs.getObject(i);
                                row.put(colNames[i - 1], normalizeValue(val));
                            }
                            rows.add(row);
                        }
                    }
                }
            }
            log.debug("Executed {} in {} ms -> {} rows (pageIndex={}, pageSize={})",
                    spName, System.currentTimeMillis() - startMs, rows.size(), pageIndex, pageSize);
            return rows;
        } catch (SQLException e) {
            log.error("SQL error executing {} via linked server [{}]: {}", spName, linkedServer, e.getMessage(), e);
            throw new IllegalStateException("Failed to execute Kardex report procedure " + spName + ": " + e.getMessage(), e);
        }
    }

    private String buildQualifiedProcName(String spName) {
        String srv = sanitizeIdentifier(linkedServer, "192.168.1.248");
        String db = sanitizeIdentifier(databaseName, "PowerPick");
        String sch = sanitizeIdentifier(schemaName, "kar");
        String proc = sanitizeIdentifier(spName, spName);
        return "[" + srv + "].[" + db + "].[" + sch + "].[" + proc + "]";
    }

    private String sanitizeIdentifier(String raw, String fallback) {
        String val = (raw == null || raw.isBlank()) ? fallback : raw.trim();
        if (!SAFE_IDENTIFIER.matcher(val).matches()) {
            throw new IllegalArgumentException("Invalid SQL identifier: " + val);
        }
        return val;
    }

    /**
     * Builds the @pJSONDataSearch JSON array expected by PowerPick SPs:
     * [{"SearchField":"FactoryCode","SearchValues":"A1AF1"}, ...]
     * Validates field names and sanitizes values because the remote SP concatenates them into dynamic SQL.
     */
    private String buildSanitizedJsonDataSearch(KardexSearchRequest req, boolean supportsDateRange) {
        Map<String, String> criteriaMap = new LinkedHashMap<>();

        // 1. Parse explicit jsonDataSearch if provided (either JSON string or List of maps/objects)
        if (req.getJsonDataSearch() != null) {
            List<Map<String, Object>> parsed = parseRawCriteria(req.getJsonDataSearch());
            for (Map<String, Object> item : parsed) {
                String field = extractField(item, "SearchField", "searchField");
                String value = extractField(item, "SearchValues", "searchValues");
                if (field != null && value != null && !value.isBlank()) {
                    putValidatedCriterion(criteriaMap, field.trim(), value.trim(), supportsDateRange);
                }
            }
        }

        // 2. Apply flat query/body parameters (override if explicitly provided)
        putIfPresent(criteriaMap, "FactoryCode", req.getFactoryCode(), supportsDateRange);
        putIfPresent(criteriaMap, "MachineCode", req.getMachineCode(), supportsDateRange);
        if (supportsDateRange) {
            putIfPresent(criteriaMap, "FromDate", req.getFromDate(), true);
            putIfPresent(criteriaMap, "ToDate", req.getToDate(), true);
        }

        // 3. Serialize to SP-expected JSON array
        List<Map<String, String>> out = new ArrayList<>(criteriaMap.size());
        for (Map.Entry<String, String> entry : criteriaMap.entrySet()) {
            Map<String, String> obj = new LinkedHashMap<>(2);
            obj.put("SearchField", entry.getKey());
            obj.put("SearchValues", entry.getValue());
            out.add(obj);
        }

        try {
            return objectMapper.writeValueAsString(out);
        } catch (Exception e) {
            throw new IllegalArgumentException("Failed to serialize pJSONDataSearch: " + e.getMessage(), e);
        }
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> parseRawCriteria(Object raw) {
        try {
            if (raw instanceof String str) {
                String trimmed = str.trim();
                if (trimmed.isEmpty() || "[]".equals(trimmed)) {
                    return List.of();
                }
                return objectMapper.readValue(trimmed, new TypeReference<List<Map<String, Object>>>() {});
            }
            if (raw instanceof List<?> list) {
                List<Map<String, Object>> result = new ArrayList<>(list.size());
                for (Object elem : list) {
                    if (elem instanceof Map<?, ?> map) {
                        result.add((Map<String, Object>) map);
                    } else if (elem != null) {
                        result.add(objectMapper.convertValue(elem, new TypeReference<Map<String, Object>>() {}));
                    }
                }
                return result;
            }
            return List.of();
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid jsonDataSearch format. Expected JSON array of {SearchField, SearchValues}.", e);
        }
    }

    private String extractField(Map<String, Object> map, String primary, String fallback) {
        Object v = map.get(primary);
        if (v == null) {
            v = map.get(fallback);
        }
        return v != null ? String.valueOf(v) : null;
    }

    private void putIfPresent(Map<String, String> map, String field, String value, boolean supportsDateRange) {
        if (value != null && !value.trim().isEmpty()) {
            putValidatedCriterion(map, field, value.trim(), supportsDateRange);
        }
    }

    private void putValidatedCriterion(Map<String, String> map, String field, String value, boolean supportsDateRange) {
        if (!ALLOWED_FIELDS.contains(field)) {
            throw new IllegalArgumentException("Unsupported SearchField: " + field);
        }
        if ("FromDate".equals(field) || "ToDate".equals(field)) {
            if (!supportsDateRange) {
                return;
            }
            if (!ISO_DATE.matcher(value).matches()) {
                throw new IllegalArgumentException(field + " must be in YYYY-MM-DD format: " + value);
            }
            LocalDate.parse(value); // validate real calendar date
            map.put(field, value);
            return;
        }
        if (value.contains("'") || value.contains(";") || value.contains("--") || !SAFE_VALUE_CHARS.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid characters in " + field + ": " + value);
        }
        map.put(field, value);
    }

    private Object normalizeValue(Object val) {
        if (val == null) {
            return null;
        }
        if (val instanceof Timestamp ts) {
            return ts.toLocalDateTime().format(ISO_DATE_TIME);
        }
        if (val instanceof java.sql.Date d) {
            return d.toLocalDate().toString();
        }
        if (val instanceof BigDecimal bd) {
            BigDecimal stripped = bd.stripTrailingZeros();
            if (stripped.scale() <= 0) {
                try {
                    return stripped.longValueExact();
                } catch (ArithmeticException ignored) {
                    return stripped;
                }
            }
            return stripped;
        }
        return val;
    }
}
