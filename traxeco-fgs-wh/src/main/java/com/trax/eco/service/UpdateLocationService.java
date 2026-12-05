package com.trax.eco.service;

import com.trax.eco.payload.ScanCartonResponse;
import com.trax.eco.payload.UpdateLocationBatchRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
        List<Map<String, Object>> mapCells = new ArrayList<>();
        List<Map<String, Object>> mapLabels = new ArrayList<>();
        Map<String, Integer> countsMap = new HashMap<>();

        jdbcTemplate.execute((Connection con) -> {
            try (CallableStatement cs = con.prepareCall("{call sp_FGS_GetShelfHierarchy(?, ?)}")) {
                cs.setString(1, factoryCode);
                if (poNo != null && !poNo.trim().isEmpty()) {
                    cs.setString(2, poNo.trim());
                } else {
                    cs.setNull(2, Types.NVARCHAR);
                }

                boolean hasResults = cs.execute();
                int tableIndex = 0;
                while (true) {
                    if (hasResults) {
                        try (ResultSet rs = cs.getResultSet()) {
                            ResultSetMetaData meta = rs.getMetaData();
                            int colCount = meta.getColumnCount();
                            if (tableIndex == 0) {
                                mapCells.addAll(resultSetToList(rs, meta, colCount));
                            } else if (tableIndex == 1) {
                                while (rs.next()) {
                                    String loc = rs.getString("CTNLocation");
                                    int cnt = rs.getInt("cartonCount");
                                    if (loc != null) {
                                        countsMap.put(loc.trim().toUpperCase(), cnt);
                                    }
                                }
                            } else if (tableIndex == 2) {
                                mapLabels.addAll(resultSetToList(rs, meta, colCount));
                            }
                        }
                        tableIndex++;
                    }
                    hasResults = cs.getMoreResults();
                    if (!hasResults && cs.getUpdateCount() == -1) break;
                }
            }
            return null;
        });

        Set<String> zones = new TreeSet<>();
        Set<String> levels = new TreeSet<>();
        Set<String> seqs = new TreeSet<>();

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
        sortedSeqs.sort((a, b) -> {
            try { return Integer.compare(Integer.parseInt(a), Integer.parseInt(b)); }
            catch(Exception e) { return a.compareTo(b); }
        });

        Map<String, Object> result = new HashMap<>();
        result.put("zones", new ArrayList<>(zones));
        result.put("levels", new ArrayList<>(levels));
        result.put("seqs", sortedSeqs);
        result.put("mapCells", mapCells);
        result.put("mapLabels", mapLabels);

        return result;
    }

    @Transactional
    @SuppressWarnings("unchecked")
    public Map<String, Object> saveShelfLayout(Map<String, Object> payload) {
        String factoryCode = String.valueOf(payload.getOrDefault("factory", "F2")).trim();
        if (factoryCode.isEmpty()) {
            throw new IllegalArgumentException("Factory code is required");
        }

        List<String> deletedZones = (List<String>) payload.getOrDefault("deletedZones", Collections.emptyList());
        List<Map<String, Object>> deletedCells = (List<Map<String, Object>>) payload.getOrDefault("deletedCells", Collections.emptyList());
        List<Map<String, Object>> labels = (List<Map<String, Object>>) payload.getOrDefault("labels", Collections.emptyList());
        List<Map<String, Object>> cells = (List<Map<String, Object>>) payload.getOrDefault("cells", Collections.emptyList());

        // 1. Delete removed zones
        for (String zone : deletedZones) {
            if (zone != null && !zone.trim().isEmpty()) {
                jdbcTemplate.update("EXEC sp_FGS_DeleteShelfZone ?, ?", factoryCode, zone.trim());
            }
        }

        // 2. Delete removed individual cells
        for (Map<String, Object> dc : deletedCells) {
            String shNm = toStr(dc.get("ShNm"));
            String shLevl = toStr(dc.get("ShLevl"));
            String shSeq = toStr(dc.get("ShSeq"));
            if (!shNm.isEmpty() && !shLevl.isEmpty() && !shSeq.isEmpty()) {
                jdbcTemplate.update("EXEC sp_FGS_DeleteShelfCell ?, ?, ?, ?", factoryCode, shNm, shLevl, shSeq);
            }
        }

        // 3. Collect all zones from labels + cells and upsert via sp_FGS_SaveShelfZone
        Map<String, Map<String, Object>> labelMap = new LinkedHashMap<>();
        for (Map<String, Object> lbl : labels) {
            String shNm = toStr(lbl.get("ShNm"));
            if (!shNm.isEmpty()) {
                labelMap.put(shNm, lbl);
            }
        }
        for (Map<String, Object> cell : cells) {
            String shNm = toStr(cell.get("ShNm"));
            if (!shNm.isEmpty() && !labelMap.containsKey(shNm)) {
                Map<String, Object> defaultLbl = new HashMap<>();
                defaultLbl.put("ShNm", shNm);
                defaultLbl.put("MgnL", toInt(cell.get("MgnL"), 40));
                defaultLbl.put("MgnT", Math.max(10, toInt(cell.get("MgnT"), 50) - 36));
                defaultLbl.put("MTextColor", "#AA0000");
                defaultLbl.put("MTextSize", 20);
                labelMap.put(shNm, defaultLbl);
            }
        }

        Map<String, Integer> zoneToShId = new HashMap<>();
        for (Map.Entry<String, Map<String, Object>> entry : labelMap.entrySet()) {
            String shNm = entry.getKey();
            Map<String, Object> lbl = entry.getValue();
            Integer mgnL = toInt(lbl.get("MgnL"), 20);
            Integer mgnT = toInt(lbl.get("MgnT"), 10);
            String textColor = toStr(lbl.get("MTextColor"));
            if (textColor.isEmpty() || "0".equals(textColor)) textColor = "#AA0000";
            Integer textSize = toInt(lbl.get("MTextSize"), 20);

            Integer shId = jdbcTemplate.queryForObject(
                "EXEC sp_FGS_SaveShelfZone ?, ?, ?, ?, ?, ?",
                Integer.class,
                factoryCode, shNm, mgnL, mgnT, textColor, textSize
            );
            if (shId != null) {
                zoneToShId.put(shNm, shId);
            }
        }

        // 4. Upsert all cells via sp_FGS_SaveShelfCell in batches
        List<Map<String, Object>> validCells = new ArrayList<>();
        for (Map<String, Object> c : cells) {
            String shNm = toStr(c.get("ShNm"));
            String shLevl = toStr(c.get("ShLevl"));
            String shSeq = toStr(c.get("ShSeq"));
            if (zoneToShId.containsKey(shNm) && !shLevl.isEmpty() && !shSeq.isEmpty()) {
                validCells.add(c);
            }
        }

        if (!validCells.isEmpty()) {
            jdbcTemplate.batchUpdate(
                "EXEC sp_FGS_SaveShelfCell ?, ?, ?, ?, ?, ?, ?",
                validCells,
                100,
                (PreparedStatement ps, Map<String, Object> c) -> {
                    String shNm = toStr(c.get("ShNm"));
                    ps.setInt(1, zoneToShId.get(shNm));
                    ps.setString(2, toStr(c.get("ShLevl")));
                    ps.setString(3, toStr(c.get("ShSeq")));
                    ps.setInt(4, Math.max(10, toInt(c.get("DmW"), 60)));
                    ps.setInt(5, Math.max(10, toInt(c.get("DmH"), 20)));
                    ps.setInt(6, Math.max(0, toInt(c.get("MgnL"), 0)));
                    ps.setInt(7, Math.max(0, toInt(c.get("MgnT"), 0)));
                }
            );
        }

        logger.info("Saved shelf layout for factory={}: {} zones, {} cells", factoryCode, zoneToShId.size(), validCells.size());
        return Map.of(
            "status", "ok",
            "factory", factoryCode,
            "savedZones", zoneToShId.size(),
            "savedCells", validCells.size()
        );
    }

    private String toStr(Object val) {
        return val != null ? String.valueOf(val).trim() : "";
    }

    private Integer toInt(Object val, int fallback) {
        if (val == null) return fallback;
        if (val instanceof Number) return ((Number) val).intValue();
        try {
            return (int) Math.round(Double.parseDouble(String.valueOf(val).trim()));
        } catch (Exception e) {
            return fallback;
        }
    }

    public List<Map<String, Object>> getCartonsByLocation(String location, String factoryCode) {
        return jdbcTemplate.execute((Connection con) -> {
            try (CallableStatement cs = con.prepareCall("{call sp_FGS_GetCartonsByLocation(?, ?)}")) {
                cs.setString(1, location);
                cs.setString(2, factoryCode);
                try (ResultSet rs = cs.executeQuery()) {
                    ResultSetMetaData meta = rs.getMetaData();
                    return resultSetToList(rs, meta, meta.getColumnCount());
                }
            }
        });
    }

    public ScanCartonResponse scanCartonForLocation(String barcode, String username, String factory) {
        ScanCartonResponse response = new ScanCartonResponse();
        response.setId(UUID.randomUUID().toString());
        response.setCtnBarCode(barcode);

        try {
            response = jdbcTemplate.execute((Connection con) -> {
                ScanCartonResponse r = new ScanCartonResponse();
                r.setId(UUID.randomUUID().toString());
                r.setCtnBarCode(barcode);

                try (CallableStatement cs = con.prepareCall("{call sp_FGS_ScanCarton(?, ?, ?)}")) {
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
                                    case 0:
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
                                    case 1:
                                        r.setPkListItems(resultSetToList(rs, meta, colCount));
                                        break;
                                    case 2:
                                        r.setCurLocationItems(resultSetToList(rs, meta, colCount));
                                        break;
                                    case 3:
                                        if (rs.next()) {
                                            r.setNewInsert("Insert".equals(rs.getString(1)));
                                        }
                                        break;
                                    case 4:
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
            logger.warn("SP scanCartonForLocation failed, falling back to simple query: {}", e.getMessage());
            response = scanCartonFallback(barcode);
        }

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

    public int saveLocationsBatch(List<UpdateLocationBatchRequest.Item> items) {
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("No items to update");
        }

        String sql = "EXEC sp_FGS_UpdateCartonLocation ?, ?, ?, ?";
        
        int[][] updateCounts = jdbcTemplate.batchUpdate(sql, items, 100,
            (PreparedStatement ps, UpdateLocationBatchRequest.Item item) -> {
                ps.setString(1, item.getBarCode());
                ps.setString(2, item.getLocationCode());
                ps.setString(3, item.getPalletNm());
                ps.setString(4, item.getFactory() != null ? item.getFactory() : "");
            });

        int totalUpdated = 0;
        for (int[] counts : updateCounts) {
            for (int count : counts) {
                if (count > 0 || count == -1) totalUpdated++; 
            }
        }

        logger.info("Batch saved {} items, {} DB rows updated", items.size(), totalUpdated);
        return totalUpdated;
    }

    public void tradeLine(List<String> barcodes, String tradeMode) {
        if (barcodes == null || barcodes.isEmpty()) return;

        jdbcTemplate.update("EXEC sp_FGS_TradeLine ?, ?", String.join(",", barcodes), tradeMode);

        logger.info("TradeLine mode={} for {} cartons", tradeMode, barcodes.size());
    }
}
