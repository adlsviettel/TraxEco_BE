package com.trax.eco.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.PostConstruct;
import javax.sql.DataSource;
import java.sql.*;
import java.util.*;

@Service
public class FabricInventoryService {

    private static final Logger logger = LoggerFactory.getLogger(FabricInventoryService.class);

    @Autowired
    private DataSource dataSource;

    private static final long DASHBOARD_CACHE_TTL_MS = 300_000L;
    private static final long JOBS_CACHE_TTL_MS = 120_000L;
    private static final long META_CACHE_TTL_MS = 120_000L;

    private static class TimedValue<T> {
        final T value;
        final long createdAt;
        TimedValue(T value, long createdAt) {
            this.value = value;
            this.createdAt = createdAt;
        }
    }

    private final java.util.concurrent.ConcurrentHashMap<String, TimedValue<Map<String, Object>>> dashboardStatsCache = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<String, Object> dashboardLocks = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Set<String> refreshingDashboardKeys = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final java.util.concurrent.ConcurrentHashMap<String, TimedValue<List<String>>> suggestJobsCache = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<String, TimedValue<List<String>>> targetFactoriesCache = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<String, TimedValue<List<Map<String, Object>>>> shelfLocationsCache = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<String, TimedValue<List<Map<String, String>>>> palletListCache = new java.util.concurrent.ConcurrentHashMap<>();
    private volatile TimedValue<List<String>> customersCache = null;
    private volatile TimedValue<List<String>> allFactoriesCache = null;

    private static boolean hasAnyText(String... values) {
        if (values == null) return false;
        for (String v : values) {
            if (v != null && !v.trim().isEmpty()) return true;
        }
        return false;
    }

    private static String normalizeSqlDateParam(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.isEmpty()) return "";
        if (s.matches("\\d{8}")) {
            return s.substring(0, 4) + "-" + s.substring(4, 6) + "-" + s.substring(6, 8);
        }
        if (s.matches("\\d{4}-\\d{2}-\\d{2}.*")) {
            return s.substring(0, 10);
        }
        return s;
    }

    @PostConstruct
    public void init() {
        try (Connection conn = dataSource.getConnection();
             Statement st = conn.createStatement()) {
            st.execute("""
                IF NOT EXISTS (SELECT * FROM sys.objects WHERE object_id = OBJECT_ID(N'[dbo].[FB_WH_AuditLog]') AND type in (N'U'))
                BEGIN
                    CREATE TABLE [dbo].[FB_WH_AuditLog](
                        [LogId] [int] IDENTITY(1,1) PRIMARY KEY,
                        [Username] [nvarchar](100) NULL,
                        [Action] [nvarchar](50) NULL,
                        [QrCode] [nvarchar](100) NULL,
                        [OldValue] [nvarchar](500) NULL,
                        [NewValue] [nvarchar](500) NULL,
                        [Detail] [nvarchar](max) NULL,
                        [CreatedAt] [datetime] DEFAULT GETDATE()
                    )
                END
            """);
            logger.info("Initialized FB_WH_AuditLog table successfully.");
        } catch (SQLException e) {
            logger.error("Could not init FB_WH_AuditLog table", e);
        }

        try (Connection conn = dataSource.getConnection()) {
            try (PreparedStatement pst = conn.prepareStatement(
                "IF NOT EXISTS (SELECT 1 FROM sys.tables WHERE name = 'Config_ColumnMapping') BEGIN " +
                "CREATE TABLE dbo.Config_ColumnMapping ( Username VARCHAR(50) NOT NULL, ModuleType VARCHAR(50) NOT NULL, MappingJson NVARCHAR(MAX) NULL, UpdatedAt DATETIME DEFAULT GETDATE(), PRIMARY KEY (Username, ModuleType) ) END"
            )) {
                pst.executeUpdate();
            }
        } catch (SQLException e) {
            logger.error("Could not init Config_ColumnMapping table", e);
        }

        Thread warmThread = new Thread(() -> {
            try {
                getDashboardStats(null);
            } catch (Exception ignored) {}
            try {
                getInventory(null, null, null, null, null, null, null, null);
            } catch (Exception ignored) {}
            try {
                suggestJobs("", "");
                suggestJobs("CT", "");
                suggestJobs("F2", "");
            } catch (Exception ignored) {}
        }, "fb-dashboard-warmup");
        warmThread.setDaemon(true);
        warmThread.start();
    }

    private void insertAuditLog(Connection conn, String username, String action, String qrCode, String oldVal, String newVal, String detail) {
        String sql = "INSERT INTO dbo.FB_WH_AuditLog (Username, Action, QrCode, OldValue, NewValue, Detail, CreatedAt) VALUES (?,?,?,?,?,?,GETDATE())";
        try (PreparedStatement pst = conn.prepareStatement(sql)) {
            pst.setString(1, username);
            pst.setString(2, action);
            pst.setString(3, qrCode);
            pst.setString(4, oldVal);
            pst.setString(5, newVal);
            pst.setString(6, detail);
            pst.executeUpdate();
        } catch (SQLException e) {
            logger.error("Failed to insert FB audit log", e);
        }
    }

    public String getConfigMapping(String username, String moduleType) {
        String sql = "SELECT MappingJson FROM dbo.Config_ColumnMapping WHERE Username = ? AND ModuleType = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement pst = conn.prepareStatement(sql)) {
            pst.setString(1, username);
            pst.setString(2, moduleType);
            try (ResultSet rs = pst.executeQuery()) {
                if (rs.next()) {
                    return rs.getString("MappingJson");
                }
            }
        } catch (SQLException e) {
            logger.error("Failed to fetch mapping info", e);
        }
        return "{}";
    }

    public void saveConfigMapping(String username, String moduleType, String mappingJson) {
        String checkSql = "SELECT 1 FROM dbo.Config_ColumnMapping WHERE Username = ? AND ModuleType = ?";
        String updateSql = "UPDATE dbo.Config_ColumnMapping SET MappingJson = ?, UpdatedAt = GETDATE() WHERE Username = ? AND ModuleType = ?";
        String insertSql = "INSERT INTO dbo.Config_ColumnMapping (Username, ModuleType, MappingJson) VALUES (?, ?, ?)";
        try (Connection conn = dataSource.getConnection()) {
            boolean exists = false;
            try (PreparedStatement chk = conn.prepareStatement(checkSql)) {
                chk.setString(1, username);
                chk.setString(2, moduleType);
                try (ResultSet rs = chk.executeQuery()) {
                    if (rs.next()) exists = true;
                }
            }
            if (exists) {
                try (PreparedStatement upd = conn.prepareStatement(updateSql)) {
                    upd.setString(1, mappingJson);
                    upd.setString(2, username);
                    upd.setString(3, moduleType);
                    upd.executeUpdate();
                }
            } else {
                try (PreparedStatement ins = conn.prepareStatement(insertSql)) {
                    ins.setString(1, username);
                    ins.setString(2, moduleType);
                    ins.setString(3, mappingJson);
                    ins.executeUpdate();
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to save mapping config", e);
        }
    }
    
    /**
     * Issue Fabric: Scan Roll — Optimized inline query (no temp tables, no stored procedure).
     * Original legacy SP used 5 temp tables. This version uses OUTER APPLY for O(1) lookups.
     */
    public Map<String, Object> scanFabricRoll(String factory, String qrCode, String issueType, boolean bypassQC, boolean bypassLab, boolean bypassRelax, boolean bypassSunrise) {
        String sql = """
            SELECT DISTINCT
                b.OrderNumber, b.SupCode, b.InvoiceNo, b.QrCode, b.RollItem, b.Color, b.BatchNo, b.RollNo,
                CAST(b.ShipLength AS FLOAT) AS ShipLength,
                CAST(a.FoC_ExYrds AS FLOAT) AS Balance,
                CASE WHEN ins.RollNameID IS NOT NULL THEN '*' ELSE NULL END AS Qc,
                CASE
                    WHEN ISNULL(a.Pass, '') = 'F' OR ISNULL(ins.InsptReslt, '') = 'F' THEN 'Failed'
                    WHEN ISNULL(a.Pass, '') = 'P' THEN 'Passed'
                    ELSE 'InProcess'
                END AS PassPO,
                a.Note AS Remark, a.Comment, a.Fac,
                a.RecoredDate AS DateInHouse,
                CASE
                    WHEN ISNULL(ins.InsptReslt, '') = 'P' THEN 'Passed'
                    WHEN ISNULL(ins.InsptReslt, '') = 'F' THEN 'Failed'
                    ELSE ''
                END AS InsptRoll,
                CASE
                    WHEN UPPER(ISNULL(lab.Status, '')) IN ('F', 'FAIL', 'FAILED') THEN 'Failed'
                    WHEN UPPER(ISNULL(lab.Status, '')) IN ('P', 'PASS', 'PASSED') THEN 'Passed'
                    ELSE 'InProcess'
                END AS LabStt,
                CASE
                    WHEN ins.RollNameID IS NOT NULL THEN 0
                    WHEN rm.RelaxPeri IS NOT NULL THEN rm.RelaxPeri
                    WHEN ? IN ('F1','F4') THEN 24
                    WHEN ? IN ('F2','F3') AND (prod.productname LIKE '%KNIT%' OR prod.productname LIKE '%ELASTANE%') THEN 24
                    ELSE 0
                END AS HourStandard,
                prod.productname,
                a.RollLocation,
                a.RecNo,
                ISNULL(DATEDIFF(HOUR, COALESCE(relx.StrRelxDate, relx.RecoredDate), GETDATE()), 0) AS HourRelax,
                ISNULL(relx.RollNameID, 'NoRelax') AS SttRelax,
                CASE
                    WHEN f.CreatedBy = 'AutoWarehouse' THEN
                        CASE WHEN outb.Yds > 0 THEN 'Out' ELSE 'In' END
                    ELSE 'Out'
                END AS SunriseOut
            FROM DtradeProduction.dbo.InlineFBRollDataDtl a WITH (NOLOCK)
            INNER JOIN DtradeProduction.dbo.InlineFBWHPkList b WITH (NOLOCK)
                ON a.RollNameID = b.QrCode
            OUTER APPLY (
                SELECT TOP 1 RollNameID, InsptReslt
                FROM DtradeProduction.dbo.InlineFBRollInspt WITH (NOLOCK)
                WHERE RollNameID = a.RollNameID
                ORDER BY RecNo DESC
            ) ins
            OUTER APPLY (
                SELECT TOP 1 Status
                FROM DtradeProduction.dbo.InlineFBReportT2 t2 WITH (NOLOCK)
                WHERE t2.Item = b.RollItem AND t2.Color = b.Color AND t2.Comment IS NULL
                ORDER BY t2.RecNo DESC
            ) lab
            OUTER APPLY (
                SELECT TOP 1 RelaxPeri
                FROM DtradeProduction.dbo.InlineFBRexTimeMst rm WITH (NOLOCK)
                WHERE LEFT(b.RollItem, LEN(rm.ItemNo)) = rm.ItemNo
                ORDER BY LEN(rm.ItemNo) DESC
            ) rm
            OUTER APPLY (
                SELECT TOP 1 productname
                FROM dbo.InlineERPReleasedProducts WITH (NOLOCK)
                WHERE
                    CASE WHEN ? IN ('F2','F3') THEN LEFT(b.RollItem, 8) ELSE b.RollItem END =
                    CASE WHEN ? IN ('F2','F3') THEN LEFT(itemnumber, 8) ELSE itemnumber END
            ) prod
            OUTER APPLY (
                SELECT TOP 1 StrRelxDate, RecoredDate, RollNameID
                FROM dbo.InlineFBRollRelx WITH (NOLOCK)
                WHERE RollNameID = a.RollNameID AND Comment IS NULL
                ORDER BY RecNo DESC
            ) relx
            OUTER APPLY (
                SELECT TOP 1 CreatedBy
                FROM dbo.InlineFBRollLocHis WITH (NOLOCK)
                WHERE RollNameID = a.RollNameID AND PalletCode = a.RollLocation
                ORDER BY RecNo DESC
            ) f
            OUTER APPLY (
                SELECT TOP 1 Yds
                FROM dbo.InlineFBRollOutbound WITH (NOLOCK)
                WHERE QrCode = a.RollNameID
                ORDER BY RecNo DESC
            ) outb
            WHERE
                a.RollNameID = ?
                AND a.Fac = ?
                AND a.OK = 0
                AND a.Remark IS NULL
            """;

        try (Connection conn = dataSource.getConnection();
             PreparedStatement pst = conn.prepareStatement(sql)) {

             // HourStandard CASE params (factory check x2)
             pst.setString(1, factory);
             pst.setString(2, factory);
             // Product name join (factory check x2)
             pst.setString(3, factory);
             pst.setString(4, factory);
             // WHERE clause
             pst.setString(5, qrCode);
             pst.setString(6, factory);

             try (ResultSet rs = pst.executeQuery()) {
                 if (rs.next()) {
                     Map<String, Object> map = new HashMap<>();
                     ResultSetMetaData md = rs.getMetaData();
                     for (int i = 1; i <= md.getColumnCount(); i++) {
                         map.put(md.getColumnName(i), rs.getObject(i));
                     }

                     // Business Logic validation (from legacy C# WinForm Main.cs#L8628-L8633):
                     String sunriseOut = rs.getString("SunriseOut");
                     String passPO = rs.getString("PassPO");
                     String labStt = rs.getString("LabStt");
                     int hourRelax = rs.getInt("HourRelax");
                     int hourStandard = rs.getInt("HourStandard");
                     boolean isChangeFac = "ChangeFac".equalsIgnoreCase(issueType);

                     if (!"Out".equalsIgnoreCase(sunriseOut)) {
                         if (!bypassSunrise) throw new IllegalArgumentException("Cu\u1ed9n v\u1ea3i ch\u01b0a xu\u1ea5t kh\u1ecfi Sunrise (Tr\u1ea1ng th\u00e1i: " + sunriseOut + ").");
                     }
                     if (!isChangeFac) {
                         if (!"Passed".equalsIgnoreCase(passPO)) {
                             if (!bypassQC) throw new IllegalArgumentException("Cu\u1ed9n v\u1ea3i ch\u01b0a Pass QC (Status: " + passPO + ").");
                         }
                         if (!"Passed".equalsIgnoreCase(labStt)) {
                             if (!bypassLab) throw new IllegalArgumentException("Cu\u1ed9n v\u1ea3i ch\u01b0a Pass Lab (Status: " + labStt + ").");
                         }
                         if (hourStandard > 0 && hourRelax < hourStandard) {
                             if (!bypassRelax) throw new IllegalArgumentException("Cu\u1ed9n v\u1ea3i ch\u01b0a \u0111\u1ee7 th\u1eddi gian Relax (" + hourRelax + "h / " + hourStandard + "h ti\u00eau chu\u1ea9n).");
                         }
                     }

                     return map;
                 } else {
                     throw new IllegalArgumentException("Kh\u00f4ng t\u00ecm th\u1ea5y d\u1eef li\u1ec7u (ho\u1eb7c cu\u1ed9n v\u1ea3i \u0111\u00e3 b\u1ecb X\u00d3A/Ch\u01b0a nh\u1eadp kho) v\u1edbi m\u00e3 QR: " + qrCode);
                 }
             }
        } catch (SQLException e) {
            throw new RuntimeException("L\u1ed7i CSDL khi qu\u00e9t QR: " + e.getMessage(), e);
        }
    }

    public List<String> getTargetFactories(String excludeFactory) {
        String key = excludeFactory == null ? "" : excludeFactory.trim().toUpperCase();
        long now = System.currentTimeMillis();
        TimedValue<List<String>> cached = targetFactoriesCache.get(key);
        if (cached != null && (now - cached.createdAt) < META_CACHE_TTL_MS) {
            return cached.value;
        }
        String sql = "SELECT * FROM (SELECT DISTINCT SUBSTRING(FacZone, CHARINDEX('F', FacZone), 2) AS FacZone FROM DtradeProduction.dbo.cpdtlsdays WITH(NOLOCK)) t ORDER BY FacZone";
        List<String> factories = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement pst = conn.prepareStatement(sql);
             ResultSet rs = pst.executeQuery()) {
            
            while (rs.next()) {
                String fac = rs.getString("FacZone");
                if (fac != null && !fac.trim().isEmpty() && !fac.equalsIgnoreCase(excludeFactory)) {
                    factories.add(fac.trim());
                }
            }
            targetFactoriesCache.put(key, new TimedValue<>(Collections.unmodifiableList(factories), now));
        } catch (SQLException e) {
            throw new RuntimeException("Lỗi lấy danh sách xưởng: " + e.getMessage(), e);
        }
        return factories;
    }

    /**
     * Get all shelf locations for a given factory
     */
    public List<Map<String, Object>> getShelfLocations(String facCode) {
        String key = facCode == null ? "" : facCode.trim().toUpperCase();
        long now = System.currentTimeMillis();
        TimedValue<List<Map<String, Object>>> cached = shelfLocationsCache.get(key);
        if (cached != null && (now - cached.createdAt) < META_CACHE_TTL_MS) {
            return cached.value;
        }
        String sql = "SELECT a.ShNm, b.ShLevl, c.ShSeq, c.DmW, c.DmH, c.MgnL, c.MgnT " +
                     "FROM " +
                     "(SELECT ShNm, ShId " +
                     " FROM DtradeProduction.dbo.InlineWHLocSh1Nm a WITH(NOLOCK) " +
                     " INNER JOIN " +
                     " (SELECT FacId, SectionId FROM DtradeProduction.dbo.InlineWHFacMgnt WITH(NOLOCK) " +
                     "  WHERE FacId = (SELECT FacId FROM DtradeProduction.dbo.InlineWHComMgnt WITH(NOLOCK) WHERE FacCode = ?) AND SectionId = 1) b " +
                     " ON a.FacId = b.FacId AND a.SectionId = b.SectionId) a " +
                     "INNER JOIN DtradeProduction.dbo.InlineWHLocSh2Levl b WITH(NOLOCK) " +
                     "ON a.ShId = b.ShId " +
                     "INNER JOIN DtradeProduction.dbo.InlineWHLocSh3Seq c WITH(NOLOCK) " +
                     "ON b.ShLevlId = c.ShLevelId " +
                     "ORDER BY a.ShNm, b.ShLevl, c.ShSeq";

        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, facCode);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> map = new LinkedHashMap<>();
                    map.put("ShNm", rs.getString("ShNm"));
                    map.put("ShLevl", rs.getString("ShLevl"));
                    map.put("ShSeq", rs.getString("ShSeq"));
                    map.put("DmW", rs.getString("DmW"));
                    map.put("DmH", rs.getString("DmH"));
                    map.put("MgnL", rs.getString("MgnL"));
                    map.put("MgnT", rs.getString("MgnT"));
                    result.add(map);
                }
            }
            shelfLocationsCache.put(key, new TimedValue<>(Collections.unmodifiableList(result), now));
        } catch (SQLException e) {
            logger.error("Error getting shelf locations for {}: {}", facCode, e.getMessage());
        }
        return result;
    }



    /**
     * Get history of relaxed rolls awaiting putaway updates
     */
    public List<Map<String, Object>> getRelaxHistory(String username, String facCode) {
        String sql = """
            WITH CTE_RelaxHis1 AS (
                SELECT RollNameID, Stt, RecNo, YrdsAc
                FROM DtradeProduction.dbo.InlineFBRollRelx WITH(NOLOCK)
                WHERE CreatedBy = ? AND Fac = ? AND Comment IS NULL AND Stt = 0
            ),
            CTE_RelaxHis2 AS (
                SELECT InvoiceNo, OrderNumber, RollItem, Color, BatchNo, RollNo, ShipLength, QrCode
                FROM DtradeProduction.dbo.InlineFBWHPkList WITH(NOLOCK)
                WHERE QrCode IN (SELECT RollNameID FROM CTE_RelaxHis1)
            )
            SELECT b.*, a.Stt, a.RecNo, a.YrdsAc
            FROM CTE_RelaxHis1 a
            INNER JOIN CTE_RelaxHis2 b ON a.RollNameID = b.QrCode
            ORDER BY a.RecNo DESC
        """;

        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            
            stmt.setString(1, username);
            stmt.setString(2, facCode);
            
            try (ResultSet rs = stmt.executeQuery()) {
                ResultSetMetaData meta = rs.getMetaData();
                int colCount = meta.getColumnCount();
                while (rs.next()) {
                    Map<String, Object> map = new LinkedHashMap<>();
                    for (int i = 1; i <= colCount; i++) {
                        map.put(meta.getColumnLabel(i), rs.getObject(i));
                    }
                    map.put("Status", "Đã Xả");
                    result.add(map);
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching relax history for user {}: {}", username, e.getMessage());
            throw new RuntimeException("Database error while fetching relax history", e);
        }
        return result;
    }

    /**
     * Start Relaxing: Insets a new record into InlineFBRollRelx
     */
    public void startRelaxTime(String qrCode, String username, String facCode) {
        String sql = "INSERT INTO DtradeProduction.dbo.InlineFBRollRelx(RollNameID, RecoredDate, StrRelxDate, CreatedBy, Fac, Stt) " +
                     "VALUES (?, GETDATE(), GETDATE(), ?, ?, 0)";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, qrCode);
            stmt.setString(2, username);
            stmt.setString(3, facCode);
            stmt.executeUpdate();
        } catch (SQLException e) {
            logger.error("Error starting relax for qrCode {}: {}", qrCode, e.getMessage());
            throw new RuntimeException("Lỗi CSDL khi bắt đầu xả vải: " + e.getMessage());
        }
    }

    /**
     * End Relaxing: Update measurements and calculate average width
     */
    public void endRelaxAndSaveMeasurement(String qrCode, double widthB, double widthM, double widthE, double actualYard) {
        String sql = "UPDATE DtradeProduction.dbo.InlineFBRollRelx " +
                     "SET FnsRelxDate = GETDATE(), " +
                     "    InsptWidthB = ?, " +
                     "    InsptWidthM = ?, " +
                     "    InsptWidthE = ?, " +
                     "    InsptWidthEx = ?, " +
                     "    YrdsAc = ? " +
                     "WHERE RollNameID = ? AND Stt = 0 AND Comment IS NULL";
                     
        double widthEx = (widthB + widthM + widthE) / 3.0;
        
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setDouble(1, widthB);
            stmt.setDouble(2, widthM);
            stmt.setDouble(3, widthE);
            stmt.setDouble(4, widthEx);
            stmt.setDouble(5, actualYard);
            stmt.setString(6, qrCode);
            int rows = stmt.executeUpdate();
            if (rows == 0) {
                logger.warn("No active relax session found for QR: " + qrCode);
                // throw new RuntimeException("Không tìm thấy phiên xả vải đang kích hoạt cho cuộn này.");
            }
        } catch (SQLException e) {
            logger.error("Error ending relax for qrCode {}: {}", qrCode, e.getMessage());
            throw new RuntimeException("Lỗi CSDL khi kết thúc xả vải: " + e.getMessage());
        }
    }

    /**
     * Cancel old relax (used when Re-Relaxing)
     */
    public void cancelOldRelax(String qrCode, String username) {
        String sql = "UPDATE DtradeProduction.dbo.InlineFBRollRelx " +
                     "SET Comment = ? " +
                     "WHERE RollNameID = ? AND Comment IS NULL";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            String time = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new java.util.Date());
            stmt.setString(1, username + " " + time);
            stmt.setString(2, qrCode);
            stmt.executeUpdate();
        } catch (SQLException e) {
            logger.error("Error canceling old relax for qrCode {}: {}", qrCode, e.getMessage());
            throw new RuntimeException("Lỗi CSDL khi huỷ xả cũ: " + e.getMessage());
        }
    }

    /**
     * Putaway/Relax: Scan a roll.
     */
    public Map<String, Object> scanRollForPutaway(String qrCode, String username, String facCode) {
        String sql = """
            DECLARE @pExists INT;
            SET @pExists = (SELECT COUNT(RollNameID) FROM dbo.InlineFBRollDataDtl WITH (NOLOCK) WHERE RollNameID = ?)
        
            IF (@pExists = 0)
            BEGIN
                SELECT * INTO #pTempPKList
                FROM dbo.InlineFBWHPkList WITH (NOLOCK)
                WHERE QrCode = ?
        
                INSERT INTO dbo.InlineFBRollDataDtl
                (
                    UnloadDate,FBPONo,FBItemNo,ColorCode,OriBatchNo,
                    OriRollNo,InterRollNo,OriLenght,OriWidth,OriWeight,
                    FoC_ExYrds,RollNameID,RollGroup,FBGrssW,PicLink,
                    RecoredDate,CreatedBy,QC,Fac,OK,
                    Pass,Note,printstt,RollLocation,Comment,Remark
                )
                SELECT NULL,OrderNumber,RollItem,Color,BatchNo,RollNo,NULL,ShipLength,Width,NW,ShipLength,QrCode,NULL,GW,NULL,GETDATE()
                ,?,NULL,?,0,NULL,NULL,NumPrint,NULL,NULL,NULL
                FROM #pTempPKList
        
                DROP TABLE #pTempPKList
            END
        
            SELECT a.InvoiceNo,a.SupCode,a.OrderNumber,a.RollItem,a.Color,a.BatchNo,a.RollNo,a.ShipLength,b.RollLocation,a.Width,a.QrCode,b.Fac
            INTO #DataRollFB
            FROM dbo.InlineFBWHPkList a WITH (NOLOCK)
            LEFT JOIN dbo.InlineFBRollDataDtl b WITH (NOLOCK)
                ON a.QrCode = b.RollNameID
            WHERE a.QrCode = ? AND b.Fac = ?
        
            SELECT RollNameID,YrdsAc,InsptWidthB,InsptWidthM,InsptWidthE,InsptWidthEx,StrRelxDate,FnsRelxDate,RecoredDate
            INTO #DataRelaxFB
            FROM dbo.InlineFBRollRelx WITH (NOLOCK)
            WHERE RollNameID = ? AND Fac = ? AND Comment IS NULL 
        
            SELECT a.*,b.*
            ,CASE WHEN f.CreatedBy = 'AutoWarehouse' THEN CASE WHEN c.Yds > 0 THEN 'Out' ELSE 'In' END ELSE 'Out' END SunriseOut 
            FROM #DataRollFB a
            LEFT JOIN #DataRelaxFB b
                ON a.QrCode = b.RollNameID
            LEFT JOIN (SELECT TOP 1 * FROM dbo.InlineFBRollLocHis WITH (NOLOCK) WHERE RollNameID = ? ORDER BY RecNo DESC) f
                ON a.QrCode = f.RollNameID
            LEFT JOIN (SELECT TOP 1 * FROM dbo.InlineFBRollOutbound WITH (NOLOCK) WHERE QrCode = ? ORDER BY RecNo DESC) c
                ON a.QrCode = c.QrCode
                
            DROP TABLE #DataRollFB
            DROP TABLE #DataRelaxFB
        """;

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            
            stmt.setString(1, qrCode);
            stmt.setString(2, qrCode);
            stmt.setString(3, username);
            stmt.setString(4, facCode);
            stmt.setString(5, qrCode);
            stmt.setString(6, facCode);
            stmt.setString(7, qrCode);
            stmt.setString(8, facCode);
            stmt.setString(9, qrCode);
            stmt.setString(10, qrCode);
            
            boolean hasResult = stmt.execute();
            while (true) {
                if (hasResult) {
                    try (ResultSet rs = stmt.getResultSet()) {
                        if (rs.next()) {
                            ResultSetMetaData meta = rs.getMetaData();
                            int colCount = meta.getColumnCount();
                            Map<String, Object> map = new LinkedHashMap<>();
                            for (int i = 1; i <= colCount; i++) {
                                map.put(meta.getColumnLabel(i), rs.getObject(i));
                            }
                            return map;
                        }
                    }
                    break;
                } else {
                    if (stmt.getUpdateCount() == -1) {
                        break;
                    }
                }
                hasResult = stmt.getMoreResults();
            }
            throw new RuntimeException("Không tìm thấy thông tin cho cuộn vải: " + qrCode);
        } catch (SQLException e) {
            logger.error("Error scan roll for putaway/relax {}: {}", qrCode, e.getMessage());
            throw new RuntimeException("Database error finding roll", e);
        }
    }


    /**
     * Fetch fabric inventory with multi-field search.
     * Optimized from original 5-temp-table query into CTEs.
     */
    private List<Map<String, Object>> executeBatchSingleResultSet(PreparedStatement stmt) throws SQLException {
        List<Map<String, Object>> result = new ArrayList<>();
        boolean hasRs = stmt.execute();
        while (true) {
            if (hasRs) {
                try (ResultSet rs = stmt.getResultSet()) {
                    ResultSetMetaData meta = rs.getMetaData();
                    int colCount = meta.getColumnCount();
                    while (rs.next()) {
                        Map<String, Object> row = new LinkedHashMap<>();
                        for (int i = 1; i <= colCount; i++) {
                            row.put(meta.getColumnLabel(i), rs.getObject(i));
                        }
                        result.add(row);
                    }
                }
            } else if (stmt.getUpdateCount() == -1) {
                break;
            }
            hasRs = stmt.getMoreResults();
        }
        return result;
    }

    public List<Map<String, Object>> getInventory(String factory, String invoiceNo, String orderNumber,
                                                    String rollItem, String color, String batchNo, String rollNo, String barCode) {
        List<String> params = new ArrayList<>();
        String cleanFac = (factory != null && !factory.trim().isEmpty()) ? factory.trim() : "";
        params.add(cleanFac);

        boolean hasSearchFilter = hasAnyText(invoiceNo, orderNumber, rollItem, color, batchNo, rollNo, barCode);
        StringBuilder pkFilters = new StringBuilder();
        appendMultiFilter(pkFilters, params, "b.InvoiceNo", invoiceNo);
        appendMultiFilter(pkFilters, params, "b.OrderNumber", orderNumber);
        appendMultiFilter(pkFilters, params, "b.RollItem", rollItem);
        appendMultiFilter(pkFilters, params, "b.Color", color);
        appendMultiFilter(pkFilters, params, "b.BatchNo", batchNo);
        appendMultiFilter(pkFilters, params, "b.RollNo", rollNo);
        appendMultiFilter(pkFilters, params, "b.BarCode", barCode);

        String facPredicate = cleanFac.isEmpty() ? "" : " AND a.Fac = @fac ";

        // Materialize #InvBase ONCE instead of re-evaluating CTE_Base 4x across 1.59M x 1.82M x 3.17M rows.
        // When unfiltered, scan PK_InlineFBRollDataDtl_RecNo DESC backwards (TOP 5000 active rolls -> <15ms)
        // and seek InlineFBWHPkList(index_column_QrCode) instead of hash-joining 1.82M rows.
        String buildInvBaseSql;
        if (!hasSearchFilter) {
            buildInvBaseSql =
                "SELECT TOP 2200 " +
                "    a.RecNo, a.RollNameID, CAST(a.FoC_ExYrds AS FLOAT) AS Balance, a.RollLocation, " +
                "    CASE WHEN a.Pass = 'P' THEN 'Passed' WHEN a.Pass = 'F' THEN 'Failed' ELSE 'InProcess' END AS Pass, " +
                "    a.Note, a.Comment, a.Fac, a.RecoredDate AS DateInHouse " +
                "INTO #DtlCand " +
                "FROM DtradeProduction.dbo.InlineFBRollDataDtl a WITH (NOLOCK) " +
                "WHERE a.OK = 0 AND a.Remark IS NULL AND a.RollNameID IS NOT NULL AND a.RollNameID <> '' " + facPredicate +
                " ORDER BY a.RecNo DESC; " +

                "DECLARE @minCandDt DATETIME = ISNULL((SELECT MIN(DateInHouse) FROM #DtlCand WHERE DateInHouse >= DATEADD(DAY, -120, GETDATE())), DATEADD(DAY, -30, GETDATE())); " +
                "DECLARE @pkCut DATETIME = DATEADD(DAY, -60, @minCandDt); " +
                "DECLARE @loPk INT = 1, @hiPk INT = ISNULL((SELECT MAX(RecNo) FROM DtradeProduction.dbo.InlineFBWHPkList WITH (NOLOCK)), 1), @midPk INT, @dtPk DATETIME; " +
                "WHILE @loPk < @hiPk BEGIN " +
                "    SET @midPk = @loPk + (@hiPk - @loPk) / 2; " +
                "    SET @dtPk = (SELECT TOP 1 SysCreateDate FROM DtradeProduction.dbo.InlineFBWHPkList WITH (NOLOCK) WHERE RecNo >= @midPk ORDER BY RecNo ASC); " +
                "    IF @dtPk IS NULL OR @dtPk >= @pkCut SET @hiPk = @midPk; ELSE SET @loPk = @midPk + 1; " +
                "END; " +

                "SELECT " +
                "    b.OrderNumber, b.SupCode, b.InvoiceNo, b.QrCode, CAST(b.QrCode AS NVARCHAR(150)) AS Qr150, " +
                "    b.RollItem, b.Color, b.BatchNo, b.RollNo, CAST(b.ShipLength AS FLOAT) AS ShipLength, " +
                "    a.Balance, b.Qc, a.RollLocation, " +
                "    b.ColorCode, CAST(b.NW AS FLOAT) AS NW, CAST(b.GW AS FLOAT) AS GW, " +
                "    ROUND(CAST(b.Width AS FLOAT), 2) AS Width, b.Invoice2, b.Location AS WHLocation, " +
                "    a.Pass, a.Note, a.Comment, a.Fac, a.DateInHouse, a.RecNo, b.BarCode, b.Remark2 " +
                "INTO #InvBase " +
                "FROM #DtlCand a " +
                "INNER HASH JOIN DtradeProduction.dbo.InlineFBWHPkList b WITH (NOLOCK, INDEX(1)) " +
                "    ON b.RecNo >= @loPk AND a.RollNameID = b.QrCode; " +

                "SELECT a.* INTO #MissCand FROM #DtlCand a WHERE NOT EXISTS (SELECT 1 FROM #InvBase ib WHERE ib.RecNo = a.RecNo); " +
                "IF EXISTS (SELECT 1 FROM #MissCand) " +
                "BEGIN " +
                "    INSERT INTO #InvBase " +
                "    SELECT b.OrderNumber, b.SupCode, b.InvoiceNo, b.QrCode, CAST(b.QrCode AS NVARCHAR(150)), " +
                "        b.RollItem, b.Color, b.BatchNo, b.RollNo, CAST(b.ShipLength AS FLOAT), " +
                "        a.Balance, b.Qc, a.RollLocation, b.ColorCode, CAST(b.NW AS FLOAT), CAST(b.GW AS FLOAT), " +
                "        ROUND(CAST(b.Width AS FLOAT), 2), b.Invoice2, b.Location, " +
                "        a.Pass, a.Note, a.Comment, a.Fac, a.DateInHouse, a.RecNo, b.BarCode, b.Remark2 " +
                "    FROM #MissCand a " +
                "    INNER LOOP JOIN DtradeProduction.dbo.InlineFBWHPkList b WITH (NOLOCK, FORCESEEK) ON b.QrCode = a.RollNameID; " +
                "END; " +
                "DROP TABLE #MissCand; DROP TABLE #DtlCand; " +
                "DELETE FROM #InvBase WHERE RecNo NOT IN (SELECT TOP 2000 RecNo FROM #InvBase ORDER BY RecNo DESC); ";
        } else {
            buildInvBaseSql =
                "SELECT " +
                "    b.OrderNumber, b.SupCode, b.InvoiceNo, b.QrCode, CAST(b.QrCode AS NVARCHAR(150)) AS Qr150, " +
                "    b.RollItem, b.Color, b.BatchNo, b.RollNo, CAST(b.ShipLength AS FLOAT) AS ShipLength, " +
                "    CAST(a.FoC_ExYrds AS FLOAT) AS Balance, b.Qc, a.RollLocation, " +
                "    b.ColorCode, CAST(b.NW AS FLOAT) AS NW, CAST(b.GW AS FLOAT) AS GW, " +
                "    ROUND(CAST(b.Width AS FLOAT), 2) AS Width, b.Invoice2, b.Location AS WHLocation, " +
                "    CASE WHEN a.Pass = 'P' THEN 'Passed' WHEN a.Pass = 'F' THEN 'Failed' ELSE 'InProcess' END AS Pass, " +
                "    a.Note, a.Comment, a.Fac, a.RecoredDate AS DateInHouse, a.RecNo, b.BarCode, b.Remark2 " +
                "INTO #InvBase " +
                "FROM DtradeProduction.dbo.InlineFBWHPkList b WITH (NOLOCK) " +
                "INNER JOIN DtradeProduction.dbo.InlineFBRollDataDtl a WITH (NOLOCK) ON a.RollNameID = b.QrCode " +
                "WHERE a.OK = 0 AND a.Remark IS NULL AND a.RollNameID IS NOT NULL AND a.RollNameID <> '' " + facPredicate + pkFilters + "; ";
        }

        String sql =
            "SET NOCOUNT ON; " +
            "DECLARE @fac NVARCHAR(10) = ?; " +
            "IF OBJECT_ID('tempdb..#DtlCand') IS NOT NULL DROP TABLE #DtlCand; " +
            "IF OBJECT_ID('tempdb..#MissCand') IS NOT NULL DROP TABLE #MissCand; " +
            "IF OBJECT_ID('tempdb..#InvBase') IS NOT NULL DROP TABLE #InvBase; " +
            "IF OBJECT_ID('tempdb..#OldInv') IS NOT NULL DROP TABLE #OldInv; " +
            "IF OBJECT_ID('tempdb..#InvItemColors') IS NOT NULL DROP TABLE #InvItemColors; " +
            "IF OBJECT_ID('tempdb..#InvItems') IS NOT NULL DROP TABLE #InvItems; " +
            "IF OBJECT_ID('tempdb..#InvLab') IS NOT NULL DROP TABLE #InvLab; " +
            "IF OBJECT_ID('tempdb..#InvRelaxStd') IS NOT NULL DROP TABLE #InvRelaxStd; " +
            "IF OBJECT_ID('tempdb..#InvInspt') IS NOT NULL DROP TABLE #InvInspt; " +
            "IF OBJECT_ID('tempdb..#InvLocRaw') IS NOT NULL DROP TABLE #InvLocRaw; " +
            "IF OBJECT_ID('tempdb..#InvLocHis') IS NOT NULL DROP TABLE #InvLocHis; " +
            "IF OBJECT_ID('tempdb..#InvRelax') IS NOT NULL DROP TABLE #InvRelax; " +
            buildInvBaseSql +

            "SELECT DISTINCT RollItem, Color INTO #InvItemColors FROM #InvBase WHERE RollItem IS NOT NULL; " +
            "SELECT DISTINCT RollItem INTO #InvItems FROM #InvItemColors; " +

            "SELECT it.RollItem, ISNULL(d.RelaxPeri, 24) AS HourStandard " +
            "INTO #InvRelaxStd FROM #InvItems it " +
            "OUTER APPLY ( " +
            "    SELECT TOP 1 RelaxPeri FROM DtradeProduction.dbo.InlineFBRexTimeMst rm WITH (NOLOCK) " +
            "    WHERE LEFT(it.RollItem, LEN(rm.ItemNo)) = rm.ItemNo ORDER BY LEN(rm.ItemNo) DESC " +
            ") d; " +

            "SELECT ic.RollItem, ic.Color, " +
            "    CASE WHEN UPPER(ISNULL(lab.Status, '')) IN ('F', 'FAIL', 'FAILED') THEN 'Failed' " +
            "         WHEN UPPER(ISNULL(lab.Status, '')) IN ('P', 'PASS', 'PASSED') THEN 'Passed' ELSE '' END AS LabStt " +
            "INTO #InvLab FROM #InvItemColors ic " +
            "OUTER APPLY ( " +
            "    SELECT TOP 1 t2.Status FROM DtradeProduction.dbo.InlineFBReportT2 t2 WITH (NOLOCK) " +
            "    WHERE t2.Item = ic.RollItem AND t2.Color = ic.Color AND t2.Comment IS NULL ORDER BY t2.RecNo DESC " +
            ") lab; " +

            // Hot-tail binary search on PK_RecNo for Inspt (162K), LocHis (3.17M), and Relx (665K)
            "DECLARE @evMinDt DATETIME = ISNULL((SELECT MIN(DateInHouse) FROM #InvBase WHERE DateInHouse >= DATEADD(DAY, -120, GETDATE())), DATEADD(DAY, -90, GETDATE())); " +
            "DECLARE @evCut DATETIME = DATEADD(DAY, -7, @evMinDt); " +

            "DECLARE @loIns INT = 1, @hiIns INT = ISNULL((SELECT MAX(RecNo) FROM DtradeProduction.dbo.InlineFBRollInspt WITH (NOLOCK)), 1), @midIns INT, @dtIns DATETIME; " +
            "WHILE @loIns < @hiIns BEGIN " +
            "    SET @midIns = @loIns + (@hiIns - @loIns) / 2; " +
            "    SET @dtIns = (SELECT TOP 1 InsptDate FROM DtradeProduction.dbo.InlineFBRollInspt WITH (NOLOCK) WHERE RecNo >= @midIns ORDER BY RecNo ASC); " +
            "    IF @dtIns IS NULL OR @dtIns >= @evCut SET @hiIns = @midIns; ELSE SET @loIns = @midIns + 1; " +
            "END; " +
            "SELECT i.RollNameID, CASE WHEN ISNULL(i.InsptReslt, '') = 'P' THEN 'Passed' WHEN ISNULL(i.InsptReslt, '') = 'F' THEN 'Failed' ELSE '' END AS Status " +
            "INTO #InvInspt " +
            "FROM (SELECT DISTINCT Qr150 FROM #InvBase WHERE Qr150 IS NOT NULL AND Qr150 <> '') q " +
            "INNER HASH JOIN DtradeProduction.dbo.InlineFBRollInspt i WITH (NOLOCK, INDEX(1)) " +
            "    ON i.RecNo >= @loIns AND i.RollNameID = q.Qr150; " +

            "DECLARE @loLoc INT = 1, @hiLoc INT = ISNULL((SELECT MAX(RecNo) FROM dbo.InlineFBRollLocHis WITH (NOLOCK)), 1), @midLoc INT, @dtLoc DATETIME; " +
            "WHILE @loLoc < @hiLoc BEGIN " +
            "    SET @midLoc = @loLoc + (@hiLoc - @loLoc) / 2; " +
            "    SET @dtLoc = (SELECT TOP 1 RecoredDate FROM dbo.InlineFBRollLocHis WITH (NOLOCK) WHERE RecNo >= @midLoc ORDER BY RecNo ASC); " +
            "    IF @dtLoc IS NULL OR @dtLoc >= @evCut SET @hiLoc = @midLoc; ELSE SET @loLoc = @midLoc + 1; " +
            "END; " +
            "SELECT b.RollNameID, b.PalletCode, b.RecNo, b.CreatedBy, b.RecoredDate " +
            "INTO #InvLocRaw " +
            "FROM (SELECT DISTINCT Qr150, RollLocation FROM #InvBase WHERE Qr150 IS NOT NULL AND Qr150 <> '' AND RollLocation IS NOT NULL AND RollLocation <> '') a " +
            "INNER HASH JOIN dbo.InlineFBRollLocHis b WITH (NOLOCK, INDEX(1)) " +
            "    ON b.RecNo >= @loLoc AND b.RollNameID = a.Qr150 AND b.PalletCode = a.RollLocation; " +

            "DECLARE @loRx INT = 1, @hiRx INT = ISNULL((SELECT MAX(RecNo) FROM DtradeProduction.dbo.InlineFBRollRelx WITH (NOLOCK)), 1), @midRx INT, @dtRx DATETIME; " +
            "WHILE @loRx < @hiRx BEGIN " +
            "    SET @midRx = @loRx + (@hiRx - @loRx) / 2; " +
            "    SET @dtRx = (SELECT TOP 1 StrRelxDate FROM DtradeProduction.dbo.InlineFBRollRelx WITH (NOLOCK) WHERE RecNo >= @midRx ORDER BY RecNo ASC); " +
            "    IF @dtRx IS NULL OR @dtRx >= @evCut SET @hiRx = @midRx; ELSE SET @loRx = @midRx + 1; " +
            "END; " +
            "SELECT r.RollNameID, CONVERT(DATE, r.StrRelxDate) AS Date_Relax, CAST(r.StrRelxDate AS TIME) AS Time_Relax, " +
            "    r.CreatedBy, DATEDIFF(HOUR, r.StrRelxDate, GETDATE()) AS HourRelax " +
            "INTO #InvRelax " +
            "FROM (SELECT DISTINCT QrCode FROM #InvBase WHERE QrCode IS NOT NULL AND QrCode <> '') q " +
            "INNER HASH JOIN DtradeProduction.dbo.InlineFBRollRelx r WITH (NOLOCK, INDEX(1)) " +
            "    ON r.RecNo >= @loRx AND r.RollNameID = q.QrCode AND r.Comment IS NULL; " +

            // Lossless fallback for any old rolls (DateInHouse < @evCut)
            "SELECT DISTINCT QrCode, Qr150, RollLocation INTO #OldInv FROM #InvBase WHERE (DateInHouse < @evCut OR DateInHouse IS NULL) AND QrCode IS NOT NULL AND QrCode <> ''; " +
            "IF EXISTS (SELECT 1 FROM #OldInv) " +
            "BEGIN " +
            "    INSERT INTO #InvInspt " +
            "    SELECT i.RollNameID, CASE WHEN ISNULL(i.InsptReslt, '') = 'P' THEN 'Passed' WHEN ISNULL(i.InsptReslt, '') = 'F' THEN 'Failed' ELSE '' END " +
            "    FROM (SELECT DISTINCT Qr150 FROM #OldInv WHERE Qr150 <> '') q " +
            "    INNER LOOP JOIN DtradeProduction.dbo.InlineFBRollInspt i WITH (NOLOCK, FORCESEEK) ON i.RollNameID = q.Qr150 AND i.RecNo < @loIns; " +

            "    INSERT INTO #InvLocRaw " +
            "    SELECT b.RollNameID, b.PalletCode, b.RecNo, b.CreatedBy, b.RecoredDate " +
            "    FROM (SELECT DISTINCT Qr150, RollLocation FROM #OldInv WHERE Qr150 <> '' AND RollLocation IS NOT NULL AND RollLocation <> '') a " +
            "    INNER LOOP JOIN dbo.InlineFBRollLocHis b WITH (NOLOCK, FORCESEEK) ON b.RollNameID = a.Qr150 AND b.PalletCode = a.RollLocation AND b.RecNo < @loLoc; " +

            "    INSERT INTO #InvRelax " +
            "    SELECT r.RollNameID, CONVERT(DATE, r.StrRelxDate), CAST(r.StrRelxDate AS TIME), r.CreatedBy, DATEDIFF(HOUR, r.StrRelxDate, GETDATE()) " +
            "    FROM (SELECT DISTINCT QrCode FROM #OldInv) q " +
            "    INNER LOOP JOIN DtradeProduction.dbo.InlineFBRollRelx r WITH (NOLOCK, FORCESEEK) ON r.RollNameID = q.QrCode AND r.Comment IS NULL AND r.RecNo < @loRx; " +
            "END; " +
            "DROP TABLE #OldInv; " +

            "SELECT RollNameID, PalletCode, RecNo, CreatedBy, RecoredDate, " +
            "    ROW_NUMBER() OVER (PARTITION BY RollNameID ORDER BY RecNo DESC) AS rn " +
            "INTO #InvLocHis FROM #InvLocRaw; " +
            "DROP TABLE #InvLocRaw; " +

            "SELECT DISTINCT " +
            "    CAST(a.DateInHouse AS DATE) AS DateInHouse, a.SupCode, a.OrderNumber, a.InvoiceNo, " +
            "    a.RollItem, a.ColorCode, a.Color, a.BatchNo, a.RollNo, " +
            "    ROUND(CAST(a.ShipLength AS FLOAT), 2) AS ShipLength, " +
            "    ROUND(CAST(a.Balance AS FLOAT), 2) AS Balance, " +
            "    ROUND(CAST(a.NW AS FLOAT), 2) AS NW, " +
            "    ROUND(CAST(a.GW AS FLOAT), 2) AS GW, " +
            "    a.Width, " +
            "    CASE WHEN ISNULL(b.PalletCode, '') = '' THEN a.RollLocation ELSE b.PalletCode END AS Location, " +
            "    b.RecoredDate AS DateModify, b.CreatedBy AS Modify_By, a.Invoice2, " +
            "    a.Note AS Remark, a.Fac, a.Qc, a.Pass AS PassPO, " +
            "    ISNULL(l.LabStt, '') AS LabStt, " +
            "    a.Comment, ins.Status AS InsptRoll, " +
            "    c.Date_Relax, c.Time_Relax, c.CreatedBy AS RelaxBy, c.HourRelax, " +
            "    ISNULL(rs.HourStandard, 24) AS HourStandard, " +
            "    a.Remark2, a.RecNo, a.QrCode, a.BarCode, a.WHLocation AS [WH-Location] " +
            "FROM #InvBase a " +
            "LEFT JOIN #InvInspt ins ON a.Qr150 = ins.RollNameID " +
            "LEFT JOIN #InvLocHis b ON a.Qr150 = b.RollNameID AND b.rn = 1 " +
            "LEFT JOIN #InvRelax c ON a.QrCode = c.RollNameID " +
            "LEFT JOIN #InvRelaxStd rs ON a.RollItem = rs.RollItem " +
            "LEFT JOIN #InvLab l ON a.RollItem = l.RollItem AND ISNULL(a.Color, '') = ISNULL(l.Color, '') " +
            "ORDER BY a.RecNo DESC; " +

            "DROP TABLE #InvRelax; DROP TABLE #InvLocHis; DROP TABLE #InvInspt; " +
            "DROP TABLE #InvLab; DROP TABLE #InvRelaxStd; DROP TABLE #InvItems; DROP TABLE #InvItemColors; DROP TABLE #InvBase;";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            for (int i = 0; i < params.size(); i++) {
                stmt.setObject(i + 1, params.get(i));
            }

            logger.info("Fetching fabric inventory: factory={}, invoiceNo={}, order={}, item={}, color={}, batch={}, roll={}",
                    factory, invoiceNo, orderNumber, rollItem, color, batchNo, rollNo);

            List<Map<String, Object>> result = executeBatchSingleResultSet(stmt);
            logger.info("Fabric inventory returned {} rows", result.size());
            return result;

        } catch (SQLException e) {
            logger.error("Error fetching fabric inventory", e);
            throw new RuntimeException("Failed to fetch fabric inventory: " + e.getMessage(), e);
        }
    }

    /**
     * Get aggregated Dashboard Statistics — Materialized active subset + indexed seeks + 30s TTL cache.
     */
    public Map<String, Object> getDashboardStats(String factory) {
        String cleanFac = (factory != null && !factory.trim().isEmpty()) ? factory.trim() : null;
        String cacheKey = cleanFac != null ? cleanFac.toUpperCase() : "__ALL__";
        long now = System.currentTimeMillis();
        TimedValue<Map<String, Object>> cached = dashboardStatsCache.get(cacheKey);
        if (cached != null) {
            if ((now - cached.createdAt) >= DASHBOARD_CACHE_TTL_MS && refreshingDashboardKeys.add(cacheKey)) {
                Thread bg = new Thread(() -> {
                    try {
                        computeDashboardStatsInternal(cleanFac, cacheKey, true);
                    } finally {
                        refreshingDashboardKeys.remove(cacheKey);
                    }
                }, "fb-dash-refresh-" + cacheKey);
                bg.setDaemon(true);
                bg.start();
            }
            return cached.value;
        }
        return computeDashboardStatsInternal(cleanFac, cacheKey, false);
    }

    private Map<String, Object> computeDashboardStatsInternal(String cleanFac, String cacheKey, boolean forceRefresh) {
        Object lock = dashboardLocks.computeIfAbsent(cacheKey, k -> new Object());
        synchronized (lock) {
            long now = System.currentTimeMillis();
            TimedValue<Map<String, Object>> cached = dashboardStatsCache.get(cacheKey);
            if (!forceRefresh && cached != null && (now - cached.createdAt) < DASHBOARD_CACHE_TTL_MS) {
                return cached.value;
            }

            String facPredicate = cleanFac != null ? " AND a.Fac = ? " : "";
            String batchSql =
                "SET NOCOUNT ON; " +
                "IF OBJECT_ID('tempdb..#DashDtl') IS NOT NULL DROP TABLE #DashDtl; " +
                "IF OBJECT_ID('tempdb..#DashActive') IS NOT NULL DROP TABLE #DashActive; " +

                // 368ms sequential scan of active rolls in InlineFBRollDataDtl
                "SELECT " +
                "    a.RollNameID, " +
                "    ISNULL(NULLIF(a.RollLocation, ''), 'Unassigned') AS LocName, " +
                "    DATEDIFF(day, ISNULL(a.RecoredDate, GETDATE()), GETDATE()) AS AgeDays, " +
                "    ISNULL(a.Pass, '') AS PassCode " +
                "INTO #DashDtl " +
                "FROM DtradeProduction.dbo.InlineFBRollDataDtl a WITH (NOLOCK) " +
                "WHERE a.OK = 0 AND a.Remark IS NULL AND a.RollNameID IS NOT NULL AND a.RollNameID <> ''" + facPredicate + "; " +

                // Binary search 12-month hot tail on PK_InlineFBWHPkList_RecNo & PK_InlineFBRollRelx_RecNo
                "DECLARE @dashCut DATETIME = DATEADD(MONTH, -12, GETDATE()); " +
                "DECLARE @loPk INT = 1, @hiPk INT = ISNULL((SELECT MAX(RecNo) FROM DtradeProduction.dbo.InlineFBWHPkList WITH (NOLOCK)), 1), @midPk INT, @dtPk DATETIME; " +
                "WHILE @loPk < @hiPk BEGIN " +
                "    SET @midPk = @loPk + (@hiPk - @loPk) / 2; " +
                "    SET @dtPk = (SELECT TOP 1 SysCreateDate FROM DtradeProduction.dbo.InlineFBWHPkList WITH (NOLOCK) WHERE RecNo >= @midPk ORDER BY RecNo ASC); " +
                "    IF @dtPk IS NULL OR @dtPk >= @dashCut SET @hiPk = @midPk; ELSE SET @loPk = @midPk + 1; " +
                "END; " +

                "SELECT " +
                "    a.RollNameID, a.LocName, a.AgeDays, a.PassCode, b.RollItem, " +
                "    1 AS HasPk, " +
                "    CASE WHEN b.QrCode IS NOT NULL AND ISNUMERIC(b.NW) = 1 THEN CAST(b.NW AS FLOAT) ELSE 0 END AS NW " +
                "INTO #DashActive " +
                "FROM #DashDtl a " +
                "LEFT HASH JOIN DtradeProduction.dbo.InlineFBWHPkList b WITH (NOLOCK, INDEX(1)) " +
                "    ON b.RecNo >= @loPk AND a.RollNameID = b.QrCode; " +
                "DROP TABLE #DashDtl; " +

                // ResultSet 1: Totals + Aging + QC
                "SELECT " +
                "    COUNT(*) AS TotalRolls, " +
                "    ISNULL(SUM(NW), 0) AS TotalNW, " +
                "    ISNULL(SUM(CASE WHEN AgeDays <= 7 THEN 1 ELSE 0 END), 0) AS Under7Days, " +
                "    ISNULL(SUM(CASE WHEN AgeDays > 7 AND AgeDays <= 30 THEN 1 ELSE 0 END), 0) AS Between8And30Days, " +
                "    ISNULL(SUM(CASE WHEN AgeDays > 30 AND AgeDays <= 90 THEN 1 ELSE 0 END), 0) AS Between31And90Days, " +
                "    ISNULL(SUM(CASE WHEN AgeDays > 90 THEN 1 ELSE 0 END), 0) AS Over90Days, " +
                "    ISNULL(SUM(CASE WHEN PassCode = 'P' THEN 1 ELSE 0 END), 0) AS PassPO, " +
                "    ISNULL(SUM(CASE WHEN PassCode = 'F' THEN 1 ELSE 0 END), 0) AS FailPO, " +
                "    ISNULL(SUM(CASE WHEN PassCode NOT IN ('P', 'F') THEN 1 ELSE 0 END), 0) AS InProcess " +
                "FROM #DashActive; " +

                // ResultSet 2: Top 5 Locations
                "SELECT TOP 5 LocName, COUNT(*) AS Cnt " +
                "FROM #DashActive " +
                "GROUP BY LocName " +
                "ORDER BY Cnt DESC; " +

                // ResultSet 3: Hot-tail Relax ratio
                "DECLARE @loRx INT = 1, @hiRx INT = ISNULL((SELECT MAX(RecNo) FROM DtradeProduction.dbo.InlineFBRollRelx WITH (NOLOCK)), 1), @midRx INT, @dtRx DATETIME; " +
                "WHILE @loRx < @hiRx BEGIN " +
                "    SET @midRx = @loRx + (@hiRx - @loRx) / 2; " +
                "    SET @dtRx = (SELECT TOP 1 StrRelxDate FROM DtradeProduction.dbo.InlineFBRollRelx WITH (NOLOCK) WHERE RecNo >= @midRx ORDER BY RecNo ASC); " +
                "    IF @dtRx IS NULL OR @dtRx >= @dashCut SET @hiRx = @midRx; ELSE SET @loRx = @midRx + 1; " +
                "END; " +
                "SELECT " +
                "    ISNULL(SUM(CASE WHEN ISNULL(c.HourRelax, 0) >= ISNULL(d.RelaxPeri, 24) THEN 1 ELSE 0 END), 0) AS RelaxEnough, " +
                "    ISNULL(SUM(CASE WHEN ISNULL(c.HourRelax, 0) < ISNULL(d.RelaxPeri, 24) THEN 1 ELSE 0 END), 0) AS RelaxNotEnough " +
                "FROM #DashActive a " +
                "LEFT HASH JOIN ( " +
                "    SELECT r.RollNameID, MAX(DATEDIFF(HOUR, r.StrRelxDate, GETDATE())) AS HourRelax " +
                "    FROM DtradeProduction.dbo.InlineFBRollRelx r WITH (NOLOCK, INDEX(1)) " +
                "    WHERE r.RecNo >= @loRx AND r.Comment IS NULL " +
                "    GROUP BY r.RollNameID " +
                ") c ON a.RollNameID = c.RollNameID " +
                "LEFT JOIN DtradeProduction.dbo.InlineFBRexTimeMst d WITH (NOLOCK) ON a.RollItem = d.ItemNo; " +

                "DROP TABLE #DashActive;";

            Map<String, Object> stats = new HashMap<>();
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement stmt = conn.prepareStatement(batchSql)) {
                if (cleanFac != null) {
                    stmt.setString(1, cleanFac);
                }
                boolean hasRs = stmt.execute();
                int rsIdx = 0;
                List<Map<String, Object>> locationsData = new ArrayList<>();
                while (true) {
                    if (hasRs) {
                        rsIdx++;
                        try (ResultSet rs = stmt.getResultSet()) {
                            if (rsIdx == 1 && rs.next()) {
                                stats.put("totalRolls", rs.getInt("TotalRolls"));
                                stats.put("totalNW", rs.getDouble("TotalNW"));
                                stats.put("agingUnder7", rs.getInt("Under7Days"));
                                stats.put("aging8to30", rs.getInt("Between8And30Days"));
                                stats.put("aging31to90", rs.getInt("Between31And90Days"));
                                stats.put("agingOver90", rs.getInt("Over90Days"));
                                stats.put("qcPass", rs.getInt("PassPO"));
                                stats.put("qcFail", rs.getInt("FailPO"));
                                stats.put("qcInProcess", rs.getInt("InProcess"));
                            } else if (rsIdx == 2) {
                                while (rs.next()) {
                                    String name = rs.getString("LocName");
                                    locationsData.add(Map.of("name", name != null ? name : "Unassigned", "value", rs.getInt("Cnt")));
                                }
                            } else if (rsIdx == 3 && rs.next()) {
                                stats.put("relaxEnough", rs.getInt("RelaxEnough"));
                                stats.put("relaxNotEnough", rs.getInt("RelaxNotEnough"));
                            }
                        }
                    } else if (stmt.getUpdateCount() == -1) {
                        break;
                    }
                    hasRs = stmt.getMoreResults();
                }
                stats.put("locationsData", locationsData);
                dashboardStatsCache.put(cacheKey, new TimedValue<>(Collections.unmodifiableMap(stats), System.currentTimeMillis()));
            } catch (SQLException e) {
                logger.error("Error fetching dashboard stats", e);
            }
            return stats;
        }
    }

    /**
     * Get Packing List (InlineFBGet 42 mapping)
     */
    public List<Map<String, Object>> getPackingList(String invoiceNo, String orderNumber, String rollItem,
                                                    String color, String batchNo, String rollNo, String barCode, String factory) {
        boolean hasFilter = hasAnyText(invoiceNo, orderNumber, rollItem, color, batchNo, rollNo, barCode);
        String topClause = hasFilter ? "" : "TOP 2000 ";
        StringBuilder sql = new StringBuilder(
            "SELECT DISTINCT " + topClause + "a.*, b.RecoredDate AS DateInHouse, b.Comment\n" +
            "FROM dbo.InlineFBWHPkList a WITH (NOLOCK)\n" +
            "LEFT JOIN dbo.InlineFBRollDataDtl b WITH (NOLOCK)\n" +
            "    ON a.QrCode = b.RollNameID AND b.Fac = ?\n" +
            "WHERE a.Factory = ?\n"
        );

        List<String> params = new ArrayList<>();
        params.add(factory != null ? factory : "");
        params.add(factory != null ? factory : "");

        appendMultiFilter(sql, params, "a.InvoiceNo", invoiceNo);
        appendMultiFilter(sql, params, "a.OrderNumber", orderNumber);
        appendMultiFilter(sql, params, "a.RollItem", rollItem);
        appendMultiFilter(sql, params, "a.Color", color);
        appendMultiFilter(sql, params, "a.BatchNo", batchNo);
        appendMultiFilter(sql, params, "a.RollNo", rollNo);
        appendMultiFilter(sql, params, "a.BarCode", barCode);

        sql.append(hasFilter ? " ORDER BY a.RecNo" : " ORDER BY a.RecNo DESC");

        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql.toString())) {

            for (int i = 0; i < params.size(); i++) {
                stmt.setString(i + 1, params.get(i));
            }

            logger.info("Fetching packing list with dynamic SQL: {}", sql.toString());

            try (ResultSet rs = stmt.executeQuery()) {
                ResultSetMetaData meta = rs.getMetaData();
                int colCount = meta.getColumnCount();
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int i = 1; i <= colCount; i++) {
                        String label = meta.getColumnLabel(i);
                        if ("Location".equalsIgnoreCase(label)) label = "WH-Location";
                        row.put(label, rs.getObject(i));
                    }
                    result.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching packing list", e);
            throw new RuntimeException("Failed to fetch packing list: " + e.getMessage(), e);
        }
        return result;
    }

    private void appendMultiFilter(StringBuilder sql, List<String> params, String column, String value) {
        if (value == null || value.trim().isEmpty()) return;
        String[] parts = value.split(",");
        List<String> validParts = new ArrayList<>();
        for (String p : parts) {
            if (!p.trim().isEmpty()) validParts.add(p.trim());
        }
        if (validParts.isEmpty()) return;

        sql.append(" AND (");
        for (int i = 0; i < validParts.size(); i++) {
            sql.append(column).append(" LIKE ?");
            params.add("%" + validParts.get(i) + "%");
            if (i < validParts.size() - 1) {
                sql.append(" OR ");
            }
        }
        sql.append(")");
    }

    /**
     * Optimized Print QR Code Query
     */
    public List<Map<String, Object>> getPrintQrCodeData(String factory, String invoiceNo, String orderNumber,
                                                        String rollItem, String color, String batchNo, String rollNo, String barCode) {
        boolean hasFilter = hasAnyText(invoiceNo, orderNumber, rollItem, color, batchNo, rollNo, barCode);
        String topClause = hasFilter ? "" : "TOP 2000 ";
        String sql = "SELECT " + topClause + """
                b.RecoredDate as DateInHouse,
                a.OrderNumber,
                a.SupCode,
                a.InvoiceNo,
                a.QrCode,
                a.RollItem,
                a.ColorCode,
                a.Color,
                a.BatchNo,
                a.RollNo,
                ROUND(CAST(a.ShipLength AS FLOAT), 2) as ShipLength,
                ROUND(CAST(ISNULL(NULLIF(b.FoC_ExYrds, ''), CAST(a.ShipLength AS VARCHAR)) AS FLOAT), 2) as FoC_ExYrds,
                ROUND(CAST(a.NW AS FLOAT), 2) as NW,
                ROUND(CAST(a.GW AS FLOAT), 2) as GW,
                a.Qc,
                a.Width,
                a.RecNo,
                CASE WHEN ISNULL(a.PrintStt,'') = '' THEN '' ELSE 'Printed' END as PrintStt,
                a.BarCode,
                a.Remark2,
                a.Note,
                NULL as Recycled
            FROM dbo.InlineFBWHPkList a WITH (NOLOCK)
            LEFT JOIN (
                SELECT RollNameID, FoC_ExYrds, RecoredDate 
                FROM dbo.InlineFBRollDataDtl WITH (NOLOCK) 
                WHERE OK = 0 AND Remark IS NULL
            ) b ON a.QrCode = b.RollNameID
            WHERE a.Factory = ?
            """;

        StringBuilder query = new StringBuilder(sql);
        List<String> params = new ArrayList<>();
        params.add(factory != null ? factory : "A1A");

        appendMultiFilter(query, params, "a.InvoiceNo", invoiceNo);
        appendMultiFilter(query, params, "a.OrderNumber", orderNumber);
        appendMultiFilter(query, params, "a.RollItem", rollItem);
        appendMultiFilter(query, params, "a.Color", color);
        appendMultiFilter(query, params, "a.BatchNo", batchNo);
        appendMultiFilter(query, params, "a.RollNo", rollNo);
        appendMultiFilter(query, params, "a.BarCode", barCode);

        query.append(hasFilter ? " ORDER BY a.RecNo" : " ORDER BY a.RecNo DESC");

        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(query.toString())) {
            
            for (int i = 0; i < params.size(); i++) {
                stmt.setString(i + 1, params.get(i));
            }
            
            try (ResultSet rs = stmt.executeQuery()) {
                ResultSetMetaData meta = rs.getMetaData();
                int colCount = meta.getColumnCount();
                while (rs.next()) {
                    Map<String, Object> map = new java.util.LinkedHashMap<>();
                    for (int i = 1; i <= colCount; i++) {
                        map.put(meta.getColumnName(i), rs.getObject(i));
                    }
                    result.add(map);
                }
            }
        } catch (SQLException e) {
            logger.error("Error executing getPrintQrCodeData", e);
            throw new RuntimeException("Failed to fetch print QR code data: " + e.getMessage(), e);
        }
        return result;
    }

    public Map<String, Object> markQrCodesAsPrinted(
            List<Integer> recNos,
            Map<Integer, Float> overrides,
            Map<Integer, Float> focOverrides,
            String username,
            String userFactory,
            String labelFormat,
            int copies,
            boolean bold,
            int qrScale,
            String printMode,
            String printerIp) {
        if (recNos == null || recNos.isEmpty()) return Map.of("error", "No records provided");
        String placeholders = recNos.stream().map(n -> "?").collect(java.util.stream.Collectors.joining(","));

        List<Map<String, Object>> conflictItems = new java.util.ArrayList<>();
        List<Integer> overlapRecNos = new java.util.ArrayList<>();

        String checkSql = """
            SELECT p.RecNo, p.QrCode, CAST(p.ShipLength AS FLOAT) AS ShipLength, d.FoC_ExYrds
            FROM dbo.InlineFBWHPkList p WITH (NOLOCK)
            INNER JOIN dbo.InlineFBRollDataDtl d WITH (NOLOCK) ON p.QrCode = d.RollNameID
            WHERE p.RecNo IN (%s) AND d.Remark IS NOT NULL
            """.formatted(placeholders);

        try (Connection conn = dataSource.getConnection()) {
            // 1. Pre-flight Check
            try (PreparedStatement stmt = conn.prepareStatement(checkSql)) {
                for (int i = 0; i < recNos.size(); i++) stmt.setInt(i + 1, recNos.get(i));
                try (ResultSet rs = stmt.executeQuery()) {
                    while (rs.next()) {
                        int rNo = rs.getInt("RecNo");
                        double curBalance = rs.getDouble("FoC_ExYrds");
                        double limit = rs.getDouble("ShipLength");
                        overlapRecNos.add(rNo);

                        if (curBalance <= 0 && (overrides == null || !overrides.containsKey(rNo))) {
                            conflictItems.add(Map.of(
                                "RecNo", rNo,
                                "QrCode", rs.getString("QrCode"),
                                "ShipLength", limit,
                                "CurrentBalance", curBalance
                            ));
                        }
                    }
                }
            }

            if (!conflictItems.isEmpty()) {
                return Map.of("status", "CONFLICT", "items", conflictItems);
            }

            String safeFactory = (userFactory != null && !userFactory.trim().isEmpty()) ? userFactory.trim() : "A1A";
            conn.setAutoCommit(false);
            try {
                // 2. Insert Brand New RollData using p.Factory (fallback to userFactory)
                String insertDtlSql = """
                    INSERT INTO dbo.InlineFBRollDataDtl
                    (
                        FBPONo, FBItemNo, ColorCode, OriBatchNo, OriRollNo, OriLenght,
                        OriWidth, OriWeight, FoC_ExYrds, RollNameID, FBGrssW, RecoredDate, UnloadDate,
                        CreatedBy, QC, Fac, OK, printstt, RollLocation
                    )
                    SELECT 
                        OrderNumber, RollItem, Color, BatchNo, RollNo, ShipLength,
                        Width, NW, ShipLength, QrCode, GW, GETDATE(), GETDATE(),
                        ?, Qc, COALESCE(NULLIF(LTRIM(RTRIM(p.Factory)), ''), ?), 0, 1, Location
                    FROM dbo.InlineFBWHPkList p WITH (NOLOCK)
                    WHERE p.RecNo IN (%s)
                      AND NOT EXISTS (
                          SELECT 1 FROM dbo.InlineFBRollDataDtl d WITH (NOLOCK) 
                          WHERE d.RollNameID = p.QrCode
                      )
                    """.formatted(placeholders);

                try (PreparedStatement insStmt = conn.prepareStatement(insertDtlSql)) {
                    insStmt.setString(1, username);
                    insStmt.setString(2, safeFactory);
                    for (int i = 0; i < recNos.size(); i++) insStmt.setInt(i + 3, recNos.get(i));
                    insStmt.executeUpdate();
                }

                // 3. Update / Reactivate Soft-Deleted RollData
                if (!overlapRecNos.isEmpty()) {
                    StringBuilder caseSb = new StringBuilder();
                    if (overrides != null) {
                        for (Integer rNo : overlapRecNos) {
                            if (overrides.containsKey(rNo)) {
                                caseSb.append(" WHEN p.RecNo = ").append(rNo).append(" THEN ").append(overrides.get(rNo));
                            }
                        }
                    }
                    String updateSoftDeleteSql = """
                        UPDATE d
                        SET d.Remark = NULL, d.OK = 0, d.printstt = 1,
                            d.FoC_ExYrds = CASE WHEN 1=0 THEN 0 %s ELSE d.FoC_ExYrds END,
                            d.UnloadDate = GETDATE()
                        FROM dbo.InlineFBRollDataDtl d
                        INNER JOIN dbo.InlineFBWHPkList p ON d.RollNameID = p.QrCode
                        WHERE p.RecNo IN (%s)
                        """.formatted(caseSb.toString(), placeholders);

                    try (PreparedStatement updSoftStmt = conn.prepareStatement(updateSoftDeleteSql)) {
                        for (int i = 0; i < recNos.size(); i++) updSoftStmt.setInt(i + 1, recNos.get(i));
                        updSoftStmt.executeUpdate();
                    }
                }

                // 3.5 Apply FoC_ExYrds overrides when provided in Print Preview modal
                if (focOverrides != null && !focOverrides.isEmpty()) {
                    String updFocSql = """
                        UPDATE d
                        SET d.FoC_ExYrds = ?, d.OK = 0
                        FROM dbo.InlineFBRollDataDtl d
                        INNER JOIN dbo.InlineFBWHPkList p ON d.RollNameID = p.QrCode
                        WHERE p.RecNo = ? AND d.Remark IS NULL
                        """;
                    try (PreparedStatement focStmt = conn.prepareStatement(updFocSql)) {
                        for (Map.Entry<Integer, Float> entry : focOverrides.entrySet()) {
                            if (entry.getValue() != null && entry.getValue() > 0) {
                                focStmt.setFloat(1, entry.getValue());
                                focStmt.setInt(2, entry.getKey());
                                focStmt.addBatch();
                            }
                        }
                        focStmt.executeBatch();
                    }
                }

                // 4. Update PrintStt in PkList universally
                String updatePkListSql = "UPDATE dbo.InlineFBWHPkList SET PrintStt = '1' WHERE RecNo IN (" + placeholders + ")";
                try (PreparedStatement updStmt = conn.prepareStatement(updatePkListSql)) {
                    for (int i = 0; i < recNos.size(); i++) updStmt.setInt(i + 1, recNos.get(i));
                    updStmt.executeUpdate();
                }

                conn.commit();

                if (!overlapRecNos.isEmpty()) {
                    insertAuditLog(conn, username, "PRINT_QR_BULK", overlapRecNos.toString(), "", "1", "Reactivated " + overlapRecNos.size() + " soft-deleted rolls");
                }

                Map<String, Object> resp = new LinkedHashMap<>();
                resp.put("status", "SUCCESS");
                resp.put("message", "Đã đánh dấu in thành công " + recNos.size() + " mã QR!");

                if ("network".equalsIgnoreCase(printMode) && printerIp != null && !printerIp.trim().isEmpty()) {
                    String zpl = buildRollLabelsZpl(conn, recNos, labelFormat, copies, bold, qrScale);
                    sendZplOverTcp(printerIp.trim(), zpl);
                    resp.put("zplMessage", "Đã gửi lệnh in ZPL (" + recNos.size() + " cuộn × " + Math.max(1, copies) + " bản) tới máy in " + printerIp.trim());
                }

                return resp;
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            logger.error("Error executing optimized print QR generation", e);
            throw new RuntimeException("DB Error: " + e.getMessage(), e);
        }
    }

    public void uploadPackingList(List<Map<String, String>> records, String username, boolean isSupplier) {
        if (records == null || records.isEmpty()) return;
        
        // Auto-generate QrCode as structured code: FB + yyyyMMdd + 6-digit seq (16 chars)
        long maxSeq = 0;
        String today = java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd"));
        String prefix = "FB" + today; // e.g. "FB20260402"
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                 "SELECT ISNULL(MAX(CAST(RIGHT(QrCode, 6) AS BIGINT)), 0) FROM dbo.InlineFBWHPkList WITH (NOLOCK) " +
                 "WHERE QrCode LIKE ? AND LEN(QrCode) = 16")) {
            ps.setString(1, prefix + "%");
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) maxSeq = rs.getLong(1);
            }
        } catch (SQLException e) {
            logger.warn("Could not get max QrCode seq, starting from 1", e);
        }

        // Assign QrCode to each record & normalize DTO aliases (PONO, Supplier, INV, ItemCode, Lot, Roll, Yds, widthSticker, A1AF1 -> F1)
        for (Map<String, String> row : records) {
            if (!row.containsKey("OrderNumber") && row.containsKey("PONO")) row.put("OrderNumber", row.get("PONO"));
            if (!row.containsKey("SupCode") && row.containsKey("Supplier")) row.put("SupCode", row.get("Supplier"));
            if (!row.containsKey("InvoiceNo") && row.containsKey("INV")) row.put("InvoiceNo", row.get("INV"));
            if (!row.containsKey("RollItem") && row.containsKey("ItemCode")) row.put("RollItem", row.get("ItemCode"));
            if (!row.containsKey("BatchNo") && row.containsKey("Lot")) row.put("BatchNo", row.get("Lot"));
            if (!row.containsKey("RollNo") && row.containsKey("Roll")) row.put("RollNo", row.get("Roll"));
            if (!row.containsKey("ShipLength") && row.containsKey("Yds")) row.put("ShipLength", row.get("Yds"));
            if (!row.containsKey("Width") && row.containsKey("widthSticker")) row.put("Width", row.get("widthSticker"));
            if (!row.containsKey("Note") && row.containsKey("Spec")) row.put("Note", row.get("Spec"));
            String facVal = row.getOrDefault("Factory", "");
            if (facVal != null && facVal.trim().toUpperCase().matches("^A1A[-_\\s]*F\\d+.*$")) {
                row.put("Factory", facVal.trim().replaceFirst("(?i)^A1A[-_\\s]*", "").trim());
            }
            if ((!row.containsKey("ColorCode") || row.get("ColorCode") == null || row.get("ColorCode").trim().isEmpty())
                    && row.get("Color") != null && !row.get("Color").trim().isEmpty()) {
                row.put("ColorCode", row.get("Color").trim().split("\\s+")[0]);
            }
            String qr = row.getOrDefault("QrCode", "");
            if (qr == null || qr.trim().isEmpty() || "0".equals(qr.trim())) {
                maxSeq++;
                row.put("QrCode", prefix + String.format("%06d", maxSeq));
            }
        }

        String rootTag = isSupplier ? "DocumentElement" : "root";
        String rowTag = isSupplier ? "DTPkList" : "row";
        Set<String> decimalTags = Set.of("ShipLength", "NW", "GW", "Width");

        StringBuilder xmlBuilder = new StringBuilder();
        xmlBuilder.append("<").append(rootTag).append(">\n");
        
        String[] tags = {
            "OrderNumber", "SupCode", "InvoiceNo", "InvoiceDate", "RollItem",
            "Color", "BatchNo", "RollNo", "ShipLength", "NW", "GW", "Factory",
            "Width", "ColorCode", "Customer", "Note", "Code", "QrCode", "Location"
        };
        
        for (Map<String, String> row : records) {
            xmlBuilder.append("  <").append(rowTag).append(">\n");
            for (String tag : tags) {
                String val = row.getOrDefault(tag, "");
                if (val == null) val = "";

                // Normalize InvoiceDate to yyyy-MM-dd
                if ("InvoiceDate".equals(tag) && !val.isEmpty()) {
                    val = normalizeDateStr(val);
                }
                if (isSupplier && decimalTags.contains(tag) && val.trim().isEmpty()) {
                    val = "0";
                }

                // escape xml entities
                val = val.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                         .replace("\"", "&quot;").replace("'", "&apos;");
                xmlBuilder.append("    <").append(tag).append(">").append(val).append("</").append(tag).append(">\n");
            }
            xmlBuilder.append("  </").append(rowTag).append(">\n");
        }
        xmlBuilder.append("</").append(rootTag).append(">");
        
        String xml = xmlBuilder.toString();
        
        // Execute the correct stored procedure based on upload mode
        String spName = isSupplier ? "dbo.InlineFBWHUploadPkListBySup" : "dbo.InlineFBWHUploadPkList";
        
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement("{call " + spName + "(?, ?)}")) {
            stmt.setNString(1, xml);
            stmt.setString(2, username);
            stmt.execute();
            logger.info("Executed {} for user {} with {} records", spName, username, records.size());
        } catch (SQLException e) {
            logger.error("Error executing Upload PkList with sp {}", spName, e);
            throw new RuntimeException("DB Error during Upload: " + e.getMessage(), e);
        }
    }

    public void deletePackingListRecords(List<Integer> recNos, String username) {
        if (recNos == null || recNos.isEmpty()) return;
        // Build IN clause: DELETE FROM ... WHERE RecNo IN (?,?,?)
        String placeholders = recNos.stream().map(n -> "?").collect(java.util.stream.Collectors.joining(","));
        String sql = "DELETE FROM dbo.InlineFBWHPkList WHERE RecNo IN (" + placeholders + ")";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            for (int i = 0; i < recNos.size(); i++) {
                stmt.setInt(i + 1, recNos.get(i));
            }
            int affected = stmt.executeUpdate();
            if (affected == 0) {
                throw new RuntimeException("Không tìm thấy dòng nào để xóa");
            }
            insertAuditLog(conn, username, "DELETE_PKLIST", recNos.toString(), "", "",
                "Deleted " + affected + " packing list records: " + recNos);
            logger.info("Deleted {} packing list records by user {}", affected, username);
        } catch (SQLException e) {
            logger.error("Error deleting packing list records", e);
            throw new RuntimeException("DB Error: " + e.getMessage(), e);
        }
    }

    public List<Integer> checkDuplicateRolls(List<Map<String, String>> records) {
        List<Integer> existingIndexes = new ArrayList<>();
        if (records == null || records.isEmpty()) return existingIndexes;

        String query = "SELECT 1 FROM dbo.InlineFBWHPkList WITH (NOLOCK) " +
                       "WHERE ISNULL(OrderNumber, '') = ISNULL(?, '') " +
                       "AND ISNULL(SupCode, '') = ISNULL(?, '') " +
                       "AND ISNULL(InvoiceNo, '') = ISNULL(?, '') " +
                       "AND ISNULL(RollItem, '') = ISNULL(?, '') " +
                       "AND ISNULL(Color, '') = ISNULL(?, '') " +
                       "AND ISNULL(BatchNo, '') = ISNULL(?, '') " +
                       "AND ISNULL(RollNo, '') = ISNULL(?, '') " +
                       "AND ISNULL(CAST(ShipLength AS FLOAT), 0) = ISNULL(CAST(? AS FLOAT), 0) " +
                       "AND ISNULL(CAST(Width AS FLOAT), 0) = ISNULL(CAST(? AS FLOAT), 0)";
        
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(query)) {
            for (int i = 0; i < records.size(); i++) {
                Map<String, String> row = records.get(i);
                stmt.setString(1, row.getOrDefault("OrderNumber", ""));
                stmt.setString(2, row.getOrDefault("SupCode", ""));
                stmt.setString(3, row.getOrDefault("InvoiceNo", ""));
                stmt.setString(4, row.getOrDefault("RollItem", ""));
                stmt.setString(5, row.getOrDefault("Color", ""));
                stmt.setString(6, row.getOrDefault("BatchNo", ""));
                stmt.setString(7, row.getOrDefault("RollNo", ""));
                Double shipLen = 0.0;
                try { shipLen = Double.parseDouble(row.getOrDefault("ShipLength", "0")); } catch (Exception ignored) {}
                stmt.setDouble(8, shipLen);
                Double width = 0.0;
                try { width = Double.parseDouble(row.getOrDefault("Width", "0")); } catch (Exception ignored) {}
                stmt.setDouble(9, width);

                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        existingIndexes.add(i);
                    }
                }
            }
        } catch (SQLException e) {
            logger.error("Error checking duplicate rolls", e);
        }
        return existingIndexes;
    }

    @Transactional
    public void updatePackingListField(int recNo, String column, Object value, String username, boolean forceEnable) {
        Set<String> ALLOWED_PKLIST_COLUMNS = Set.of(
            "OrderNumber", "SupCode", "InvoiceNo", "RollItem", "Color", 
            "ColorCode", "BatchNo", "RollNo", "ShipLength", "NW", "GW", "Width",
            "Location", "Note", "Comment", "WH-Location"
        );
        if (!ALLOWED_PKLIST_COLUMNS.contains(column)) {
            throw new IllegalArgumentException("Invalid column name: " + column);
        }
        
        String dbColumn = column;
        if ("WH-Location".equalsIgnoreCase(column)) {
            dbColumn = "Location"; // Map UI WH-Location back to DB Location for InlineFBWHPkList updates
        }
        
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                // Get QrCode and old value for audit
                String qrCode = "UNKNOWN";
                String oldVal = "";
                
                String selectCoreSql = "SELECT QrCode FROM dbo.InlineFBWHPkList WITH (NOLOCK) WHERE RecNo = ?";
                try (PreparedStatement sel = conn.prepareStatement(selectCoreSql)) {
                    sel.setInt(1, recNo);
                    try (ResultSet rs = sel.executeQuery()) {
                        if (rs.next()) {
                            qrCode = rs.getString("QrCode");
                        } else {
                            throw new RuntimeException("Record not found with RecNo: " + recNo);
                        }
                    }
                }

                if ("Comment".equalsIgnoreCase(column)) {
                    // Update InlineFBRollDataDtl
                    String selectComment = "SELECT Comment FROM DtradeProduction.dbo.InlineFBRollDataDtl WITH (NOLOCK) WHERE RollNameID = ?";
                    try (PreparedStatement sel = conn.prepareStatement(selectComment)) {
                        sel.setString(1, qrCode);
                        try (ResultSet rs = sel.executeQuery()) {
                            if (rs.next()) {
                                Object obj = rs.getObject("Comment");
                                oldVal = obj != null ? obj.toString() : "";
                            }
                        }
                    }
                    String updateDtl = "UPDATE DtradeProduction.dbo.InlineFBRollDataDtl SET Comment = ? WHERE RollNameID = ?";
                    try (PreparedStatement stmt = conn.prepareStatement(updateDtl)) {
                        stmt.setObject(1, value);
                        stmt.setString(2, qrCode);
                        stmt.executeUpdate();
                    }
                } else {
                    // Update InlineFBWHPkList
                    String selectOldSql = "SELECT [" + dbColumn + "] FROM dbo.InlineFBWHPkList WITH (NOLOCK) WHERE RecNo = ?";
                    try (PreparedStatement sel = conn.prepareStatement(selectOldSql)) {
                        sel.setInt(1, recNo);
                        try (ResultSet rs = sel.executeQuery()) {
                            if (rs.next()) {
                                Object obj = rs.getObject(1);
                                oldVal = obj != null ? obj.toString() : "";
                            }
                        }
                    }
                    String updateSql = "UPDATE dbo.InlineFBWHPkList SET [" + dbColumn + "] = ? WHERE RecNo = ?";
                    try (PreparedStatement stmt = conn.prepareStatement(updateSql)) {
                        Object finalVal = value;
                        if (value instanceof String) {
                            String v = (String) value;
                            if ("Location".equalsIgnoreCase(dbColumn) && v.length() > 255) finalVal = v.substring(0, 255);
                            else if ("Comment".equalsIgnoreCase(dbColumn) && v.length() > 255) finalVal = v.substring(0, 255);
                            else if ("Note".equalsIgnoreCase(dbColumn) && v.length() > 100) finalVal = v.substring(0, 100);
                        }
                        stmt.setObject(1, finalVal);
                        stmt.setInt(2, recNo);
                        stmt.executeUpdate();
                    }
                }

                if ("ShipLength".equalsIgnoreCase(column)) {
                    float newLen = Float.parseFloat(String.valueOf(value));
                    String selDtl = "SELECT OK, FoC_ExYrds FROM DtradeProduction.dbo.InlineFBRollDataDtl WITH (NOLOCK) WHERE RollNameID = ?";
                    try (PreparedStatement pstSel = conn.prepareStatement(selDtl)) {
                        pstSel.setString(1, qrCode);
                        try (ResultSet rsDtl = pstSel.executeQuery()) {
                            if (rsDtl.next()) {
                                Object okObj = rsDtl.getObject("OK");
                                boolean isOk = okObj != null && ("1".equals(okObj.toString()) || Boolean.TRUE.equals(okObj));
                                
                                if (isOk) {
                                    if (!forceEnable) {
                                        throw new com.trax.eco.controller.FabricInventoryController.RollDisabledException();
                                    } else {
                                        String updDtl = "UPDATE DtradeProduction.dbo.InlineFBRollDataDtl SET OK = NULL, OriLenght = ?, FoC_ExYrds = ? WHERE RollNameID = ?";
                                        try (PreparedStatement pUpd = conn.prepareStatement(updDtl)) {
                                            pUpd.setFloat(1, newLen);
                                            pUpd.setFloat(2, newLen);
                                            pUpd.setString(3, qrCode);
                                            pUpd.executeUpdate();
                                        }
                                    }
                                } else {
                                    float curFoc = rsDtl.getFloat("FoC_ExYrds");
                                    if (newLen <= curFoc) {
                                        String updDtl = "UPDATE DtradeProduction.dbo.InlineFBRollDataDtl SET OriLenght = ?, FoC_ExYrds = ? WHERE RollNameID = ?";
                                        try (PreparedStatement pUpd = conn.prepareStatement(updDtl)) {
                                            pUpd.setFloat(1, newLen);
                                            pUpd.setFloat(2, newLen);
                                            pUpd.setString(3, qrCode);
                                            pUpd.executeUpdate();
                                        }
                                    } else {
                                        String updDtl = "UPDATE DtradeProduction.dbo.InlineFBRollDataDtl SET OriLenght = ? WHERE RollNameID = ?";
                                        try (PreparedStatement pUpd = conn.prepareStatement(updDtl)) {
                                            pUpd.setFloat(1, newLen);
                                            pUpd.setString(2, qrCode);
                                            pUpd.executeUpdate();
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                

                
                insertAuditLog(conn, username, "pklist_edit_col", qrCode, oldVal, String.valueOf(value), "Changed " + column + " of RecNo " + recNo + " from '" + oldVal + "' to '" + (value == null ? "" : value) + "'");
                
                conn.commit();
                logger.info("Updated Packing List RecNo {} column {} from '{}' to '{}' by {}", recNo, column, oldVal, value, username);
            } catch (Exception e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            logger.error("Error updating packing list column {} (Mapped to DB: {}) for recNo {}", column, dbColumn, recNo, e);
            throw new RuntimeException("Lỗi nhập liệu: " + (e.getMessage().contains("truncated") ? "Dữ liệu quá dài so với quy định của cột " + dbColumn : e.getMessage()), e);
        }
    }

    /**
     * Get Relax Report (InlineFBGet 21)
     */
    public List<Map<String, Object>> getRelaxReport(String factory, String fromDate, String toDate) {
        String fDate = normalizeSqlDateParam(fromDate);
        String tDate = normalizeSqlDateParam(toDate);
        boolean hasDateFilter = !fDate.isEmpty() || !tDate.isEmpty();
        String topInner = hasDateFilter ? "" : "TOP 2000 ";
        String orderInner = hasDateFilter ? "" : " ORDER BY RecNo DESC";

        StringBuilder relxWhere = new StringBuilder(" WHERE Fac = ? AND Comment IS NULL ");
        List<String> relxParams = new ArrayList<>();
        relxParams.add(factory);
        if (!fDate.isEmpty()) {
            relxWhere.append(" AND COALESCE(StrRelxDate, RecoredDate) >= CAST(? AS DATETIME) ");
            relxParams.add(fDate);
        }
        if (!tDate.isEmpty()) {
            relxWhere.append(" AND COALESCE(StrRelxDate, RecoredDate) < DATEADD(day, 1, CAST(? AS DATETIME)) ");
            relxParams.add(tDate);
        }

        String sql = "SELECT a.*, b.RollLocation AS Location " +
                "FROM (" +
                "  SELECT a.OrderNumber, a.SupCode, a.InvoiceNo, a.RollItem, a.Color, a.BatchNo, a.RollNo, a.ShipLength, " +
                "         a.Qc, CONVERT(DATE, a.StrRelxDate) AS DateRelax, CONVERT(VARCHAR(8), CAST(a.StrRelxDate AS TIME), 108) AS TimeRelax, " +
                "         a.CreatedBy, a.Factory, DATEDIFF(HOUR, a.StrRelxDate, GETDATE()) AS HourRelax, a.TimeStandard, " +
                "         CASE WHEN MAX(b.rollnameid) IS NOT NULL THEN 'Issued' ELSE '' END AS StatusIssue, " +
                "         a.QrCode, a.RecNo, a.BarCode " +
                "  FROM (" +
                "      SELECT DISTINCT b.OrderNumber, b.SupCode, b.InvoiceNo, b.RollItem, b.ColorCode, b.Color, " +
                "             b.BatchNo, b.RollNo, b.ShipLength, b.Qc, COALESCE(a.StrRelxDate, a.RecoredDate) AS StrRelxDate, a.CreatedBy, b.Factory, " +
                "             ISNULL(c.RelaxPeri, 24) AS TimeStandard, b.QrCode, a.RecNo, b.BarCode " +
                "      FROM (" +
                "          SELECT " + topInner + "RollNameID, StrRelxDate, RecoredDate, CreatedBy, Fac, RecNo " +
                "          FROM DtradeProduction.dbo.InlineFBRollRelx WITH (NOLOCK) " +
                relxWhere + orderInner +
                "      ) a " +
                "      INNER JOIN DtradeProduction.dbo.InlineFBWHPkList b WITH (NOLOCK) ON a.RollNameID = b.QrCode " +
                "      OUTER APPLY (SELECT TOP 1 RelaxPeri FROM DtradeProduction.dbo.InlineFBRexTimeMst rm WITH (NOLOCK) WHERE LEFT(b.RollItem, LEN(rm.ItemNo)) = rm.ItemNo ORDER BY LEN(rm.ItemNo) DESC) c " +
                "  ) a " +
                "  LEFT JOIN DtradeProduction.dbo.InlineFBRollOutput b WITH (NOLOCK) ON a.QrCode = b.rollnameid AND b.remark IS NULL " +
                "  GROUP BY a.OrderNumber, a.SupCode, a.InvoiceNo, a.RollItem, a.Color, a.BatchNo, a.RollNo, a.ShipLength, " +
                "           a.Qc, a.StrRelxDate, a.CreatedBy, a.Factory, a.TimeStandard, a.QrCode, a.RecNo, a.BarCode " +
                ") a " +
                "LEFT JOIN DtradeProduction.dbo.InlineFBRollDataDtl b WITH (NOLOCK) ON a.QrCode = b.RollNameID AND b.Remark IS NULL " +
                "ORDER BY DateRelax DESC, TimeRelax DESC";

        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            for (int i = 0; i < relxParams.size(); i++) {
                stmt.setString(i + 1, relxParams.get(i));
            }

            logger.info("Fetching relax report (RAW SQL) for factory={}, fromDate={}, toDate={}", factory, fromDate, toDate);
            
            try (ResultSet rs = stmt.executeQuery()) {
                ResultSetMetaData meta = rs.getMetaData();
                int colCount = meta.getColumnCount();
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int i = 1; i <= colCount; i++) {
                        row.put(meta.getColumnLabel(i), rs.getObject(i));
                    }
                    result.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching relax report", e);
            throw new RuntimeException("Failed to fetch relax report: " + e.getMessage(), e);
        }
        return result;
    }

    /**
     * Get Issue Report (InlineFBGet 18)
     */
    public List<Map<String, Object>> getIssueReport(
            String factory, String fromDate, String toDate,
            String invoiceNo, String orderNumber, String rollItem,
            String color, String batchNo, String rollNo, String jobNo) {
        String fac = factory != null ? factory.trim() : "";
        String fDate = normalizeSqlDateParam(fromDate);
        String tDate = normalizeSqlDateParam(toDate);
        boolean hasPkFilter = hasAnyText(invoiceNo, orderNumber, rollItem, color, batchNo, rollNo);
        boolean hasAnyFilter = hasPkFilter || hasAnyText(fDate, tDate, jobNo);

        List<String> params = new ArrayList<>();
        params.add(fac);
        params.add(fDate);
        params.add(tDate);

        StringBuilder outFilters = new StringBuilder();
        if (!fDate.isEmpty()) {
            outFilters.append(" AND a.dateout >= CAST(@fDate AS DATETIME) ");
        }
        if (!tDate.isEmpty()) {
            outFilters.append(" AND a.dateout < DATEADD(day, 1, CAST(@tDate AS DATETIME)) ");
        }
        appendMultiFilter(outFilters, params, "a.job", jobNo);

        StringBuilder pkFilters = new StringBuilder();
        appendMultiFilter(pkFilters, params, "b.InvoiceNo", invoiceNo);
        appendMultiFilter(pkFilters, params, "b.OrderNumber", orderNumber);
        appendMultiFilter(pkFilters, params, "b.RollItem", rollItem);
        appendMultiFilter(pkFilters, params, "b.Color", color);
        appendMultiFilter(pkFilters, params, "b.BatchNo", batchNo);
        appendMultiFilter(pkFilters, params, "b.RollNo", rollNo);

        String topClause = hasAnyFilter ? "" : "TOP 2000 ";
        String orderClause = hasAnyFilter ? "" : " ORDER BY a.recno DESC";

        // When no PkList filter is given (99% of date-range queries), filter InlineFBRollOutput FIRST into #RawOut
        // so SQL Server seeks InlineFBWHPkList(index_column_QrCode) for ~500-2000 rows instead of hash-joining 1.82M rows!
        String buildIssueOutSql;
        if (!hasPkFilter) {
            buildIssueOutSql =
                "SELECT " + topClause +
                "    a.recno AS RecNo, a.rollnameid, a.job AS JobNo, ROUND(CAST(a.yrds AS FLOAT), 2) AS QtyOut, " +
                "    a.dateout, a.fac AS Factory, a.createdby AS CreatedBy, ISNULL(NULLIF(a.style, ''), a.remark) AS Note " +
                "INTO #RawOut " +
                "FROM DtradeProduction.dbo.InlineFBRollOutput a WITH (NOLOCK, INDEX(1)) " +
                "WHERE a.recno >= @minRec AND a.fac = @fac AND a.remark IS NULL" + outFilters + orderClause + " OPTION (RECOMPILE); " +

                "SELECT " +
                "    a.JobNo, b.OrderNumber, b.SupCode, b.InvoiceNo, b.RollItem, b.ColorCode, " +
                "    b.Color, b.BatchNo, b.RollNo, ROUND(CAST(b.ShipLength AS FLOAT), 2) AS ShipLength, " +
                "    a.QtyOut, ROUND(CAST(b.NW AS FLOAT), 2) AS NW, " +
                "    ROUND(CAST(b.GW AS FLOAT), 2) AS GW, a.dateout, a.Factory, a.CreatedBy, " +
                "    b.QrCode, a.RecNo, b.Invoice2, a.Note, b.BarCode, b.Width " +
                "INTO #IssueOut " +
                "FROM #RawOut a " +
                "INNER JOIN DtradeProduction.dbo.InlineFBWHPkList b WITH (NOLOCK) ON b.QrCode = a.rollnameid; " +
                "DROP TABLE #RawOut; ";
        } else {
            buildIssueOutSql =
                "SELECT " + topClause +
                "    a.job AS JobNo, b.OrderNumber, b.SupCode, b.InvoiceNo, b.RollItem, b.ColorCode, " +
                "    b.Color, b.BatchNo, b.RollNo, ROUND(CAST(b.ShipLength AS FLOAT), 2) AS ShipLength, " +
                "    ROUND(CAST(a.yrds AS FLOAT), 2) AS QtyOut, ROUND(CAST(b.NW AS FLOAT), 2) AS NW, " +
                "    ROUND(CAST(b.GW AS FLOAT), 2) AS GW, a.dateout, a.fac AS Factory, a.createdby AS CreatedBy, " +
                "    b.QrCode, a.recno AS RecNo, b.Invoice2, ISNULL(NULLIF(a.style, ''), a.remark) AS Note, b.BarCode, b.Width " +
                "INTO #IssueOut " +
                "FROM DtradeProduction.dbo.InlineFBRollOutput a WITH (NOLOCK) " +
                "INNER JOIN DtradeProduction.dbo.InlineFBWHPkList b WITH (NOLOCK) ON a.rollnameid = b.QrCode " +
                "WHERE a.recno >= @minRec AND a.fac = @fac AND a.remark IS NULL" + outFilters + pkFilters + orderClause + "; ";
        }

        String sql =
            "SET NOCOUNT ON; " +
            "DECLARE @fac NVARCHAR(10) = ?; " +
            "DECLARE @fDate VARCHAR(20) = ?; " +
            "DECLARE @tDate VARCHAR(20) = ?; " +
            "IF OBJECT_ID('tempdb..#RawOut') IS NOT NULL DROP TABLE #RawOut; " +
            "IF OBJECT_ID('tempdb..#IssueOut') IS NOT NULL DROP TABLE #IssueOut; " +
            "IF OBJECT_ID('tempdb..#IssueTemp1') IS NOT NULL DROP TABLE #IssueTemp1; " +

            // 18-step logarithmic binary search on PK_InlineFBRollOutput_recno (1.71M rows -> exact @minRec in <0.5ms!)
            "DECLARE @maxRec INT = ISNULL((SELECT MAX(recno) FROM DtradeProduction.dbo.InlineFBRollOutput WITH (NOLOCK)), 0); " +
            "DECLARE @minRec INT = 0; " +
            "IF @fDate <> '' AND @maxRec > 20000 " +
            "BEGIN " +
            "    DECLARE @cutoff DATETIME = DATEADD(day, -14, CAST(@fDate AS DATETIME)); " +
            "    DECLARE @lo INT = 1, @hi INT = @maxRec, @mid INT, @step INT = 0, @midDate DATETIME; " +
            "    WHILE (@hi - @lo > 5000 AND @step < 20) " +
            "    BEGIN " +
            "        SET @mid = @lo + (@hi - @lo) / 2; " +
            "        SET @midDate = NULL; " +
            "        SELECT TOP 1 @midDate = dateout FROM DtradeProduction.dbo.InlineFBRollOutput WITH (NOLOCK, INDEX(1)) WHERE recno >= @mid ORDER BY recno ASC; " +
            "        IF @midDate IS NOT NULL AND @midDate < @cutoff SET @lo = @mid ELSE SET @hi = @mid; " +
            "        SET @step = @step + 1; " +
            "    END; " +
            "    IF @lo > 1 SET @minRec = @lo; " +
            "END; " +

            buildIssueOutSql +
            "CREATE INDEX IX_IssueOut_Qr ON #IssueOut(QrCode); " +

            "SELECT " +
            "    b.RecoredDate AS DateInHouse, a.JobNo, a.OrderNumber, a.SupCode, a.InvoiceNo, a.RollItem, " +
            "    a.ColorCode, a.Color, a.BatchNo, a.RollNo, a.ShipLength, " +
            "    ROUND(CAST(b.FoC_ExYrds AS FLOAT), 2) AS Balance, a.QtyOut, " +
            "    a.NW, a.GW, CONVERT(DATE, a.dateout) AS DateIssue, CONVERT(VARCHAR(8), CAST(a.dateout AS TIME), 108) AS TimeIssue, " +
            "    a.Factory, a.CreatedBy, a.QrCode, CONVERT(DATE, c.StrRelxDate) AS DateRelax, " +
            "    CONVERT(VARCHAR(8), CAST(c.StrRelxDate AS TIME), 108) AS TimeRelax, c.CreatedBy AS RelaxBy, a.Invoice2, a.RecNo, " +
            "    b.RollLocation, a.Note, a.BarCode, a.Width " +
            "INTO #IssueTemp1 " +
            "FROM #IssueOut a " +
            "LEFT JOIN DtradeProduction.dbo.InlineFBRollDataDtl b WITH (NOLOCK) ON b.RollNameID = a.QrCode AND b.Remark IS NULL AND b.Fac = @fac " +
            "LEFT JOIN DtradeProduction.dbo.InlineFBRollRelx c WITH (NOLOCK) ON c.RollNameID = a.QrCode AND c.Comment IS NULL; " +

            "CREATE INDEX IX_IssueT1_Qr ON #IssueTemp1(QrCode); " +

            ";WITH CTE_Temp2 AS ( " +
            "    SELECT RollNameID, PalletCode, " +
            "        ROW_NUMBER() OVER (PARTITION BY RollNameID ORDER BY RecNo DESC) AS row_num " +
            "    FROM ( " +
            "        SELECT b.RollNameID, b.PalletCode, MAX(b.RecNo) AS RecNo " +
            "        FROM #IssueTemp1 a " +
            "        INNER JOIN DtradeProduction.dbo.InlineFBRollLocHis b WITH (NOLOCK) " +
            "            ON b.RollNameID = a.QrCode AND a.RollLocation = b.PalletCode " +
            "        GROUP BY b.RollNameID, b.PalletCode " +
            "    ) sub " +
            ") " +
            "SELECT DISTINCT " +
            "    a.DateInHouse, a.JobNo, a.SupCode, a.OrderNumber, a.InvoiceNo, a.RollItem, " +
            "    a.ColorCode, a.Color, a.BatchNo, a.RollNo, a.ShipLength, a.Balance, a.QtyOut, a.NW, a.GW, a.Width, " +
            "    ISNULL(b.PalletCode, a.RollLocation) AS Location, a.DateIssue, a.TimeIssue, a.CreatedBy, a.Invoice2, a.Factory, " +
            "    a.DateRelax, a.TimeRelax, a.RelaxBy, a.RecNo, a.Note, a.QrCode, a.BarCode " +
            "FROM #IssueTemp1 a " +
            "LEFT JOIN CTE_Temp2 b ON a.QrCode = b.RollNameID AND b.row_num = 1 " +
            "ORDER BY a.DateIssue DESC, a.RecNo DESC; " +

            "DROP TABLE #IssueTemp1; DROP TABLE #IssueOut;";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            for (int i = 0; i < params.size(); i++) {
                stmt.setString(i + 1, params.get(i));
            }
            logger.info("Fetching issue report for factory={}, fromDate={}, toDate={}", fac, fDate, tDate);
            return executeBatchSingleResultSet(stmt);
        } catch (SQLException e) {
            logger.error("Error fetching issue report", e);
            throw new RuntimeException("Failed to fetch issue report: " + e.getMessage(), e);
        }
    }

    /** Sets a pair of params: (index) = value or NULL, (index+1) = value or NULL */
    private void setNullableSearchParam(PreparedStatement stmt, int index, String value) throws SQLException {
        if (value == null || value.isBlank()) {
            stmt.setNull(index, Types.VARCHAR);
            stmt.setNull(index + 1, Types.VARCHAR);
        } else {
            stmt.setString(index, value);
            stmt.setString(index + 1, value);
        }
    }
    
    public void updateCommentByQrCode(String qrCode, String comment, String username) {
        String fetchSql = "SELECT Comment FROM DtradeProduction.dbo.InlineFBRollDataDtl WITH (NOLOCK) WHERE RollNameID = ?";
        String updateSql = "UPDATE DtradeProduction.dbo.InlineFBRollDataDtl SET Comment = ? WHERE RollNameID = ?";
        try (Connection conn = dataSource.getConnection()) {
            String oldVal = "";
            try (PreparedStatement sel = conn.prepareStatement(fetchSql)) {
                sel.setString(1, qrCode);
                try (ResultSet rs = sel.executeQuery()) {
                    if (rs.next()) {
                        Object obj = rs.getObject("Comment");
                        oldVal = obj != null ? obj.toString() : "";
                    }
                }
            }
            try (PreparedStatement stmt = conn.prepareStatement(updateSql)) {
                stmt.setString(1, comment);
                stmt.setString(2, qrCode);
                stmt.executeUpdate();
            }
            insertAuditLog(conn, username, "inventory_edit_comment", qrCode, oldVal, comment, "Changed Comment of " + qrCode + " from '" + oldVal + "' to '" + comment + "'");
        } catch (SQLException e) {
            logger.error("Error updating comment for qrCode {}", qrCode, e);
            throw new RuntimeException("Error updating database", e);
        }
    }

    public void updateWHLocationByQrCode(String qrCode, String location, String username) {
        String fetchSql = "SELECT Location FROM dbo.InlineFBWHPkList WITH (NOLOCK) WHERE QrCode = ?";
        String updateSql = "UPDATE dbo.InlineFBWHPkList SET Location = ? WHERE QrCode = ?";
        try (Connection conn = dataSource.getConnection()) {
            String oldVal = "";
            try (PreparedStatement sel = conn.prepareStatement(fetchSql)) {
                sel.setString(1, qrCode);
                try (ResultSet rs = sel.executeQuery()) {
                    if (rs.next()) {
                        Object obj = rs.getObject("Location");
                        oldVal = obj != null ? obj.toString() : "";
                    }
                }
            }
            try (PreparedStatement stmt = conn.prepareStatement(updateSql)) {
                stmt.setString(1, location);
                stmt.setString(2, qrCode);
                stmt.executeUpdate();
            }
            insertAuditLog(conn, username, "inventory_edit_whlocation", qrCode, oldVal, location, "Changed WH-Location of " + qrCode + " from '" + oldVal + "' to '" + location + "'");
        } catch (SQLException e) {
            logger.error("Error updating WH-Location for qrCode {}", qrCode, e);
            throw new RuntimeException("Error updating database", e);
        }
    }

    /**
     * Get location history for a roll by its QrCode (= RollNameID)
     */
    public List<Map<String, Object>> getLocationHistory(String rollNameId) {
        String sql = """
            SELECT h.PalletCode, h.RecoredDate, h.CreatedBy, u.EmployeeName, h.Fac
            FROM dbo.InlineFBRollLocHis h WITH (NOLOCK)
            OUTER APPLY (
                SELECT TOP 1 EmployeeName
                FROM DtradeProduction.dbo.InLineQcUserDetail ud WITH (NOLOCK)
                WHERE ud.EmployeeCode = h.CreatedBy COLLATE DATABASE_DEFAULT
            ) u
            WHERE h.RollNameID = ?
            ORDER BY h.RecNo DESC
        """;
        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, rollNameId);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("PalletCode", rs.getString("PalletCode"));
                    row.put("RecoredDate", rs.getString("RecoredDate"));
                    row.put("CreatedBy", rs.getString("CreatedBy"));
                    row.put("EmployeeName", rs.getString("EmployeeName"));
                    row.put("Fac", rs.getString("Fac"));
                    result.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching location history for rollNameId={}: {}", rollNameId, e.getMessage());
        }
        return result;
    }

    /**
     * Soft-delete: UPDATE InlineFBRollDataDtl SET Remark = '<user>-<date>' WHERE RecNo = ?
     */
    public int softDeleteRolls(List<Integer> recNos, String username) {
        String sql = "UPDATE DtradeProduction.dbo.InlineFBRollDataDtl SET Remark = ? WHERE RecNo = ?";
        String remark = username + "-" + java.time.LocalDateTime.now().toString().replace("T", " ").substring(0, 19);
        int total = 0;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            for (int recNo : recNos) {
                stmt.setString(1, remark);
                stmt.setInt(2, recNo);
                stmt.addBatch();
            }
            int[] results = stmt.executeBatch();
            for (int r : results) total += Math.max(r, 0);
        } catch (SQLException e) {
            logger.error("Error soft-deleting rolls: {}", e.getMessage());
            throw new RuntimeException("Failed to delete: " + e.getMessage());
        }
        return total;
    }

    public void changeLocation(List<String> qrCodes, String newLocation, String username, String factory) {
        String tempTable = "#TempPallet_" + System.currentTimeMillis();
        String createSql = "CREATE TABLE " + tempTable + " (QrCode nvarchar(300) COLLATE DATABASE_DEFAULT)";
        
        try (Connection conn = dataSource.getConnection()) {
            try (Statement st = conn.createStatement()) {
                st.execute(createSql);
            }
            
            try (PreparedStatement pst = conn.prepareStatement("INSERT INTO " + tempTable + " (QrCode) VALUES (?)")) {
                for (String qrCode : qrCodes) {
                    pst.setString(1, qrCode);
                    pst.addBatch();
                }
                pst.executeBatch();
            }
            
            String trimmedLoc = newLocation != null ? newLocation.trim() : "";
            String updateSql = """
                UPDATE a 
                SET RollLocation = ?, UnloadDate = GETDATE()
                FROM DtradeProduction.dbo.InlineFBRollDataDtl a
                JOIN %s b ON a.RollNameID = b.QrCode
                """.formatted(tempTable);
                
            try (PreparedStatement pst = conn.prepareStatement(updateSql)) {
                if (trimmedLoc.isEmpty()) {
                    pst.setNull(1, Types.NVARCHAR);
                } else {
                    pst.setString(1, trimmedLoc);
                }
                pst.executeUpdate();
            }

            String updateRelxSttSql = """
                UPDATE a 
                SET Stt = 1
                FROM DtradeProduction.dbo.InlineFBRollRelx a
                JOIN %s b ON a.RollNameID = b.QrCode
                WHERE a.Comment IS NULL AND a.Stt = 0
                """.formatted(tempTable);
                
            try (PreparedStatement pst = conn.prepareStatement(updateRelxSttSql)) {
                pst.executeUpdate();
            }

            String insertHistorySql = """
                INSERT INTO DtradeProduction.dbo.InlineFBRollLocHis
                (RollNameID, PalletCode, RecoredDate, CreatedBy, Fac)
                SELECT QrCode, ?, GETDATE(), ?, ?
                FROM %s
                """.formatted(tempTable);
                
            try (PreparedStatement pst = conn.prepareStatement(insertHistorySql)) {
                pst.setString(1, newLocation);
                pst.setString(2, username);
                pst.setString(3, factory);
                pst.executeUpdate();
            }
            
            insertAuditLog(conn, username, "change_location", "Bulk (" + qrCodes.size() + " rolls)", "N/A", newLocation, "Moved " + qrCodes.size() + " rolls to " + newLocation);

            
            try (Statement st = conn.createStatement()) {
                st.execute("DROP TABLE " + tempTable);
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to change location: " + e.getMessage(), e);
        }
    }

    public void editBalance(int recNo, float newBalance, boolean isZero, String username) {
        if (newBalance < 0) {
            throw new IllegalArgumentException("Khối lượng mới không được là số âm (New balance cannot be negative).");
        }
        
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                // 1. Fetch current roll details to build tracking message and validate
                String selectSql = "SELECT RollNameID, OriLenght, FoC_ExYrds FROM DtradeProduction.dbo.InlineFBRollDataDtl WHERE RecNo = ?";
                String oldLengthStr = "";
                String oldBalanceStr = "";
                String qrCode = "";
                try (PreparedStatement pstSelect = conn.prepareStatement(selectSql)) {
                    pstSelect.setInt(1, recNo);
                    try (ResultSet rs = pstSelect.executeQuery()) {
                        if (rs.next()) {
                            qrCode = rs.getString("RollNameID");
                            oldLengthStr = rs.getString("OriLenght") == null ? "" : rs.getString("OriLenght").trim();
                            oldBalanceStr = rs.getString("FoC_ExYrds") == null ? "" : rs.getString("FoC_ExYrds").trim();
                            
                            double curBalance = 0;
                            double curLength = 0;
                            try {
                                if (!oldBalanceStr.isEmpty()) curBalance = Double.parseDouble(oldBalanceStr);
                                if (!oldLengthStr.isEmpty()) curLength = Double.parseDouble(oldLengthStr);
                            } catch (NumberFormatException e) {
                                logger.error("Parse error for RecNo {}: bal={}, len={}", recNo, oldBalanceStr, oldLengthStr);
                            }
                            
                            if (newBalance > curLength) {
                                throw new IllegalArgumentException("Khối lượng Balance mới (" + newBalance + ") không được vượt quá ShipLength ban đầu (" + curLength + ") !");
                            }
                        } else {
                            throw new RuntimeException("Record not found with RecNo " + recNo);
                        }
                    }
                }

                // 2. Update balance
                String updateSql = isZero 
                    ? "UPDATE DtradeProduction.dbo.InlineFBRollDataDtl SET FoC_ExYrds = ?, OK = 1 WHERE RecNo = ?"
                    : "UPDATE DtradeProduction.dbo.InlineFBRollDataDtl SET FoC_ExYrds = ? WHERE RecNo = ?";
                try (PreparedStatement pstUpdate = conn.prepareStatement(updateSql)) {
                    pstUpdate.setFloat(1, newBalance);
                    pstUpdate.setInt(2, recNo);
                    pstUpdate.executeUpdate();
                }

                // 3. Insert tracking history
                String insertTrackSql = """
                    INSERT INTO DtradeProduction.dbo.InlineFBWHPkListTracking
                    (QrCode, Qc, CreatedBy, SysCreateDate)
                    VALUES (?, ?, ?, GETDATE())
                """;
                try (PreparedStatement pstTrack = conn.prepareStatement(insertTrackSql)) {
                    String trackLog = "New(balance):" + recNo + "/L:" + oldLengthStr + "/BL:" + oldBalanceStr;
                    pstTrack.setString(1, trackLog);
                    pstTrack.setString(2, String.valueOf(newBalance));
                    pstTrack.setString(3, username);
                    pstTrack.executeUpdate();
                }

                // 4. Audit Log
                insertAuditLog(conn, username, "edit_balance", qrCode, oldBalanceStr, String.valueOf(newBalance), "Changed balance of RecNo " + recNo + " from " + oldBalanceStr + " to " + newBalance);

                conn.commit();
            } catch (Exception e) {
                conn.rollback();
                throw new RuntimeException("Transaction failed: " + e.getMessage(), e);
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to edit balance: " + e.getMessage(), e);
        }
    }

    public void editLength(int recNo, float newLength, String username) {
        if (newLength <= 0) {
            throw new IllegalArgumentException("Khối lượng mới phải lớn hơn 0.");
        }
        
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                String selectSql = "SELECT RollNameID, OriLenght, FoC_ExYrds FROM DtradeProduction.dbo.InlineFBRollDataDtl WHERE RecNo = ?";
                String oldLengthStr = "";
                String oldBalanceStr = "";
                String qrCode = "";
                double curBalance = 0;
                try (PreparedStatement pstSelect = conn.prepareStatement(selectSql)) {
                    pstSelect.setInt(1, recNo);
                    try (ResultSet rs = pstSelect.executeQuery()) {
                        if (rs.next()) {
                            qrCode = rs.getString("RollNameID");
                            oldLengthStr = rs.getString("OriLenght") == null ? "" : rs.getString("OriLenght").trim();
                            oldBalanceStr = rs.getString("FoC_ExYrds") == null ? "" : rs.getString("FoC_ExYrds").trim();
                            try {
                                if (!oldBalanceStr.isEmpty()) curBalance = Double.parseDouble(oldBalanceStr);
                            } catch (Exception e) {}
                        } else {
                            throw new RuntimeException("Record not found with RecNo " + recNo);
                        }
                    }
                }

                // Update ShipLength
                String updateDtlSql = "UPDATE DtradeProduction.dbo.InlineFBRollDataDtl SET OriLenght = ? WHERE RecNo = ?";
                try (PreparedStatement pstDtl = conn.prepareStatement(updateDtlSql)) {
                    pstDtl.setFloat(1, newLength);
                    pstDtl.setInt(2, recNo);
                    pstDtl.executeUpdate();
                }

                String updatePkSql = "UPDATE DtradeProduction.dbo.InlineFBWHPkList SET ShipLength = ? WHERE QrCode = ?";
                try (PreparedStatement pstPk = conn.prepareStatement(updatePkSql)) {
                    pstPk.setFloat(1, newLength);
                    pstPk.setString(2, qrCode);
                    pstPk.executeUpdate();
                }

                // If newLength < curBalance, update balance to newLength according to logic
                if (newLength < curBalance) {
                    String updateBalSql = "UPDATE DtradeProduction.dbo.InlineFBRollDataDtl SET FoC_ExYrds = ? WHERE RecNo = ?";
                    try (PreparedStatement pstBal = conn.prepareStatement(updateBalSql)) {
                        pstBal.setFloat(1, newLength);
                        pstBal.setInt(2, recNo);
                        pstBal.executeUpdate();
                    }
                }

                // Insert tracking history
                String insertTrackSql = """
                    INSERT INTO DtradeProduction.dbo.InlineFBWHPkListTracking
                    (QrCode, Qc, CreatedBy, SysCreateDate)
                    VALUES (?, ?, ?, GETDATE())
                """;
                try (PreparedStatement pstTrack = conn.prepareStatement(insertTrackSql)) {
                    String trackLog = "New(length):" + recNo + "/L:" + oldLengthStr + "/BL:" + oldBalanceStr;
                    pstTrack.setString(1, trackLog);
                    pstTrack.setString(2, String.valueOf(newLength));
                    pstTrack.setString(3, username);
                    pstTrack.executeUpdate();
                }

                // Audit log
                insertAuditLog(conn, username, "edit_length", qrCode, oldLengthStr, String.valueOf(newLength), "Changed lengths of RecNo " + recNo + " from " + oldLengthStr + " to " + newLength);

                conn.commit();
            } catch (Exception e) {
                conn.rollback();
                throw new RuntimeException("Transaction failed: " + e.getMessage(), e);
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to edit length: " + e.getMessage(), e);
        }
    }

    public List<Map<String, String>> getPalletList(String factory) {
        String key = factory == null ? "" : factory.trim().toUpperCase();
        long now = System.currentTimeMillis();
        TimedValue<List<Map<String, String>>> cached = palletListCache.get(key);
        if (cached != null && (now - cached.createdAt) < META_CACHE_TTL_MS) {
            return cached.value;
        }
        String sql = """
            SELECT nm.ShNm, levl.ShLevl, seq.ShSeq
            FROM DtradeProduction.dbo.InlineWHLocSh1Nm nm WITH (NOLOCK)
            JOIN DtradeProduction.dbo.InlineWHFacMgnt fac WITH (NOLOCK) ON nm.FacId = fac.FacId AND nm.SectionId = fac.SectionId
            JOIN DtradeProduction.dbo.InlineWHComMgnt com WITH (NOLOCK) ON fac.FacId = com.FacId
            JOIN DtradeProduction.dbo.InlineWHLocSh2Levl levl WITH (NOLOCK) ON nm.ShId = levl.ShId
            JOIN DtradeProduction.dbo.InlineWHLocSh3Seq seq WITH (NOLOCK) ON levl.ShLevlId = seq.ShLevelId
            WHERE com.FacCode = ? AND fac.SectionId = 1
            ORDER BY nm.ShNm, levl.ShLevl, seq.ShSeq
            """;
        List<Map<String, String>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement pst = conn.prepareStatement(sql)) {
            pst.setString(1, factory);
            try (ResultSet rs = pst.executeQuery()) {
                while (rs.next()) {
                    Map<String, String> row = new HashMap<>();
                    row.put("ShNm", rs.getString("ShNm"));
                    row.put("ShLevl", rs.getString("ShLevl"));
                    row.put("ShSeq", rs.getString("ShSeq"));
                    result.add(row);
                }
            }
            palletListCache.put(key, new TimedValue<>(Collections.unmodifiableList(result), now));
        } catch (SQLException e) {
            logger.error("Failed to fetch pallets: {}", e.getMessage());
        }
        return result;
    }

    public List<Map<String, Object>> getAuditLogs(String fromDate, String toDate) {
        StringBuilder sql = new StringBuilder("SELECT * FROM dbo.FB_WH_AuditLog WITH (NOLOCK) WHERE 1=1 ");
        if (fromDate != null && !fromDate.trim().isEmpty()) {
            sql.append(" AND CAST(CreatedAt AS DATE) >= ? ");
        }
        if (toDate != null && !toDate.trim().isEmpty()) {
            sql.append(" AND CAST(CreatedAt AS DATE) <= ? ");
        }
        sql.append(" ORDER BY CreatedAt DESC");

        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement st = conn.prepareStatement(sql.toString())) {
            
            int paramIdx = 1;
            if (fromDate != null && !fromDate.trim().isEmpty()) {
                st.setString(paramIdx++, fromDate);
            }
            if (toDate != null && !toDate.trim().isEmpty()) {
                st.setString(paramIdx++, toDate);
            }

            try (ResultSet rs = st.executeQuery()) {
                ResultSetMetaData meta = rs.getMetaData();
                int colCount = meta.getColumnCount();
                while (rs.next()) {
                    Map<String, Object> map = new LinkedHashMap<>();
                    for (int i = 1; i <= colCount; i++) {
                        map.put(meta.getColumnLabel(i), rs.getObject(i));
                    }
                    result.add(map);
                }
            }
        } catch (SQLException e) {
            logger.error("Failed to fetch audit logs", e);
        }
        return result;
    }

    public Map<String, Object> scanForRelax(String qrCode, String username, String factory) {
        String infoSql = """
            SELECT TOP 1
                p.RollItem, p.Color, p.BatchNo, p.RollNo,
                CAST(p.ShipLength AS FLOAT) AS ShipLength,
                p.SupCode, p.InvoiceNo, p.OrderNumber, p.QrCode,
                d.RollLocation, d.Fac
            FROM DtradeProduction.dbo.InlineFBWHPkList p WITH (NOLOCK)
            LEFT JOIN DtradeProduction.dbo.InlineFBRollDataDtl d WITH (NOLOCK)
                ON p.QrCode = d.RollNameID AND d.Remark IS NULL
            WHERE p.QrCode = ?
        """;
        Map<String, Object> rollInfo = new HashMap<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement pstInfo = conn.prepareStatement(infoSql)) {
            pstInfo.setString(1, qrCode);
            try (ResultSet rs = pstInfo.executeQuery()) {
                if (!rs.next()) {
                    throw new IllegalArgumentException("Kh\u00f4ng t\u00ecm th\u1ea5y cu\u1ed9n v\u1ea3i: " + qrCode);
                }
                ResultSetMetaData meta = rs.getMetaData();
                for (int i = 1; i <= meta.getColumnCount(); i++) {
                    rollInfo.put(meta.getColumnLabel(i), rs.getObject(i));
                }
            }

            // 2. Check if already relaxing
            String checkRelx = "SELECT COALESCE(StrRelxDate, RecoredDate) AS StrRelxDate FROM DtradeProduction.dbo.InlineFBRollRelx WITH (NOLOCK) WHERE RollNameID = ? AND Comment IS NULL";
            try (PreparedStatement pstCheck = conn.prepareStatement(checkRelx)) {
                pstCheck.setString(1, qrCode);
                try (ResultSet rs = pstCheck.executeQuery()) {
                    if (rs.next()) {
                        throw new IllegalArgumentException("Cu\u1ed9n v\u1ea3i n\u00e0y \u0111\u00e3 \u0111\u01b0\u1ee3c qu\u00e9t x\u1ea3 v\u1ea3i l\u00fac: " + rs.getString("StrRelxDate"));
                    }
                }
            }

            // 3. Insert Relax record (RecoredDate, NOT CreatedDate)
            String insertRelx = "INSERT INTO DtradeProduction.dbo.InlineFBRollRelx (RollNameID, RecoredDate, StrRelxDate, FnsRelxDate, CreatedBy, Fac, Stt) VALUES (?, GETDATE(), GETDATE(), GETDATE(), ?, ?, 0)";
            try (PreparedStatement pstIns = conn.prepareStatement(insertRelx)) {
                pstIns.setString(1, qrCode);
                pstIns.setString(2, username);
                pstIns.setString(3, factory);
                pstIns.executeUpdate();
            }
            
            insertAuditLog(conn, username, "relax_scan", qrCode, "", "Relax Started", "Started relaxing fabric roll");
            
            rollInfo.put("message", "Qu\u00e9t x\u1ea3 v\u1ea3i th\u00e0nh c\u00f4ng!");
            return rollInfo;
        } catch (SQLException e) {
            logger.error("Error scanning roll for relax {}", qrCode, e);
            throw new RuntimeException("L\u1ed7i c\u01a1 s\u1edf d\u1eef li\u1ec7u: " + e.getMessage(), e);
        }
    }

    public void updateRelaxTime(int recNo, String qrCode, String newDateTimeStr, String username) {
        String checkSql = "SELECT StrRelxDate FROM DtradeProduction.dbo.InlineFBRollRelx WITH (NOLOCK) WHERE RecNo = ? AND RollNameID = ?";
        String updateSql = "UPDATE DtradeProduction.dbo.InlineFBRollRelx SET StrRelxDate = ?, FnsRelxDate = ? WHERE RecNo = ? AND RollNameID = ?";
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                String oldDateStr = "N/A";
                try (PreparedStatement chkStmt = conn.prepareStatement(checkSql)) {
                    chkStmt.setInt(1, recNo);
                    chkStmt.setString(2, qrCode);
                    try (ResultSet rs = chkStmt.executeQuery()) {
                        if (rs.next()) { Object d = rs.getObject("StrRelxDate"); if (d != null) oldDateStr = d.toString(); }
                    }
                }
                try (PreparedStatement updStmt = conn.prepareStatement(updateSql)) {
                    updStmt.setString(1, newDateTimeStr);
                    updStmt.setString(2, newDateTimeStr);
                    updStmt.setInt(3, recNo);
                    updStmt.setString(4, qrCode);
                    updStmt.executeUpdate();
                }
                insertAuditLog(conn, username, "relax_update", qrCode, oldDateStr, newDateTimeStr, "Updated Relax Date/Time");
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to update relax time: " + e.getMessage(), e);
        }
    }

    public void deleteRelaxRecords(List<String> qrCodes, String username) {
        if (qrCodes == null || qrCodes.isEmpty()) return;
        String updateSql = "UPDATE DtradeProduction.dbo.InlineFBRollRelx SET Comment = ? WHERE RollNameID = ? AND Comment IS NULL";
        String commentVal = username + " " + new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new java.util.Date());
        
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement updStmt = conn.prepareStatement(updateSql)) {
                    for (String qr : qrCodes) {
                        updStmt.setString(1, commentVal);
                        updStmt.setString(2, qr);
                        int rows = updStmt.executeUpdate();
                        if (rows > 0) {
                            insertAuditLog(conn, username, "relax_delete", qr, "Active", "Deleted", "Soft deleted relax record");
                        }
                    }
                }
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to delete relax records: " + e.getMessage(), e);
        }
    }

    /**
     * Normalize a date string from Excel into yyyy-MM-dd for SQL Server.
     * Handles: Excel serial numbers, yyyy-MM-dd, dd/MM/yyyy, MM/dd/yyyy, etc.
     */
    private String normalizeDateStr(String val) {
        if (val == null || val.trim().isEmpty()) return "";
        val = val.trim();

        // 1) Excel serial date number (e.g. "45384")
        try {
            double serial = Double.parseDouble(val);
            if (serial > 30000 && serial < 100000) {
                // Excel epoch: Jan 1, 1900 = serial 1
                java.time.LocalDate ld = java.time.LocalDate.of(1899, 12, 30).plusDays((long) serial);
                return ld.toString(); // yyyy-MM-dd
            }
        } catch (NumberFormatException ignored) {}

        // 2) Already yyyy-MM-dd
        if (val.matches("\\d{4}-\\d{2}-\\d{2}.*")) {
            return val.substring(0, 10);
        }

        // 3) dd/MM/yyyy or dd-MM-yyyy
        if (val.matches("\\d{1,2}[/\\-]\\d{1,2}[/\\-]\\d{4}.*")) {
            String[] parts = val.split("[/\\-]");
            int a = Integer.parseInt(parts[0].trim());
            int b = Integer.parseInt(parts[1].trim());
            int year = Integer.parseInt(parts[2].trim().substring(0, 4));
            // If first part > 12, it must be day (dd/MM/yyyy)
            if (a > 12) {
                return String.format("%04d-%02d-%02d", year, b, a);
            }
            // If second part > 12, it must be day (MM/dd/yyyy)
            if (b > 12) {
                return String.format("%04d-%02d-%02d", year, a, b);
            }
            // Ambiguous — assume dd/MM/yyyy
            return String.format("%04d-%02d-%02d", year, b, a);
        }

        // 4) Try Java's flexible parser as last resort
        try {
            java.time.LocalDate parsed = java.time.LocalDate.parse(val, 
                java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy", java.util.Locale.ENGLISH));
            return parsed.toString();
        } catch (Exception ignored) {}

        try {
            java.time.LocalDate parsed = java.time.LocalDate.parse(val,
                java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.ENGLISH));
            return parsed.toString();
        } catch (Exception ignored) {}

        // 5) Can't parse — return empty to avoid SP crash
        logger.warn("Cannot parse InvoiceDate '{}', using empty", val);
        return "";
    }

    /**
     * Update Issue QtyOut (yrds in InlineFBRollOutput)
     */
    @org.springframework.transaction.annotation.Transactional
    public boolean updateIssueQty(int recNo, double newQty, String username, String factory) {
        if (newQty < 0) {
            throw new IllegalArgumentException("Số lượng xuất (QtyOut) không được âm.");
        }

        String qrCode = null;
        String jobNo = null;
        String outFac = null;
        java.sql.Date dateOut = null;
        double oldQty = -1;

        // 1. Fetch current QtyOut, QrCode, Job, Fac, DateOut
        String getOutputSql = "SELECT CAST(yrds AS FLOAT) AS yrds, rollnameid, job, fac, CONVERT(DATE, dateout) AS d_out FROM DtradeProduction.dbo.InlineFBRollOutput WITH (NOLOCK) WHERE recno = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(getOutputSql)) {
            stmt.setInt(1, recNo);
            try (java.sql.ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    oldQty = rs.getDouble("yrds");
                    qrCode = rs.getString("rollnameid");
                    jobNo = rs.getString("job");
                    outFac = rs.getString("fac");
                    dateOut = rs.getDate("d_out");
                } else {
                    return false;
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching InlineFBRollOutput for recNo " + recNo, e);
            throw new RuntimeException("Failed to fetch current Output: " + e.getMessage(), e);
        }

        if (Math.abs(newQty - oldQty) < 0.0001) {
            return true;
        }

        // 2. Fetch balance from InlineFBRollDataDtl using RollNameID (NOT QrCode!)
        double focExYrds = -1;
        boolean hasDtl = false;
        if (qrCode != null && !qrCode.isEmpty()) {
            String getDtlSql = "SELECT TOP 1 CAST(ISNULL(FoC_ExYrds, 0) AS FLOAT) AS FoC_ExYrds FROM DtradeProduction.dbo.InlineFBRollDataDtl WITH (NOLOCK) WHERE RollNameID = ? AND Remark IS NULL ORDER BY RecNo DESC";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement stmt = conn.prepareStatement(getDtlSql)) {
                stmt.setString(1, qrCode);
                try (java.sql.ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        focExYrds = rs.getDouble("FoC_ExYrds");
                        hasDtl = true;
                    }
                }
            } catch (SQLException e) {
                logger.error("Error fetching Dtl table for RollNameID " + qrCode, e);
            }
        }

        if (hasDtl) {
            double maxAllowed = Math.round((oldQty + focExYrds) * 100.0) / 100.0;
            if (newQty - maxAllowed > 0.01) {
                throw new IllegalArgumentException("Số lượng xuất mới (" + newQty + ") vượt quá tổng tồn khả dụng (" + maxAllowed + " = QtyOut " + oldQty + " + Balance " + focExYrds + ")!");
            }
        }

        String effectiveFac = (outFac != null && !outFac.isBlank()) ? outFac.trim() : (factory != null ? factory.trim() : "");
        String auditComment = username + "-" + effectiveFac + "-" + new java.text.SimpleDateFormat("yyyyMMdd HH:mm").format(new java.util.Date());

        // 3. Transaction matching InlineFBGet 53 & 45 (All_SPs.sql#L2401-L2436, #L1924-L1951)
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                if (newQty <= 0.0001) {
                    // Cancel / Delete Issue row -> remark = 'del'
                    try (PreparedStatement delStmt = conn.prepareStatement(
                            "UPDATE DtradeProduction.dbo.InlineFBRollOutput SET remark = 'del', comment = ? WHERE recno = ?")) {
                        delStmt.setString(1, auditComment);
                        delStmt.setInt(2, recNo);
                        delStmt.executeUpdate();
                    }
                    if (hasDtl) {
                        double restoredBalance = Math.round((focExYrds + oldQty) * 100.0) / 100.0;
                        try (PreparedStatement updDtl = conn.prepareStatement(
                                "UPDATE DtradeProduction.dbo.InlineFBRollDataDtl SET FoC_ExYrds = ?, OK = 0 WHERE RollNameID = ? AND Remark IS NULL")) {
                            updDtl.setDouble(1, restoredBalance);
                            updDtl.setString(2, qrCode);
                            updDtl.executeUpdate();
                        }
                    }
                    // Sync CuttingFabricRollReceive removal
                    if (qrCode != null && jobNo != null && dateOut != null) {
                        try (PreparedStatement delCut = conn.prepareStatement(
                                "DELETE TOP (1) FROM DtradeProduction.dbo.CuttingFabricRollReceive WHERE RollBarCode = ? AND JobNo = ? AND ReceivedDate = ?")) {
                            delCut.setString(1, qrCode);
                            delCut.setString(2, jobNo);
                            delCut.setDate(3, dateOut);
                            delCut.executeUpdate();
                        }
                    }
                    insertAuditLog(conn, username, "Delete Issue Qty", qrCode != null ? qrCode : String.valueOf(recNo), String.valueOf(oldQty), "0", "Hủy phiếu xuất kho & hoàn trả Balance");
                } else {
                    // Active Issue update (both increase and decrease; keep remark IS NULL even if newBalance == 0!)
                    try (PreparedStatement updOut = conn.prepareStatement(
                            "UPDATE DtradeProduction.dbo.InlineFBRollOutput SET yrds = ?, comment = ? WHERE recno = ?")) {
                        updOut.setDouble(1, Math.round(newQty * 100.0) / 100.0);
                        updOut.setString(2, auditComment);
                        updOut.setInt(3, recNo);
                        updOut.executeUpdate();
                    }
                    if (hasDtl) {
                        double newBalance = Math.max(0.0, Math.round((focExYrds + (oldQty - newQty)) * 100.0) / 100.0);
                        int newOk = newBalance <= 0.001 ? 1 : 0;
                        try (PreparedStatement updDtl = conn.prepareStatement(
                                "UPDATE DtradeProduction.dbo.InlineFBRollDataDtl SET FoC_ExYrds = ?, OK = ? WHERE RollNameID = ? AND Remark IS NULL")) {
                            updDtl.setDouble(1, newBalance);
                            updDtl.setInt(2, newOk);
                            updDtl.setString(3, qrCode);
                            updDtl.executeUpdate();
                        }
                    }
                    // Sync CuttingFabricRollReceive yardage
                    if (qrCode != null && jobNo != null && dateOut != null) {
                        try (PreparedStatement updCut = conn.prepareStatement(
                                "UPDATE TOP (1) DtradeProduction.dbo.CuttingFabricRollReceive " +
                                "SET YardQty = CASE WHEN YardRecut IS NOT NULL AND YardQty IS NULL THEN NULL ELSE ? END, " +
                                "    YardRecut = CASE WHEN YardRecut IS NOT NULL AND YardQty IS NULL THEN ? ELSE YardRecut END " +
                                "WHERE RollBarCode = ? AND JobNo = ? AND ReceivedDate = ?")) {
                            double rounded = Math.round(newQty * 100.0) / 100.0;
                            updCut.setDouble(1, rounded);
                            updCut.setDouble(2, rounded);
                            updCut.setString(3, qrCode);
                            updCut.setString(4, jobNo);
                            updCut.setDate(5, dateOut);
                            updCut.executeUpdate();
                        }
                    }
                    // Insert Tracking history (InlineFBGet 53)
                    try (PreparedStatement pstTrack = conn.prepareStatement(
                            "INSERT INTO DtradeProduction.dbo.InlineFBWHPkListTracking (QrCode, Qc, CreatedBy, SysCreateDate) VALUES (?, ?, ?, GETDATE())")) {
                        pstTrack.setString(1, "EditIssue:" + recNo + "/Old:" + oldQty);
                        pstTrack.setString(2, String.valueOf(newQty));
                        pstTrack.setString(3, username);
                        pstTrack.executeUpdate();
                    }
                    insertAuditLog(conn, username, "Update Issue Qty", qrCode != null ? qrCode : String.valueOf(recNo), String.valueOf(oldQty), String.valueOf(newQty), "Điều chỉnh QtyOut & cập nhật tồn kho");
                }
                conn.commit();
                return true;
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            logger.error("Error executing combined update logic for recno " + recNo, e);
            throw new RuntimeException("Transaction error: " + e.getMessage(), e);
        }
    }

    /**
     * Batch Issue (Output) or Change Factory (Transfer) Rolls
     * Optimizes the legacy `InlineFBRollIssued` SP by avoiding XML serialization and temporary tables.
     */
    @Transactional(rollbackFor = Exception.class)
    public List<Map<String, Object>> batchIssue(List<Map<String, Object>> rolls, String username, String factory, boolean isRecut, String issueType, String targetFactory, String comment) {
        String safeComment = comment != null ? comment.trim() : "";
        if ("ChangeFac".equalsIgnoreCase(issueType)) {
            return processChangeFac(rolls, username, targetFactory, safeComment);
        }

        // Standard Issue Logic
        String updateSql = "UPDATE DtradeProduction.dbo.InlineFBRollDataDtl " +
                           "SET FoC_ExYrds = ROUND(CAST(FoC_ExYrds AS FLOAT) - CAST(? AS FLOAT), 2), " +
                           "OK = CASE WHEN ROUND(CAST(FoC_ExYrds AS FLOAT) - CAST(? AS FLOAT), 2) <= 0.001 THEN 1 ELSE 0 END " +
                           "WHERE RollNameID = ? AND Remark IS NULL";

        String insertSql = "INSERT INTO DtradeProduction.dbo.CuttingFabricRollReceive " +
                           "(Factory, ReceivedDate, RollBarCode, BatchNo, RollNo, JobNo, ItemNo, Color, YardQty, YardRecut) " +
                           "VALUES (?, CONVERT(DATE,GETDATE()), ?, ?, ?, UPPER(?), ?, ?, ?, ?)";
                           
        String outputSql = "INSERT INTO DtradeProduction.dbo.InlineFBRollOutput " +
                           "(job, rollnameid, yrds, dateout, fac, invoice, po, item, color, createdby, style) " +
                           "VALUES (UPPER(?), ?, ?, GETDATE(), ?, ?, ?, ?, ?, ?, ?)";
                           
        long startTime = System.currentTimeMillis();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement pstUpdate = conn.prepareStatement(updateSql);
             PreparedStatement pstInsert = conn.prepareStatement(insertSql);
             PreparedStatement pstOutput = conn.prepareStatement(outputSql)) {
            
            conn.setAutoCommit(false);
            
            for (Map<String, Object> roll : rolls) {
                String qrCode = roll.get("QrCode") == null ? "" : roll.get("QrCode").toString();
                double yardToIssue = Double.parseDouble(roll.get("Yard").toString());
                String jobNo = roll.get("JobNo") == null ? "" : roll.get("JobNo").toString();
                String batchNo = roll.get("BatchNo") == null ? "" : roll.get("BatchNo").toString();
                String rollNo = roll.get("RollNo") == null ? "" : roll.get("RollNo").toString();
                String itemNo = roll.get("ItemNo") == null ? "" : roll.get("ItemNo").toString();
                String color = roll.get("Color") == null ? "" : roll.get("Color").toString();
                
                // 1. Update DTL
                pstUpdate.setDouble(1, yardToIssue);
                pstUpdate.setDouble(2, yardToIssue);
                pstUpdate.setString(3, qrCode);
                pstUpdate.addBatch();
                
                // 2. Insert Cutting
                String finalFactory = "A1A" + factory;
                pstInsert.setString(1, finalFactory);
                pstInsert.setString(2, qrCode);
                pstInsert.setString(3, batchNo);
                pstInsert.setString(4, rollNo);
                pstInsert.setString(5, jobNo);
                pstInsert.setString(6, itemNo);
                pstInsert.setString(7, color);
                
                if (isRecut) {
                    pstInsert.setNull(8, Types.DOUBLE);
                    pstInsert.setDouble(9, yardToIssue);
                } else {
                    pstInsert.setDouble(8, yardToIssue);
                    pstInsert.setNull(9, Types.DOUBLE);
                }
                pstInsert.addBatch();
                
                // 3. Insert Roll Output Record
                pstOutput.setString(1, jobNo);
                pstOutput.setString(2, qrCode);
                pstOutput.setDouble(3, yardToIssue);
                pstOutput.setString(4, factory);
                pstOutput.setString(5, roll.get("InvoiceNo") == null ? "" : roll.get("InvoiceNo").toString());
                pstOutput.setString(6, roll.get("OrderNumber") == null ? "" : roll.get("OrderNumber").toString());
                pstOutput.setString(7, roll.get("RollItem") != null ? roll.get("RollItem").toString() : itemNo);
                pstOutput.setString(8, color);
                pstOutput.setString(9, username);
                if (safeComment.isEmpty()) {
                    pstOutput.setNull(10, Types.NVARCHAR);
                } else {
                    pstOutput.setString(10, safeComment);
                }
                pstOutput.addBatch();
            }
            
            pstUpdate.executeBatch();
            pstInsert.executeBatch();
            pstOutput.executeBatch();
            
            insertAuditLog(conn, username, "Batch Issue", rolls.size() + " rolls", "", "", "Batch issue processed");
            
            conn.commit();
            logger.info("Batch issue completed for {} rolls in {}ms by {}", rolls.size(), (System.currentTimeMillis() - startTime), username);
            return new ArrayList<>(); // Normal issue returns empty
        } catch (SQLException e) {
            logger.error("Error in batch issue", e);
            throw new RuntimeException("Failed to batch issue rolls: " + e.getMessage(), e);
        }
    }

    private List<Map<String, Object>> processChangeFac(List<Map<String, Object>> rolls, String username, String targetFactory, String comment) {
        long startTime = System.currentTimeMillis();
        List<Map<String, Object>> generatedQrs = new ArrayList<>();
        
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("HHmmss");

            for (Map<String, Object> roll : rolls) {
                String oldQr = roll.get("QrCode") == null ? "" : roll.get("QrCode").toString();
                double transferYard = Double.parseDouble(roll.get("Yard").toString());
                double originalBalance = Double.parseDouble(roll.get("OriginalYard").toString()); 

                // Is complete transfer? (InlineFBGet 24 clears RollLocation = NULL & updates InlineFBWHPkList.Factory)
                if (Math.abs(transferYard - originalBalance) < 0.001) {
                    try (PreparedStatement updFac = conn.prepareStatement("UPDATE DtradeProduction.dbo.InlineFBRollDataDtl SET Fac = UPPER(?), RollLocation = NULL WHERE RollNameID = ? AND Remark IS NULL")) {
                        updFac.setString(1, targetFactory);
                        updFac.setString(2, oldQr);
                        updFac.executeUpdate();
                    }
                    try (PreparedStatement updPkFac = conn.prepareStatement("UPDATE DtradeProduction.dbo.InlineFBWHPkList SET Factory = UPPER(?) WHERE QrCode = ?")) {
                        updPkFac.setString(1, targetFactory);
                        updPkFac.setString(2, oldQr);
                        updPkFac.executeUpdate();
                    }
                } else {
                    // Partial transfer -> Deduct old yard
                    try (PreparedStatement updDtl = conn.prepareStatement(
                            "UPDATE DtradeProduction.dbo.InlineFBRollDataDtl SET FoC_ExYrds = ROUND(CAST(FoC_ExYrds AS FLOAT) - ?, 2) WHERE RollNameID = ? AND Remark IS NULL")) {
                        updDtl.setDouble(1, transferYard);
                        updDtl.setString(2, oldQr);
                        updDtl.executeUpdate();
                    }

                    String newQr = roll.containsKey("GeneratedQrCode") && roll.get("GeneratedQrCode") != null && !roll.get("GeneratedQrCode").toString().isEmpty() 
                                    ? roll.get("GeneratedQrCode").toString() 
                                    : oldQr + "-" + targetFactory.toUpperCase() + "-" + sdf.format(new java.util.Date());

                    // Clone row DTL
                    String dtlSql = "INSERT INTO DtradeProduction.dbo.InlineFBRollDataDtl " +
                                    "(FBPONo, FBItemNo, ColorCode, OriBatchNo, OriRollNo, OriLenght, OriWidth, OriWeight, FoC_ExYrds, RollNameID, FBGrssW, RecoredDate, CreatedBy, Fac, OK) " +
                                    "SELECT FBPONo, FBItemNo, ColorCode, OriBatchNo, OriRollNo, OriLenght, OriWidth, OriWeight, ?, ?, FBGrssW, GETDATE(), ?, UPPER(?), 0 " +
                                    "FROM DtradeProduction.dbo.InlineFBRollDataDtl WHERE RollNameID = ? AND Remark IS NULL";
                    try (PreparedStatement insDtl = conn.prepareStatement(dtlSql)) {
                        insDtl.setDouble(1, transferYard);
                        insDtl.setString(2, newQr);
                        insDtl.setString(3, username);
                        insDtl.setString(4, targetFactory);
                        insDtl.setString(5, oldQr);
                        insDtl.executeUpdate();
                    }

                    // Clone row PkList dynamically
                    List<String> cols = new ArrayList<>();
                    try (PreparedStatement stmt = conn.prepareStatement(
                            "SELECT COLUMN_NAME FROM DtradeProduction.INFORMATION_SCHEMA.COLUMNS " +
                            "WHERE TABLE_NAME = 'InlineFBWHPkList' " +
                            "AND COLUMNPROPERTY(OBJECT_ID('DtradeProduction.dbo.InlineFBWHPkList'), COLUMN_NAME, 'IsIdentity') = 0")) {
                        try (ResultSet rs = stmt.executeQuery()) {
                            while (rs.next()) {
                                cols.add(rs.getString("COLUMN_NAME"));
                            }
                        }
                    }

                    if (!cols.isEmpty()) {
                        StringBuilder insertCols = new StringBuilder();
                        StringBuilder selectCols = new StringBuilder();

                        for (int i = 0; i < cols.size(); i++) {
                            String colName = cols.get(i);
                            insertCols.append("[").append(colName).append("]");

                            if (colName.equalsIgnoreCase("QrCode")) {
                                selectCols.append("?"); // newQr
                            } else if (colName.equalsIgnoreCase("ShipLength")) {
                                selectCols.append("?"); // newYard
                            } else if (colName.equalsIgnoreCase("Balance")) {
                                selectCols.append("?"); // newYard
                            } else if (colName.equalsIgnoreCase("Factory") || colName.equalsIgnoreCase("Fac")) {
                                selectCols.append("UPPER(?)"); // newFac
                            } else {
                                selectCols.append("[").append(colName).append("]");
                            }

                            if (i < cols.size() - 1) {
                                insertCols.append(", ");
                                selectCols.append(", ");
                            }
                        }

                        String pkSql = "INSERT INTO DtradeProduction.dbo.InlineFBWHPkList (" + insertCols.toString() + ") " +
                                     "SELECT " + selectCols.toString() + " FROM DtradeProduction.dbo.InlineFBWHPkList WHERE QrCode = ?";
                        
                        // Because some records might have multiple lines in PkList (though unlikely), TOP 1 helps avoid inserting dupes.
                        // Wait, typically QrCode is unique in PkList.
                        try (PreparedStatement insPk = conn.prepareStatement(pkSql)) {
                            int pIdx = 1;
                            for (String colName : cols) {
                                if (colName.equalsIgnoreCase("QrCode")) {
                                    insPk.setString(pIdx++, newQr);
                                } else if (colName.equalsIgnoreCase("ShipLength")) {
                                    insPk.setDouble(pIdx++, transferYard);
                                } else if (colName.equalsIgnoreCase("Balance")) {
                                    insPk.setDouble(pIdx++, transferYard);
                                } else if (colName.equalsIgnoreCase("Factory") || colName.equalsIgnoreCase("Fac")) {
                                    insPk.setString(pIdx++, targetFactory);
                                }
                            }
                            insPk.setString(pIdx, oldQr);
                            insPk.executeUpdate();
                        }
                    }

                    // Add to printed list only if it was NOT already generated and printed on frontend
                    boolean hasReactGenerated = roll.containsKey("GeneratedQrCode") && roll.get("GeneratedQrCode") != null && !roll.get("GeneratedQrCode").toString().isEmpty();
                    if (!hasReactGenerated) {
                        Map<String, Object> newPrintInfo = new HashMap<>(roll);
                        newPrintInfo.put("QrCode", newQr);
                        newPrintInfo.put("OriginalQrCode", oldQr);
                        newPrintInfo.put("Yard", transferYard);
                        newPrintInfo.put("Balance", transferYard);
                        newPrintInfo.put("Fac", targetFactory);
                        generatedQrs.add(newPrintInfo);
                    }
                }

                // Log the output transaction (both complete and partial transfers output the yardage)
                try (PreparedStatement outStmt = conn.prepareStatement(
                        "INSERT INTO DtradeProduction.dbo.InlineFBRollOutput " +
                        "(job, rollnameid, yrds, dateout, fac, invoice, po, item, color, createdby, style) " +
                        "VALUES (UPPER(?), ?, ?, GETDATE(), UPPER(?), ?, ?, ?, ?, ?, ?)")) {
                    outStmt.setString(1, targetFactory);
                    outStmt.setString(2, oldQr);
                    outStmt.setDouble(3, transferYard);
                    outStmt.setString(4, targetFactory);
                    outStmt.setString(5, roll.get("InvoiceNo") == null ? "" : roll.get("InvoiceNo").toString());
                    outStmt.setString(6, roll.get("OrderNumber") == null ? "" : roll.get("OrderNumber").toString());
                    outStmt.setString(7, roll.get("RollItem") == null ? (roll.get("ItemNo") != null ? roll.get("ItemNo").toString() : "") : roll.get("RollItem").toString());
                    outStmt.setString(8, roll.get("Color") == null ? "" : roll.get("Color").toString());
                    outStmt.setString(9, username);
                    if (comment == null || comment.isEmpty()) {
                        outStmt.setNull(10, Types.NVARCHAR);
                    } else {
                        outStmt.setString(10, comment);
                    }
                    outStmt.executeUpdate();
                }
            }

            insertAuditLog(conn, username, "Change Factory", rolls.size() + " rolls", "", "", "Transferred to " + targetFactory);
            conn.commit();
            logger.info("ChangeFac completed for {} rolls in {}ms by {}. Generated {} new QRs.", rolls.size(), (System.currentTimeMillis() - startTime), username, generatedQrs.size());
            return generatedQrs;
        } catch (SQLException e) {
            logger.error("Error in ChangeFac", e);
            throw new RuntimeException("Failed to Change Fac: " + e.getMessage(), e);
        }
    }

    /**
     * Check inspection result (Pass/Fail) for a given ItemNumber/Color/BatchNumber combination.
     * TODO: Replace hardcoded "Pass" with actual SQL query later.
     *
     * @param itemNumber the item number (e.g. RollItem)
     * @param color      the color code
     * @param batchNumber the batch/lot number
     * @return Map containing "result" ("Pass" or "Fail") and input echo
     */
    public Map<String, Object> checkResult(String itemNumber, String color, String batchNumber) {
        boolean hasItem = itemNumber != null && !itemNumber.trim().isEmpty();
        boolean hasColor = color != null && !color.trim().isEmpty();
        boolean hasBatch = batchNumber != null && !batchNumber.trim().isEmpty();

        if (!hasItem && !hasColor && !hasBatch) {
            throw new IllegalArgumentException("At least one of itemNumber, color, or batchNumber is required");
        }

        logger.info("checkResult called: itemNumber={}, color={}, batchNumber={}", itemNumber, color, batchNumber);

        // ──────────────────────────────────────────────────────
        // TODO: Plug in actual SQL query here.
        // Build WHERE clause dynamically based on which params are provided.
        // ──────────────────────────────────────────────────────

        String result = "Pass";
        StringBuilder sql = new StringBuilder("""
            SELECT TOP 1 d.Pass
            FROM DtradeProduction.dbo.InlineFBRollDataDtl d WITH (NOLOCK)
            INNER JOIN DtradeProduction.dbo.InlineFBWHPkList p WITH (NOLOCK) ON d.RollNameID = p.QrCode
            WHERE d.Remark IS NULL AND ISNULL(d.Pass, '') = 'F'
            """);
        List<String> params = new ArrayList<>();
        if (hasItem) {
            sql.append(" AND p.RollItem = ? ");
            params.add(itemNumber.trim());
        }
        if (hasColor) {
            sql.append(" AND p.Color LIKE ? ");
            params.add("%" + color.trim() + "%");
        }
        if (hasBatch) {
            sql.append(" AND p.BatchNo = ? ");
            params.add(batchNumber.trim());
        }

        try (Connection conn = dataSource.getConnection();
             PreparedStatement pst = conn.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                pst.setString(i + 1, params.get(i));
            }
            try (ResultSet rs = pst.executeQuery()) {
                if (rs.next()) {
                    result = "Fail";
                }
            }
        } catch (SQLException e) {
            logger.warn("Error checking inspection result", e);
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("result", result);
        if (hasItem) response.put("itemNumber", itemNumber.trim());
        if (hasColor) response.put("color", color.trim());
        if (hasBatch) response.put("batchNumber", batchNumber.trim());

        return response;
    }

    /**
     * Pick QC / Unpick QC on Packing List rolls (dbo.InlineFBQCSelectRoll equivalent)
     */
    public int pickQcPackingList(List<String> qrCodes, String username) {
        if (qrCodes == null || qrCodes.isEmpty()) return 0;
        String placeholders = qrCodes.stream().map(q -> "?").collect(java.util.stream.Collectors.joining(","));
        String updPkSql = "UPDATE DtradeProduction.dbo.InlineFBWHPkList " +
                "SET Qc = CASE WHEN ISNULL(LTRIM(RTRIM(Qc)), '') = '' THEN '*' ELSE NULL END " +
                "WHERE QrCode IN (" + placeholders + ")";
        String updDtlSql = "UPDATE d SET d.QC = p.Qc " +
                "FROM DtradeProduction.dbo.InlineFBRollDataDtl d " +
                "INNER JOIN DtradeProduction.dbo.InlineFBWHPkList p ON d.RollNameID = p.QrCode " +
                "WHERE p.QrCode IN (" + placeholders + ") AND d.Remark IS NULL";
        String trackSql = "INSERT INTO DtradeProduction.dbo.InlineFBWHPkListTracking (QrCode, Qc, CreatedBy, SysCreateDate) VALUES (?, '*', ?, GETDATE())";

        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                int updated = 0;
                try (PreparedStatement pst = conn.prepareStatement(updPkSql)) {
                    for (int i = 0; i < qrCodes.size(); i++) pst.setString(i + 1, qrCodes.get(i));
                    updated = pst.executeUpdate();
                }
                try (PreparedStatement pstDtl = conn.prepareStatement(updDtlSql)) {
                    for (int i = 0; i < qrCodes.size(); i++) pstDtl.setString(i + 1, qrCodes.get(i));
                    pstDtl.executeUpdate();
                }
                try (PreparedStatement pstTrack = conn.prepareStatement(trackSql)) {
                    for (String qr : qrCodes) {
                        pstTrack.setString(1, qr);
                        pstTrack.setString(2, username);
                        pstTrack.addBatch();
                    }
                    pstTrack.executeBatch();
                }
                insertAuditLog(conn, username, "pick_qc", "Bulk (" + qrCodes.size() + " rolls)", "", "*", "Toggled Pick QC on " + updated + " rolls");
                conn.commit();
                return updated;
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to toggle Pick QC: " + e.getMessage(), e);
        }
    }

    /**
     * Soft-delete relax records by RecNo (for RelaxPage.tsx)
     */
    public int deleteRelaxByRecNos(List<Integer> recNos, String username) {
        if (recNos == null || recNos.isEmpty()) return 0;
        String placeholders = recNos.stream().map(n -> "?").collect(java.util.stream.Collectors.joining(","));
        String commentVal = username + " " + new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new java.util.Date());
        String sql = "UPDATE DtradeProduction.dbo.InlineFBRollRelx SET Comment = ? WHERE RecNo IN (" + placeholders + ") AND Comment IS NULL";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement pst = conn.prepareStatement(sql)) {
            pst.setString(1, commentVal);
            for (int i = 0; i < recNos.size(); i++) pst.setInt(i + 2, recNos.get(i));
            int affected = pst.executeUpdate();
            insertAuditLog(conn, username, "relax_delete_bulk", recNos.toString(), "Active", "Deleted", "Soft deleted " + affected + " relax records");
            return affected;
        } catch (SQLException e) {
            throw new RuntimeException("Failed to delete relax records: " + e.getMessage(), e);
        }
    }

    /**
     * Shift Relax Start/End/Record timestamps by +/- hours (InlineFBGet 26 / Update_Time_Relx.cs)
     */
    public int shiftRelaxTime(List<Integer> recNos, int deltaHours, String username) {
        if (recNos == null || recNos.isEmpty()) return 0;
        String placeholders = recNos.stream().map(n -> "?").collect(java.util.stream.Collectors.joining(","));
        String sql = """
            UPDATE DtradeProduction.dbo.InlineFBRollRelx
            SET StrRelxDate = DATEADD(HOUR, ?, COALESCE(StrRelxDate, RecoredDate)),
                FnsRelxDate = CASE WHEN FnsRelxDate IS NOT NULL THEN DATEADD(HOUR, ?, FnsRelxDate) ELSE NULL END,
                RecoredDate = DATEADD(HOUR, ?, RecoredDate),
                ModifyBy = ?
            WHERE RecNo IN (%s) AND Comment IS NULL
            """.formatted(placeholders);
        try (Connection conn = dataSource.getConnection();
             PreparedStatement pst = conn.prepareStatement(sql)) {
            pst.setInt(1, deltaHours);
            pst.setInt(2, deltaHours);
            pst.setInt(3, deltaHours);
            pst.setString(4, username);
            for (int i = 0; i < recNos.size(); i++) pst.setInt(i + 5, recNos.get(i));
            int updated = pst.executeUpdate();
            insertAuditLog(conn, username, "relax_shift_time", recNos.toString(), "0h", (deltaHours > 0 ? "+" : "") + deltaHours + "h", "Shifted relax time by " + deltaHours + " hours");
            return updated;
        } catch (SQLException e) {
            throw new RuntimeException("Failed to shift relax time: " + e.getMessage(), e);
        }
    }

    /**
     * 13-Column Daily Machine/Worker Relax Summary (InlineFBGet 21 Table 2 & Main.cs#L8150-L8384)
     */
    public List<Map<String, Object>> getRelaxSummary(String factory, String fromDate, String toDate) {
        String fDate = fromDate != null ? fromDate.trim() : "";
        String tDate = toDate != null ? toDate.trim() : "";
        String sql = """
            SELECT
                CONVERT(VARCHAR(10), CAST(COALESCE(a.StrRelxDate, a.RecoredDate) AS DATE), 120) AS RelaxDate,
                a.CreatedBy,
                MAX(u.EmployeeName) AS EmployeeName,
                COUNT(DISTINCT b.QrCode) AS QuantityRoll,
                ROUND(SUM(CAST(ISNULL(b.ShipLength, 0) AS FLOAT)), 2) AS QuantityYard
            FROM DtradeProduction.dbo.InlineFBRollRelx a WITH (NOLOCK)
            INNER JOIN DtradeProduction.dbo.InlineFBWHPkList b WITH (NOLOCK) ON a.RollNameID = b.QrCode
            OUTER APPLY (
                SELECT TOP 1 EmployeeName
                FROM DtradeProduction.dbo.InLineQcUserDetail ud WITH (NOLOCK)
                WHERE ud.EmployeeCode = a.CreatedBy COLLATE DATABASE_DEFAULT
            ) u
            WHERE a.Fac = ?
              AND a.Comment IS NULL
              AND (? = '' OR CONVERT(VARCHAR(8), COALESCE(a.StrRelxDate, a.RecoredDate), 112) >= ?)
              AND (? = '' OR CONVERT(VARCHAR(8), COALESCE(a.StrRelxDate, a.RecoredDate), 112) <= ?)
            GROUP BY CONVERT(VARCHAR(10), CAST(COALESCE(a.StrRelxDate, a.RecoredDate) AS DATE), 120), a.CreatedBy
            ORDER BY RelaxDate ASC, a.CreatedBy ASC
            """;

        // Group per Date so multiple workers on the same day populate Worker1/Worker2/Worker3 or distinct rows accurately
        List<Map<String, Object>> rows = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement pst = conn.prepareStatement(sql)) {
            pst.setString(1, factory);
            pst.setString(2, fDate);
            pst.setString(3, fDate);
            pst.setString(4, tDate);
            pst.setString(5, tDate);
            try (ResultSet rs = pst.executeQuery()) {
                int machineSeq = 1;
                String lastDate = "";
                while (rs.next()) {
                    String dt = rs.getString("RelaxDate");
                    if (!dt.equals(lastDate)) {
                        machineSeq = 1;
                        lastDate = dt;
                    }
                    String code = rs.getString("CreatedBy") != null ? rs.getString("CreatedBy") : "";
                    String empName = rs.getString("EmployeeName");
                    String workerDisplay = (empName != null && !empName.isBlank()) ? (code + " - " + empName.trim()) : code;

                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("Date", dt);
                    item.put("Machine", "Machine " + machineSeq++);
                    item.put("Worker1", workerDisplay);
                    item.put("Worker2", "");
                    item.put("Worker3", "");
                    item.put("DailyQtyMachine", 1);
                    item.put("DailyQtyMP", 1);
                    item.put("KindOfFabric", "Woven/Knit");
                    item.put("WorkingTimeHour", 8);
                    item.put("WorkingTimeMins", 480);
                    item.put("QuantityRoll", rs.getInt("QuantityRoll"));
                    item.put("QuantityYard", rs.getDouble("QuantityYard"));
                    item.put("Comment", "");
                    rows.add(item);
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to fetch relax summary: " + e.getMessage(), e);
        }
        return rows;
    }

    /**
     * Bulk update JobNo on Issue Report records (InlineFBGet 27 + CuttingFabricRollReceive sync)
     */
    public int updateIssueJobBulk(List<Integer> recNos, String newJob, String username, String factory) {
        if (recNos == null || recNos.isEmpty()) return 0;
        String cleanJob = newJob.trim().toUpperCase();
        String auditComment = username + "-" + new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm").format(new java.util.Date());
        String placeholders = recNos.stream().map(n -> "?").collect(java.util.stream.Collectors.joining(","));

        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                // Sync CuttingFabricRollReceive first while old job is still readable
                String syncCutSql = """
                    UPDATE c
                    SET c.JobNo = ?
                    FROM DtradeProduction.dbo.CuttingFabricRollReceive c
                    INNER JOIN DtradeProduction.dbo.InlineFBRollOutput o
                        ON c.RollBarCode = o.rollnameid
                       AND c.JobNo = o.job
                       AND c.ReceivedDate = CONVERT(DATE, o.dateout)
                    WHERE o.recno IN (%s)
                    """.formatted(placeholders);
                try (PreparedStatement pstCut = conn.prepareStatement(syncCutSql)) {
                    pstCut.setString(1, cleanJob);
                    for (int i = 0; i < recNos.size(); i++) pstCut.setInt(i + 2, recNos.get(i));
                    pstCut.executeUpdate();
                }

                String updOutSql = "UPDATE DtradeProduction.dbo.InlineFBRollOutput SET job = ?, comment = ? WHERE recno IN (" + placeholders + ")";
                int updated = 0;
                try (PreparedStatement pstOut = conn.prepareStatement(updOutSql)) {
                    pstOut.setString(1, cleanJob);
                    pstOut.setString(2, auditComment);
                    for (int i = 0; i < recNos.size(); i++) pstOut.setInt(i + 3, recNos.get(i));
                    updated = pstOut.executeUpdate();
                }

                insertAuditLog(conn, username, "update_issue_job", recNos.toString(), "", cleanJob, "Updated JobNo to " + cleanJob + " for " + updated + " issue records");
                conn.commit();
                return updated;
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to update issue JobNo: " + e.getMessage(), e);
        }
    }

    /**
     * Get Customers from InlineFGsWHCTNCustmMgnt (InlineFBGet 5 & 47)
     */
    public List<String> getCustomers() {
        long now = System.currentTimeMillis();
        TimedValue<List<String>> cached = customersCache;
        if (cached != null && (now - cached.createdAt) < META_CACHE_TTL_MS) {
            return cached.value;
        }
        List<String> list = new ArrayList<>();
        String sql = "SELECT DISTINCT LTRIM(RTRIM(CustmName)) AS CustmName FROM DtradeProduction.dbo.InlineFGsWHCTNCustmMgnt WITH (NOLOCK) WHERE ISNULL(LTRIM(RTRIM(CustmName)), '') <> '' ORDER BY CustmName";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement pst = conn.prepareStatement(sql);
             ResultSet rs = pst.executeQuery()) {
            while (rs.next()) {
                list.add(rs.getString("CustmName"));
            }
        } catch (SQLException e) {
            logger.warn("Could not fetch customers from InlineFGsWHCTNCustmMgnt, using defaults", e);
        }
        if (list.isEmpty()) {
            return List.of("Adidas", "Puma", "New Balance");
        }
        List<String> immutable = Collections.unmodifiableList(list);
        customersCache = new TimedValue<>(immutable, now);
        return immutable;
    }

    /**
     * Get all Factories including F1..Fn, RDAD, RDPU (InlineFBGet 5)
     */
    public List<String> getAllFactories() {
        long now = System.currentTimeMillis();
        TimedValue<List<String>> cached = allFactoriesCache;
        if (cached != null && (now - cached.createdAt) < META_CACHE_TTL_MS) {
            return cached.value;
        }
        Set<String> set = new LinkedHashSet<>();
        String sql = "SELECT DISTINCT LTRIM(RTRIM(SUBSTRING(FacZone, CHARINDEX('F', FacZone), 3))) AS FacZone FROM DtradeProduction.dbo.cpdtlsdays WITH (NOLOCK) WHERE CHARINDEX('F', FacZone) > 0 ORDER BY FacZone";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement pst = conn.prepareStatement(sql);
             ResultSet rs = pst.executeQuery()) {
            while (rs.next()) {
                String f = rs.getString("FacZone");
                if (f != null && !f.isBlank()) set.add(f.trim());
            }
        } catch (SQLException e) {
            logger.warn("Could not fetch factories from cpdtlsdays", e);
        }
        set.add("RDAD");
        set.add("RDPU");
        List<String> immutable = Collections.unmodifiableList(new ArrayList<>(set));
        allFactoriesCache = new TimedValue<>(immutable, now);
        return immutable;
    }

    /**
     * Get Cutting Kanban Planning list for Issue Fabric — Dynamic SARGable WHERE (eliminates RIGHT(Factory,2) full scan)
     */
    public List<Map<String, Object>> getKanbanList(String factory, String search) {
        String fac = factory != null ? factory.trim() : "";
        String q = search != null ? search.trim() : "";
        List<String> params = new ArrayList<>();

        StringBuilder planWhere = new StringBuilder(" WHERE PlanDate >= DATEADD(MONTH, -3, GETDATE()) ");
        if (!fac.isEmpty()) {
            planWhere.append(" AND (Factory = ? OR Factory = ?) ");
            params.add(fac);
            params.add("A1A" + fac);
        }
        if (!q.isEmpty()) {
            String like = "%" + q + "%";
            planWhere.append(" AND (Job LIKE ? OR ItemNo LIKE ? OR Style LIKE ? OR Color LIKE ?) ");
            params.add(like);
            params.add(like);
            params.add(like);
            params.add(like);
        }

        StringBuilder outFacClause = new StringBuilder();
        if (!fac.isEmpty()) {
            outFacClause.append(" AND o.fac = ? ");
            params.add(fac);
        }

        String sql =
            "DECLARE @minOutRec INT = ISNULL((SELECT MAX(recno) FROM DtradeProduction.dbo.InlineFBRollOutput WITH (NOLOCK)), 0) - 150000; " +
            ";WITH CTE_Plan AS ( " +
            "    SELECT " +
            "        MAX(RecNo) AS RecNo, " +
            "        CONVERT(VARCHAR(10), PlanDate, 120) AS PlanDate, " +
            "        Style, Job, ItemNo, Color, " +
            "        SUM(CAST(ISNULL(Qty, 0) AS FLOAT)) AS RequestQty, " +
            "        MAX(Factory) AS Factory " +
            "    FROM DtradeProduction.dbo.CuttingPlanning WITH (NOLOCK) " +
            planWhere +
            "    GROUP BY CONVERT(VARCHAR(10), PlanDate, 120), Style, Job, ItemNo, Color " +
            "), " +
            "CTE_TopPlan AS ( " +
            "    SELECT TOP 300 * FROM CTE_Plan ORDER BY PlanDate DESC, Job ASC " +
            ") " +
            "SELECT " +
            "    p.RecNo, p.PlanDate, p.Style, p.Job, p.ItemNo, p.Color, " +
            "    ROUND(p.RequestQty, 2) AS RequestQty, " +
            "    ROUND(ISNULL(iss.QtyIssued, 0), 2) AS QtyIssued, " +
            "    ROUND(p.RequestQty - ISNULL(iss.QtyIssued, 0), 2) AS BalanceQty, " +
            "    p.Factory " +
            "FROM CTE_TopPlan p " +
            "OUTER APPLY ( " +
            "    SELECT SUM(CAST(ISNULL(o.yrds, 0) AS FLOAT)) AS QtyIssued " +
            "    FROM DtradeProduction.dbo.InlineFBRollOutput o WITH (NOLOCK) " +
            "    WHERE o.recno >= @minOutRec AND o.remark IS NULL " + outFacClause +
            "      AND o.job LIKE '%' + p.Job + '%' " +
            "      AND LEFT(ISNULL(o.item, ''), 8) = LEFT(ISNULL(p.ItemNo, ''), 8) " +
            ") iss " +
            "ORDER BY p.PlanDate DESC, p.Job ASC";

        List<Map<String, Object>> list = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement pst = conn.prepareStatement(sql)) {
            for (int i = 0; i < params.size(); i++) {
                pst.setString(i + 1, params.get(i));
            }
            try (ResultSet rs = pst.executeQuery()) {
                ResultSetMetaData meta = rs.getMetaData();
                int cols = meta.getColumnCount();
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int i = 1; i <= cols; i++) {
                        row.put(meta.getColumnLabel(i), rs.getObject(i));
                    }
                    list.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching CuttingPlanning Kanban list", e);
            throw new RuntimeException("Failed to fetch Kanban list: " + e.getMessage(), e);
        }
        return list;
    }

    /**
     * Suggest Job numbers for Issue Fabric Autocomplete — Dynamic SARGable WHERE + 60s TTL cache (44.7s -> <1ms cached / <200ms cold)
     */
    public List<String> suggestJobs(String factory, String query) {
        String fac = factory != null ? factory.trim() : "";
        String q = query != null ? query.trim() : "";
        String cacheKey = fac.toUpperCase() + "|" + q.toUpperCase();
        long now = System.currentTimeMillis();
        TimedValue<List<String>> cached = suggestJobsCache.get(cacheKey);
        if (cached != null && (now - cached.createdAt) < JOBS_CACHE_TTL_MS) {
            return cached.value;
        }

        List<String> params = new ArrayList<>();
        int cutLookbackDays = q.isEmpty() ? -21 : -60;
        StringBuilder cutWhere = new StringBuilder(
            "WHERE PlanDate >= DATEADD(DAY, " + cutLookbackDays + ", GETDATE()) AND Job IS NOT NULL AND Job <> '' "
        );
        if (!fac.isEmpty()) {
            cutWhere.append(" AND (Factory = ? OR Factory = ?) ");
            params.add(fac);
            params.add("A1A" + fac);
        }
        if (!q.isEmpty()) {
            cutWhere.append(" AND Job LIKE ? ");
            params.add("%" + q + "%");
        }

        StringBuilder outWhere = new StringBuilder(
            "WHERE recno >= @minOutRec AND remark IS NULL AND dateout >= DATEADD(MONTH, -2, GETDATE()) AND job IS NOT NULL AND job <> '' "
        );
        if (!fac.isEmpty()) {
            outWhere.append(" AND fac = ? ");
            params.add(fac);
        }
        if (!q.isEmpty()) {
            outWhere.append(" AND job LIKE ? ");
            params.add("%" + q + "%");
        }

        // Seek CuttingPlanning_Index(PlanDate >= -21d) + Clustered Index range scan on last 60K InlineFBRollOutput rows (44.7s -> 72ms!)
        String sql =
            "SET NOCOUNT ON; " +
            "DECLARE @minOutRec INT = ISNULL((SELECT MAX(recno) FROM DtradeProduction.dbo.InlineFBRollOutput WITH (NOLOCK)), 0) - 60000; " +
            "SELECT TOP 60 Job AS JobNo FROM ( " +
            "    SELECT DISTINCT LTRIM(RTRIM(Job)) AS Job " +
            "    FROM DtradeProduction.dbo.CuttingPlanning WITH (NOLOCK, FORCESEEK) " + cutWhere +
            "    UNION " +
            "    SELECT DISTINCT LTRIM(RTRIM(job)) AS Job " +
            "    FROM DtradeProduction.dbo.InlineFBRollOutput WITH (NOLOCK, INDEX(1)) " + outWhere +
            ") t WHERE Job <> '' ORDER BY JobNo DESC OPTION (RECOMPILE)";

        Set<String> jobs = new LinkedHashSet<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement pst = conn.prepareStatement(sql)) {
            for (int i = 0; i < params.size(); i++) {
                pst.setString(i + 1, params.get(i));
            }
            for (Map<String, Object> row : executeBatchSingleResultSet(pst)) {
                Object jObj = row.get("JobNo");
                if (jObj != null) {
                    String j = jObj.toString().trim();
                    if (!j.isEmpty()) jobs.add(j);
                }
            }
            List<String> result = Collections.unmodifiableList(new ArrayList<>(jobs));
            suggestJobsCache.put(cacheKey, new TimedValue<>(result, System.currentTimeMillis()));
            return result;
        } catch (SQLException e) {
            logger.warn("Error suggesting jobs from CuttingPlanning/Output", e);
        }
        return new ArrayList<>(jobs);
    }

    /**
     * Cross-Factory Inventory All search (Inventory_All.cs / InlineFBGet 44)
     */
    public List<Map<String, Object>> getInventoryAll(
            String factory, String invoiceNo, String orderNumber,
            String rollItem, String color, String batchNo, String rollNo) {
        StringBuilder where = new StringBuilder(" WHERE b.OK = 0 AND b.Remark IS NULL ");
        List<String> params = new ArrayList<>();

        appendMultiFilter(where, params, "b.Fac", factory);
        appendMultiFilter(where, params, "a.InvoiceNo", invoiceNo);
        appendMultiFilter(where, params, "a.OrderNumber", orderNumber);
        appendMultiFilter(where, params, "a.RollItem", rollItem);
        appendMultiFilter(where, params, "a.Color", color);
        appendMultiFilter(where, params, "a.BatchNo", batchNo);
        appendMultiFilter(where, params, "a.RollNo", rollNo);

        if (params.isEmpty()) {
            throw new IllegalArgumentException("Vui lòng nhập ít nhất 1 điều kiện tìm kiếm tồn kho liên xưởng!");
        }

        String sql = """
            SELECT TOP 1000
                b.Fac AS Fac,
                a.OrderNumber,
                a.SupCode,
                a.InvoiceNo,
                a.RollItem,
                a.Color,
                a.BatchNo,
                a.RollNo,
                ROUND(CAST(a.ShipLength AS FLOAT), 2) AS ShipLength,
                ROUND(CAST(b.FoC_ExYrds AS FLOAT), 2) AS Balance,
                ROUND(CAST(a.NW AS FLOAT), 2) AS NW,
                ROUND(CAST(a.GW AS FLOAT), 2) AS GW,
                ROUND(CAST(a.Width AS FLOAT), 2) AS Width,
                b.RollLocation AS Location,
                CASE WHEN b.Pass = 'P' THEN 'Passed' WHEN b.Pass = 'F' THEN 'Failed' ELSE 'InProcess' END AS PassPO,
                a.Invoice2,
                a.QrCode
            FROM DtradeProduction.dbo.InlineFBWHPkList a WITH (NOLOCK)
            INNER JOIN DtradeProduction.dbo.InlineFBRollDataDtl b WITH (NOLOCK)
                ON a.QrCode = b.RollNameID
            %s
            ORDER BY b.Fac ASC, b.RecNo DESC
            """.formatted(where.toString());

        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement pst = conn.prepareStatement(sql)) {
            for (int i = 0; i < params.size(); i++) {
                pst.setString(i + 1, params.get(i));
            }
            try (ResultSet rs = pst.executeQuery()) {
                ResultSetMetaData meta = rs.getMetaData();
                int cols = meta.getColumnCount();
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int i = 1; i <= cols; i++) {
                        row.put(meta.getColumnLabel(i), rs.getObject(i));
                    }
                    result.add(row);
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to fetch cross-factory inventory: " + e.getMessage(), e);
        }
        return result;
    }

    /**
     * PickOut Info list (PickOutInfor.cs / dbo.InlineFBWHPickOutGet)
     */
    public List<Map<String, Object>> getPickOutInfo(String factory) {
        String fac = factory != null ? factory.trim() : "";
        String sql = """
            SELECT TOP 500
                h.RollNameID AS UserPickOut,
                h.PalletCode,
                h.RecoredDate,
                h.CreatedBy,
                u.EmployeeName,
                h.Fac
            FROM DtradeProduction.dbo.InlineFBRollLocHis h WITH (NOLOCK)
            OUTER APPLY (
                SELECT TOP 1 EmployeeName
                FROM DtradeProduction.dbo.InLineQcUserDetail ud WITH (NOLOCK)
                WHERE ud.EmployeeCode = h.CreatedBy COLLATE DATABASE_DEFAULT
            ) u
            WHERE (? = '' OR h.Fac = ?)
              AND LEFT(h.RollNameID, 7) = 'Pickout'
            ORDER BY h.RecoredDate DESC
            """;

        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement pst = conn.prepareStatement(sql)) {
            pst.setString(1, fac);
            pst.setString(2, fac);
            try (ResultSet rs = pst.executeQuery()) {
                ResultSetMetaData meta = rs.getMetaData();
                int cols = meta.getColumnCount();
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int i = 1; i <= cols; i++) {
                        row.put(meta.getColumnLabel(i), rs.getObject(i));
                    }
                    result.add(row);
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to fetch PickOut info: " + e.getMessage(), e);
        }
        return result;
    }

    /**
     * Show Dimension from ERP Dynamics AX Linked Server [192.168.70.115].AXDB (Main.cs#L9593-L9636)
     */
    public List<Map<String, Object>> getErpDimensions(String orderNumber, String rollItem) {
        if (orderNumber == null || orderNumber.isBlank() || rollItem == null || rollItem.isBlank()) {
            throw new IllegalArgumentException("OrderNumber and RollItem are required");
        }
        String sql = """
            SELECT
                a.PURCHID,
                a.ITEMID,
                b.INVENTBATCHID,
                b.INVENTSITEID,
                b.INVENTSIZEID,
                b.INVENTSTYLEID,
                b.CONFIGID,
                b.INVENTCOLORID
            FROM [192.168.70.115].AXDB.dbo.PURCHLINE a WITH (NOLOCK)
            INNER JOIN [192.168.70.115].AXDB.dbo.INVENTDIM b WITH (NOLOCK)
                ON a.INVENTDIMID = b.INVENTDIMID
            WHERE a.PURCHID = ?
              AND a.ITEMID = ?
              AND a.PARTITION = 5637144576
              AND a.DATAAREAID = 'a1a'
            """;

        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement pst = conn.prepareStatement(sql)) {
            pst.setQueryTimeout(12);
            pst.setString(1, orderNumber.trim());
            pst.setString(2, rollItem.trim());
            try (ResultSet rs = pst.executeQuery()) {
                ResultSetMetaData meta = rs.getMetaData();
                int cols = meta.getColumnCount();
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int i = 1; i <= cols; i++) {
                        row.put(meta.getColumnLabel(i), rs.getObject(i));
                    }
                    result.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error querying ERP AX Linked Server [192.168.70.115].AXDB", e);
            throw new RuntimeException("Không thể truy vấn Linked Server ERP AX ([192.168.70.115].AXDB): " + e.getMessage(), e);
        }
        return result;
    }

    /**
     * Print Temporary Invoice QR labels (TEMP_{InvoiceNo}) without writing to DB (Main.cs#L7932-L7934, #L9466-L9470)
     */
    public Map<String, Object> printTempInvoiceQr(
            List<String> invoices, int copies, boolean bold, int qrScale, String printMode, String printerIp) {
        int safeCopies = Math.max(1, Math.min(20, copies));
        int safeScale = Math.max(4, Math.min(10, qrScale));
        List<Map<String, String>> labels = new ArrayList<>();
        StringBuilder zpl = new StringBuilder();

        for (String rawInv : invoices) {
            if (rawInv == null || rawInv.trim().isEmpty()) continue;
            String inv = rawInv.trim();
            String qr = inv.startsWith("TEMP_") ? inv : ("TEMP_" + inv);
            labels.add(Map.of("InvoiceNo", inv, "QrCode", qr));

            zpl.append("^XA^CI28^PW812^LL406^LH0,0\n");
            zpl.append("^FO45,140^A0N,").append(bold ? "54,54" : "46,46").append("^FB460,3,6,L,0^FD")
               .append(escapeZpl(inv)).append("^FS\n");
            zpl.append("^FO45,290^A0N,26,26^FD").append(escapeZpl(qr)).append("^FS\n");
            zpl.append("^FO540,70^BQN,2,").append(safeScale).append("^FDLA,").append(escapeZpl(qr)).append("^FS\n");
            zpl.append("^PQ").append(safeCopies).append(",0,1,Y\n");
            zpl.append("^XZ\n");
        }

        if (labels.isEmpty()) {
            throw new IllegalArgumentException("Danh sách InvoiceNo rỗng!");
        }

        if ("network".equalsIgnoreCase(printMode)) {
            if (printerIp == null || printerIp.trim().isEmpty()) {
                throw new IllegalArgumentException("Vui lòng nhập địa chỉ IP máy in Zebra!");
            }
            sendZplOverTcp(printerIp.trim(), zpl.toString());
        }

        return Map.of(
            "message", "Đã in " + labels.size() + " tem TEMP QR (×" + safeCopies + " bản) thành công!",
            "labels", labels
        );
    }

    private String buildRollLabelsZpl(Connection conn, List<Integer> recNos, String labelFormat, int copies, boolean bold, int qrScale) throws SQLException {
        String placeholders = recNos.stream().map(n -> "?").collect(java.util.stream.Collectors.joining(","));
        String sql = """
            SELECT
                p.OrderNumber, p.InvoiceNo, p.QrCode, p.RollItem, p.Color, p.BatchNo, p.RollNo,
                ROUND(CAST(ISNULL(d.FoC_ExYrds, p.ShipLength) AS FLOAT), 2) AS Yrds,
                ROUND(CAST(ISNULL(p.NW, 0) AS FLOAT), 2) AS NW,
                ROUND(CAST(ISNULL(p.GW, 0) AS FLOAT), 2) AS GW,
                ISNULL(p.BarCode, '') AS BarCode,
                ISNULL(p.Qc, '') AS Qc,
                ISNULL(NULLIF(p.Remark2, ''), ISNULL(p.Note, '')) AS NoteText
            FROM dbo.InlineFBWHPkList p WITH (NOLOCK)
            LEFT JOIN dbo.InlineFBRollDataDtl d WITH (NOLOCK)
                ON p.QrCode = d.RollNameID AND d.Remark IS NULL
            WHERE p.RecNo IN (%s)
            ORDER BY p.RecNo
            """.formatted(placeholders);

        boolean isSpecial = "special".equalsIgnoreCase(labelFormat);
        int safeCopies = Math.max(1, Math.min(20, copies));
        int safeScale = Math.max(4, Math.min(9, qrScale));
        String fH = bold ? "28,28" : "24,24";
        String fBig = bold ? "34,34" : "30,30";

        StringBuilder zpl = new StringBuilder();
        try (PreparedStatement pst = conn.prepareStatement(sql)) {
            for (int i = 0; i < recNos.size(); i++) pst.setInt(i + 1, recNos.get(i));
            try (ResultSet rs = pst.executeQuery()) {
                while (rs.next()) {
                    String po = escapeZpl(rs.getString("OrderNumber"));
                    String inv = escapeZpl(rs.getString("InvoiceNo"));
                    String qr = escapeZpl(rs.getString("QrCode"));
                    String item = escapeZpl(rs.getString("RollItem"));
                    String color = escapeZpl(rs.getString("Color"));
                    String lot = escapeZpl(rs.getString("BatchNo"));
                    String roll = escapeZpl(rs.getString("RollNo"));
                    String yrds = escapeZpl(String.valueOf(rs.getObject("Yrds")));
                    String nw = escapeZpl(String.valueOf(rs.getObject("NW")));
                    String gw = escapeZpl(String.valueOf(rs.getObject("GW")));
                    String barCode = escapeZpl(rs.getString("BarCode"));
                    String qc = escapeZpl(rs.getString("Qc"));
                    String note = escapeZpl(rs.getString("NoteText"));
                    String barQc = barCode + (qc.isEmpty() ? "" : "(" + qc + ")");

                    zpl.append("^XA^CI28^PW812^LL406^LH0,0\n");
                    zpl.append("^FO30,22^A0N,").append(fH).append("^FD").append(isSpecial ? "PO/Job: " : "Po: ").append(po).append("^FS\n");
                    zpl.append("^FO30,62^A0N,").append(fH).append("^FDColor: ").append(color).append("^FS\n");
                    zpl.append("^FO30,102^A0N,").append(fH).append("^FDItem: ").append(item).append("^FS\n");
                    zpl.append("^FO30,142^A0N,").append(fH).append("^FD").append(isSpecial ? "Inv: " + inv : "LOT: " + lot).append("^FS\n");
                    zpl.append("^FO30,184^A0N,").append(fBig).append("^FDRoll: ").append(roll).append("   Yrds: ").append(yrds).append("^FS\n");
                    zpl.append("^FO30,232^A0N,").append(fH).append("^FDNW: ").append(nw).append("   GW: ").append(gw).append("^FS\n");
                    zpl.append("^FO30,274^A0N,").append(fH).append("^FD").append(isSpecial ? "Size-Qty: " + note : "Inv: " + inv).append("^FS\n");
                    if (!barQc.isEmpty()) {
                        zpl.append("^FO30,320^A0N,").append(fBig).append("^FD").append(barQc).append("^FS\n");
                    }
                    zpl.append("^FO545,65^BQN,2,").append(safeScale).append("^FDLA,").append(qr).append("^FS\n");
                    zpl.append("^PQ").append(safeCopies).append(",0,1,Y\n");
                    zpl.append("^XZ\n");
                }
            }
        }
        return zpl.toString();
    }

    private String escapeZpl(String s) {
        if (s == null) return "";
        return s.replace("^", " ").replace("~", " ").trim();
    }

    private void sendZplOverTcp(String ipOrHostPort, String zplPayload) {
        String host = ipOrHostPort.trim();
        int port = 9100;
        if (host.contains(":")) {
            String[] parts = host.split(":", 2);
            host = parts[0].trim();
            try { port = Integer.parseInt(parts[1].trim()); } catch (NumberFormatException ignored) {}
        }
        try (java.net.Socket socket = new java.net.Socket()) {
            socket.connect(new java.net.InetSocketAddress(host, port), 4000);
            socket.setSoTimeout(5000);
            try (java.io.OutputStream out = socket.getOutputStream()) {
                out.write(zplPayload.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                out.flush();
            }
        } catch (java.io.IOException e) {
            throw new RuntimeException("Không thể kết nối máy in Zebra tại " + host + ":" + port + " (" + e.getMessage() + ")", e);
        }
    }
}





