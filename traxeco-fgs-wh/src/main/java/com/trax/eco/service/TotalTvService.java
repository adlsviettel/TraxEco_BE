package com.trax.eco.service;

import com.trax.eco.dto.totaltv.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.*;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.Date;

@Service
public class TotalTvService {

    private static final Logger logger = LoggerFactory.getLogger(TotalTvService.class);

    private static final String[] TIME_SLOTS = {
            "07:30 - 08:30", "08:30 - 09:30", "09:30 - 10:30", "10:30 - 11:30",
            "11:30 - 12:30", "13:00 - 14:00", "14:00 - 15:00", "15:00 - 16:00",
            "16:00 - 17:00", "17:00 - 18:00", "18:00 - 19:00", "19:00 - 20:00"
    };

    @Autowired
    private JdbcTemplate jdbcTemplate;

    public List<String> getAvailableFactories() {
        String sql = "SELECT DISTINCT LEFT(LTRIM(RTRIM(FacLine)), 2) AS Factory " +
                     "FROM dbo.cpdtlsdays WITH (NOLOCK) " +
                     "WHERE FacLine IS NOT NULL AND LEN(LTRIM(RTRIM(FacLine))) >= 2 " +
                     "  AND ProDate >= DATEADD(DAY, -90, GETDATE()) " +
                     "ORDER BY Factory";
        try {
            List<String> factories = jdbcTemplate.queryForList(sql, String.class);
            return factories != null ? factories : new ArrayList<>();
        } catch (Exception e) {
            logger.error("Error fetching TotalTV factories from DB: {}", e.getMessage(), e);
            return new ArrayList<>();
        }
    }

    public TotalTvDashboardDTO getTotalTvDashboardData(String factory, String dateStr) {
        String effectiveFactory = (factory != null && !factory.trim().isEmpty()) ? factory.trim().toUpperCase() : "F3";
        String effectiveDate = (dateStr != null && !dateStr.trim().isEmpty()) ? dateStr.trim() : LocalDate.now().toString();

        TotalTvDashboardDTO result = new TotalTvDashboardDTO();
        result.setFactory(effectiveFactory);
        result.setDate(effectiveDate);

        // 1. Fetch Line Performance (Table 0) & 7-Day History (Table 1) from OutputSewingMonitorScr_1
        try {
            loadProcedureData(effectiveFactory, effectiveDate, result);
        } catch (Exception e) {
            logger.error("Error executing OutputSewingMonitorScr_1 for factory={} date={}: {}",
                    effectiveFactory, effectiveDate, e.getMessage(), e);
        }

        // 2. Fetch Supermarket WIP per Line from live ScanBarcodesew & EndlineSPMKScanToLine
        try {
            List<SpmkWipDTO> spmkList = loadSpmkWip(effectiveFactory, effectiveDate, result.getLines());
            result.setSpmkWip(spmkList);
        } catch (Exception e) {
            logger.warn("Error fetching SPMK WIP for factory={}: {}", effectiveFactory, e.getMessage());
        }

        // 3. Fetch SubDepartments Efficiency
        try {
            List<SubDepartmentWipDTO> subDepts = loadSubDepartments(effectiveFactory, effectiveDate);
            result.setSubDepartments(subDepts);
        } catch (Exception e) {
            logger.warn("Error fetching SubDepartments for factory={}: {}", effectiveFactory, e.getMessage());
        }

        // 4. Calculate Summary KPIs
        calculateSummary(result);

        return result;
    }

    private void loadProcedureData(String factory, String dateStr, TotalTvDashboardDTO dashboard) {
        jdbcTemplate.execute((ConnectionCallback<Void>) con -> {
            try (CallableStatement cs = con.prepareCall("{call OutputSewingMonitorScr_1(?, ?)}")) {
                cs.setString(1, dateStr);
                cs.setString(2, factory);

                boolean isResultSet = cs.execute();
                int tableIndex = 0;

                while (true) {
                    if (isResultSet) {
                        try (ResultSet rs = cs.getResultSet()) {
                            if (tableIndex == 0) {
                                List<LinePerformanceDTO> lines = parseLinesTable(rs);
                                dashboard.setLines(lines);
                            } else if (tableIndex == 1) {
                                List<HistoryDayDTO> history = parseHistoryTable(rs, dateStr);
                                dashboard.setHistory(history);
                            }
                        }
                        tableIndex++;
                    } else {
                        if (cs.getUpdateCount() == -1) {
                            break;
                        }
                    }
                    isResultSet = cs.getMoreResults();
                }
            }
            return null;
        });

        if (dashboard.getLines() == null) {
            dashboard.setLines(new ArrayList<>());
        }
        if (dashboard.getHistory() == null) {
            dashboard.setHistory(new ArrayList<>());
        }
    }

    private List<LinePerformanceDTO> parseLinesTable(ResultSet rs) throws SQLException {
        List<LinePerformanceDTO> list = new ArrayList<>();
        while (rs.next()) {
            String facLine = rs.getString("FacLine");
            if (facLine == null || facLine.trim().isEmpty()) {
                continue;
            }

            double targetEff = round1(rs.getDouble("TargetEFF"));
            double actualEff = round1(rs.getDouble("AveEFFLine"));
            double offsetEff = round1(actualEff - targetEff);
            int actualOutput = rs.getInt("TotalPK");
            double actualRft = round1(rs.getDouble("AvgRFT"));
            double actualWft = round1(rs.getDouble("SumWFT"));
            int downtime = rs.getInt("TotalDt");
            int totalWorker = rs.getInt("TotalWorker");
            double totalEarned = round1(rs.getDouble("TotalEarned"));

            LinePerformanceDTO dto = new LinePerformanceDTO(
                    facLine, targetEff, actualEff, offsetEff,
                    actualOutput, actualRft, actualWft,
                    downtime, totalWorker, totalEarned
            );
            list.add(dto);
        }

        // Sort lines alphabetically/numerically
        list.sort(Comparator.comparing(LinePerformanceDTO::getFacLine));
        return list;
    }

    private List<HistoryDayDTO> parseHistoryTable(ResultSet rs, String todayStr) throws SQLException {
        List<HistoryDayDTO> list = new ArrayList<>();
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd");
        SimpleDateFormat labelFmt = new SimpleDateFormat("dd/MM");

        while (rs.next()) {
            double actualEff = round1(rs.getDouble("AvgEFF"));
            Timestamp proDateTs = rs.getTimestamp("ProDate");
            String dateLabel = "";
            boolean isToday = false;

            if (proDateTs != null) {
                Date d = new Date(proDateTs.getTime());
                String dStr = sdf.format(d);
                isToday = dStr.equals(todayStr);
                dateLabel = labelFmt.format(d);
            }

            long outputPcs = rs.getLong("TotalPK");
            double rftRate = round1(rs.getDouble("AveRFT"));
            double wftRate = round1(rs.getDouble("SumWFT"));
            int downtime = rs.getInt("TotalDt");

            HistoryDayDTO dto = new HistoryDayDTO(
                    dateLabel, actualEff, outputPcs, rftRate, wftRate, downtime, isToday
            );
            list.add(dto);
        }

        // Order chronologically (past -> today)
        Collections.reverse(list);
        return list;
    }

    private List<SpmkWipDTO> loadSpmkWip(String factory, String dateStr, List<LinePerformanceDTO> lines) {
        List<SpmkWipDTO> list = new ArrayList<>();
        Map<String, Long> wipMap = new LinkedHashMap<>();

        // 1. Query active Supermarket WIP bundles on each sewing line from dbo.ScanBarcodesew (STATUS = 0)
        try {
            String sql = "SELECT LTRIM(RTRIM(LINEST)) AS Line, SUM(CAST(ISNULL(QTY, 0) AS BIGINT)) AS TotalWip " +
                         "FROM dbo.ScanBarcodesew WITH (NOLOCK) " +
                         "WHERE LINEST LIKE ? AND STATUS = 0 " +
                         "  AND UPD_DATE >= DATEADD(DAY, -7, CAST(? AS DATETIME)) " +
                         "  AND UPD_DATE < DATEADD(DAY, 1, CAST(? AS DATETIME)) " +
                         "GROUP BY LTRIM(RTRIM(LINEST)) " +
                         "HAVING SUM(ISNULL(QTY, 0)) > 0 " +
                         "ORDER BY Line";
            jdbcTemplate.query(sql, rs -> {
                String line = rs.getString("Line");
                long wip = rs.getLong("TotalWip");
                if (line != null && !line.isEmpty() && wip > 0) {
                    wipMap.put(line, wip);
                }
            }, factory + "%", dateStr, dateStr);
        } catch (Exception e) {
            logger.warn("Query ScanBarcodesew SPMK WIP error: {}", e.getMessage());
        }

        // 2. If ScanBarcodesew has no entries for that date range, query EndlineSPMKScanToLine directly
        if (wipMap.isEmpty()) {
            String ouCode = "F1".equalsIgnoreCase(factory) ? "TP"
                    : "F2".equalsIgnoreCase(factory) ? "TR"
                    : "TA".equalsIgnoreCase(factory) ? "TS"
                    : factory;
            try {
                String sqlSpmk = "SELECT " +
                        "CASE OU_CODE " +
                        "  WHEN 'TR' THEN 'F2A' " +
                        "  WHEN 'TP' THEN 'F1A' " +
                        "  WHEN 'TS' THEN 'TA-' " +
                        "  ELSE OU_CODE + 'A' " +
                        "END + REPLACE(RIGHT(RTRIM(SECTION_CODE), 2), '-', '0') AS Line, " +
                        "SUM(CAST(ISNULL(QTY, 0) AS BIGINT)) AS TotalWip " +
                        "FROM dbo.EndlineSPMKScanToLine WITH (NOLOCK) " +
                        "WHERE OU_CODE = ? " +
                        "  AND CAST(DOC_DATE AS DATE) = CAST(? AS DATE) " +
                        "  AND CHARINDEX('TEST', ISNULL(PO_NO, '')) = 0 " +
                        "GROUP BY OU_CODE, SECTION_CODE " +
                        "HAVING SUM(ISNULL(QTY, 0)) > 0 " +
                        "ORDER BY Line";
                jdbcTemplate.query(sqlSpmk, rs -> {
                    String line = rs.getString("Line");
                    long wip = rs.getLong("TotalWip");
                    if (line != null && !line.isEmpty() && wip > 0) {
                        wipMap.put(line.trim(), wip);
                    }
                }, ouCode, dateStr);
            } catch (Exception e) {
                logger.warn("Query EndlineSPMKScanToLine error: {}", e.getMessage());
            }
        }

        Set<String> addedLines = new HashSet<>();
        if (lines != null) {
            for (LinePerformanceDTO l : lines) {
                String facLine = l.getFacLine();
                Long wip = wipMap.get(facLine);
                list.add(new SpmkWipDTO(facLine, wip != null ? wip : 0L));
                addedLines.add(facLine);
            }
        }

        // Also include any line present in wipMap that wasn't in lines
        for (Map.Entry<String, Long> entry : wipMap.entrySet()) {
            if (!addedLines.contains(entry.getKey()) && entry.getValue() > 0) {
                list.add(new SpmkWipDTO(entry.getKey(), entry.getValue()));
            }
        }

        list.sort(Comparator.comparing(SpmkWipDTO::getFacLine));
        return list;
    }

    private List<SubDepartmentWipDTO> loadSubDepartments(String factory, String dateStr) {
        List<SubDepartmentWipDTO> depts = new ArrayList<>();

        // 1. Heat Transfer (dbo.Perform - no Factory filter)
        SubDepartmentWipDTO heat = queryDecorationDept7Days(
                "HEAT_TRANSFER", "dbo.Perform", null, dateStr);
        if (heat != null) {
            depts.add(heat);
        }

        // 2. Embroidery (dbo.PerformEMB - no Factory filter)
        SubDepartmentWipDTO emb = queryDecorationDept7Days(
                "EMBROIDERY", "dbo.PerformEMB", null, dateStr);
        if (emb != null) {
            depts.add(emb);
        }

        // 3. Pad Printing (dbo.PerformPadPrint - no Factory filter)
        SubDepartmentWipDTO pad = queryDecorationDept7Days(
                "PAD_PRINT", "dbo.PerformPadPrint", null, dateStr);
        if (pad != null) {
            depts.add(pad);
        }

        // 4. Cutting (dbo.DecorationPerformance Dept='Cutting' - no Factory filter)
        SubDepartmentWipDTO cut = queryDecorationDept7Days(
                "CUTTING", null, "Cutting", dateStr);
        if (cut != null) {
            depts.add(cut);
        }

        // 5. Fabric Warehouse (dbo.DecorationPerformance Dept='Fabric Ware House' - no Factory filter)
        SubDepartmentWipDTO fbwh = queryDecorationDept7Days(
                "FABRIC_WH", null, "Fabric Ware House", dateStr);
        if (fbwh != null) {
            depts.add(fbwh);
        }

        return depts;
    }

    private SubDepartmentWipDTO queryDecorationDept7Days(
            String deptKey, String tableName, String decoDeptName, String dateStr) {
        try {
            List<DeptDayEffDTO> history = queryDeptEffHistory(dateStr, tableName, decoDeptName);
            long outPcs = 0L;
            if (tableName != null) {
                try {
                    String sql = "SELECT SUM(CAST(ISNULL(Output, 0) AS BIGINT)) AS TotalOut " +
                                 "FROM " + tableName + " WITH (NOLOCK) " +
                                 "WHERE CAST(SysCreateDate AS DATE) = CAST(? AS DATE)";
                    Long totalOut = jdbcTemplate.queryForObject(sql, Long.class, dateStr);
                    outPcs = totalOut != null ? totalOut : 0L;
                } catch (Exception ignored) {}
            }

            if ((history == null || history.isEmpty()) && outPcs == 0) {
                return null;
            }

            double latestEff = 0.0;
            if (history != null && !history.isEmpty()) {
                latestEff = history.get(history.size() - 1).getEff();
            }
            long targetPcs = (latestEff > 0 && outPcs > 0)
                    ? Math.round((outPcs * 100.0) / latestEff)
                    : outPcs;
            String status = latestEff >= 80.0 ? "good" : (latestEff >= 60.0 ? "warning" : "critical");
            return new SubDepartmentWipDTO(deptKey, outPcs, targetPcs, latestEff, status, history);
        } catch (Exception e) {
            logger.debug("queryDecorationDept7Days {} failed: {}", deptKey, e.getMessage());
            return null;
        }
    }

    private List<DeptDayEffDTO> queryDeptEffHistory(String dateStr, String tableName, String decoDeptName) {
        List<DeptDayEffDTO> history = new ArrayList<>();
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd");
        SimpleDateFormat labelFmt = new SimpleDateFormat("dd/MM");
        try {
            if (tableName != null) {
                String sql =
                        "SELECT TOP(7) SysCreateDate, " +
                        "ROUND(AVG(CAST(REPLACE(REPLACE(Eff,'%',''),',','.') AS FLOAT)), 1) AS Eff " +
                        "FROM " + tableName + " WITH (NOLOCK) " +
                        "WHERE SysCreateDate BETWEEN DATEADD(day, -17, CAST(? AS DATETIME)) AND CAST(? AS DATETIME) " +
                        "  AND ISNUMERIC(REPLACE(REPLACE(Eff,'%',''),',','.')) != 0 " +
                        "GROUP BY SysCreateDate " +
                        "ORDER BY SysCreateDate DESC";
                jdbcTemplate.query(sql, rs -> {
                    Timestamp ts = rs.getTimestamp(1);
                    double eff = Math.max(0.0, round1(rs.getDouble("Eff")));
                    String label = "";
                    boolean isToday = false;
                    if (ts != null) {
                        Date d = new Date(ts.getTime());
                        isToday = sdf.format(d).equals(dateStr);
                        label = labelFmt.format(d);
                    }
                    history.add(new DeptDayEffDTO(label, eff, isToday));
                }, dateStr, dateStr);
            } else if (decoDeptName != null) {
                String sql =
                        "SELECT TOP(7) RecordDate, " +
                        "ROUND(AVG(CAST(REPLACE(REPLACE(Effeciency,'%',''),',','.') AS FLOAT)), 1) AS Eff " +
                        "FROM dbo.DecorationPerformance WITH (NOLOCK) " +
                        "WHERE Dept = ? " +
                        "  AND RecordDate BETWEEN DATEADD(day, -17, CAST(? AS DATETIME)) AND CAST(? AS DATETIME) " +
                        "  AND ISNUMERIC(REPLACE(REPLACE(Effeciency,'%',''),',','.')) != 0 " +
                        "GROUP BY RecordDate " +
                        "ORDER BY RecordDate DESC";
                jdbcTemplate.query(sql, rs -> {
                    Timestamp ts = rs.getTimestamp(1);
                    double eff = Math.max(0.0, round1(rs.getDouble("Eff")));
                    String label = "";
                    boolean isToday = false;
                    if (ts != null) {
                        Date d = new Date(ts.getTime());
                        isToday = sdf.format(d).equals(dateStr);
                        label = labelFmt.format(d);
                    }
                    history.add(new DeptDayEffDTO(label, eff, isToday));
                }, decoDeptName, dateStr, dateStr);
            }
        } catch (Exception e) {
            logger.debug("queryDeptEffHistory failed: {}", e.getMessage());
        }

        Collections.reverse(history);
        return history;
    }

    private void calculateSummary(TotalTvDashboardDTO dashboard) {
        List<LinePerformanceDTO> lines = dashboard.getLines();
        if (lines == null || lines.isEmpty()) {
            dashboard.setSummary(new FactorySummaryKPIsDTO(0.0, 0.0, 0L, 0.0, 0.0, 0, 0, 0));
            return;
        }

        double sumTargetEff = 0;
        int targetCount = 0;
        double sumActualEff = 0;
        int actualCount = 0;
        long totalOutput = 0;
        double sumRft = 0;
        int rftCount = 0;
        double sumWft = 0;
        int wftCount = 0;
        int totalDowntime = 0;
        int totalWorkers = 0;
        double sumEarned = 0;
        int activeCount = 0;

        for (LinePerformanceDTO l : lines) {
            boolean isActive = (l.getTargetEff() != null && l.getTargetEff() > 0)
                    || (l.getActualOutput() != null && l.getActualOutput() > 0)
                    || (l.getTotalWorker() != null && l.getTotalWorker() > 0);

            if (isActive) {
                activeCount++;
                if (l.getTargetEff() != null && l.getTargetEff() > 0) {
                    sumTargetEff += l.getTargetEff();
                    targetCount++;
                }
                if (l.getActualEff() != null && l.getActualEff() > 0) {
                    sumActualEff += l.getActualEff();
                    actualCount++;
                }
                if (l.getActualRft() != null && l.getActualRft() > 0) {
                    sumRft += l.getActualRft();
                    rftCount++;
                }
                if (l.getActualWft() != null && l.getActualWft() > 0) {
                    sumWft += l.getActualWft();
                    wftCount++;
                }
            }
            totalOutput += (l.getActualOutput() != null ? l.getActualOutput() : 0);
            totalDowntime += (l.getDowntime() != null ? l.getDowntime() : 0);
            totalWorkers += (l.getTotalWorker() != null ? l.getTotalWorker() : 0);
            sumEarned += (l.getTotalEarned() != null ? l.getTotalEarned() : 0);
        }

        double avgTargetEff = targetCount > 0 ? round1(sumTargetEff / targetCount) : 0.0;
        double avgActualEff = (totalWorkers > 0 && sumEarned > 0)
                ? round1((sumEarned * 100.0) / totalWorkers)
                : (actualCount > 0 ? round1(sumActualEff / actualCount) : 0.0);
        double avgRft = rftCount > 0 ? round1(sumRft / rftCount) : 0.0;
        double avgWft = wftCount > 0 ? round1(sumWft / wftCount) : 0.0;

        // Check if history has today's official summary
        List<HistoryDayDTO> history = dashboard.getHistory();
        if (history != null && !history.isEmpty()) {
            for (HistoryDayDTO h : history) {
                if (Boolean.TRUE.equals(h.getIsToday())) {
                    if (h.getActualEff() != null && h.getActualEff() > 0) {
                        avgActualEff = h.getActualEff();
                    }
                    if (h.getOutputPcs() != null && h.getOutputPcs() > 0) {
                        totalOutput = h.getOutputPcs();
                    }
                    if (h.getRftRate() != null && h.getRftRate() > 0) {
                        avgRft = h.getRftRate();
                    }
                    if (h.getWftRate() != null && h.getWftRate() > 0) {
                        avgWft = h.getWftRate();
                    }
                    if (h.getDowntime() != null && h.getDowntime() > 0) {
                        totalDowntime = h.getDowntime();
                    }
                    break;
                }
            }
        }

        dashboard.setSummary(new FactorySummaryKPIsDTO(
                avgTargetEff, avgActualEff, totalOutput, avgRft, avgWft, totalDowntime, activeCount, totalWorkers
        ));
    }

    public LineDetailDTO getLineDetail(String line, String dateStr) {
        String effectiveDate = (dateStr != null && !dateStr.trim().isEmpty())
                ? dateStr.replace("-", "").trim()
                : LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));

        LineDetailDTO detail = new LineDetailDTO();
        detail.setLine(line);

        List<HourlyOutputDTO> hourlyList = new ArrayList<>();
        List<DefectStatDTO> inlineDefects = new ArrayList<>();
        List<DefectStatDTO> endlineDefects = new ArrayList<>();

        // Fetch official planned PerHour target from cpdtlsdays
        int perHourTarget = 0;
        try {
            String sqlTarget = "SELECT TOP 1 ISNULL(PerHour, 0) AS PerHour, ISNULL(TargetPerDay, 0) AS TargetPerDay "
                    + "FROM cpdtlsdays WITH(NOLOCK) "
                    + "WHERE FacLine = ? AND ProDate = ? AND left(Result,1) <> '_' AND (PerHour > 0 OR TargetPerDay > 0) "
                    + "ORDER BY PerHour DESC";
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(sqlTarget, line, effectiveDate);
            if (!rows.isEmpty()) {
                Map<String, Object> r = rows.get(0);
                Number ph = (Number) r.get("PerHour");
                Number tpd = (Number) r.get("TargetPerDay");
                if (ph != null && ph.intValue() > 0) {
                    perHourTarget = ph.intValue();
                } else if (tpd != null && tpd.doubleValue() > 0) {
                    perHourTarget = (int) Math.round(tpd.doubleValue() / 9.0);
                }
            }
        } catch (Exception e) {
            logger.warn("Could not query PerHour from cpdtlsdays for line {}: {}", line, e.getMessage());
        }

        final int finalPerHourTarget = perHourTarget;

        try {
            jdbcTemplate.execute((ConnectionCallback<Void>) con -> {
                try (CallableStatement cs = con.prepareCall("{call InlineQcMyLineData(?, ?, ?)}")) {
                    cs.setString(1, effectiveDate);
                    cs.setString(2, effectiveDate);
                    cs.setString(3, line);

                    boolean isResultSet = cs.execute();
                    int tableIndex = 0;

                    while (true) {
                        if (isResultSet) {
                            try (ResultSet rs = cs.getResultSet()) {
                                if (tableIndex == 0) {
                                    parseHourlyTable(rs, hourlyList, finalPerHourTarget);
                                } else if (tableIndex == 2) {
                                    parseInlineDefects(rs, inlineDefects);
                                } else if (tableIndex == 4) {
                                    parseEndlineDefects(rs, endlineDefects);
                                }
                            }
                            tableIndex++;
                        } else {
                            if (cs.getUpdateCount() == -1) {
                                break;
                            }
                        }
                        isResultSet = cs.getMoreResults();
                    }
                }
                return null;
            });
        } catch (Exception e) {
            logger.error("Error executing InlineQcMyLineData for line={} date={}: {}", line, effectiveDate, e.getMessage());
        }

        detail.setHourly(hourlyList);
        detail.setInlineDefects(inlineDefects);
        detail.setEndlineDefects(endlineDefects);
        return detail;
    }

    private void parseHourlyTable(ResultSet rs, List<HourlyOutputDTO> hourlyList, int overridePerHour) throws SQLException {
        if (!rs.next()) return;

        double targetPerDay = rs.getDouble("TargetPerDay");
        int targetPerHour = overridePerHour > 0
                ? overridePerHour
                : (targetPerDay > 0 ? (int) Math.round(targetPerDay / 9.0) : 100);

        for (int i = 1; i <= 12; i++) {
            String ltCol = "LT" + i;
            String perCol = "Per" + i;
            String rftCol = "RFT" + i;
            String wCol = "W" + (i < 10 ? "0" + i : String.valueOf(i));

            int actualPcs = rs.getInt(ltCol);
            int workers = 0;
            try {
                workers = rs.getInt(wCol);
            } catch (Exception ignored) {}
            double effRate = round1(rs.getDouble(perCol));
            double rftRate = round1(rs.getDouble(rftCol));

            String slot = (i - 1 < TIME_SLOTS.length) ? TIME_SLOTS[i - 1] : ("H" + i);

            hourlyList.add(new HourlyOutputDTO(
                    i, slot, targetPerHour, actualPcs, workers > 0 ? workers : null, rftRate, effRate
            ));
        }
    }

    private void parseInlineDefects(ResultSet rs, List<DefectStatDTO> list) throws SQLException {
        int totalDefects = 0;
        List<DefectStatDTO> rawList = new ArrayList<>();
        while (rs.next()) {
            String code = rs.getString("CODEDEFECT");
            int count = rs.getInt("SUMDF");
            String nameVn = rs.getString("DFNAMEVN");
            String nameEn = rs.getString("DFNAMEEN");
            String vn = (nameVn != null && !nameVn.trim().isEmpty()) ? nameVn.trim() : "";
            String en = (nameEn != null && !nameEn.trim().isEmpty()) ? nameEn.trim() : "";
            String name = (!vn.isEmpty() && !en.isEmpty()) ? (vn + "|||" + en)
                    : (!vn.isEmpty() ? vn : (!en.isEmpty() ? en : code));

            rawList.add(new DefectStatDTO(code, name, count, 0.0));
            totalDefects += count;
        }

        for (DefectStatDTO d : rawList) {
            double pct = totalDefects > 0 ? round1((d.getCount() * 100.0) / totalDefects) : 0.0;
            d.setPercentage(pct);
            list.add(d);
        }
    }

    private void parseEndlineDefects(ResultSet rs, List<DefectStatDTO> list) throws SQLException {
        int totalDefects = 0;
        List<DefectStatDTO> rawList = new ArrayList<>();
        while (rs.next()) {
            String code = rs.getString("CODEDEFECT");
            int count = rs.getInt("RejCodeQty");
            String desc = rs.getString("Description");
            String defectVn = rs.getString("DefectVN");
            String vn = (defectVn != null && !defectVn.trim().isEmpty()) ? defectVn.trim() : "";
            String en = (desc != null && !desc.trim().isEmpty()) ? desc.trim() : "";
            String name = (!vn.isEmpty() && !en.isEmpty()) ? (vn + "|||" + en)
                    : (!vn.isEmpty() ? vn : (!en.isEmpty() ? en : code));

            rawList.add(new DefectStatDTO(code, name, count, 0.0));
            totalDefects += count;
        }

        for (DefectStatDTO d : rawList) {
            double pct = totalDefects > 0 ? round1((d.getCount() * 100.0) / totalDefects) : 0.0;
            d.setPercentage(pct);
            list.add(d);
        }
    }

    private double round1(double val) {
        return Math.round(val * 10.0) / 10.0;
    }
}
