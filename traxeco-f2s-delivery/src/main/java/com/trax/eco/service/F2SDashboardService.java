package com.trax.eco.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.util.*;

@Service
public class F2SDashboardService {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private static final long F2S_CACHE_TTL_MS = 45_000L;

    @jakarta.annotation.PostConstruct
    public void warmUpCommandCenterCache() {
        Thread t = new Thread(() -> {
            try {
                getCommandCenterData("ALL", 3);
            } catch (Exception ignored) {}
        }, "f2s-cmdcenter-warmup");
        t.setDaemon(true);
        t.start();
    }
    private static class CachedMap {
        final Map<String, Object> data;
        final long createdAt;
        CachedMap(Map<String, Object> data, long createdAt) {
            this.data = data;
            this.createdAt = createdAt;
        }
    }
    private final java.util.concurrent.ConcurrentHashMap<String, CachedMap> statsCache = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<String, CachedMap> cmdCenterCache = new java.util.concurrent.ConcurrentHashMap<>();

    public Map<String, Object> getDashboardStats(String factory) {
        String cacheKey = (factory == null ? "ALL" : factory.trim().toUpperCase());
        long now = System.currentTimeMillis();
        CachedMap cached = statsCache.get(cacheKey);
        if (cached != null && (now - cached.createdAt) < F2S_CACHE_TTL_MS) {
            return cached.data;
        }
        Map<String, Object> response = new HashMap<>();

        // Factory filter (nếu user không phải Admin/SuperAdmin thì chỉ xem được Factory của mình)
        boolean hasFactory = factory != null && !factory.trim().isEmpty() && !"ALL".equalsIgnoreCase(factory.trim());
        String autoFactoryFilter = hasFactory ? " AND Factory LIKE '" + factory.trim().replace("'", "") + "%'" : "";
        String manualFactoryFilter = hasFactory ? " AND FacLine LIKE '" + factory.trim().replace("'", "") + "%'" : "";

        // 1. Tổng quan hôm nay
        // AUTO
        String sqlAutoTotal = "SELECT COUNT(Id) FROM dbo.EnlineAgvDataCapture WITH (NOLOCK) " +
                "WHERE SysCreateDate >= CONVERT(date, GETDATE()) AND IsActive = 1" + autoFactoryFilter;
        Long autoTotal = jdbcTemplate.queryForObject(sqlAutoTotal, Long.class);

        // MANUAL (Boxes & Qty)
        String sqlManual = "SELECT COUNT(RecNo) AS totalBoxes, COALESCE(SUM(Qty), 0) AS totalQty " +
                "FROM dbo.InlineFGsWHImportSewing WITH (NOLOCK) " +
                "WHERE DateCreate >= CONVERT(date, GETDATE()) AND Comment IS NULL" + manualFactoryFilter;

        Map<String, Object> manualStatsRow = jdbcTemplate.queryForMap(sqlManual);
        Long manualTotalBoxes = ((Number) manualStatsRow.get("totalBoxes")).longValue();
        Long manualTotalQty = ((Number) manualStatsRow.get("totalQty")).longValue();

        response.put("autoTotal", autoTotal != null ? autoTotal : 0);
        response.put("manualTotal", manualTotalBoxes);
        response.put("manualTotalQty", manualTotalQty);

        // 2. Biểu đồ Hourly
        String sqlHourlyAuto = "SELECT DATEPART(hour, SysCreateDate) AS h, COUNT(Id) AS c " +
                "FROM dbo.EnlineAgvDataCapture WITH (NOLOCK) " +
                "WHERE SysCreateDate >= CONVERT(date, GETDATE()) AND IsActive = 1" + autoFactoryFilter + " " +
                "GROUP BY DATEPART(hour, SysCreateDate)";

        String sqlHourlyManual = "SELECT DATEPART(hour, DateCreate) AS h, COUNT(RecNo) AS c " +
                "FROM dbo.InlineFGsWHImportSewing WITH (NOLOCK) " +
                "WHERE DateCreate >= CONVERT(date, GETDATE()) AND Comment IS NULL" + manualFactoryFilter + " " +
                "GROUP BY DATEPART(hour, DateCreate)";

        List<Map<String, Object>> autoHourlyData = jdbcTemplate.queryForList(sqlHourlyAuto);
        List<Map<String, Object>> manualHourlyData = jdbcTemplate.queryForList(sqlHourlyManual);

        // Format mảng 24 giờ cho Frontend
        List<Map<String, Object>> hourlyChart = new ArrayList<>();
        for (int i = 6; i <= 22; i++) {
            long autoC = 0;
            long manC = 0;
            for (Map<String, Object> row : autoHourlyData) {
                if (((Number) row.get("h")).intValue() == i) autoC = ((Number) row.get("c")).longValue();
            }
            for (Map<String, Object> row : manualHourlyData) {
                if (((Number) row.get("h")).intValue() == i) manC = ((Number) row.get("c")).longValue();
            }
            Map<String, Object> point = new HashMap<>();
            point.put("hour", i + ":00");
            point.put("auto", autoC);
            point.put("manual", manC);
            hourlyChart.add(point);
        }
        response.put("hourlyChart", hourlyChart);

        // 3. Top 5 Chuyền hôm nay
        String sqlTopLines = "SELECT TOP 5 LineName, COUNT(*) AS total " +
                "FROM (" +
                "  SELECT Factory AS LineName FROM dbo.EnlineAgvDataCapture WITH (NOLOCK) WHERE SysCreateDate >= CONVERT(date, GETDATE()) AND IsActive = 1" + autoFactoryFilter + " " +
                "  UNION ALL " +
                "  SELECT FacLine AS LineName FROM dbo.InlineFGsWHImportSewing WITH (NOLOCK) WHERE DateCreate >= CONVERT(date, GETDATE()) AND Comment IS NULL" + manualFactoryFilter + " " +
                ") t " +
                "WHERE LineName IS NOT NULL AND LTRIM(RTRIM(LineName)) != '' " +
                "GROUP BY LineName " +
                "ORDER BY total DESC";

        List<Map<String, Object>> topLines = jdbcTemplate.queryForList(sqlTopLines);
        response.put("topLines", topLines);

        statsCache.put(cacheKey, new CachedMap(response, System.currentTimeMillis()));
        return response;
    }

    /**
     * Command Center Data: Kết hợp 3 bảng (EnlineAgvDataCapture + InlineFGsWHPkList + EnlineAGVHisCall)
     */
    public Map<String, Object> getCommandCenterData(String factory, int days) {
        int safeDays = Math.max(1, Math.min(30, days));
        String cleanFac = (factory != null && !factory.trim().isEmpty() && !"ALL".equalsIgnoreCase(factory.trim()))
                ? factory.trim().replace("'", "")
                : "";
        String cacheKey = cleanFac.toUpperCase() + "|" + safeDays;
        long now = System.currentTimeMillis();
        CachedMap cached = cmdCenterCache.get(cacheKey);
        if (cached != null && (now - cached.createdAt) < F2S_CACHE_TTL_MS) {
            return cached.data;
        }

        Map<String, Object> result = new HashMap<>();
        String facClause = cleanFac.isEmpty() ? "" : " AND Factory LIKE '" + cleanFac + "%' ";

        // 1. Lấy danh sách PO & Chuyền đang hoạt động kèm tiến độ đóng thùng (materialized #Temp + single-pass Tx_SP_JobDet hash join)
        String sqlMaster =
                "SET NOCOUNT ON; " +
                "IF OBJECT_ID('tempdb..#ActivePOs') IS NOT NULL DROP TABLE #ActivePOs; " +
                "IF OBJECT_ID('tempdb..#TopPOs') IS NOT NULL DROP TABLE #TopPOs; " +
                "IF OBJECT_ID('tempdb..#DistinctPOs') IS NOT NULL DROP TABLE #DistinctPOs; " +
                "IF OBJECT_ID('tempdb..#PkAgg') IS NOT NULL DROP TABLE #PkAgg; " +
                "IF OBJECT_ID('tempdb..#JobTop') IS NOT NULL DROP TABLE #JobTop; " +

                "DECLARE @maxId INT = (SELECT ISNULL(MAX(Id), 0) FROM dbo.EnlineAgvDataCapture WITH (NOLOCK)); " +
                "DECLARE @minId INT = @maxId - 25000; " +
                "DECLARE @histMinId INT = @maxId - 120000; " +

                "SELECT DISTINCT Factory AS FacLine, PONo " +
                "INTO #ActivePOs " +
                "FROM dbo.EnlineAgvDataCapture WITH (NOLOCK) " +
                "WHERE Id >= @minId " +
                "  AND SysCreateDate >= DATEADD(day, -" + safeDays + ", GETDATE()) " +
                "  AND IsActive = 1 " +
                "  AND Factory IS NOT NULL AND LTRIM(RTRIM(Factory)) <> '' " +
                "  AND PONo IS NOT NULL AND LTRIM(RTRIM(PONo)) <> '' " +
                facClause + " OPTION (RECOMPILE); " +

                "SELECT TOP 80 " +
                "    ap.FacLine, " +
                "    ap.PONo, " +
                "    SUM(CASE WHEN a.IsActive = 1 THEN 1 ELSE 0 END) AS DelCtn, " +
                "    SUM(CASE WHEN a.IsActive = 1 AND a.CTNBarCode IS NOT NULL AND a.CTNBarCode <> '' THEN 1 ELSE 0 END) AS BoxedCtn, " +
                "    SUM(CASE WHEN a.IsActive = 1 AND (a.CTNBarCode IS NULL OR a.CTNBarCode = '') AND a.Ext1 IS NOT NULL AND a.Ext2 IS NOT NULL THEN 1 ELSE 0 END) AS ConveyorCtn, " +
                "    SUM(CASE WHEN a.IsActive = 1 AND (a.CTNBarCode IS NULL OR a.CTNBarCode = '') AND (a.Ext1 IS NULL OR a.Ext2 IS NULL) THEN 1 ELSE 0 END) AS AgvWaitCtn, " +
                "    SUM(CASE WHEN a.IsActive = 0 THEN 1 ELSE 0 END) AS DeletedBins, " +
                "    SUM(CASE WHEN a.IsActive = 1 THEN a.PackedQty ELSE 0 END) AS DelPcs, " +
                "    MAX(a.SysCreateDate) AS LastScanTime " +
                "INTO #TopPOs " +
                "FROM #ActivePOs ap " +
                "INNER JOIN dbo.EnlineAgvDataCapture a WITH (NOLOCK) " +
                "    ON a.PONo = ap.PONo AND a.Factory = ap.FacLine AND a.Id >= @histMinId " +
                "GROUP BY ap.FacLine, ap.PONo " +
                "ORDER BY MAX(a.SysCreateDate) DESC OPTION (RECOMPILE); " +

                // Tx_SP_JobDet.Po_No is VARCHAR(50) (unindexed!), while InlineFGsWHPkList.PONo is NVARCHAR(50) & PONo_9 is NVARCHAR(9)
                "SELECT DISTINCT " +
                "    CAST(PONo AS NVARCHAR(50)) COLLATE DATABASE_DEFAULT AS PoNoN, " +
                "    CAST(PONo AS VARCHAR(50)) COLLATE DATABASE_DEFAULT AS PoNoV, " +
                "    CASE WHEN LEN(PONo) = 9 THEN CAST(PONo AS NVARCHAR(9)) COLLATE DATABASE_DEFAULT ELSE NULL END AS PoNo9 " +
                "INTO #DistinctPOs " +
                "FROM #TopPOs; " +

                // Seek IX_InlineFGsWHPkList_PONo & idx_PKList_PONo9 only for the <=80 distinct POs
                "SELECT " +
                "    u.KeyPo AS PONo, " +
                "    MAX(u.BuyerItem) AS BuyerItem, " +
                "    MAX(u.ModelNo) AS ModelNo, " +
                "    MAX(u.CustNo) AS CustNo, " +
                "    MAX(u.OrderNo) AS OrderNo, " +
                "    COUNT(DISTINCT u.CTNSeriNo) AS PlanCtn, " +
                "    SUM(CAST(u.PackedQty AS INT)) AS PlanPcs " +
                "INTO #PkAgg " +
                "FROM ( " +
                "    SELECT dp.PoNoN AS KeyPo, p.BuyerItem, p.ModelNo, p.CustNo, p.OrderNo, p.CTNSeriNo, p.PackedQty " +
                "    FROM #DistinctPOs dp " +
                "    INNER JOIN dbo.InlineFGsWHPkList p WITH (NOLOCK) ON p.PONo = dp.PoNoN " +
                "    UNION ALL " +
                "    SELECT dp.PoNoN AS KeyPo, p.BuyerItem, p.ModelNo, p.CustNo, p.OrderNo, p.CTNSeriNo, p.PackedQty " +
                "    FROM #DistinctPOs dp " +
                "    INNER JOIN dbo.InlineFGsWHPkList p WITH (NOLOCK) ON dp.PoNo9 IS NOT NULL AND p.PONo_9 = dp.PoNo9 AND p.PONo <> dp.PoNoN " +
                ") u " +
                "GROUP BY u.KeyPo; " +

                // Single-pass VARCHAR hash join on 559,762-row Tx_SP_JobDet (1 scan instead of 80 CONVERT_IMPLICIT full-table scans!)
                "SELECT sub.PoNoN AS PONo, sub.JobNo, c.Style, sub.Country " +
                "INTO #JobTop " +
                "FROM ( " +
                "    SELECT dp.PoNoN, j.JobNo, j.OrderDetId, j.Country, " +
                "        ROW_NUMBER() OVER (PARTITION BY dp.PoNoN ORDER BY j.JobNo DESC) AS rn " +
                "    FROM dbo.Tx_SP_JobDet j WITH (NOLOCK) " +
                "    INNER JOIN #DistinctPOs dp ON j.Po_No COLLATE DATABASE_DEFAULT = dp.PoNoV " +
                ") sub " +
                "LEFT JOIN dbo.Tx_CustOrderDetail c WITH (NOLOCK) " +
                "    ON sub.JobNo = c.Order_No AND sub.OrderDetId = c.StyleId " +
                "WHERE sub.rn = 1; " +

                "SELECT " +
                "    r.FacLine, r.PONo, r.DelCtn, r.BoxedCtn, r.ConveyorCtn, r.AgvWaitCtn, " +
                "    r.DeletedBins, r.DelPcs, r.LastScanTime, " +
                "    pk.BuyerItem, pk.ModelNo, pk.CustNo, pk.OrderNo, pk.PlanCtn, pk.PlanPcs, " +
                "    jd.JobNo, jd.Style, jd.Country " +
                "FROM #TopPOs r " +
                "LEFT JOIN #PkAgg pk ON r.PONo = pk.PONo " +
                "LEFT JOIN #JobTop jd ON r.PONo = jd.PONo " +
                "ORDER BY r.LastScanTime DESC; " +

                "DROP TABLE #JobTop; DROP TABLE #PkAgg; DROP TABLE #DistinctPOs; DROP TABLE #TopPOs; DROP TABLE #ActivePOs;";

        List<Map<String, Object>> masterRows = jdbcTemplate.queryForList(sqlMaster);

        // 2. Lấy TOP 400 thùng vừa quét gần nhất vào #Recent400 trước khi seek IX_InlineFGsWHPkList(CTNSeriNo)
        String sqlLatestScans =
                "SET NOCOUNT ON; " +
                "IF OBJECT_ID('tempdb..#Recent400') IS NOT NULL DROP TABLE #Recent400; " +
                "DECLARE @minId INT = (SELECT ISNULL(MAX(Id), 0) - 4000 FROM dbo.EnlineAgvDataCapture WITH (NOLOCK)); " +
                "SELECT TOP 400 " +
                "    a.Id, a.Factory AS FacLine, a.PONo, a.CTNSeriNo, a.ManuSize, a.PackedQty, " +
                "    a.PlasticCode, a.TypePartition, a.SysCreateDate, a.Ext1, a.CTNBarCode, a.IsActive " +
                "INTO #Recent400 " +
                "FROM dbo.EnlineAgvDataCapture a WITH (NOLOCK) " +
                "WHERE a.Id >= @minId AND ISNULL(a.IsActive, 1) = 1 " +
                facClause +
                "ORDER BY a.Id DESC; " +

                "SELECT r.*, pk.CTNNo, pk.CustSize " +
                "FROM #Recent400 r " +
                "OUTER APPLY ( " +
                "    SELECT TOP 1 p.CTNNo, p.CustSize " +
                "    FROM dbo.InlineFGsWHPkList p WITH (NOLOCK) " +
                "    WHERE p.CTNSeriNo = r.CTNSeriNo " +
                ") pk " +
                "ORDER BY r.Id DESC; " +
                "DROP TABLE #Recent400;";

        List<Map<String, Object>> recentScans = jdbcTemplate.queryForList(sqlLatestScans);

        // Group latest cartons & sizes by (FacLine + "|" + PONo)
        Map<String, List<Map<String, Object>>> latestByKey = new HashMap<>();
        Map<String, Set<String>> sizesByKey = new HashMap<>();
        SimpleDateFormat timeFmt = new SimpleDateFormat("dd/MM HH:mm");

        for (Map<String, Object> s : recentScans) {
            String line = str(s.get("FacLine"));
            String po = str(s.get("PONo"));
            if (line.isEmpty() || po.isEmpty()) continue;
            String key = line + "|" + po;

            String custSize = str(s.get("CustSize"));
            String manuSize = str(s.get("ManuSize"));
            String sizeLabel = !custSize.isEmpty() ? custSize : manuSize;
            if (!sizeLabel.isEmpty()) {
                sizesByKey.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(sizeLabel);
            }

            List<Map<String, Object>> list = latestByKey.computeIfAbsent(key, k -> new ArrayList<>());
            if (list.size() < 4) {
                String ctnBar = str(s.get("CTNBarCode"));
                String ext1 = str(s.get("Ext1"));
                String stage = !ctnBar.isEmpty() ? "BOXED"
                        : (!ext1.isEmpty() ? "CONVEYOR" : "WAIT_AGV");

                Map<String, Object> cItem = new HashMap<>();
                String ctnNo = str(s.get("CTNNo"));
                cItem.put("ctnNo", !ctnNo.isEmpty() ? ctnNo : str(s.get("CTNSeriNo")));
                cItem.put("ctnSeriNo", str(s.get("CTNSeriNo")));
                cItem.put("size", !custSize.isEmpty() ? custSize + " (" + manuSize + ")" : manuSize);
                cItem.put("plastic", str(s.get("PlasticCode")));
                cItem.put("part", str(s.get("TypePartition")));
                cItem.put("qty", toInt(s.get("PackedQty")));
                Object ts = s.get("SysCreateDate");
                cItem.put("time", (ts instanceof Date) ? timeFmt.format((Date) ts) : str(ts));
                cItem.put("stage", stage);
                list.add(cItem);
            }
        }

        // 3. Thời gian AGV giao trung bình từ EnlineAGVHisCall
        double avgAgvMinutes = 6.2;
        try {
            String sqlAgv = "SELECT AVG(CAST(DATEDIFF(SECOND, TimeCall, TimeFinish) AS FLOAT) / 60.0) " +
                    "FROM dbo.EnlineAGVHisCall WITH (NOLOCK) " +
                    "WHERE TimeCall >= DATEADD(day, -7, GETDATE()) " +
                    "  AND TimeFinish IS NOT NULL AND TimeFinish > TimeCall " +
                    "  AND DATEDIFF(MINUTE, TimeCall, TimeFinish) BETWEEN 1 AND 60";
            Double val = jdbcTemplate.queryForObject(sqlAgv, Double.class);
            if (val != null && val > 0) {
                avgAgvMinutes = Math.round(val * 10.0) / 10.0;
            }
        } catch (Exception ignored) {
        }

        // 4. Build poLines & Summary KPIs
        Set<String> distinctLines = new HashSet<>();
        Set<String> f2LinesSet = new HashSet<>();
        Set<String> f3LinesSet = new HashSet<>();
        Set<String> distinctPos = new HashSet<>();

        int totalPlanCtn = 0;
        int totalDelCtn = 0;
        int totalBoxedCtn = 0;
        int totalConveyorCtn = 0;
        int totalAgvWaitCtn = 0;
        int totalDeletedBins = 0;
        int totalPlanPcs = 0;
        int totalDelPcs = 0;

        List<Map<String, Object>> poLines = new ArrayList<>();

        for (Map<String, Object> r : masterRows) {
            String facLine = str(r.get("FacLine")).trim();
            String poNo = str(r.get("PONo")).trim();
            if (facLine.isEmpty() || poNo.isEmpty()) continue;

            String facGroup = facLine.length() >= 2 ? facLine.substring(0, 2).toUpperCase() : "F2";
            distinctLines.add(facLine);
            if ("F2".equals(facGroup)) f2LinesSet.add(facLine);
            else if ("F3".equals(facGroup)) f3LinesSet.add(facLine);
            distinctPos.add(poNo);

            int delCtn = toInt(r.get("DelCtn"));
            int boxedCtn = toInt(r.get("BoxedCtn"));
            int conveyorCtn = toInt(r.get("ConveyorCtn"));
            int agvWaitCtn = toInt(r.get("AgvWaitCtn"));
            int deletedBins = toInt(r.get("DeletedBins"));
            int delPcs = toInt(r.get("DelPcs"));

            int rawPlanCtn = toInt(r.get("PlanCtn"));
            int planCtn = Math.max(rawPlanCtn, delCtn);
            int rawPlanPcs = toInt(r.get("PlanPcs"));
            int planPcs = Math.max(rawPlanPcs, delPcs);
            int balCtn = Math.max(0, planCtn - delCtn);
            double pct = planCtn > 0 ? Math.min(100.0, Math.round((delCtn * 1000.0) / planCtn) / 10.0) : 0.0;

            totalPlanCtn += planCtn;
            totalDelCtn += delCtn;
            totalBoxedCtn += boxedCtn;
            totalConveyorCtn += conveyorCtn;
            totalAgvWaitCtn += agvWaitCtn;
            totalDeletedBins += deletedBins;
            totalPlanPcs += planPcs;
            totalDelPcs += delPcs;

            String key = facLine + "|" + poNo;
            List<Map<String, Object>> latestCartons = latestByKey.getOrDefault(key, Collections.emptyList());
            List<String> sizes = new ArrayList<>(sizesByKey.getOrDefault(key, Collections.singleton("ALL")));

            String health = "good";
            if ((agvWaitCtn + conveyorCtn) >= 8 || (balCtn > 25 && pct < 25.0)) {
                health = "critical";
            } else if ((agvWaitCtn + conveyorCtn) >= 4 || (balCtn > 10 && pct < 50.0)) {
                health = "warning";
            }

            String jobNo = !str(r.get("JobNo")).isEmpty() ? str(r.get("JobNo")) : str(r.get("OrderNo"));
            String styleCode = !str(r.get("Style")).isEmpty() ? str(r.get("Style")) : str(r.get("BuyerItem"));
            String articleColor = str(r.get("BuyerItem"));
            String modelNo = str(r.get("ModelNo"));
            String country = !str(r.get("Country")).isEmpty() ? str(r.get("Country")) : "-";

            Map<String, Object> item = new HashMap<>();
            item.put("id", facLine + "_" + poNo);
            item.put("fac", facGroup);
            item.put("line", facLine);
            item.put("poNo", poNo);
            item.put("orderNo", !jobNo.isEmpty() ? jobNo : "-");
            item.put("jobNo", !jobNo.isEmpty() ? jobNo : "-");
            item.put("style", !styleCode.isEmpty() ? styleCode : "-");
            item.put("buyerItem", !articleColor.isEmpty() ? articleColor : "-");
            item.put("modelNo", !modelNo.isEmpty() ? modelNo : "-");
            item.put("custNo", country);
            item.put("country", country);
            item.put("sizes", sizes);
            item.put("planCtn", planCtn);
            item.put("delCtn", delCtn);
            item.put("boxedCtn", boxedCtn);
            item.put("conveyorCtn", conveyorCtn);
            item.put("agvWaitCtn", agvWaitCtn);
            item.put("balCtn", balCtn);
            item.put("deletedBins", deletedBins);
            item.put("planPcs", planPcs);
            item.put("delPcs", delPcs);
            item.put("completionPct", pct);
            item.put("agvAvgMin", avgAgvMinutes);
            Object lastTs = r.get("LastScanTime");
            item.put("lastScanTime", (lastTs instanceof Date) ? timeFmt.format((Date) lastTs) : str(lastTs));
            item.put("latestCartons", latestCartons);
            item.put("health", health);

            poLines.add(item);
        }

        Map<String, Object> summary = new HashMap<>();
        summary.put("activeLines", distinctLines.size());
        summary.put("f2Lines", f2LinesSet.size());
        summary.put("f3Lines", f3LinesSet.size());
        summary.put("activePos", distinctPos.size());
        summary.put("plannedCartons", totalPlanCtn);
        summary.put("deliveredCartons", totalDelCtn);
        summary.put("balanceCartons", Math.max(0, totalPlanCtn - totalDelCtn));
        summary.put("completionRate", totalPlanCtn > 0 ? Math.round((totalDelCtn * 1000.0) / totalPlanCtn) / 10.0 : 0.0);
        summary.put("plannedPcs", totalPlanPcs);
        summary.put("deliveredPcs", totalDelPcs);
        summary.put("waitingAgvBins", totalAgvWaitCtn);
        summary.put("onConveyorBins", totalConveyorCtn);
        summary.put("boxedCartons", totalBoxedCtn);
        summary.put("deletedBins", totalDeletedBins);
        summary.put("avgAgvMinutes", avgAgvMinutes);

        result.put("summary", summary);
        result.put("poLines", poLines);
        cmdCenterCache.put(cacheKey, new CachedMap(result, System.currentTimeMillis()));
        return result;
    }

    /**
     * Chi tiết từng Thùng (CTNNo #1 -> #N) và từng Size của 1 PO cụ thể
     */
    public Map<String, Object> getPoCartonDetails(String poNo, String facLine) {
        Map<String, Object> result = new HashMap<>();
        String cleanPo = poNo != null ? poNo.trim() : "";
        if (cleanPo.isEmpty()) {
            result.put("sizeBreakdown", Collections.emptyList());
            result.put("cartons", Collections.emptyList());
            result.put("plasticScans", Collections.emptyList());
            return result;
        }

        String sql =
                "WITH PkRows AS ( " +
                "    SELECT PONo, OrderNo, BuyerItem, ModelNo, CustNo, CustSize, ManuSize, CTNNo, CTNSeriNo, CAST(PackedQty AS INT) AS PackedQty " +
                "    FROM dbo.InlineFGsWHPkList WITH (NOLOCK) WHERE PONo = ? " +
                "    UNION ALL " +
                "    SELECT PONo, OrderNo, BuyerItem, ModelNo, CustNo, CustSize, ManuSize, CTNNo, CTNSeriNo, CAST(PackedQty AS INT) AS PackedQty " +
                "    FROM dbo.InlineFGsWHPkList WITH (NOLOCK) WHERE PONo_9 = ? AND PONo <> ? " +
                ") " +
                "SELECT " +
                "    p.PONo, p.OrderNo, p.BuyerItem, p.ModelNo, p.CustNo, " +
                "    p.CustSize, p.ManuSize, p.CTNNo, p.CTNSeriNo, p.PackedQty " +
                "FROM PkRows p " +
                "ORDER BY CASE WHEN ISNUMERIC(p.CTNNo) = 1 THEN CAST(p.CTNNo AS INT) ELSE 999999 END, p.CTNSeriNo";

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, cleanPo, cleanPo, cleanPo);

        // Fallback nếu PO chưa có trong InlineFGsWHPkList thì lấy trực tiếp từ EnlineAgvDataCapture
        if (rows.isEmpty()) {
            String sqlFallback =
                    "SELECT PONo, NULL AS OrderNo, NULL AS BuyerItem, NULL AS ModelNo, NULL AS CustNo, " +
                    "ManuSize AS CustSize, ManuSize, CAST(ROW_NUMBER() OVER (ORDER BY CTNSeriNo, Id) AS VARCHAR(20)) AS CTNNo, " +
                    "CTNSeriNo, PackedQty " +
                    "FROM dbo.EnlineAgvDataCapture WITH (NOLOCK) " +
                    "WHERE PONo = ? AND ISNULL(IsActive, 1) = 1 ORDER BY CTNSeriNo, Id DESC";
            rows = jdbcTemplate.queryForList(sqlFallback, cleanPo);
        }

        SimpleDateFormat timeFmt = new SimpleDateFormat("dd/MM HH:mm");

        // 1. Khởi tạo bảng Size Breakdown và danh sách thùng kế hoạch (#1 -> #N)
        Map<String, Map<String, Object>> sizeMap = new LinkedHashMap<>();
        Map<String, Map<String, Object>> cartonMap = new LinkedHashMap<>();

        for (Map<String, Object> r : rows) {
            String custSize = !str(r.get("CustSize")).isEmpty() ? str(r.get("CustSize")) : str(r.get("ManuSize"));
            String manuSize = str(r.get("ManuSize"));
            int qty = toInt(r.get("PackedQty"));
            String seri = str(r.get("CTNSeriNo"));
            String ctnNo = str(r.get("CTNNo"));
            if (ctnNo.isEmpty()) ctnNo = seri;

            Map<String, Object> sz = sizeMap.computeIfAbsent(custSize, k -> {
                Map<String, Object> m = new HashMap<>();
                m.put("custSize", custSize);
                m.put("manuSize", manuSize);
                m.put("planCtn", 0);
                m.put("delCtn", 0);
                m.put("planPcs", 0);
                m.put("delPcs", 0);
                return m;
            });
            sz.put("planCtn", ((int) sz.get("planCtn")) + 1);
            sz.put("planPcs", ((int) sz.get("planPcs")) + qty);

            Map<String, Object> existing = cartonMap.get(seri);
            if (existing == null) {
                Map<String, Object> c = new HashMap<>();
                c.put("ctnNo", ctnNo);
                c.put("seri", seri);
                c.put("custSize", custSize);
                c.put("manuSize", manuSize);
                c.put("qty", qty);
                c.put("facLine", facLine != null ? facLine : "");
                c.put("plastic", null);
                c.put("part", null);
                c.put("scanTime", null);
                c.put("ext1", null);
                c.put("ucc", null);
                c.put("ext2", null);
                c.put("status", "PENDING");
                cartonMap.put(seri, c);
            } else {
                existing.put("qty", ((int) existing.get("qty")) + qty);
                String prevCust = str(existing.get("custSize"));
                if (!prevCust.contains(custSize)) {
                    existing.put("custSize", prevCust + "+" + custSize);
                }
                String prevManu = str(existing.get("manuSize"));
                if (!prevManu.contains(manuSize)) {
                    existing.put("manuSize", prevManu + "/" + manuSize);
                }
            }
        }

        // 2. Lấy toàn bộ danh sách quét PlasticCode từ EnlineAgvDataCapture (cả IsActive = 1 và IsActive = 0)
        String sqlPlastic =
                "SELECT " +
                "    a.Id, a.Factory AS FacLine, a.PONo, a.CTNSeriNo, a.ManuSize, a.PackedQty, " +
                "    a.PlasticCode, a.TypePartition, a.CreatedBy, a.SysCreateDate, " +
                "    a.Ext1, a.Ext2, a.CTNBarCode, a.IsActive, " +
                "    pk.CTNNo, pk.CustSize " +
                "FROM dbo.EnlineAgvDataCapture a WITH (NOLOCK) " +
                "OUTER APPLY ( " +
                "    SELECT TOP 1 p.CTNNo, p.CustSize " +
                "    FROM dbo.InlineFGsWHPkList p WITH (NOLOCK) " +
                "    WHERE (p.PONo = a.PONo OR p.PONo_9 = a.PONo) AND p.CTNSeriNo = a.CTNSeriNo " +
                ") pk " +
                "WHERE a.PONo = ? " +
                "ORDER BY a.Id DESC";

        List<Map<String, Object>> plasticRows = jdbcTemplate.queryForList(sqlPlastic, cleanPo);
        List<Map<String, Object>> plasticScans = new ArrayList<>();
        for (Map<String, Object> pr : plasticRows) {
            boolean active = toBool(pr.get("IsActive"));
            String ucc = str(pr.get("CTNBarCode"));
            String ext1 = str(pr.get("Ext1"));
            String ext2 = str(pr.get("Ext2"));
            String pStatus;
            if (!active) {
                pStatus = "DELETED";
            } else if (!ucc.isEmpty()) {
                pStatus = "PACKED";
            } else if (!ext1.isEmpty() && !ext2.isEmpty()) {
                pStatus = "ON_MACHINE";
            } else {
                pStatus = "WAIT_PACK";
            }

            String custSz = !str(pr.get("CustSize")).isEmpty() ? str(pr.get("CustSize")) : str(pr.get("ManuSize"));
            Map<String, Object> item = new HashMap<>();
            item.put("id", toInt(pr.get("Id")));
            item.put("facLine", str(pr.get("FacLine")));
            item.put("ctnNo", str(pr.get("CTNNo")));
            item.put("seri", str(pr.get("CTNSeriNo")));
            item.put("custSize", custSz);
            item.put("manuSize", str(pr.get("ManuSize")));
            item.put("qty", toInt(pr.get("PackedQty")));
            item.put("plastic", str(pr.get("PlasticCode")));
            item.put("part", str(pr.get("TypePartition")));
            item.put("createdBy", str(pr.get("CreatedBy")));
            Object ts = pr.get("SysCreateDate");
            item.put("scanTime", (ts instanceof Date) ? timeFmt.format((Date) ts) : str(ts));
            item.put("ext1", ext1.isEmpty() ? null : ext1);
            item.put("ext2", ext2.isEmpty() ? null : ext2);
            item.put("ucc", ucc.isEmpty() ? null : ucc);
            item.put("isActive", active);
            item.put("status", pStatus);
            plasticScans.add(item);
        }

        // 3. Ghép các lượt quét active (IsActive = 1) vào danh sách thùng (#1 -> #N)
        // Ưu tiên: PACKED -> ON_MACHINE -> WAIT_PACK để không bao giờ bị ghi đè mất thùng đã đóng gói
        List<Map<String, Object>> activeScans = new ArrayList<>();
        for (Map<String, Object> ps : plasticScans) {
            if (Boolean.TRUE.equals(ps.get("isActive"))) {
                activeScans.add(ps);
            }
        }
        activeScans.sort((a, b) -> {
            int pa = "PACKED".equals(a.get("status")) ? 1 : ("ON_MACHINE".equals(a.get("status")) ? 2 : 3);
            int pb = "PACKED".equals(b.get("status")) ? 1 : ("ON_MACHINE".equals(b.get("status")) ? 2 : 3);
            return Integer.compare(pa, pb);
        });

        Set<Integer> matchedScanIds = new HashSet<>();
        Set<String> matchedCartonSeris = new HashSet<>();

        // Pass 1: Khớp theo mã UCC (CTNBarCode chứa đúng CTNSeriNo thực tế của thùng đã dán nhãn)
        for (Map<String, Object> ps : activeScans) {
            String ucc = str(ps.get("ucc"));
            if (ucc.isEmpty()) continue;
            for (Map<String, Object> c : cartonMap.values()) {
                String cSeri = str(c.get("seri"));
                if (!cSeri.isEmpty() && !matchedCartonSeris.contains(cSeri) && ucc.contains(cSeri)) {
                    applyScanToCarton(c, ps);
                    matchedCartonSeris.add(cSeri);
                    matchedScanIds.add((Integer) ps.get("id"));
                    break;
                }
            }
        }

        // Pass 2: Khớp trực tiếp theo CTNSeriNo
        for (Map<String, Object> ps : activeScans) {
            Integer sid = (Integer) ps.get("id");
            if (matchedScanIds.contains(sid)) continue;
            String sSeri = str(ps.get("seri"));
            Map<String, Object> c = cartonMap.get(sSeri);
            if (c != null && !matchedCartonSeris.contains(sSeri)) {
                applyScanToCarton(c, ps);
                matchedCartonSeris.add(sSeri);
                matchedScanIds.add(sid);
            }
        }

        // Pass 3: Khớp theo cùng ManuSize/CustSize cho các lượt quét bị trùng CTNSeriNo trong EnlineAgvDataCapture
        for (Map<String, Object> ps : activeScans) {
            Integer sid = (Integer) ps.get("id");
            if (matchedScanIds.contains(sid)) continue;
            String sManu = str(ps.get("manuSize"));
            String sCust = str(ps.get("custSize"));
            for (Map<String, Object> c : cartonMap.values()) {
                String cSeri = str(c.get("seri"));
                if (matchedCartonSeris.contains(cSeri)) continue;
                if (sManu.equalsIgnoreCase(str(c.get("manuSize"))) || sCust.equalsIgnoreCase(str(c.get("custSize")))) {
                    applyScanToCarton(c, ps);
                    matchedCartonSeris.add(cSeri);
                    matchedScanIds.add(sid);
                    break;
                }
            }
        }

        // Cập nhật delCtn và delPcs cho từng Size dựa trên các thùng đã giao
        for (Map<String, Object> c : cartonMap.values()) {
            if (!"PENDING".equals(c.get("status"))) {
                String custSz = str(c.get("custSize"));
                Map<String, Object> sz = sizeMap.get(custSz);
                if (sz != null) {
                    sz.put("delCtn", ((int) sz.get("delCtn")) + 1);
                    sz.put("delPcs", ((int) sz.get("delPcs")) + toInt(c.get("qty")));
                }
            }
        }

        List<Map<String, Object>> sizeBreakdown = new ArrayList<>();
        for (Map<String, Object> sz : sizeMap.values()) {
            int pCtn = (int) sz.get("planCtn");
            int dCtn = (int) sz.get("delCtn");
            sz.put("balCtn", Math.max(0, pCtn - dCtn));
            sz.put("pct", pCtn > 0 ? Math.round((dCtn * 100.0) / pCtn) : 0);
            sizeBreakdown.add(sz);
        }

        result.put("poNo", cleanPo);
        result.put("facLine", facLine != null ? facLine : "");
        result.put("sizeBreakdown", sizeBreakdown);
        result.put("cartons", new ArrayList<>(cartonMap.values()));
        result.put("plasticScans", plasticScans);
        return result;
    }

    private void applyScanToCarton(Map<String, Object> c, Map<String, Object> ps) {
        if (!str(ps.get("facLine")).isEmpty()) {
            c.put("facLine", ps.get("facLine"));
        }
        c.put("plastic", ps.get("plastic"));
        c.put("part", ps.get("part"));
        c.put("scanTime", ps.get("scanTime"));
        c.put("ext1", ps.get("ext1"));
        c.put("ext2", ps.get("ext2"));
        c.put("ucc", ps.get("ucc"));
        String pSt = str(ps.get("status"));
        if ("PACKED".equals(pSt)) {
            c.put("status", "BOXED");
        } else if ("ON_MACHINE".equals(pSt)) {
            c.put("status", "ON_MACHINE");
        } else {
            c.put("status", "WAIT_PACK");
        }
        // Đồng bộ lại số thùng thực tế cho bản ghi plasticScan
        ps.put("ctnNo", str(c.get("ctnNo")));
        ps.put("seri", str(c.get("seri")));
        ps.put("custSize", str(c.get("custSize")));
    }

    private String str(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }

    private int toInt(Object o) {
        if (o == null) return 0;
        if (o instanceof Number) return ((Number) o).intValue();
        try {
            return Integer.parseInt(String.valueOf(o).trim());
        } catch (Exception e) {
            return 0;
        }
    }

    private boolean toBool(Object o) {
        if (o == null) return false;
        if (o instanceof Boolean) return (Boolean) o;
        if (o instanceof Number) return ((Number) o).intValue() != 0;
        String s = String.valueOf(o).trim();
        return "1".equals(s) || "true".equalsIgnoreCase(s);
    }
}
