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
    public Map<String, Object> scanFabricRoll(String factory, String qrCode, boolean bypassQC, boolean bypassLab, boolean bypassRelax, boolean bypassSunrise) {
        String sql = """
            SELECT DISTINCT
                b.OrderNumber, b.SupCode, b.InvoiceNo, b.QrCode, b.RollItem, b.Color, b.BatchNo, b.RollNo,
                CAST(b.ShipLength AS FLOAT) AS ShipLength,
                CAST(a.FoC_ExYrds AS FLOAT) AS Balance,
                CASE WHEN ins.RollNameID IS NOT NULL THEN '*' ELSE NULL END AS Qc,
                'Passed' AS PassPO,
                a.Note AS Remark, a.Comment, a.Fac,
                a.RecoredDate AS DateInHouse,
                CASE
                    WHEN ISNULL(ins.InsptReslt, '') = 'P' THEN 'Passed'
                    WHEN ISNULL(ins.InsptReslt, '') = 'F' THEN 'Failed'
                    ELSE ''
                END AS InsptRoll,
                'Passed' AS LabStt,
                CASE
                    WHEN ? IN ('F1','F4') AND ins.RollNameID IS NULL THEN 24
                    WHEN ? IN ('F2','F3') AND (prod.productname LIKE '%KNIT%' OR prod.productname LIKE '%ELASTANE%') AND ins.RollNameID IS NULL THEN 24
                    ELSE 0
                END AS HourStandard,
                prod.productname,
                a.RollLocation,
                a.RecNo,
                ISNULL(DATEDIFF(HOUR, relx.RecoredDate, GETDATE()), 0) AS HourRelax,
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
                SELECT TOP 1 productname
                FROM dbo.InlineERPReleasedProducts WITH (NOLOCK)
                WHERE
                    CASE WHEN ? IN ('F2','F3') THEN LEFT(b.RollItem, 8) ELSE b.RollItem END =
                    CASE WHEN ? IN ('F2','F3') THEN LEFT(itemnumber, 8) ELSE itemnumber END
            ) prod
            OUTER APPLY (
                SELECT TOP 1 RecoredDate, RollNameID
                FROM dbo.InlineFBRollRelx WITH (NOLOCK)
                WHERE RollNameID = a.RollNameID AND Comment IS NULL
                ORDER BY RecoredDate DESC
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

                     // Business Logic validation (from legacy C# WinForm):
                     String sunriseOut = rs.getString("SunriseOut");
                     String passPO = rs.getString("PassPO");
                     String labStt = rs.getString("LabStt");
                     int hourRelax = rs.getInt("HourRelax");
                     int hourStandard = rs.getInt("HourStandard");

                     if (!"Out".equalsIgnoreCase(sunriseOut)) {
                         if (!bypassSunrise) throw new IllegalArgumentException("Cu\u1ed9n v\u1ea3i ch\u01b0a xu\u1ea5t kh\u1ecfi Sunrise (Tr\u1ea1ng th\u00e1i: " + sunriseOut + ").");
                     }
                     if (!"Passed".equalsIgnoreCase(passPO)) {
                         if (!bypassQC) throw new IllegalArgumentException("Cu\u1ed9n v\u1ea3i ch\u01b0a Pass QC (Status: " + passPO + ").");
                     }
                     if (!"Passed".equalsIgnoreCase(labStt)) {
                         if (!bypassLab) throw new IllegalArgumentException("Cu\u1ed9n v\u1ea3i ch\u01b0a Pass Lab (Status: " + labStt + ").");
                     }
                     if (hourStandard > 0 && hourRelax < hourStandard) {
                         if (!bypassRelax) throw new IllegalArgumentException("Cu\u1ed9n v\u1ea3i ch\u01b0a \u0111\u1ee7 th\u1eddi gian Relax (" + hourRelax + "h / " + hourStandard + "h ti\u00eau chu\u1ea9n).");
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
        // Query from user request for getting factory lists based on cpdtlsdays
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
        } catch (SQLException e) {
            throw new RuntimeException("Lỗi lấy danh sách xưởng: " + e.getMessage(), e);
        }
        return factories;
    }

    /**
     * Get all shelf locations for a given factory
     */
    public List<Map<String, Object>> getShelfLocations(String facCode) {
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
    public List<Map<String, Object>> getInventory(String factory, String invoiceNo, String orderNumber,
                                                    String rollItem, String color, String batchNo, String rollNo) {
        StringBuilder whereBase = new StringBuilder(" WHERE a.OK = 0 AND a.Remark IS NULL ");
        List<Object> params = new ArrayList<>();

        if (factory != null && !factory.trim().isEmpty()) {
            whereBase.append(" AND a.Fac = ? ");
            params.add(factory.trim());
        }
        if (invoiceNo != null && !invoiceNo.trim().isEmpty()) {
            whereBase.append(" AND b.InvoiceNo LIKE ? ");
            params.add("%" + invoiceNo.trim() + "%");
        }
        if (orderNumber != null && !orderNumber.trim().isEmpty()) {
            whereBase.append(" AND b.OrderNumber LIKE ? ");
            params.add("%" + orderNumber.trim() + "%");
        }
        if (rollItem != null && !rollItem.trim().isEmpty()) {
            whereBase.append(" AND b.RollItem LIKE ? ");
            params.add("%" + rollItem.trim() + "%");
        }
        if (color != null && !color.trim().isEmpty()) {
            whereBase.append(" AND b.Color LIKE ? ");
            params.add("%" + color.trim() + "%");
        }
        if (batchNo != null && !batchNo.trim().isEmpty()) {
            whereBase.append(" AND b.BatchNo LIKE ? ");
            params.add("%" + batchNo.trim() + "%");
        }
        if (rollNo != null && !rollNo.trim().isEmpty()) {
            whereBase.append(" AND b.RollNo LIKE ? ");
            params.add("%" + rollNo.trim() + "%");
        }

        String sql = String.format("""
            ;WITH CTE_Base AS (
                SELECT
                    b.OrderNumber, b.SupCode, b.InvoiceNo, b.QrCode, b.RollItem, b.Color,
                    b.BatchNo, b.RollNo, CAST(b.ShipLength AS FLOAT) AS ShipLength,
                    CAST(a.FoC_ExYrds AS FLOAT) AS Balance, b.Qc, a.RollLocation,
                    b.ColorCode, CAST(b.NW AS FLOAT) AS NW, CAST(b.GW AS FLOAT) AS GW,
                    ROUND(CAST(b.Width AS FLOAT), 2) AS Width, b.Invoice2, b.Location AS WHLocation,
                    CASE
                        WHEN a.Pass = 'P' THEN 'Passed'
                        WHEN a.Pass = 'F' THEN 'Failed'
                        ELSE 'InProcess'
                    END AS Pass,
                    a.Note, a.Comment, a.Fac, a.RecoredDate AS DateInHouse,
                    a.RecNo, b.BarCode, b.Remark2
                FROM
                    DtradeProduction.dbo.InlineFBRollDataDtl a WITH (NOLOCK)
                INNER JOIN
                    DtradeProduction.dbo.InlineFBWHPkList b WITH (NOLOCK) ON a.RollNameID = b.QrCode
                %s
            ),
            CTE_Inspt AS (
                SELECT
                    a.RollNameID,
                    CASE
                        WHEN ISNULL(a.InsptReslt, '') = 'P' THEN 'Passed'
                        WHEN ISNULL(a.InsptReslt, '') = 'F' THEN 'Failed'
                        ELSE ''
                    END AS Status
                FROM
                    DtradeProduction.dbo.InlineFBRollInspt a WITH (NOLOCK)
                WHERE
                    a.RollNameID IN (SELECT QrCode FROM CTE_Base)
            ),
            CTE_Merged AS (
                SELECT
                    a.*, b.Status AS InsptRoll
                FROM CTE_Base a
                LEFT JOIN CTE_Inspt b ON a.QrCode = b.RollNameID
            ),
            CTE_LocHis AS (
                SELECT
                    sub.RollNameID, sub.PalletCode, h.RecNo, h.CreatedBy, h.RecoredDate,
                    ROW_NUMBER() OVER (PARTITION BY sub.RollNameID ORDER BY sub.MaxRecNo DESC) AS rn
                FROM (
                    SELECT b.RollNameID, b.PalletCode, MAX(b.RecNo) AS MaxRecNo
                    FROM CTE_Base a
                    INNER JOIN dbo.InlineFBRollLocHis b WITH (NOLOCK)
                        ON a.QrCode = b.RollNameID AND a.RollLocation = b.PalletCode
                    GROUP BY b.RollNameID, b.PalletCode
                ) sub
                INNER JOIN dbo.InlineFBRollLocHis h WITH (NOLOCK) ON sub.MaxRecNo = h.RecNo
            ),
            CTE_Relax AS (
                SELECT
                    RollNameID,
                    CONVERT(DATE, StrRelxDate) AS Date_Relax,
                    CAST(StrRelxDate AS TIME) AS Time_Relax,
                    CreatedBy,
                    DATEDIFF(HOUR, StrRelxDate, GETDATE()) AS HourRelax
                FROM DtradeProduction.dbo.InlineFBRollRelx
                WHERE RollNameID IN (SELECT QrCode FROM CTE_Base) AND Comment IS NULL
            )
            SELECT DISTINCT
                CAST(a.DateInHouse AS DATE) AS DateInHouse, a.SupCode, a.OrderNumber, a.InvoiceNo,
                a.RollItem, a.ColorCode, a.Color, a.BatchNo, a.RollNo,
                ROUND(CAST(a.ShipLength AS FLOAT), 2) AS ShipLength,
                ROUND(CAST(a.Balance AS FLOAT), 2) AS Balance,
                ROUND(CAST(a.NW AS FLOAT), 2) AS NW,
                ROUND(CAST(a.GW AS FLOAT), 2) AS GW,
                a.Width,
                CASE WHEN ISNULL(b.PalletCode, '') = '' THEN a.RollLocation ELSE b.PalletCode END AS Location,
                b.RecoredDate AS DateModify, b.CreatedBy AS Modify_By, a.Invoice2,
                a.Note AS Remark, a.Fac, a.Qc, a.Pass AS PassPO, a.Comment, a.InsptRoll,
                c.Date_Relax, c.Time_Relax, c.CreatedBy AS RelaxBy, c.HourRelax,
                ISNULL(d.RelaxPeri, 24) AS HourStandard,
                a.Remark2, a.RecNo, a.QrCode, a.BarCode, a.WHLocation AS [WH-Location]
            FROM CTE_Merged a
            LEFT JOIN CTE_LocHis b ON a.QrCode = b.RollNameID AND b.rn = 1
            LEFT JOIN CTE_Relax c ON a.QrCode = c.RollNameID
            LEFT JOIN DtradeProduction.dbo.InlineFBRexTimeMst d ON a.RollItem = d.ItemNo
            ORDER BY a.RecNo DESC
            """, whereBase.toString());

        List<Map<String, Object>> result = new ArrayList<>();

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            for (int i = 0; i < params.size(); i++) {
                stmt.setObject(i + 1, params.get(i));
            }

            logger.info("Fetching fabric inventory: factory={}, invoiceNo={}, order={}, item={}, color={}, batch={}, roll={}",
                    factory, invoiceNo, orderNumber, rollItem, color, batchNo, rollNo);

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

            logger.info("Fabric inventory returned {} rows", result.size());

        } catch (SQLException e) {
            logger.error("Error fetching fabric inventory", e);
            throw new RuntimeException("Failed to fetch fabric inventory: " + e.getMessage(), e);
        }

        return result;
    }

    /**
     * Get aggregated Dashboard Statistics to prevent frontend payload overload.
     */
    public Map<String, Object> getDashboardStats(String factory) {
        // Query to get Total Rolls, Total NW, and Top 5 Colors
        String sqlBase = """
            SELECT 
                COUNT(*) as TotalRolls,
                SUM(CAST(b.NW AS FLOAT)) as TotalNW
            FROM DtradeProduction.dbo.InlineFBRollDataDtl a WITH (NOLOCK)
            INNER JOIN DtradeProduction.dbo.InlineFBWHPkList b WITH (NOLOCK) ON a.RollNameID = b.QrCode
            WHERE (? IS NULL OR a.Fac = ?) AND a.OK = 0 AND a.Remark IS NULL
        """;

        String sqlAging = """
            SELECT 
                SUM(CASE WHEN DATEDIFF(day, ISNULL(a.RecoredDate, GETDATE()), GETDATE()) <= 7 THEN 1 ELSE 0 END) as Under7Days,
                SUM(CASE WHEN DATEDIFF(day, ISNULL(a.RecoredDate, GETDATE()), GETDATE()) > 7 AND DATEDIFF(day, ISNULL(a.RecoredDate, GETDATE()), GETDATE()) <= 30 THEN 1 ELSE 0 END) as Between8And30Days,
                SUM(CASE WHEN DATEDIFF(day, ISNULL(a.RecoredDate, GETDATE()), GETDATE()) > 30 AND DATEDIFF(day, ISNULL(a.RecoredDate, GETDATE()), GETDATE()) <= 90 THEN 1 ELSE 0 END) as Between31And90Days,
                SUM(CASE WHEN DATEDIFF(day, ISNULL(a.RecoredDate, GETDATE()), GETDATE()) > 90 THEN 1 ELSE 0 END) as Over90Days
            FROM DtradeProduction.dbo.InlineFBRollDataDtl a WITH (NOLOCK)
            WHERE (? IS NULL OR a.Fac = ?) AND a.OK = 0 AND a.Remark IS NULL
        """;

        String sqlLocations = """
            SELECT TOP 5 
                ISNULL(NULLIF(a.RollLocation, ''), 'Unassigned') as LocName, 
                COUNT(*) as Cnt
            FROM DtradeProduction.dbo.InlineFBRollDataDtl a WITH (NOLOCK)
            WHERE (? IS NULL OR a.Fac = ?) AND a.OK = 0 AND a.Remark IS NULL
            GROUP BY ISNULL(NULLIF(a.RollLocation, ''), 'Unassigned')
            ORDER BY Cnt DESC
        """;

        String sqlQc = """
            SELECT 
                SUM(CASE WHEN ISNULL(a.Pass, '') = 'P' THEN 1 ELSE 0 END) as PassPO,
                SUM(CASE WHEN ISNULL(a.Pass, '') = 'F' THEN 1 ELSE 0 END) as FailPO,
                SUM(CASE WHEN ISNULL(a.Pass, '') NOT IN ('P', 'F') THEN 1 ELSE 0 END) as InProcess
            FROM DtradeProduction.dbo.InlineFBRollDataDtl a WITH (NOLOCK)
            WHERE (? IS NULL OR a.Fac = ?) AND a.OK = 0 AND a.Remark IS NULL
        """;

        // Relax stats: count rolls with relax hours >= standard vs < standard (or no standard)
        String sqlRelax = """
            WITH CTE_Active AS (
                SELECT a.RollNameID, b.RollItem
                FROM DtradeProduction.dbo.InlineFBRollDataDtl a WITH (NOLOCK)
                INNER JOIN DtradeProduction.dbo.InlineFBWHPkList b WITH (NOLOCK) ON a.RollNameID = b.QrCode
                WHERE (? IS NULL OR a.Fac = ?) AND a.OK = 0 AND a.Remark IS NULL
            ),
            CTE_Relaxed AS (
                SELECT r.RollNameID, DATEDIFF(HOUR, r.StrRelxDate, GETDATE()) as HourRelax
                FROM DtradeProduction.dbo.InlineFBRollRelx r WITH (NOLOCK)
                WHERE r.Comment IS NULL
            )
            SELECT 
                SUM(CASE WHEN ISNULL(c.HourRelax, 0) >= ISNULL(d.RelaxPeri, 24) THEN 1 ELSE 0 END) as RelaxEnough,
                SUM(CASE WHEN ISNULL(c.HourRelax, 0) < ISNULL(d.RelaxPeri, 24) THEN 1 ELSE 0 END) as RelaxNotEnough
            FROM CTE_Active a
            LEFT JOIN CTE_Relaxed c ON a.RollNameID = c.RollNameID
            LEFT JOIN DtradeProduction.dbo.InlineFBRexTimeMst d WITH (NOLOCK) ON a.RollItem = d.ItemNo
        """;

        Map<String, Object> stats = new HashMap<>();
        
        try (Connection conn = dataSource.getConnection()) {
            
            // 1. Total and NW
            try (PreparedStatement stmt = conn.prepareStatement(sqlBase)) {
                stmt.setString(1, factory);
                stmt.setString(2, factory);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        stats.put("totalRolls", rs.getInt("TotalRolls"));
                        stats.put("totalNW", rs.getDouble("TotalNW"));
                    }
                }
            }

            // 2. Inventory Aging
            try (PreparedStatement stmt = conn.prepareStatement(sqlAging)) {
                stmt.setString(1, factory);
                stmt.setString(2, factory);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        stats.put("agingUnder7", rs.getInt("Under7Days"));
                        stats.put("aging8to30", rs.getInt("Between8And30Days"));
                        stats.put("aging31to90", rs.getInt("Between31And90Days"));
                        stats.put("agingOver90", rs.getInt("Over90Days"));
                    }
                }
            }

            // 3. Top Locations
            List<Map<String, Object>> locationsData = new ArrayList<>();
            try (PreparedStatement stmt = conn.prepareStatement(sqlLocations)) {
                stmt.setString(1, factory);
                stmt.setString(2, factory);
                try (ResultSet rs = stmt.executeQuery()) {
                    while (rs.next()) {
                        String name = rs.getString("LocName");
                        locationsData.add(Map.of("name", name, "value", rs.getInt("Cnt")));
                    }
                }
            }
            stats.put("locationsData", locationsData);

            // 4. QC Pass/Fail
            try (PreparedStatement stmt = conn.prepareStatement(sqlQc)) {
                stmt.setString(1, factory);
                stmt.setString(2, factory);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        stats.put("qcPass", rs.getInt("PassPO"));
                        stats.put("qcFail", rs.getInt("FailPO"));
                        stats.put("qcInProcess", rs.getInt("InProcess"));
                    }
                }
            }

            // 5. Relax ratio
            try (PreparedStatement stmt = conn.prepareStatement(sqlRelax)) {
                stmt.setString(1, factory);
                stmt.setString(2, factory);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        stats.put("relaxEnough", rs.getInt("RelaxEnough"));
                        stats.put("relaxNotEnough", rs.getInt("RelaxNotEnough"));
                    }
                }
            }

        } catch (SQLException e) {
            logger.error("Error fetching dashboard stats", e);
        }

        return stats;
    }

    /**
     * Get Packing List (InlineFBGet 42 mapping)
     */
    public List<Map<String, Object>> getPackingList(String invoiceNo, String orderNumber, String rollItem,
                                                    String color, String batchNo, String rollNo, String factory) {
        StringBuilder sql = new StringBuilder("""
            SELECT DISTINCT a.*, b.RecoredDate AS DateInHouse, b.Comment
            FROM dbo.InlineFBWHPkList a WITH (NOLOCK)
            LEFT JOIN dbo.InlineFBRollDataDtl b WITH (NOLOCK) 
                ON a.QrCode = b.RollNameID AND b.Fac = ?
            WHERE a.Factory = ?
            """);

        List<String> params = new ArrayList<>();
        params.add(factory != null ? factory : "");
        params.add(factory != null ? factory : "");

        appendMultiFilter(sql, params, "a.InvoiceNo", invoiceNo);
        appendMultiFilter(sql, params, "a.OrderNumber", orderNumber);
        appendMultiFilter(sql, params, "a.RollItem", rollItem);
        appendMultiFilter(sql, params, "a.Color", color);
        appendMultiFilter(sql, params, "a.BatchNo", batchNo);
        appendMultiFilter(sql, params, "a.RollNo", rollNo);

        sql.append(" ORDER BY a.RecNo");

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
            sql.append("LOWER(").append(column).append(") LIKE LOWER(?)");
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
        String sql = """
            SELECT 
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

        query.append(" ORDER BY a.RecNo");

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

    public Map<String, Object> markQrCodesAsPrinted(List<Integer> recNos, Map<Integer, Float> overrides, String username) {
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
                        
                        if (curBalance <= 0 && !overrides.containsKey(rNo)) {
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
            
            // Return conflict to front-end to ask for overrides
            if (!conflictItems.isEmpty()) {
                return Map.of("status", "CONFLICT", "items", conflictItems);
            }
            
            conn.setAutoCommit(false);
            try {
                // 2. Insert Brand New RollData
                String insertDtlSql = """
                    INSERT INTO dbo.InlineFBRollDataDtl
                    (
                        FBPONo, FBItemNo, ColorCode, OriBatchNo, OriRollNo, OriLenght,
                        OriWidth, OriWeight, FoC_ExYrds, RollNameID, FBGrssW, UnloadDate,
                        CreatedBy, QC, Fac, OK, printstt, RollLocation
                    )
                    SELECT 
                        OrderNumber, RollItem, Color, BatchNo, RollNo, ShipLength,
                        Width, NW, ShipLength, QrCode, GW, GETDATE(), ?, Qc, ?, 0, 1, Location
                    FROM dbo.InlineFBWHPkList p WITH (NOLOCK)
                    WHERE p.RecNo IN (%s)
                      AND NOT EXISTS (
                          SELECT 1 FROM dbo.InlineFBRollDataDtl d WITH (NOLOCK) 
                          WHERE d.RollNameID = p.QrCode
                      )
                    """.formatted(placeholders);
                
                int insertedCount = 0;
                try (PreparedStatement insStmt = conn.prepareStatement(insertDtlSql)) {
                    insStmt.setString(1, username);
                    insStmt.setString(2, "A1A");
                    for (int i = 0; i < recNos.size(); i++) insStmt.setInt(i + 3, recNos.get(i));
                    insertedCount = insStmt.executeUpdate();
                }

                // 3. Update / Reactivate Soft-Deleted RollData
                if (!overlapRecNos.isEmpty()) {
                    StringBuilder caseSb = new StringBuilder();
                    for (Integer rNo : overlapRecNos) {
                        if (overrides.containsKey(rNo)) {
                            caseSb.append(" WHEN p.RecNo = ").append(rNo).append(" THEN ").append(overrides.get(rNo));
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
                
                return Map.of("status", "SUCCESS", "message", "Đã đánh dấu in thành công " + recNos.size() + " mã QR!");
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

        // Assign QrCode to each record
        for (Map<String, String> row : records) {
            String qr = row.getOrDefault("QrCode", "");
            if (qr == null || qr.trim().isEmpty() || "0".equals(qr.trim())) {
                maxSeq++;
                row.put("QrCode", prefix + String.format("%06d", maxSeq));
            }
        }

        StringBuilder xmlBuilder = new StringBuilder();
        xmlBuilder.append("<root>\n");
        
        String[] tags = {
            "OrderNumber", "SupCode", "InvoiceNo", "InvoiceDate", "RollItem",
            "Color", "BatchNo", "RollNo", "ShipLength", "NW", "GW", "Factory",
            "Width", "ColorCode", "Customer", "Note", "Code", "QrCode", "Location"
        };
        
        for (Map<String, String> row : records) {
            xmlBuilder.append("  <row>\n");
            for (String tag : tags) {
                String val = row.getOrDefault(tag, "");
                if (val == null) val = "";

                // Normalize InvoiceDate to yyyy-MM-dd
                if ("InvoiceDate".equals(tag) && !val.isEmpty()) {
                    val = normalizeDateStr(val);
                }

                // escape xml entities
                val = val.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                         .replace("\"", "&quot;").replace("'", "&apos;");
                xmlBuilder.append("    <").append(tag).append(">").append(val).append("</").append(tag).append(">\n");
            }
            xmlBuilder.append("  </row>\n");
        }
        xmlBuilder.append("</root>");
        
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
        String sql = "SELECT a.*, b.RollLocation AS Location " +
                "FROM (" +
                "  SELECT a.OrderNumber, a.SupCode, a.InvoiceNo, a.RollItem, a.Color, a.BatchNo, a.RollNo, a.ShipLength, " +
                "         a.Qc, CONVERT(DATE, a.StrRelxDate) AS DateRelax, CAST(a.StrRelxDate AS TIME) AS TimeRelax, " +
                "         a.CreatedBy, a.Factory, DATEDIFF(HOUR, a.StrRelxDate, GETDATE()) AS HourRelax, a.TimeStandard, " +
                "         a.QrCode, a.RecNo, a.BarCode " +
                "  FROM (" +
                "      SELECT DISTINCT b.OrderNumber, b.SupCode, b.InvoiceNo, b.RollItem, b.ColorCode, b.Color, " +
                "             b.BatchNo, b.RollNo, b.ShipLength, b.Qc, a.StrRelxDate, a.CreatedBy, b.Factory, " +
                "             ISNULL(c.RelaxPeri, 24) AS TimeStandard, b.QrCode, a.RecNo, b.BarCode " +
                "      FROM (" +
                "          SELECT RollNameID, StrRelxDate, CreatedBy, Fac, RecNo " +
                "          FROM DtradeProduction.dbo.InlineFBRollRelx WITH (NOLOCK) " +
                "          WHERE Fac = ? " +
                "          AND (? = '' OR CAST(StrRelxDate AS DATE) >= CAST(? AS DATE)) " +
                "          AND (? = '' OR CAST(StrRelxDate AS DATE) <= CAST(? AS DATE)) " +
                "          AND Comment IS NULL " +
                "      ) a " +
                "      INNER JOIN DtradeProduction.dbo.InlineFBWHPkList b WITH (NOLOCK) ON a.RollNameID = b.QrCode " +
                "      LEFT JOIN DtradeProduction.dbo.InlineFBRexTimeMst c WITH (NOLOCK) ON SUBSTRING(b.RollItem,1,LEN(c.ItemNo)) = c.ItemNo " +
                "  ) a " +
                "  LEFT JOIN DtradeProduction.dbo.InlineFBRollOutput b WITH (NOLOCK) ON a.QrCode = b.rollnameid " +
                "  GROUP BY a.OrderNumber, a.SupCode, a.InvoiceNo, a.RollItem, a.Color, a.BatchNo, a.RollNo, a.ShipLength, " +
                "           a.Qc, a.StrRelxDate, a.CreatedBy, a.Factory, a.TimeStandard, a.QrCode, b.rollnameid, a.RecNo, a.BarCode " +
                ") a " +
                "LEFT JOIN DtradeProduction.dbo.InlineFBRollDataDtl b ON a.QrCode = b.RollNameID " +
                "ORDER BY DateRelax DESC, TimeRelax DESC";

        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            
            stmt.setString(1, factory);
            stmt.setString(2, fromDate);
            stmt.setString(3, fromDate);
            stmt.setString(4, toDate);
            stmt.setString(5, toDate);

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
    public List<Map<String, Object>> getIssueReport(String factory, String fromDate, String toDate) {
        String sql = """
                WITH CTE_Temp1 AS (
                    SELECT 
                        b.RecoredDate AS DateInHouse, a.JobNo, a.OrderNumber, a.SupCode, a.InvoiceNo, a.RollItem, 
                        a.ColorCode, a.Color, a.BatchNo, a.RollNo, ROUND(CAST(a.ShipLength AS FLOAT), 2) AS ShipLength,
                        ROUND(CAST(b.FoC_ExYrds AS FLOAT), 2) AS Balance, ROUND(CAST(a.QtyOut AS FLOAT), 2) AS QtyOut,
                        a.NW, a.GW, CONVERT(DATE, a.dateout) AS DateIssue, CAST(a.dateout AS TIME) AS TimeIssue,
                        a.Factory, a.CreatedBy, a.QrCode, CONVERT(DATE, c.StrRelxDate) AS DateRelax,
                        CAST(c.StrRelxDate AS TIME) AS TimeRelax, c.CreatedBy AS RelaxBy, a.Invoice2, a.RecNo,
                        b.RollLocation, a.Note, a.BarCode, a.Width
                    FROM 
                        (
                            SELECT 
                                job AS JobNo, b.OrderNumber, b.SupCode, b.InvoiceNo, b.RollItem, b.ColorCode, 
                                b.Color, b.BatchNo, b.RollNo, ROUND(CAST(b.ShipLength AS FLOAT), 2) AS ShipLength, 
                                ROUND(CAST(a.yrds AS FLOAT), 2) AS QtyOut, ROUND(CAST(b.NW AS FLOAT), 2) AS NW, 
                                ROUND(CAST(b.GW AS FLOAT), 2) AS GW, a.dateout, a.fac AS Factory, a.createdby AS CreatedBy, 
                                b.QrCode, a.recno AS RecNo, b.Invoice2, a.remark AS Note, b.BarCode, b.Width
                            FROM DtradeProduction.dbo.InlineFBRollOutput a WITH (NOLOCK)
                            INNER JOIN DtradeProduction.dbo.InlineFBWHPkList b WITH (NOLOCK) ON a.rollnameid = b.QrCode
                            WHERE a.fac = ? 
                                AND (? = '' OR CONVERT(VARCHAR(8), a.dateout, 112) >= ?)
                                AND (? = '' OR CONVERT(VARCHAR(8), a.dateout, 112) <= ?)
                                AND a.remark IS NULL
                        ) a
                    LEFT JOIN DtradeProduction.dbo.InlineFBRollDataDtl b WITH (NOLOCK) ON a.QrCode = b.RollNameID AND b.Remark IS NULL AND b.Fac = ?
                    LEFT JOIN DtradeProduction.dbo.InlineFBRollRelx c WITH (NOLOCK) ON a.QrCode = c.RollNameID AND c.Comment IS NULL
                ),
                CTE_Temp2 AS (
                    SELECT 
                        RollNameID, PalletCode,
                        ROW_NUMBER() OVER (PARTITION BY RollNameID ORDER BY RollNameID) AS row_num
                    FROM (
                        SELECT DISTINCT b.RollNameID, b.PalletCode, MAX(b.RecNo) AS RecNo, b.CreatedBy, b.RecoredDate
                        FROM CTE_Temp1 a
                        INNER JOIN DtradeProduction.dbo.InlineFBRollLocHis b WITH (NOLOCK) ON a.QrCode = b.RollNameID AND a.RollLocation = b.PalletCode
                        GROUP BY b.RollNameID, b.PalletCode, b.CreatedBy, b.RecoredDate
                    ) sub
                )
                SELECT DISTINCT 
                    a.DateInHouse, a.JobNo, a.SupCode, a.OrderNumber, a.InvoiceNo, a.RollItem, 
                    a.ColorCode, a.Color, a.BatchNo, a.RollNo, a.ShipLength, a.Balance, a.QtyOut, a.NW, a.GW, a.Width,
                    b.PalletCode AS Location, a.DateIssue, a.TimeIssue, a.CreatedBy, a.Invoice2, a.Factory, 
                    a.DateRelax, a.TimeRelax, a.RelaxBy, a.RecNo, a.Note, a.QrCode, a.BarCode
                FROM CTE_Temp1 a
                LEFT JOIN CTE_Temp2 b ON a.QrCode = b.RollNameID AND b.row_num = 1
                ORDER BY a.DateIssue DESC
                """;

        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            
            stmt.setString(1, factory);
            stmt.setString(2, fromDate);
            stmt.setString(3, fromDate);
            stmt.setString(4, toDate);
            stmt.setString(5, toDate);
            stmt.setString(6, factory);

            logger.info("Fetching issue report for factory={}, fromDate={}, toDate={}", factory, fromDate, toDate);
            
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
            logger.error("Error fetching issue report", e);
            throw new RuntimeException("Failed to fetch issue report: " + e.getMessage(), e);
        }
        return result;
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
            SELECT PalletCode, RecoredDate, CreatedBy, Fac
            FROM dbo.InlineFBRollLocHis WITH (NOLOCK)
            WHERE RollNameID = ?
            ORDER BY RecNo DESC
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
            
            String updateSql = """
                UPDATE a 
                SET RollLocation = ? 
                FROM DtradeProduction.dbo.InlineFBRollDataDtl a
                JOIN %s b ON a.RollNameID = b.QrCode
                """.formatted(tempTable);
                
            try (PreparedStatement pst = conn.prepareStatement(updateSql)) {
                pst.setString(1, newLocation);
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
        String sql = """
            SELECT nm.ShNm, levl.ShLevl, seq.ShSeq
            FROM DtradeProduction.dbo.InlineWHLocSh1Nm nm
            JOIN DtradeProduction.dbo.InlineWHFacMgnt fac ON nm.FacId = fac.FacId AND nm.SectionId = fac.SectionId
            JOIN DtradeProduction.dbo.InlineWHComMgnt com ON fac.FacId = com.FacId
            JOIN DtradeProduction.dbo.InlineWHLocSh2Levl levl ON nm.ShId = levl.ShId
            JOIN DtradeProduction.dbo.InlineWHLocSh3Seq seq ON levl.ShLevlId = seq.ShLevelId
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
        // 1. Fetch info
        String infoSql = """
            SELECT TOP 1 RollItem, Color, BatchNo, ShipLength, SupCode, InvoiceNo, QrCode
            FROM DtradeProduction.dbo.InlineFBRollDataDtl WITH (NOLOCK)
            WHERE QrCode = ? AND Remark IS NULL
        """;
        Map<String, Object> rollInfo = new HashMap<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement pstInfo = conn.prepareStatement(infoSql)) {
            pstInfo.setString(1, qrCode);
            try (ResultSet rs = pstInfo.executeQuery()) {
                if (!rs.next()) {
                    // Try InlineFBWHPkList
                    String infoSql2 = """
                        SELECT TOP 1 RollItem, ColorCode AS Color, BatchNo, ShipLength, SupCode, InvoiceNo, QrCode
                        FROM DtradeProduction.dbo.InlineFBWHPkList WITH (NOLOCK)
                        WHERE QrCode = ? AND Remark IS NULL
                    """;
                    try (PreparedStatement pstInfo2 = conn.prepareStatement(infoSql2)) {
                        pstInfo2.setString(1, qrCode);
                        try (ResultSet rs2 = pstInfo2.executeQuery()) {
                            if (!rs2.next()) {
                                throw new IllegalArgumentException("Kh\u00f4ng t\u00ecm th\u1ea5y cu\u1ed9n v\u1ea3i: " + qrCode);
                            }
                            ResultSetMetaData meta = rs2.getMetaData();
                            for (int i = 1; i <= meta.getColumnCount(); i++) {
                                rollInfo.put(meta.getColumnLabel(i), rs2.getObject(i));
                            }
                        }
                    }
                } else {
                    ResultSetMetaData meta = rs.getMetaData();
                    for (int i = 1; i <= meta.getColumnCount(); i++) {
                        rollInfo.put(meta.getColumnLabel(i), rs.getObject(i));
                    }
                }
            }

            // 2. Check if already relaxing
            String checkRelx = "SELECT StrRelxDate FROM DtradeProduction.dbo.InlineFBRollRelx WITH (NOLOCK) WHERE RollNameID = ? AND Comment IS NULL";
            try (PreparedStatement pstCheck = conn.prepareStatement(checkRelx)) {
                pstCheck.setString(1, qrCode);
                try (ResultSet rs = pstCheck.executeQuery()) {
                    if (rs.next()) {
                        throw new IllegalArgumentException("Cu\u1ed9n v\u1ea3i n\u00e0y \u0111\u00e3 \u0111\u01b0\u1ee3c qu\u00e9t x\u1ea3 v\u1ea3i l\u00fac: " + rs.getString("StrRelxDate"));
                    }
                }
            }

            // 3. Insert Relax record
            String insertRelx = "INSERT INTO DtradeProduction.dbo.InlineFBRollRelx (RollNameID, StrRelxDate, FnsRelxDate, CreatedBy, CreatedDate, Fac) VALUES (?, GETDATE(), GETDATE(), ?, GETDATE(), ?)";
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
        String qrCode = null;
        double oldQty = -1;

        // 1. Fetch current QtyOut and QrCode
        String getOutputSql = "SELECT yrds, rollnameid FROM DtradeProduction.dbo.InlineFBRollOutput WITH (NOLOCK) WHERE recno = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(getOutputSql)) {
            stmt.setInt(1, recNo);
            try (java.sql.ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    oldQty = rs.getDouble("yrds");
                    qrCode = rs.getString("rollnameid");
                } else {
                    return false; // Record not found
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching InlineFBRollOutput for recNo " + recNo, e);
            throw new RuntimeException("Failed to fetch current Output: " + e.getMessage(), e);
        }

        // 1.5 Validate business logic: new QTYOUT must be strictly less than oldQty
        if (newQty >= oldQty) {
            throw new RuntimeException("Chỉ được phép điều chỉnh giảm số lượng phát (Số lượng mới phải nhỏ hơn " + oldQty + ")");
        }

        // 2. We have the qrCode, fetch balance from Dtl table
        double focExYrds = -1;
        if (qrCode != null && !qrCode.isEmpty()) {
            String getDtlSql = "SELECT FoC_ExYrds, OK FROM DtradeProduction.dbo.InlineFBRollDataDtl WITH (NOLOCK) WHERE QrCode = ?";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement stmt = conn.prepareStatement(getDtlSql)) {
                stmt.setString(1, qrCode);
                try (java.sql.ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        focExYrds = rs.getDouble("FoC_ExYrds");
                    }
                }
            } catch (SQLException e) {
                logger.error("Error fetching Dtl table for QrCode " + qrCode, e);
            }
        }

        // 3. Logic calculation & Transaction
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                if (focExYrds != -1) {
                    double diff = oldQty - newQty; 
                    double newBalance = focExYrds + diff;
                    
                    if (newQty == 0) { // Cancel Issue -> Soft Delete
                        String comment = username + "-" + (factory == null ? "" : factory) + "-" + new java.text.SimpleDateFormat("yyyyMMdd HH:mm").format(new java.util.Date());
                        try (PreparedStatement delStmt = conn.prepareStatement("UPDATE DtradeProduction.dbo.InlineFBRollOutput SET remark = 'del', comment = ? WHERE recno = ?")) {
                            delStmt.setString(1, comment);
                            delStmt.setInt(2, recNo);
                            delStmt.executeUpdate();
                        }
                        try (PreparedStatement updDtl = conn.prepareStatement("UPDATE DtradeProduction.dbo.InlineFBRollDataDtl SET FoC_ExYrds = ?, OK = '0' WHERE QrCode = ?")) {
                            updDtl.setDouble(1, newBalance);
                            updDtl.setString(2, qrCode);
                            updDtl.executeUpdate();
                        }
                        insertAuditLog(conn, username, "Delete Issue Qty", qrCode, String.valueOf(oldQty), "0", "Hủy lượng phát lẻ (Soft Delete) - Cập nhật lại Balance");
                    } else if (newBalance <= 0) { // If roll is fully exhausted -> Soft Delete Output
                        String comment = username + "-" + (factory == null ? "" : factory) + "-" + new java.text.SimpleDateFormat("yyyyMMdd HH:mm").format(new java.util.Date());
                        try (PreparedStatement delStmt = conn.prepareStatement("UPDATE DtradeProduction.dbo.InlineFBRollOutput SET yrds = ?, remark = 'del', comment = ? WHERE recno = ?")) {
                            delStmt.setDouble(1, newQty);
                            delStmt.setString(2, comment);
                            delStmt.setInt(3, recNo);
                            delStmt.executeUpdate();
                        }
                        // 2. Set Balance=0, OK='1' (1 = Hết balance)
                        try (PreparedStatement updDtl = conn.prepareStatement("UPDATE DtradeProduction.dbo.InlineFBRollDataDtl SET FoC_ExYrds = 0, OK = '1' WHERE QrCode = ?")) {
                            updDtl.setString(1, qrCode);
                            updDtl.executeUpdate();
                        }
                        insertAuditLog(conn, username, "Fully Issue Roll", qrCode, String.valueOf(oldQty), String.valueOf(newQty), "Phát hết cuộn (Soft Delete Output) - Khép nhãn OK=1");
                    } else { // Partial update
                        // 1. Update Output
                        try (PreparedStatement updStmt = conn.prepareStatement("UPDATE DtradeProduction.dbo.InlineFBRollOutput SET yrds = ? WHERE recno = ?")) {
                            updStmt.setDouble(1, newQty);
                            updStmt.setInt(2, recNo);
                            updStmt.executeUpdate();
                        }
                        // 2. Update Balance, OK='0' (0 = Còn balance)
                        try (PreparedStatement updDtl = conn.prepareStatement("UPDATE DtradeProduction.dbo.InlineFBRollDataDtl SET FoC_ExYrds = ?, OK = '0' WHERE QrCode = ?")) {
                            updDtl.setDouble(1, newBalance);
                            updDtl.setString(2, qrCode);
                            updDtl.executeUpdate();
                        }
                        insertAuditLog(conn, username, "Update Issue Qty", qrCode, String.valueOf(oldQty), String.valueOf(newQty), "Sửa lượng phát lẻ - Thay đổi Balance còn lại " + newBalance);
                    }
                } else {
                    // Fallback to pure Output update if Dtl not found
                    if (newQty == 0) {
                        String comment = username + "-" + (factory == null ? "" : factory) + "-" + new java.text.SimpleDateFormat("yyyyMMdd HH:mm").format(new java.util.Date());
                        try (PreparedStatement updStmt = conn.prepareStatement("UPDATE DtradeProduction.dbo.InlineFBRollOutput SET remark = 'del', comment = ? WHERE recno = ?")) {
                            updStmt.setString(1, comment);
                            updStmt.setInt(2, recNo);
                            updStmt.executeUpdate();
                        }
                        insertAuditLog(conn, username, "Delete Issue Qty", String.valueOf(recNo), String.valueOf(oldQty), "0", "Soft delete Output row (No DTL found)");
                    } else {
                        try (PreparedStatement updStmt = conn.prepareStatement("UPDATE DtradeProduction.dbo.InlineFBRollOutput SET yrds = ? WHERE recno = ?")) {
                            updStmt.setDouble(1, newQty);
                            updStmt.setInt(2, recNo);
                            updStmt.executeUpdate();
                        }
                        insertAuditLog(conn, username, "Update Issue Qty", String.valueOf(recNo), String.valueOf(oldQty), String.valueOf(newQty), "Update Output qty only (No DTL found)");
                    }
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
    public List<Map<String, Object>> batchIssue(List<Map<String, Object>> rolls, String username, String factory, boolean isRecut, String issueType, String targetFactory) {
        if ("ChangeFac".equalsIgnoreCase(issueType)) {
            return processChangeFac(rolls, username, targetFactory);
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
                           "(job, rollnameid, yrds, dateout, fac, invoice, po, item, color, createdby) " +
                           "VALUES (UPPER(?), ?, ?, GETDATE(), ?, ?, ?, ?, ?, ?)";
                           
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

    private List<Map<String, Object>> processChangeFac(List<Map<String, Object>> rolls, String username, String targetFactory) {
        long startTime = System.currentTimeMillis();
        List<Map<String, Object>> generatedQrs = new ArrayList<>();
        
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("HHmmss");

            for (Map<String, Object> roll : rolls) {
                String oldQr = roll.get("QrCode") == null ? "" : roll.get("QrCode").toString();
                double transferYard = Double.parseDouble(roll.get("Yard").toString());
                double originalBalance = Double.parseDouble(roll.get("OriginalYard").toString()); 

                // Is complete transfer?
                if (Math.abs(transferYard - originalBalance) < 0.001) {
                    try (PreparedStatement updFac = conn.prepareStatement("UPDATE DtradeProduction.dbo.InlineFBRollDataDtl SET Fac = UPPER(?) WHERE RollNameID = ? AND Remark IS NULL")) {
                        updFac.setString(1, targetFactory);
                        updFac.setString(2, oldQr);
                        updFac.executeUpdate();
                    }
                    try (PreparedStatement updPkFac = conn.prepareStatement("UPDATE DtradeProduction.dbo.InlineFBWHPkList SET Fac = UPPER(?) WHERE QrCode = ?")) {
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
                            } else if (colName.equalsIgnoreCase("Fac")) {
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
                                } else if (colName.equalsIgnoreCase("Fac")) {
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
                        "(job, rollnameid, yrds, dateout, fac, invoice, po, item, color, createdby) " +
                        "VALUES (UPPER(?), ?, ?, GETDATE(), UPPER(?), ?, ?, ?, ?, ?)")) {
                    outStmt.setString(1, targetFactory); // job here acts as destination factory code
                    outStmt.setString(2, oldQr);
                    outStmt.setDouble(3, transferYard);
                    outStmt.setString(4, targetFactory); 
                    outStmt.setString(5, roll.get("InvoiceNo") == null ? "" : roll.get("InvoiceNo").toString());
                    outStmt.setString(6, roll.get("OrderNumber") == null ? "" : roll.get("OrderNumber").toString());
                    outStmt.setString(7, roll.get("RollItem") == null ? roll.get("ItemNo") != null ? roll.get("ItemNo").toString() : "" : roll.get("RollItem").toString());
                    outStmt.setString(8, roll.get("Color") == null ? "" : roll.get("Color").toString());
                    outStmt.setString(9, username);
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

        // Hardcoded response for now
        String result = "Pass";

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("result", result);
        if (hasItem) response.put("itemNumber", itemNumber.trim());
        if (hasColor) response.put("color", color.trim());
        if (hasBatch) response.put("batchNumber", batchNumber.trim());

        return response;
    }
}





