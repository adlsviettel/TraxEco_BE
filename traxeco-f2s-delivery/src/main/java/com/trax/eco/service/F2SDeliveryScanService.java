package com.trax.eco.service;

import com.trax.eco.entity.UserQc;
import com.trax.eco.repository.UserQcRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.CallableStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class F2SDeliveryScanService {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private UserQcRepository userQcRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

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
            "SELECT p.*, " +
            "  COALESCE(ctn.ScannedQty, 0) AS TotalScannedQty, " +
            "  COALESCE(cfm.ConfirmedQty, 0) AS PriorConfirmedQty, " +
            "  CASE WHEN COALESCE(ctn.ScannedQty, 0) - COALESCE(cfm.ConfirmedQty, 0) > 0 " +
            "       THEN COALESCE(ctn.ScannedQty, 0) - COALESCE(cfm.ConfirmedQty, 0) ELSE 0 END AS ScanQty " +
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
            "          AND (s.LotRef = p.PONo OR s.ExtDesc2 = p.PONo OR p.PONo IS NULL OR p.PONo = '') " +
            "          AND s.LotRef IS NOT NULL AND s.LotRef != '' " +
            "      ) " +
            "    ) " +
            "    AND (pk.ManuSize = p.SizeName OR pk.CustSize = p.SizeName " +
            "         OR pk.ManuSize = REPLACE(p.SizeName, '.', '') OR pk.CustSize = REPLACE(p.SizeName, '.', '')) " +
            "    AND (p.ColorName IS NULL OR pk.BuyerItem = p.ColorName OR p.ColorName LIKE '%' + pk.BuyerItem OR pk.BuyerItem LIKE '%' + p.ColorName) " +
            ") ctn " +
            "OUTER APPLY ( " +
            "  SELECT SUM(CASE WHEN ISNUMERIC(h.WHStt) = 1 THEN CAST(h.WHStt AS INT) ELSE 0 END) AS ConfirmedQty " +
            "  FROM dbo.InlineFGsWHImportSewing h WITH (NOLOCK) " +
            "  WHERE (h.Comment IS NULL OR LTRIM(RTRIM(h.Comment)) = '') " +
            "    AND h.WHStt IS NOT NULL " +
            "    AND h.RecNo <> p.RecNo " +
            "    AND h.JobNo = p.JobNo " +
            "    AND h.PONo = p.PONo " +
            "    AND h.Color = p.ColorID " +
            "    AND h.Size = p.SizeID " +
            ") cfm " +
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

    // ─── Android MainActivity.cs Full Parity Methods ───

    /**
     * Lấy toàn bộ danh sách PO của chuyền khi ô tìm kiếm trống (InlineF2SGetListPO)
     */
    public List<String> getAllLinePOs(String facLine) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "EXEC [dbo].[InlineF2SGetListPO] @pFacLine = ?",
                facLine
        );
        List<String> list = new ArrayList<>();
        java.util.Set<String> seen = new java.util.LinkedHashSet<>();
        for (Map<String, Object> r : rows) {
            Object v = r.get("PONo");
            if (v == null && !r.isEmpty()) v = r.values().iterator().next();
            if (v != null) {
                String s = String.valueOf(v).trim();
                if (!s.isEmpty() && seen.add(s)) list.add(s);
            }
        }
        return list;
    }

    /**
     * Giao theo Job / GM Test (InlineFGsWHGetDataJob)
     */
    public List<Map<String, Object>> getJobData(String facLine, String job) {
        return jdbcTemplate.queryForList(
                "EXEC [dbo].[InlineFGsWHGetDataJob] @pFacLine = ?, @pJob = ?",
                facLine, job
        );
    }

    /**
     * Sửa số lượng dòng đã chọn theo RecNo (khớp Android InlineFGsImportUpdateQty)
     */
    public Map<String, List<Map<String, Object>>> updateQtyByRecNo(int recNo, int qty, String createdBy) {
        String sql = "SET NOCOUNT ON; EXEC [dbo].[InlineFGsImportUpdateQty] @pRecNo = ?, @pQty = ?, @pCreatedBy = ?";
        return executeMultiResults(sql, recNo, qty, createdBy);
    }

    /**
     * Xác thực nhân viên Kho nhận hàng theo đúng logic đăng nhập TraxEco (bảng Accounts)
     */
    public Map<String, Object> verifyImporter(String facLine, String staffId, String password) {
        Map<String, Object> resp = new HashMap<>();
        String code = staffId != null ? staffId.trim() : "";
        String pass = password != null ? password : "";
        if (code.isEmpty() || pass.isEmpty()) {
            resp.put("ok", false);
            resp.put("message", "Vui lòng nhập đầy đủ mã nhân viên và mật khẩu!");
            return resp;
        }

        Optional<UserQc> optUser = userQcRepository.findByEmployeeCode(code);
        if (optUser.isEmpty()) {
            resp.put("ok", false);
            resp.put("message", "Không tìm thấy tài khoản TraxEco: " + code);
            return resp;
        }

        UserQc user = optUser.get();
        if (!Boolean.TRUE.equals(user.getIsActive())) {
            resp.put("ok", false);
            resp.put("message", "Tài khoản TraxEco đang bị vô hiệu hóa!");
            return resp;
        }

        if (!passwordEncoder.matches(pass, user.getPassword())) {
            resp.put("ok", false);
            resp.put("message", "Sai mật khẩu tài khoản TraxEco!");
            return resp;
        }

        String dept = user.getDept() != null ? user.getDept().trim().toUpperCase() : "";
        String userFactory = user.getFactory() != null ? user.getFactory().trim().toUpperCase() : "";
        String currentFactory = (facLine != null && facLine.trim().length() >= 2)
                ? facLine.trim().substring(0, 2).toUpperCase()
                : "";
        boolean isAdminOrAbove = user.getRoleLevel() != null && user.getRoleLevel() <= 1;

        if (!isAdminOrAbove) {
            boolean isFinDept = dept.endsWith("FIN");
            boolean isSameFactory = currentFactory.isEmpty()
                    || dept.startsWith(currentFactory)
                    || userFactory.equals(currentFactory);
            if (!isFinDept || !isSameFactory) {
                resp.put("ok", false);
                resp.put("message", "Tài khoản không thuộc bộ phận Kho (FIN) của xưởng " + currentFactory
                        + " (Dept: " + (dept.isEmpty() ? "Trống" : dept) + ")!");
                return resp;
            }
        }

        resp.put("ok", true);
        resp.put("idStaff", user.getEmployeeCode());
        resp.put("employeeName", user.getEmployeeName() != null ? user.getEmployeeName() : "");
        resp.put("dept", dept);
        resp.put("factory", userFactory);
        return resp;
    }

    /**
     * Lấy danh sách chuyền cùng xưởng cho chế độ "Chuyển chuyền (cbSendToLine)"
     */
    public List<String> getFactoryLines(String facLine) {
        String prefix = (facLine != null && facLine.length() >= 2) ? facLine.substring(0, 2).toUpperCase() : "";
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT DISTINCT FacLine FROM dbo.Tx_SP_FoldCheck WITH (NOLOCK) " +
                "WHERE FDDate >= DATEADD(DAY, -30, GETDATE()) AND FacLine LIKE ? + '%' ORDER BY FacLine",
                prefix
        );
        List<String> lines = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            if (r.get("FacLine") != null) lines.add(String.valueOf(r.get("FacLine")).trim());
        }
        return lines;
    }

    /**
     * Upload chữ ký lên PHP server (http://192.168.1.248/FGsWHSign.php) giống hệt MainActivity.UploadSignature
     */
    private String uploadSignatureToPhp(String facLine, String username, String type, String base64DataUrl, String ts) {
        String fileName = facLine + "_" + username + "_" + type + "_" + ts + ".jpg";
        if (base64DataUrl == null || base64DataUrl.trim().isEmpty()) {
            return fileName;
        }
        try {
            String pureBase64 = base64DataUrl.contains(",")
                    ? base64DataUrl.substring(base64DataUrl.indexOf(",") + 1)
                    : base64DataUrl;
            byte[] imageBytes = java.util.Base64.getDecoder().decode(pureBase64);

            org.springframework.util.LinkedMultiValueMap<String, Object> body = new org.springframework.util.LinkedMultiValueMap<>();
            org.springframework.core.io.ByteArrayResource resource = new org.springframework.core.io.ByteArrayResource(imageBytes) {
                @Override
                public String getFilename() {
                    return fileName;
                }
            };
            body.add("file", resource);

            org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
            headers.setContentType(org.springframework.http.MediaType.MULTIPART_FORM_DATA);

            org.springframework.web.client.RestTemplate rest = new org.springframework.web.client.RestTemplate();
            rest.postForEntity("http://192.168.1.248/FGsWHSign.php", new org.springframework.http.HttpEntity<>(body, headers), String.class);
        } catch (Exception e) {
            System.err.println("[F2S] Signature upload warning (" + fileName + "): " + e.getMessage());
        }
        return fileName;
    }

    /**
     * Chốt giao hàng có chữ ký 2 bên (khớp 100% MainActivity.BtSave_Click -> InlineFGsUpdateExportDate)
     */
    public Map<String, Object> finalizeWithSignatures(
            String facLine,
            String exporterUsername,
            String importerId,
            String remark,
            List<Integer> recNos,
            String exporterSignBase64,
            String importerSignBase64
    ) {
        if (recNos == null || recNos.isEmpty()) {
            throw new IllegalArgumentException("Không có dòng nào để lưu chốt!");
        }
        String ts = new java.text.SimpleDateFormat("yyyyMMddHHmmss").format(new java.util.Date());
        String linkExporter = uploadSignatureToPhp(facLine, exporterUsername, "Exportor", exporterSignBase64, ts);
        String linkImporter = uploadSignatureToPhp(facLine, exporterUsername, "Importor", importerSignBase64, ts);

        StringBuilder xml = new StringBuilder();
        xml.append("<root>");
        for (Integer recNo : recNos) {
            xml.append("<row><RecNo>").append(recNo).append("</RecNo></row>");
        }
        xml.append("</root>");

        String sql = "SET NOCOUNT ON; EXEC [dbo].[InlineFGsUpdateExportDate] " +
                     "@pImporter = ?, @pSignImporter = ?, @pSignExporter = ?, @pIdPart = ?, @pRemark = ?, @pXmlData = ?";
        executeMultiResults(sql,
                importerId != null ? importerId : "",
                linkImporter,
                linkExporter,
                ts,
                remark != null ? remark : "",
                xml.toString()
        );

        Map<String, Object> result = new HashMap<>();
        result.put("ok", true);
        result.put("idPart", ts);
        result.put("linkExporter", linkExporter);
        result.put("linkImporter", linkImporter);
        return result;
    }

    /**
     * Lịch sử Giao Thủ Công nhanh trong popup (khớp 100% MainActivity.BtHistory_Click -> InlineFGsWHSearchHis)
     * pAction: 0=by date detail, 1=by PO detail, 2=by date summary, 3=by PO summary
     */
    public List<Map<String, Object>> searchManualHistoryPopup(String facLine, int action, String fromDate, String toDate, String po) {
        String cleanFrom = fromDate != null ? fromDate.replace("-", "") : "";
        String cleanTo = toDate != null ? toDate.replace("-", "") : "";
        String cleanPo = po != null ? po.trim() : "";
        return jdbcTemplate.queryForList(
                "EXEC [dbo].[InlineFGsWHSearchHis] @pFacLine = ?, @pAction = ?, @pFromDate = ?, @pToDate = ?, @pPO = ?",
                facLine, action, cleanFrom, cleanTo, cleanPo
        );
    }
}
