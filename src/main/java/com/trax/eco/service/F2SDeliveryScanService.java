package com.trax.eco.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.CallableStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class F2SDeliveryScanService {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /**
     * Chạy Query và quét MỌI ResultSets.
     * Trả về nguyên 1 cục Map chứa "result1", "result2", v.v...
     */
    private Map<String, List<Map<String, Object>>> executeMultiResults(String sql, Object... params) {
        return jdbcTemplate.execute((ConnectionCallback<Map<String, List<Map<String, Object>>>>) con -> {
            Map<String, List<Map<String, Object>>> allResults = new HashMap<>();
            int resultIndex = 1;
            try (CallableStatement cs = con.prepareCall(sql)) {
                for (int i = 0; i < params.length; i++) {
                    cs.setObject(i + 1, params[i]);
                }
                
                boolean hasResults = cs.execute();
                while (hasResults || cs.getUpdateCount() != -1) {
                    if (hasResults) {
                        try (ResultSet rs = cs.getResultSet()) {
                            ResultSetMetaData md = rs.getMetaData();
                            int columns = md.getColumnCount();
                            
                            List<Map<String, Object>> currentSet = new ArrayList<>();
                            while (rs.next()) {
                                Map<String, Object> row = new HashMap<>();
                                for (int i = 1; i <= columns; ++i) {
                                    row.put(md.getColumnName(i), rs.getObject(i));
                                }
                                currentSet.add(row);
                            }
                            
                            // Lưu vào Map với key "result1", "result2"...
                            allResults.put("result" + resultIndex, currentSet);
                            resultIndex++;
                        }
                    }
                    hasResults = cs.getMoreResults();
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
            return allResults;
        });
    }

    /**
     * Lấy danh sách PO dựa vào FacLine và PO
     */
    public Map<String, List<Map<String, Object>>> getListPO(String facLine, String po) {
        String sql = "SET NOCOUNT ON; EXEC [dbo].[usp_TxSPFoldCheck_GetListPO] @pFacLine = ?, @pPO = ?";
        return executeMultiResults(sql, facLine, po);
    }

    /**
     * Lấy danh sách SO dựa vào FacLine và SO
     */
    public Map<String, List<Map<String, Object>>> getListSO(String facLine, String so) {
        String sql = "SET NOCOUNT ON; EXEC [dbo].[usp_TxSPFoldCheck_GetListSO] @pFacLine = ?, @pSO = ?";
        return executeMultiResults(sql, facLine, so);
    }

    /**
     * Lấy chi tiết thông tin PO dựa vào FacLine và PO
     */
    public Map<String, List<Map<String, Object>>> getDetailsPO(String facLine, String po) {
        String sql = "SET NOCOUNT ON; EXEC [dbo].[usp_SewingLine_GetDataPacked] @pFacLine = ?, @pPO = ?";
        return executeMultiResults(sql, facLine, po);
    }

    /**
     * Lấy chi tiết thông tin SO dựa vào FacLine và SO
     */
    public Map<String, List<Map<String, Object>>> getDetailsSO(String facLine, String so) {
        String sql = "SET NOCOUNT ON; EXEC [dbo].[usp_SewingLine_GetDataPacked_BySO] @pFacLine = ?, @pSO = ?";
        return executeMultiResults(sql, facLine, so);
    }

    /**
     * Xác nhận giao hàng (Lưu xuống Database Giao/Nhận)
     * SP: [dbo].[usp_InlineFGsWHImportSewing_InsertUpdate]
     * Params: @pExporter, @pXmlData
     */
    public Map<String, List<Map<String, Object>>> confirmDelivery(String exporter, String xmlData) {
        String sql = "SET NOCOUNT ON; EXEC [dbo].[usp_InlineFGsWHImportSewing_InsertUpdate] @pExporter = ?, @pXmlData = ?";
        return executeMultiResults(sql, exporter, xmlData);
    }

    /**
     * Sửa hoặc Xóa dòng giao hàng
     * SP: [dbo].[usp_InlineFGsWHImportSewing_UpdateCommentQty]
     * @pAction = 0 -> Xóa, 1 -> Sửa
     * @pXmlData = XML chứa thông tin dòng
     * @pCreatedBy = User login
     */
    public Map<String, List<Map<String, Object>>> updateOrDeleteDelivery(int action, String xmlData, String createdBy) {
        String sql = "SET NOCOUNT ON; EXEC [dbo].[usp_InlineFGsWHImportSewing_UpdateCommentQty] @pAction = ?, @pXmlData = ?, @pCreatedBy = ?";
        return executeMultiResults(sql, action, xmlData, createdBy);
    }

    /**
     * Lấy danh sách hàng giao chờ nhận từ bảng InlineFGsWHImportSewing (Có phân trang)
     * Filter: Comment IS NULL AND WHStt IS NULL AND LEFT(FacLine, 2) = Factory
     */
    public Map<String, Object> getPendingReceive(String factory, String po, String job, String line, int page, int size) {
        StringBuilder searchCondition = new StringBuilder();
        List<Object> countParams = new java.util.ArrayList<>();
        countParams.add(factory);
        
        if (po != null && !po.trim().isEmpty()) {
            String[] poTokens = po.split(",");
            searchCondition.append(" AND (");
            for (int i = 0; i < poTokens.length; i++) {
                if(i > 0) searchCondition.append(" OR ");
                searchCondition.append(" PONo LIKE ? ");
                countParams.add("%" + poTokens[i].trim() + "%");
            }
            searchCondition.append(") ");
        }
        if (job != null && !job.trim().isEmpty()) {
            String[] jobTokens = job.split(",");
            searchCondition.append(" AND (");
            for (int i = 0; i < jobTokens.length; i++) {
                if(i > 0) searchCondition.append(" OR ");
                searchCondition.append(" JobNo LIKE ? ");
                countParams.add("%" + jobTokens[i].trim() + "%");
            }
            searchCondition.append(") ");
        }
        if (line != null && !line.trim().isEmpty()) {
            String[] lineTokens = line.split(",");
            searchCondition.append(" AND (");
            for (int i = 0; i < lineTokens.length; i++) {
                if(i > 0) searchCondition.append(" OR ");
                searchCondition.append(" FacLine LIKE ? ");
                countParams.add("%" + lineTokens[i].trim() + "%");
            }
            searchCondition.append(") ");
        }

        // Query to get Total Elements
        String countSql = "SELECT COUNT(*) FROM dbo.InlineFGsWHImportSewing WITH (NOLOCK) " +
                          "WHERE (Comment IS NULL OR LTRIM(RTRIM(Comment)) = '') " +
                          "AND (WHStt IS NULL OR CASE WHEN ISNUMERIC(WHStt) = 1 THEN CAST(WHStt AS INT) ELSE 0 END < Qty) " +
                          "AND DateCreate >= DATEADD(DAY,-7,GETDATE()) " +
                          "AND FacLine LIKE CAST(? AS VARCHAR(20)) + '%' " + searchCondition.toString();
        
        Integer totalItems = jdbcTemplate.queryForObject(countSql, Integer.class, countParams.toArray());
        if (totalItems == null) totalItems = 0;

        // Query to get Paged Data using ROW_NUMBER() for SQL Server 2008 compatibility
        int offsetStart = page * size + 1;
        int offsetEnd = offsetStart + size - 1;

        String dataSql = 
            "WITH Paged AS ( " +
            "  SELECT a.FacLine, a.JobNo, a.PONo, a.Color AS ColorID, b.Color AS ColorName, a.Size AS SizeID, b.Sizx AS SizeName, a.Qty AS TotalQty, a.WHStt AS QtyConfirm, a.Importer, a.Exporter, a.DateCreate, a.DateExport, a.RecNo, a.Comment, " +
            "         ROW_NUMBER() OVER (ORDER BY a.DateCreate DESC) AS RowNum " +
            "  FROM ( " +
            "    SELECT * FROM dbo.InlineFGsWHImportSewing WITH (NOLOCK) " +
            "    WHERE (Comment IS NULL OR LTRIM(RTRIM(Comment)) = '') " +
            "    AND (WHStt IS NULL OR CASE WHEN ISNUMERIC(WHStt) = 1 THEN CAST(WHStt AS INT) ELSE 0 END < Qty) " +
            "    AND DateCreate >= DATEADD(DAY,-7,GETDATE()) " +
            "    AND FacLine LIKE CAST(? AS VARCHAR(20)) + '%' " + searchCondition.toString() +
            "  ) a " +
            "  OUTER APPLY ( " +
            "    SELECT TOP 1 Color, Sizx FROM dbo.sahasm WITH (NOLOCK) " +
            "    WHERE OrderNo = a.JobNo AND SizeID = a.Size AND ColorID = a.Color " +
            "  ) b " +
            ") " +
            "SELECT p.*, COALESCE(ctn.ScannedQty, 0) AS ScanQty " +
            "FROM ( " +
            "  SELECT * FROM Paged WHERE RowNum BETWEEN ? AND ? " +
            ") p " +
            "OUTER APPLY ( " +
            "  SELECT SUM(pk.PackedQty) AS ScannedQty " +
            "  FROM dbo.InlineFGsWHCTNMaster c WITH (NOLOCK) " +
            "  INNER JOIN dbo.InlineFGsWHPkList pk WITH (NOLOCK) " +
            "    ON c.PONo = pk.PONo AND c.CTNNo = pk.CTNNo " +
            "  WHERE (c.ShipStatus IS NULL OR c.ShipStatus NOT IN ('del', 'Rv', 'Revise')) " +
            "    AND c.ReScan IS NULL " +
            "    AND ( " +
            "      c.PONo = p.PONo " +
            "      OR c.PONo IN ( " +
            "        SELECT s.ExtDesc2 FROM dbo.saoship s WITH (NOLOCK) " +
            "        WHERE s.OrderNo = p.JobNo " +
            "          AND (s.LotRef = p.PONo OR s.ExtDesc2 = p.PONo OR p.PONo IS NULL OR p.PONo = '') " +
            "          AND s.ExtDesc2 IS NOT NULL AND s.ExtDesc2 != '' " +
            "      ) " +
            "      OR c.PONo IN ( " +
            "        SELECT s.LotRef FROM dbo.saoship s WITH (NOLOCK) " +
            "        WHERE s.OrderNo = p.JobNo " +
            "          AND s.LotRef IS NOT NULL AND s.LotRef != '' " +
            "      ) " +
            "    ) " +
            "    AND (pk.ManuSize = p.SizeName OR pk.CustSize = p.SizeName " +
            "         OR pk.ManuSize = REPLACE(p.SizeName, '.', '') OR pk.CustSize = REPLACE(p.SizeName, '.', '')) " +
            "    AND (p.ColorName IS NULL OR pk.BuyerItem = p.ColorName OR p.ColorName LIKE '%' + pk.BuyerItem OR pk.BuyerItem LIKE '%' + p.ColorName) " +
            ") ctn " +
            "ORDER BY p.RowNum ASC";

        List<Object> dataParams = new java.util.ArrayList<>();
        dataParams.addAll(countParams);
        dataParams.add(offsetStart);
        dataParams.add(offsetEnd);

        List<Map<String, Object>> data = jdbcTemplate.queryForList(dataSql, dataParams.toArray());

        int totalPages = (int) Math.ceil((double) totalItems / size);

        Map<String, Object> response = new java.util.HashMap<>();
        response.put("data", data);
        response.put("totalItems", totalItems);
        response.put("currentPage", page);
        response.put("totalPages", totalPages);

        return response;
    }

    /**
     * Xác nhận nhận hàng kho
     * Cập nhật đầy đủ: WHStt, WHUserCfm, Comment, Importer, DateExport, IdPart, SignImporter, SignExporter
     * Đồng thời lưu lịch sử vào bảng History.
     */
    @Transactional
    public int confirmReceive(String barcode, String actualQty, String username) {
        String idPart = new java.text.SimpleDateFormat("yyyyMMddHHmmss").format(new java.util.Date());

        // 1. Cập nhật bảng chính theo chuẩn nghiệp vụ Ipro (KHÔNG sửa Comment vì Comment dành riêng cho soft-delete khi user xóa dòng)
        String updateSql = "UPDATE dbo.InlineFGsWHImportSewing " +
                           "SET WHStt = ?, " +
                           "    WHUserCfm = ?, " +
                           "    Importer = ?, " +
                           "    DateExport = ISNULL(DateExport, GETDATE()), " +
                           "    IdPart = ISNULL(IdPart, ?), " +
                           "    SignImporter = ISNULL(SignImporter, FacLine + '_' + ? + '_Importor_' + ? + '.jpg'), " +
                           "    SignExporter = ISNULL(SignExporter, FacLine + '_' + ISNULL(Exporter, 'Line') + '_Exportor_' + ? + '.jpg') " +
                           "WHERE RecNo = ?";

        int updatedRows = jdbcTemplate.update(updateSql, 
            actualQty, 
            username, 
            username, 
            idPart, 
            username, idPart, 
            idPart, 
            barcode
        );

        // 2. Lưu lịch sử
        if (updatedRows > 0) {
            String insertHistorySql = "INSERT INTO dbo.InlineFGsWHImportSewing_History (RecNo, Qty, CreatedBy) " +
                                      "VALUES (?, ?, ?)";
            jdbcTemplate.update(insertHistorySql, barcode, actualQty, username);
        }

        return updatedRows;
    }

    /**
     * Lấy lịch sử chỉnh sửa cập nhật nhận hàng của 1 mã đơn
     */
    public List<Map<String, Object>> getReceiveHistory(String barcode) {
        String sql = "SELECT * FROM dbo.InlineFGsWHImportSewing_History WITH (NOLOCK) " +
                     "WHERE RecNo = ? ORDER BY SysCreateDate DESC";
        return jdbcTemplate.queryForList(sql, barcode);
    }
}
