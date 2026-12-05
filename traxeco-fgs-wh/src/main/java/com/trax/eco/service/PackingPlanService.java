package com.trax.eco.service;

import com.trax.eco.payload.response.PackingPlanResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.*;
import java.util.*;

@Service
public class PackingPlanService {

    private static final Logger logger = LoggerFactory.getLogger(PackingPlanService.class);

    @Autowired
    private DataSource dataSource;

    public PackingPlanResponse getPackingPlan(String po, String userName, String factory) {
        PackingPlanResponse response = new PackingPlanResponse();

        String sql = "{CALL dbo.InlineFGsWHGetPkListPO(?, ?, ?)}";

        try (Connection conn = dataSource.getConnection();
             CallableStatement stmt = conn.prepareCall(sql)) {

            stmt.setString(1, po);
            stmt.setString(2, userName);
            stmt.setString(3, factory);

            logger.info("Calling InlineFGsWHGetPkListPO with PO={}, User={}, Factory={}", po, userName, factory);

            boolean isResultSet = stmt.execute();

            int resultIndex = 0;

            // Loop through all results (skip update counts, collect result sets)
            while (true) {
                if (isResultSet) {
                    ResultSet rs = stmt.getResultSet();
                    List<Map<String, Object>> data = resultSetToList(rs);
                    rs.close();

                    logger.info("Result set {} returned {} rows", resultIndex, data.size());

                    if (resultIndex == 0) {
                        response.setPackingList(data);
                    } else if (resultIndex == 1) {
                        response.setPackingDetail(data);
                    }
                    resultIndex++;
                } else {
                    int updateCount = stmt.getUpdateCount();
                    if (updateCount == -1) {
                        // No more results
                        break;
                    }
                    logger.info("Skipping update count: {}", updateCount);
                }

                // Move to next result
                isResultSet = stmt.getMoreResults();
            }

            logger.info("Total result sets found: {}", resultIndex);

        } catch (SQLException e) {
            logger.error("Error calling InlineFGsWHGetPkListPO: {}", e.getMessage(), e);
            throw new RuntimeException("Error calling InlineFGsWHGetPkListPO: " + e.getMessage(), e);
        }

        return response;
    }

    private List<Map<String, Object>> resultSetToList(ResultSet rs) throws SQLException {
        List<Map<String, Object>> list = new ArrayList<>();
        ResultSetMetaData meta = rs.getMetaData();
        int columnCount = meta.getColumnCount();

        while (rs.next()) {
            Map<String, Object> row = new LinkedHashMap<>();
            for (int i = 1; i <= columnCount; i++) {
                row.put(meta.getColumnLabel(i), rs.getObject(i));
            }
            list.add(row);
        }
        return list;
    }

    /**
     * Search packing plan from InlineFGsWHPkList
     * Supports: PlanRefNo only, PONo only, or both
     */
    public List<Map<String, Object>> searchByPlanOrPo(String planRefNo, String poNo) {
        StringBuilder sql = new StringBuilder();
        List<Object> params = new ArrayList<>();

        sql.append("SELECT PlanRefNo, PONo, BuyerItem, CustSize, ManuSize, GPSSize, ");
        sql.append("  CTNNo, CTNSeriNo, PackedQty, Factory, ");
        sql.append("  GrssW, NetW, CTNL, CTNW, CTNH, ");
        sql.append("  OrderNo, CustNo, LineAggerator ");
        sql.append("FROM InlineFGsWHPkList WITH(NOLOCK) ");
        sql.append("WHERE 1=1 ");

        if (planRefNo != null && !planRefNo.isBlank()) {
            sql.append("AND PlanRefNo LIKE ? ");
            params.add("%" + planRefNo.trim() + "%");
        }

        if (poNo != null && !poNo.isBlank()) {
            sql.append("AND PONo LIKE ? ");
            params.add("%" + poNo.trim() + "%");
        }

        sql.append("ORDER BY CTNNo");

        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {

            for (int i = 0; i < params.size(); i++) {
                ps.setString(i + 1, params.get(i).toString());
            }

            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("planRefNo", rs.getString("PlanRefNo"));
                row.put("poNo", rs.getString("PONo"));
                row.put("buyerItem", rs.getString("BuyerItem"));
                row.put("custSize", rs.getString("CustSize"));
                row.put("manuSize", rs.getString("ManuSize"));
                row.put("gpsSize", rs.getString("GPSSize"));
                row.put("ctnNo", rs.getInt("CTNNo"));
                row.put("ctnSeriNo", rs.getString("CTNSeriNo"));
                row.put("packedQty", rs.getInt("PackedQty"));
                row.put("factory", rs.getString("Factory"));
                row.put("grssW", rs.getObject("GrssW"));
                row.put("netW", rs.getObject("NetW"));
                row.put("ctnL", rs.getObject("CTNL"));
                row.put("ctnW", rs.getObject("CTNW"));
                row.put("ctnH", rs.getObject("CTNH"));
                row.put("orderNo", rs.getString("OrderNo"));
                row.put("custNo", rs.getString("CustNo"));
                row.put("lineAggerator", rs.getString("LineAggerator"));
                result.add(row);
            }
            logger.info("PackingPlan search: {} rows, planRefNo={}, poNo={}", result.size(), planRefNo, poNo);
        } catch (SQLException e) {
            logger.error("Error searching packing plan: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to search packing plan: " + e.getMessage(), e);
        }
        return result;
    }
}
