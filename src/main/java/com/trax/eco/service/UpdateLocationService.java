package com.trax.eco.service;

import com.trax.eco.payload.ScanCartonResponse;
import com.trax.eco.payload.UpdateLocationBatchRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.*;
import java.util.*;

@Service
public class UpdateLocationService {
    private static final Logger logger = LoggerFactory.getLogger(UpdateLocationService.class);

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private NamedParameterJdbcTemplate namedParameterJdbcTemplate;

    public Map<String, Object> getShelfHierarchy(String factoryCode, String poNo) {
        String sqlCells = "Declare @FacId int set @FacId = (select top 1 FacId from InlineWHComMgnt where FacCode = ?) \n" +
                     "select a.ShNm,b.ShLevl,c.ShSeq,c.DmW,c.DmH,c.MgnL,c.MgnT,c.ShSeqId from \n" +
                     "(select* from InlineWHLocSh1Nm where SectionId= '3' and FacId = @FacId) a \n" +
                     "left join InlineWHLocSh2Levl b on a.ShId = b.ShId \n" +
                     "left join InlineWHLocSh3Seq c on b.ShLevlId = c.ShLevelId";
                     
        List<Map<String, Object>> mapCells = jdbcTemplate.queryForList(sqlCells, factoryCode);
        
        Set<String> zones = new TreeSet<>();
        Set<String> levels = new TreeSet<>();
        Set<String> seqs = new TreeSet<>();
        
        // --- Tích hợp Dữ liệu Đếm Thùng cho Bản Đồ ---
        String sqlCounts = "SELECT LTRIM(RTRIM(CTNLocation)) as CTNLocation, COUNT(*) as cartonCount FROM DtradeProduction.dbo.InlineFGsWHCTNMaster WITH (NOLOCK) " +
                           "WHERE Factory = ? AND ShipStatus IS NULL AND ReScan IS NULL AND CTNLocation IS NOT NULL " +
                           "AND SysCreateDate >= DATEADD(year, -1, GETDATE()) ";
        List<Map<String, Object>> countList;
        if (poNo != null && !poNo.trim().isEmpty()) {
            sqlCounts += "AND PONo LIKE ? GROUP BY LTRIM(RTRIM(CTNLocation))";
            countList = jdbcTemplate.queryForList(sqlCounts, factoryCode, "%" + poNo.trim() + "%");
        } else {
            sqlCounts += "GROUP BY LTRIM(RTRIM(CTNLocation))";
            countList = jdbcTemplate.queryForList(sqlCounts, factoryCode);
        }
        Map<String, Integer> countsMap = new HashMap<>();
        for (Map<String, Object> c : countList) {
            String loc = (String) c.get("CTNLocation");
            Number cnt = (Number) c.get("cartonCount");
            if (loc != null && cnt != null) {
                countsMap.put(loc.trim().toUpperCase(), cnt.intValue());
            }
        }
        
        for (Map<String, Object> row : mapCells) {
            Object shNm = row.get("ShNm");
            Object shLevl = row.get("ShLevl");
            Object shSeq = row.get("ShSeq");
            
            if (shNm != null) zones.add(shNm.toString().trim());
            if (shLevl != null) levels.add(shLevl.toString().trim());
            if (shSeq != null) seqs.add(shSeq.toString().trim());
            
            if (shNm != null && shLevl != null && shSeq != null) {
                String fullLoc = shNm.toString().trim() + "." + shLevl.toString().trim() + "." + shSeq.toString().trim();
                row.put("cartonCount", countsMap.getOrDefault(fullLoc.toUpperCase(), 0));
            } else {
                row.put("cartonCount", 0);
            }
        }
        
        List<String> sortedSeqs = new ArrayList<>(seqs);
        sortedSeqs.sort((a,b) -> {
            try { return Integer.compare(Integer.parseInt(a), Integer.parseInt(b)); }
            catch(Exception e) { return a.compareTo(b); }
        });
        
        String sqlLabels = "Declare @FacId int set @FacId = (select top 1 FacId from InlineWHComMgnt where FacCode = ?) \n" +
                           "select distinct ShNm, MgnL, MgnT, MTextColor, MTextSize from InlineWHLocSh1Nm where SectionId= '3' and FacId = @FacId";
        List<Map<String, Object>> mapLabels = jdbcTemplate.queryForList(sqlLabels, factoryCode);

        Map<String, Object> result = new HashMap<>();
        result.put("zones", new ArrayList<>(zones));
        result.put("levels", new ArrayList<>(levels));
        result.put("seqs", sortedSeqs);
        result.put("mapCells", mapCells);
        result.put("mapLabels", mapLabels);
        
        return result;
    }

    public List<Map<String, Object>> getCartonsByLocation(String location, String factoryCode) {
        String sql = "SELECT CTNBarCode as barcode, PONo as po, CTNNo as ctnNo, CTNSeriNo as seriNo, CONVERT(varchar, SysCreateDate, 120) as scanDate " +
                     "FROM DtradeProduction.dbo.InlineFGsWHCTNMaster WITH (NOLOCK) " +
                     "WHERE ShipStatus IS NULL AND ReScan IS NULL AND LTRIM(RTRIM(CTNLocation)) = LTRIM(RTRIM(?)) AND Factory = ? " +
                     "AND SysCreateDate >= DATEADD(year, -1, GETDATE()) " +
                     "ORDER BY CTNSeriNo ASC";
        return jdbcTemplate.queryForList(sql, location, factoryCode);
    }

    /**
     * Scan a carton barcode by calling the stored procedure InlineFGsWHScanCTN.
     * Returns 5 result sets matching the Xamarin flow:
     *   [0] carton info, [1] PkList, [2] current locations, [3] insert status, [4] final inspection
     * Falls back to simple SELECT if SP is unavailable.
     */
    public ScanCartonResponse scanCartonForLocation(String barcode, String username, String factory) {
        ScanCartonResponse response = new ScanCartonResponse();
        response.setId(UUID.randomUUID().toString());
        response.setCtnBarCode(barcode);

        try {
            response = jdbcTemplate.execute((Connection con) -> {
                ScanCartonResponse r = new ScanCartonResponse();
                r.setId(UUID.randomUUID().toString());
                r.setCtnBarCode(barcode);

                String rawSql = "SET NOCOUNT ON;\n" +
                        "BEGIN\n" +
                        "    DECLARE @CTNBarCode nvarchar(255) = ?;\n" +
                        "    DECLARE @CreatedBy nvarchar(50) = ?;\n" +
                        "    DECLARE @Fac nvarchar(50) = ?;\n" +
                        "    DECLARE @CTNSeriNo nvarchar(30),@CTNNo nvarchar(10),@PONo nvarchar(30),@PlanRefNo nvarchar(20);\n" +
                        "    SET @CTNSeriNo = substring(@CTNBarCode,11,9);\n" +
                        "\n" +
                        "    -- ====== CHỐNG THẮT CỔ CHAI: Tránh khóa bảng (table lock) bằng lệnh DELETE nếu không cần thiết ======\n" +
                        "    DECLARE @TrashPONo nvarchar(30) = (SELECT TOP 1 PONo FROM DtradeProduction.dbo.InlineFGsWHPkList WITH (NOLOCK) WHERE CTNSeriNo = @CTNSeriNo AND PONo LIKE '4%' AND PONo NOT LIKE '45%');\n" +
                        "    IF @TrashPONo IS NOT NULL\n" +
                        "    BEGIN\n" +
                        "        DELETE FROM DtradeProduction.dbo.InlineFGsWHPkList WHERE PONo = @TrashPONo;\n" +
                        "        DELETE FROM DtradeProduction.dbo.InlineFGsWHCTNMaster WHERE PONo = @TrashPONo;\n" +
                        "    END\n" +
                        "\n" +
                        "    -- ====== Bỏ 1 bảng #temp, Gán lấy giá trị trực tiếp ======\n" +
                        "    SELECT TOP 1 @PONo = PONo, @PlanRefNo = PlanRefNo, @CTNNo = CTNNo\n" +
                        "    FROM DtradeProduction.dbo.InlineFGsWHPkList WITH (NOLOCK)\n" +
                        "    WHERE CTNSeriNo = @CTNSeriNo;\n" +
                        "\n" +
                        "    -- Giữ bảng #PkList vì tái sử dụng group nhiều lần\n" +
                        "    select PlanRefNo,PONo,CTNNo,CTNSeriNo,sum(PackedQty) PackedQty,InsPickCTN\n" +
                        "    into #PkList\n" +
                        "    from DtradeProduction.dbo.InlineFGsWHPkList WITH (NOLOCK)\n" +
                        "    where PlanRefNo = @PlanRefNo and PONo = @PONo\n" +
                        "    group by PlanRefNo,PONo,CTNNo,CTNSeriNo,InsPickCTN;\n" +
                        "\n" +
                        "    -- ====== Bỏ bảng #temp1, Join luôn vào bảng đích ======\n" +
                        "    select b.PONo,b.CTNBarCode,b.CTNNo,b.CTNSeriNo,b.CTNLocation,b.ShipStatus,b.CTNGetInspt,b.RecNo\n" +
                        "    into #PkList_IN\n" +
                        "    from #PkList a\n" +
                        "    inner join DtradeProduction.dbo.InlineFGsWHCTNMaster b WITH (NOLOCK)\n" +
                        "    on a.CTNSeriNo = b.CTNSeriNo\n" +
                        "    where b.PONo = @PONo and b.ShipStatus is null and b.ReScan is null;\n" +
                        "\n" +
                        "    /* Result 0: Carton info */\n" +
                        "    select a.PONo, a.CTNNo, a.CTNSeriNo, sum(a.PackedQty) PackedQty, a.PlanRefNo,\n" +
                        "           (select top 1 CTNLocation from #PkList_IN where CTNBarCode = @CTNBarCode order by RecNo desc) as CTNLocation,\n" +
                        "           coalesce((select top 1 Factory from DtradeProduction.dbo.InlineFGsWHCTNMaster WITH (NOLOCK) where CTNSeriNo = a.CTNSeriNo and ReScan is null order by RecNo desc), @Fac) as Factory\n" +
                        "    from #PkList a\n" +
                        "    where a.CTNSeriNo = @CTNSeriNo\n" +
                        "    group by a.PONo, a.CTNNo, a.CTNSeriNo, a.PlanRefNo;\n" +
                        "\n" +
                        "    /* Result 1: PkList summary ( ====== Đã Bỏ bảng #Planload ====== ) */\n" +
                        "    select a.LogNo, a.PONo, a.OrderQty, a.SchExFactory, a.InvNo, a.CTNQty, b.InCTNQty, CONVERT(decimal(10,2),coalesce(b.InCTNQty,0) *100/ nullif(a.CTNQty,0)) PerClose\n" +
                        "    from DtradeProduction.dbo.InlineFGPlanLoad a WITH (NOLOCK)\n" +
                        "    left join\n" +
                        "    (select PONo,count(CTNSeriNo) InCTNQty\n" +
                        "    from\n" +
                        "    (select a.PONo,b.CTNSeriNo\n" +
                        "    from\n" +
                        "    (select PlanRefNo,PONo,CTNSeriNo,InsPickCTN\n" +
                        "    from #PkList\n" +
                        "    group by PlanRefNo,PONo,CTNSeriNo,InsPickCTN) a\n" +
                        "    left join\n" +
                        "    (select PONo,CTNSeriNo\n" +
                        "    from #PkList_IN) b\n" +
                        "    on a.PONo = b.PONo and a.CTNSeriNo = b.CTNSeriNo) x\n" +
                        "    group by PONo) b\n" +
                        "    on a.PONo = b.PONo\n" +
                        "    where a.LogNo = @PlanRefNo and a.PONo = @PONo and a.Comment2 in ('New', 'Rev');\n" +
                        "\n" +
                        "    /* Result 2: Current Location */\n" +
                        "    select CTNLocation,count(CTNLocation) CTNQty\n" +
                        "    from DtradeProduction.dbo.InlineFGsWHCTNMaster WITH (NOLOCK)\n" +
                        "    where CTNLocation in (select distinct CTNLocation from #PkList_IN) and ShipStatus is null and ReScan is null and CTNLocation is not null\n" +
                        "    group by CTNLocation;\n" +
                        "\n" +
                        "    declare @exists nvarchar(255) = (select top 1 CTNBarCode\n" +
                        "    from #PkList_IN\n" +
                        "    where CTNBarCode = @CTNBarCode and (coalesce(ShipStatus,'') not in ('del','Rv') or ShipStatus = '2Ln') \n" +
                        "    order by RecNo desc);\n" +
                        "\n" +
                        "    /* Result 3: Insert status ( ====== Bỏ Execute SP SQL động, Insert trực tiếp ====== ) */\n" +
                        "    if(@exists is null)\n" +
                        "        begin\n" +
                        "            insert into DtradeProduction.dbo.InlineFGsWHCTNMaster(PONo,CTNBarCode,CTNNo,CTNSeriNo,PackedQty,CreatedBy,SysCreateDate,ShipStatus,Factory) \n" +
                        "            select distinct PONo,@CTNBarCode,CTNNo,CTNSeriNo,PackedQty,@CreatedBy,getdate(),null,@Fac \n" +
                        "            from #PkList where CTNSeriNo = @CTNSeriNo;\n" +
                        "            select 'Insert' Insrt;\n" +
                        "        end\n" +
                        "    else \n" +
                        "        begin\n" +
                        "            select 'NonInsert' Insrt;\n" +
                        "        end\n" +
                        "\n" +
                        "    /* Result 4: Final inspection */\n" +
                        "    declare @pickctn nvarchar(1) = (select top 1 InsPickCTN\n" +
                        "    from #PkList\n" +
                        "    where PONo = @PONo and CTNSeriNo = @CTNSeriNo);\n" +
                        "    select @pickctn as InsPickCTN;\n" +
                        "\n" +
                        "    if(@pickctn is not null)\n" +
                        "        begin\n" +
                        "            update top (1) DtradeProduction.dbo.InlineFGsWHCTNMaster set CTNGetInspt = '*' where CTNBarCode = @CTNBarCode;\n" +
                        "        end\n" +
                        "\n" +
                        "    /* Ignored 6th result ( ====== Bỏ bảng #tbCancel ====== ) */\n" +
                        "    declare @CancelRow int = (select top 1 RecNo from DtradeProduction.dbo.InlineFGsWHCancelOrd WITH (NOLOCK) where LotRefNo = @PlanRefNo);\n" +
                        "    select @CancelRow as RecNo;\n" +
                        "\n" +
                        "    if(@CancelRow is not null)\n" +
                        "        begin\n" +
                        "            update DtradeProduction.dbo.InlineFGsWHCTNMaster set ShipStatus = '1' where CTNBarCode = @CTNBarCode;\n" +
                        "        end\n" +
                        "\n" +
                        "    /* ====== Bỏ bảng #TempHisFinal ======\n" +
                        "       Bảng này chiếm cực nhiều tài nguyên và lock db, chuyển sang query lấy giá trị ngay lập tức */\n" +
                        "    declare @HisRecNo int, @StrCTNList nvarchar(max);\n" +
                        "    select top 1 @HisRecNo = RecNo, @StrCTNList = GetCTN \n" +
                        "    from DtradeProduction.dbo.InlineFGsWHFinInsHis WITH (NOLOCK)\n" +
                        "    where PONo = @PONo and PkListRef = @PlanRefNo\n" +
                        "    order by RecNo desc;\n" +
                        "\n" +
                        "    if(@HisRecNo is not null)\n" +
                        "        begin\n" +
                        "            /* Bao bọc hàm coalesce bắt lỗi rỗng NULL */\n" +
                        "            IF CHARINDEX(@CTNNo + ',', coalesce(@StrCTNList,'')) = 0\n" +
                        "                BEGIN\n" +
                        "                    update top (1) DtradeProduction.dbo.InlineFGsWHFinInsHis set GetCTN = coalesce(GetCTN,'') + @CTNNo + ',' where RecNo=@HisRecNo;\n" +
                        "                END\n" +
                        "\n" +
                        "            declare @Pick int = (select count(InsPickCTN) from #PkList);\n" +
                        "            declare @Get int = (select count(CTNGetInspt) from #PkList_IN);\n" +
                        "\n" +
                        "            if @Pick > @Get\n" +
                        "               update top (1)  DtradeProduction.dbo.InlineFGsWHFinInsHis set MisCTN = 'M' where RecNo=@HisRecNo;\n" +
                        "            else\n" +
                        "               update top (1) DtradeProduction.dbo.InlineFGsWHFinInsHis set MisCTN = '*' where RecNo=@HisRecNo;\n" +
                        "        end\n" +
                        "\n" +
                        "    IF OBJECT_ID('tempdb..#PkList') IS NOT NULL DROP TABLE #PkList;\n" +
                        "    IF OBJECT_ID('tempdb..#PkList_IN') IS NOT NULL DROP TABLE #PkList_IN;\n" +
                        "END";
                        
                try (PreparedStatement cs = con.prepareStatement(rawSql)) {
                    cs.setString(1, barcode);
                    cs.setString(2, username != null ? username : "API_USER");
                    cs.setString(3, factory != null ? factory : "");

                    boolean hasResults = cs.execute();
                    int tableIndex = 0;

                    while (true) {
                        if (hasResults) {
                            try (ResultSet rs = cs.getResultSet()) {
                                ResultSetMetaData meta = rs.getMetaData();
                                int colCount = meta.getColumnCount();

                                switch (tableIndex) {
                                    case 0: // Carton info: PONo, CTNNo, CTNSeriNo, PackedQty, PlanRefNo
                                        if (rs.next()) {
                                            r.setPoNo(rs.getString(1));
                                            r.setCtnNo(rs.getString(2));
                                            r.setCtnSeriNo(rs.getString(3));
                                            r.setPackedQty(rs.getString(4));
                                            if (colCount >= 5) r.setPlanRefNo(rs.getString(5));
                                            if (colCount >= 6) r.setCtnLocation(rs.getString(6));
                                            if (colCount >= 7) r.setFactory(rs.getString(7));
                                        }
                                        break;
                                    case 1: // PkList summary
                                        r.setPkListItems(resultSetToList(rs, meta, colCount));
                                        break;
                                    case 2: // Current locations
                                        r.setCurLocationItems(resultSetToList(rs, meta, colCount));
                                        break;
                                    case 3: // Insert status
                                        if (rs.next()) {
                                            r.setNewInsert("Insert".equals(rs.getString(1)));
                                        }
                                        break;
                                    case 4: // Final inspection
                                        if (rs.next()) {
                                            String val = rs.getString(1);
                                            r.setFinalInspection("*".equals(val != null ? val.trim() : ""));
                                        }
                                        break;
                                }
                            }
                            tableIndex++;
                        }
                        hasResults = cs.getMoreResults();
                        if (!hasResults && cs.getUpdateCount() == -1) break;
                    }
                }
                return r;
            });

            if (response.getPoNo() == null) {
                throw new RuntimeException("Carton not found: " + barcode);
            }
            logger.info("SP scan OK for barcode={}, PO={}", barcode, response.getPoNo());

        } catch (Exception e) {
            logger.warn("SP InlineFGsWHScanCTN raw executing failed, falling back to simple query: {}", e.getMessage());
            // Fallback: simple SELECT
            response = scanCartonFallback(barcode);
        }

        // ==========================================
        // BULLETPROOF: Explicitly get the exact Location 
        // ==========================================
        try {
            String locSql = "SELECT TOP 1 CTNLocation FROM DtradeProduction.dbo.InlineFGsWHCTNMaster WITH(NOLOCK) " +
                            "WHERE CTNBarCode = ? AND CTNLocation IS NOT NULL " +
                            "AND (coalesce(ShipStatus,'') not in ('del','Rv') or ShipStatus = '2Ln') " +
                            "AND ReScan IS NULL " +
                            "ORDER BY RecNo DESC";
            List<String> locs = jdbcTemplate.queryForList(locSql, String.class, barcode);
            if (!locs.isEmpty() && locs.get(0) != null && !locs.get(0).trim().isEmpty()) {
                response.setCtnLocation(locs.get(0));
            }
        } catch (Exception ex) {
            logger.warn("Failed to explicitly fetch ctnLocation for " + barcode, ex);
        }

        return response;
    }

    /** Fallback scan using simple SELECT when SP is unavailable */
    private ScanCartonResponse scanCartonFallback(String barcode) {
        String sql = "SELECT TOP 1 PONo, CTNNo, CTNSeriNo, PackedQty, CTNBarCode, Factory " +
                     "FROM dbo.InlineFGsWHCTNMaster WITH(NOLOCK) " +
                     "WHERE (CTNBarCode = ? OR CTNSeriNo = ?) AND ReScan IS NULL " +
                     "ORDER BY RecNo DESC";

        List<ScanCartonResponse> results = jdbcTemplate.query(sql, (rs, rowNum) -> {
            ScanCartonResponse r = new ScanCartonResponse();
            r.setId(UUID.randomUUID().toString());
            r.setPoNo(rs.getString("PONo"));
            r.setCtnNo(rs.getString("CTNNo"));
            r.setCtnSeriNo(rs.getString("CTNSeriNo"));
            r.setPackedQty(rs.getString("PackedQty"));
            r.setCtnBarCode(rs.getString("CTNBarCode"));
            
            // Avoid missing column crash if older DB version without Factory
            try { r.setFactory(rs.getString("Factory")); } catch(Exception ignored) {}

            r.setPkListItems(Collections.emptyList());
            r.setCurLocationItems(Collections.emptyList());
            return r;
        }, barcode, barcode);

        if (results.isEmpty()) {
            throw new RuntimeException("Carton not found: " + barcode);
        }
        return results.get(0);
    }

    /** Helper: convert a ResultSet into List<Map<String,Object>> */
    private List<Map<String, Object>> resultSetToList(ResultSet rs, ResultSetMetaData meta, int colCount) throws SQLException {
        List<Map<String, Object>> list = new ArrayList<>();
        while (rs.next()) {
            Map<String, Object> row = new LinkedHashMap<>();
            for (int i = 1; i <= colCount; i++) {
                row.put(meta.getColumnName(i), rs.getObject(i));
            }
            list.add(row);
        }
        return list;
    }

    /**
     * Batch save locations - each carton has its own shelf + pallet.
     * Mirrors Xamarin btOKSave: UPDATE InlineFGsWHCTNMaster SET CTNLocation, PalletNm per barcode.
     */
    public int saveLocationsBatch(List<UpdateLocationBatchRequest.Item> items) {
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("No items to update");
        }

        String sql = "UPDATE dbo.InlineFGsWHCTNMaster SET CTNLocation = ?, PalletNm = ?, Factory = ? WHERE CTNBarCode = ?";
        
        int[][] updateCounts = jdbcTemplate.batchUpdate(sql, items, 100,
            (PreparedStatement ps, UpdateLocationBatchRequest.Item item) -> {
                ps.setString(1, item.getLocationCode());
                ps.setString(2, item.getPalletNm());
                ps.setString(3, item.getFactory() != null ? item.getFactory() : "");
                ps.setString(4, item.getBarCode());
            });

        int totalUpdated = 0;
        for (int[] counts : updateCounts) {
            for (int count : counts) {
                if (count > 0) totalUpdated += count;
            }
        }

        logger.info("Batch saved {} items, {} DB rows updated", items.size(), totalUpdated);
        return totalUpdated;
    }

    /**
     * TradeLine: update ShipStatus + insert into InlineFGsWHTrade2Ln.
     * Mirrors Xamarin TradeLine() method.
     */
    public void tradeLine(List<String> barcodes, String tradeMode) {
        if (barcodes == null || barcodes.isEmpty()) return;

        MapSqlParameterSource params = new MapSqlParameterSource();
        params.addValue("barcodes", barcodes);
        params.addValue("tradeMode", tradeMode);

        String updateSql = "UPDATE dbo.InlineFGsWHCTNMaster SET ShipStatus = :tradeMode WHERE CTNBarCode IN (:barcodes)";
        namedParameterJdbcTemplate.update(updateSql, params);

        String insertSql = "INSERT INTO dbo.InlineFGsWHTrade2Ln (PONo, CTNBarCode, TradeMode, SysCreateDate, CreatedBy) " +
                           "SELECT PONo, CTNBarCode, :tradeMode, GETDATE(), 'API_USER' " +
                           "FROM dbo.InlineFGsWHCTNMaster WHERE CTNBarCode IN (:barcodes)";
        namedParameterJdbcTemplate.update(insertSql, params);

        logger.info("TradeLine mode={} for {} cartons", tradeMode, barcodes.size());
    }
}
