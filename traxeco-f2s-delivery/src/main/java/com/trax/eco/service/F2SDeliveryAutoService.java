package com.trax.eco.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.trax.eco.payload.AutoDeliveryDto.*;
import com.trax.eco.payload.PackTypeDto;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestTemplate;

import java.sql.CallableStatement;
import java.sql.ResultSet;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class F2SDeliveryAutoService {

    private static final String AGV_CALL_API_URL = "http://171.10.1.128:8099/api/WMS/IwmsCallLmr";
    private static final long WIP_CACHE_TTL_MS = 5 * 60 * 1000L;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private volatile Map<String, String> wipCodeCache = new ConcurrentHashMap<>();
    private volatile long wipCacheExpiresAt = 0L;

    private Map<String, String> getWipCodeMap() {
        long now = System.currentTimeMillis();
        if (!wipCodeCache.isEmpty() && now < wipCacheExpiresAt) {
            return wipCodeCache;
        }
        Map<String, String> fresh = new ConcurrentHashMap<>();
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("EXEC dbo.EndlineAGVGetListWipCode");
        for (Map<String, Object> row : rows) {
            Object[] vals = row.values().toArray();
            if (vals.length >= 2 && vals[0] != null) {
                String wip = String.valueOf(vals[0]).trim();
                String rfid = vals[1] != null ? String.valueOf(vals[1]).trim() : "";
                if (!wip.isEmpty()) {
                    fresh.putIfAbsent(wip, rfid);
                }
            }
        }
        wipCodeCache = fresh;
        wipCacheExpiresAt = now + WIP_CACHE_TTL_MS;
        return fresh;
    }

    /**
     * Khớp 100% Xamarin ActivityCallAgv.loadListPOsAsync:
     * EXEC dbo.EndlineCallAgv 4, @pFacLine, @pPO, ...
     */
    public List<String> searchPOs(String facLine, String poNo) {
        String safePo = poNo == null ? "" : poNo.trim();
        String safeLine = facLine == null ? "" : facLine.trim();
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "EXEC dbo.EndlineCallAgv 4, ?, ?, '', '', '', '', '', '', '', ''",
                safeLine, safePo
        );
        List<String> result = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Map<String, Object> r : rows) {
            Object val = r.get("PONo");
            if (val == null && !r.isEmpty()) {
                val = r.values().iterator().next();
            }
            if (val != null) {
                String s = String.valueOf(val).trim();
                if (!s.isEmpty() && seen.add(s)) {
                    result.add(s);
                }
            }
        }
        return result;
    }

    /**
     * Kiểm tra mã thùng nhựa (READ-ONLY — KHÔNG xả DB ở bước quét/chờ):
     * 1. Không cho phép rỗng/khoảng trắng
     * 2. Kiểm tra mã tồn tại trong EndlineAGVGetListWipCode
     * (Việc tự xả PlasticCode cũ chưa đóng gói bằng EnlineAgvGetExistsWipCode chỉ chạy khi bấm Lưu!)
     */
    public ValidateCrateResponse validateCrateBarcode(String barcode) {
        String trimmed = barcode == null ? "" : barcode.trim();
        if (trimmed.isEmpty()) {
            return ValidateCrateResponse.builder()
                    .valid(false)
                    .message("Mã thùng nhựa không được để trống!")
                    .build();
        }

        Map<String, String> wipMap = getWipCodeMap();
        if (!wipMap.containsKey(trimmed)) {
            return ValidateCrateResponse.builder()
                    .valid(false)
                    .message("Mã thùng nhựa [" + trimmed + "] không hợp lệ (không có trong danh sách WIP Code)!")
                    .build();
        }

        return ValidateCrateResponse.builder()
                .valid(true)
                .rfidCode(wipMap.getOrDefault(trimmed, ""))
                .build();
    }

    /**
     * Khớp 100% Xamarin:
     * - EXEC dbo.EnlineAgvGetFacLineOpenLock @pFacLine
     * - EXEC dbo.EnlineAgvCheckPOFinish @pFacLine, @pPONo (check tồn >= 2 PO chưa hoàn tất)
     */
    public PoLockCheckResponse checkPoLock(String facLine, String poNo) {
        boolean lineLocked = false;
        try {
            List<Map<String, Object>> lockRows = jdbcTemplate.queryForList(
                    "SET NOCOUNT ON; EXEC dbo.EnlineAgvGetFacLineOpenLock @pFacLine = ?",
                    facLine
            );
            if (!lockRows.isEmpty()) {
                Object lockStt = lockRows.get(0).get("LockStt");
                if (lockStt != null) {
                    String s = String.valueOf(lockStt).trim();
                    if ("1".equals(s) || "true".equalsIgnoreCase(s)) {
                        lineLocked = true;
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("[F2S] EnlineAgvGetFacLineOpenLock error: " + e.getMessage());
        }

        if (!lineLocked) {
            return PoLockCheckResponse.builder()
                    .lineLocked(false)
                    .poBlocked(false)
                    .build();
        }

        boolean poBlocked = false;
        int pendingCount = 0;
        try {
            List<Map<String, Object>> finishRows = jdbcTemplate.queryForList(
                    "SET NOCOUNT ON; EXEC dbo.EnlineAgvCheckPOFinish @pFacLine = ?, @pPONo = ?",
                    facLine, poNo
            );
            if (!finishRows.isEmpty()) {
                Object firstVal = finishRows.get(0).values().iterator().next();
                if (firstVal != null) {
                    String s = String.valueOf(firstVal).trim();
                    if (!"0".equals(s) && !s.isEmpty()) {
                        poBlocked = true;
                        try { pendingCount = Integer.parseInt(s); } catch (NumberFormatException ignored) {}
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("[F2S] EnlineAgvCheckPOFinish error: " + e.getMessage());
        }

        boolean alreadyRequested = false;
        String requestedAtStr = "";
        String requestedByStr = "";
        if (poBlocked) {
            try {
                List<Map<String, Object>> reqRows = jdbcTemplate.queryForList(
                        "SELECT TOP 1 RequestedBy, CONVERT(VARCHAR(16), RequestedAt, 120) AS ReqTime " +
                        "FROM dbo.EnlineAgvPoUnlockRequestLog WITH (NOLOCK) " +
                        "WHERE FacLine = ? AND PONo = ? AND CAST(RequestedAt AS DATE) = CAST(GETDATE() AS DATE) " +
                        "ORDER BY Id DESC",
                        facLine, poNo
                );
                if (!reqRows.isEmpty()) {
                    alreadyRequested = true;
                    requestedAtStr = reqRows.get(0).get("ReqTime") != null ? String.valueOf(reqRows.get(0).get("ReqTime")) : "";
                    requestedByStr = reqRows.get(0).get("RequestedBy") != null ? String.valueOf(reqRows.get(0).get("RequestedBy")) : "";
                }
            } catch (Exception ignored) {}
        }

        String unlockUrl = poBlocked ? resolveUnlockApiUrl() : "";
        String msg;
        if (!poBlocked) {
            msg = "";
        } else if (alreadyRequested) {
            msg = "PO " + poNo + " của chuyền " + facLine + " đã được gửi email xin duyệt lúc " + requestedAtStr
                    + (requestedByStr.isEmpty() ? "" : " (bởi " + requestedByStr + ")")
                    + ". Vui lòng chờ phê duyệt (không gửi trùng)!";
        } else {
            msg = "Chuyền " + facLine + " đang tồn " + (pendingCount > 0 ? pendingCount : 2)
                    + " PO chưa hoàn tất. Bạn cần gửi email xin duyệt mở khóa PO " + poNo + " để tiếp tục!";
        }
        return PoLockCheckResponse.builder()
                .lineLocked(true)
                .poBlocked(poBlocked)
                .alreadyRequested(alreadyRequested)
                .requestedAt(requestedAtStr)
                .unlockApiUrl(unlockUrl)
                .message(msg)
                .build();
    }

    private String resolveUnlockApiUrl() {
        try {
            return jdbcTemplate.execute((ConnectionCallback<String>) conn -> {
                try (CallableStatement cs = conn.prepareCall("{call dbo.usp_GetLanguageServerFacline}")) {
                    boolean hasResult = cs.execute();
                    int rsIndex = 0;
                    while (true) {
                        if (hasResult) {
                            try (ResultSet rs = cs.getResultSet()) {
                                if (rsIndex == 1) {
                                    while (rs.next()) {
                                        int stt = rs.getInt("STT");
                                        if (stt == 104) {
                                            String url = rs.getString(1);
                                            return url != null ? url.trim() : "";
                                        }
                                    }
                                }
                            }
                            rsIndex++;
                        } else if (cs.getUpdateCount() == -1) {
                            break;
                        }
                        hasResult = cs.getMoreResults();
                    }
                }
                return "";
            });
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * Khớp 100% Xamarin ActivityCallAgv.GetApiDataAsync + CHẶN GỬI TRÙNG EMAIL trong ngày:
     * GET {urlApiUnlockPO}EnlineAGVPOApproval/{facLine}/{poNo}
     */
    public synchronized String requestUnlockPo(String facLine, String poNo, String requestedBy) {
        String safeLine = facLine != null ? facLine.trim() : "";
        String safePo = poNo != null ? poNo.trim() : "";
        String safeUser = requestedBy != null ? requestedBy.trim() : "";

        // Chặn gửi trùng email nếu hôm nay đã gửi yêu cầu cho cặp (FacLine, PONo) này
        try {
            List<Map<String, Object>> existing = jdbcTemplate.queryForList(
                    "SELECT TOP 1 RequestedBy, CONVERT(VARCHAR(16), RequestedAt, 120) AS ReqTime " +
                    "FROM dbo.EnlineAgvPoUnlockRequestLog WITH (NOLOCK) " +
                    "WHERE FacLine = ? AND PONo = ? AND CAST(RequestedAt AS DATE) = CAST(GETDATE() AS DATE) " +
                    "ORDER BY Id DESC",
                    safeLine, safePo
            );
            if (!existing.isEmpty()) {
                String t = existing.get(0).get("ReqTime") != null ? String.valueOf(existing.get(0).get("ReqTime")) : "";
                String u = existing.get(0).get("RequestedBy") != null ? String.valueOf(existing.get(0).get("RequestedBy")) : "";
                throw new RuntimeException("PO " + safePo + " của chuyền " + safeLine + " đã được gửi email xin duyệt lúc " + t
                        + (u.isEmpty() ? "" : " (bởi " + u + ")") + ". Vui lòng chờ phê duyệt!");
            }
        } catch (RuntimeException re) {
            throw re;
        } catch (Exception ignored) {}

        String baseUrl = resolveUnlockApiUrl();
        if (baseUrl == null || baseUrl.isEmpty()) {
            throw new RuntimeException("Không tìm thấy cấu hình URL API Mở khóa PO (STT=104).");
        }
        String url = (baseUrl.endsWith("/") ? baseUrl : baseUrl + "/") + "EnlineAGVPOApproval/" + safeLine + "/" + safePo;
        RestTemplate rest = new RestTemplate();
        try {
            ResponseEntity<String> res = rest.getForEntity(url, String.class);
            String body = res.getBody() != null ? res.getBody() : "Đã gửi yêu cầu mở khóa PO.";
            try {
                String truncated = body.length() > 480 ? body.substring(0, 480) : body;
                jdbcTemplate.update(
                        "INSERT INTO dbo.EnlineAgvPoUnlockRequestLog (FacLine, PONo, RequestedBy, RequestedAt, ApiResponse) " +
                        "VALUES (?, ?, ?, GETDATE(), ?)",
                        safeLine, safePo, safeUser, truncated
                );
            } catch (Exception logEx) {
                System.err.println("[F2S] Failed to insert EnlineAgvPoUnlockRequestLog: " + logEx.getMessage());
            }
            return body;
        } catch (HttpStatusCodeException e) {
            throw new RuntimeException("API Mở khóa PO trả lỗi HTTP " + e.getStatusCode() + ": " + e.getResponseBodyAsString());
        } catch (Exception e) {
            throw new RuntimeException("Không thể kết nối API Mở khóa PO: " + e.getMessage());
        }
    }

    /**
     * Khớp 100% Xamarin ActivityCallAgv.loadListPOSizeDetails:
     * Gọi trực tiếp EXEC dbo.usp_InlineFGsWHPkList_GetDetailByLinePO @pPO = ?, @pLine = ?
     * đọc đủ 4 ResultSets:
     *   RS1: Balance theo Size (FacLine, PONo, Sizx, Balance)
     *   RS2: Danh sách thùng chưa đóng kèm TypePartition & CTNSize
     *   RS3: Chi tiết từng Size trong mỗi thùng
     *   RS4: Danh sách PlasticCode đang bận
     */
    public AutoDeliveryDataResponse getAutoDeliveryData(String poNo, String facLine) {
        String safePo = poNo == null ? "" : poNo.trim();
        String safeLine = facLine == null ? "" : facLine.trim();

        return jdbcTemplate.execute((ConnectionCallback<AutoDeliveryDataResponse>) conn -> {
            List<SewingOutputDto> sewingOutput = new ArrayList<>();
            Map<String, PackingPlanDto> cartonBySeri = new LinkedHashMap<>();
            List<String> lockedPlasticCodes = new ArrayList<>();

            try (CallableStatement cs = conn.prepareCall("{call dbo.usp_InlineFGsWHPkList_GetDetailByLinePO(?, ?)}")) {
                cs.setString(1, safePo);
                cs.setString(2, safeLine);

                boolean hasResult = cs.execute();
                int rsIdx = 0;

                while (true) {
                    if (hasResult) {
                        try (ResultSet rs = cs.getResultSet()) {
                            if (rsIdx == 0) {
                                // RS1: FacLine, PONo, Sizx, Balance
                                while (rs.next()) {
                                    SewingOutputDto dto = new SewingOutputDto();
                                    dto.setSize(rs.getString("Sizx"));
                                    int bal = rs.getInt("Balance");
                                    dto.setBalance(bal);
                                    dto.setQtyPo(0);
                                    dto.setQtyScanOut(bal);
                                    dto.setQtyPacked(0);
                                    sewingOutput.add(dto);
                                }
                            } else if (rsIdx == 1) {
                                // RS2: PlanRefNo, PONo, BuyerItem, CTNSeriNo, CTNNo, ManuSize, CustSize, PKQty, CanPackage, Style, TypePartition, CTNSize
                                while (rs.next()) {
                                    String seri = rs.getString("CTNSeriNo");
                                    if (seri == null || cartonBySeri.containsKey(seri)) continue;
                                    PackingPlanDto dto = PackingPlanDto.builder()
                                            .cartonNo(rs.getInt("CTNNo"))
                                            .cartonIndex("A")
                                            .ctnSeriNo(seri)
                                            .totalPcs(rs.getInt("PKQty"))
                                            .packStt("New")
                                            .buyerItem(rs.getString("BuyerItem"))
                                            .style(rs.getString("Style"))
                                            .suggestedPartitionType(rs.getString("TypePartition"))
                                            .ctnSize(rs.getString("CTNSize"))
                                            .sizes(new ArrayList<>())
                                            .build();
                                    cartonBySeri.put(seri, dto);
                                }
                            } else if (rsIdx == 2) {
                                // RS3: PlanRefNo, PONo, BuyerItem, CTNSeriNo, CTNNo, ManuSize, CustSize, PKQty
                                while (rs.next()) {
                                    String seri = rs.getString("CTNSeriNo");
                                    PackingPlanDto dto = cartonBySeri.get(seri);
                                    if (dto == null) {
                                        dto = PackingPlanDto.builder()
                                                .cartonNo(rs.getInt("CTNNo"))
                                                .cartonIndex("A")
                                                .ctnSeriNo(seri)
                                                .totalPcs(0)
                                                .packStt("New")
                                                .buyerItem(rs.getString("BuyerItem"))
                                                .sizes(new ArrayList<>())
                                                .build();
                                        cartonBySeri.put(seri, dto);
                                    }
                                    String mSize = rs.getString("ManuSize");
                                    String cSize = rs.getString("CustSize");
                                    int pkQty = rs.getInt("PKQty");
                                    if (mSize != null && pkQty > 0) {
                                        dto.getSizes().add(new PackingPlanSizeDetailDto(mSize, cSize, pkQty));
                                    }
                                }
                            } else if (rsIdx == 3) {
                                // RS4: PlasticCode
                                while (rs.next()) {
                                    String pc = rs.getString(1);
                                    if (pc != null && !pc.trim().isEmpty()) {
                                        lockedPlasticCodes.add(pc.trim());
                                    }
                                }
                            }
                        }
                        rsIdx++;
                    } else if (cs.getUpdateCount() == -1) {
                        break;
                    }
                    hasResult = cs.getMoreResults();
                }
            }

            List<PackingPlanDto> packingPlan = new ArrayList<>(cartonBySeri.values());
            packingPlan.sort(Comparator.comparingInt(PackingPlanDto::getCartonNo));

            // Recompute totalPcs if RS2 was skipped (e.g. CTNL null) and RS3 provided sizes
            for (PackingPlanDto p : packingPlan) {
                if (p.getTotalPcs() <= 0 && p.getSizes() != null) {
                    int sum = 0;
                    for (PackingPlanSizeDetailDto s : p.getSizes()) sum += s.getQty();
                    p.setTotalPcs(sum);
                }
            }

            // Enrich qtyPo (Order Qty per Size) from dbo.F2SDeliveryGetOutputSewing
            try {
                Map<String, Integer> orderQtyBySize = new HashMap<>();
                try (CallableStatement csOrd = conn.prepareCall("{call dbo.F2SDeliveryGetOutputSewing(?, ?)}")) {
                    csOrd.setString(1, safePo);
                    csOrd.setString(2, safeLine);
                    try (ResultSet rsOrd = csOrd.executeQuery()) {
                        while (rsOrd.next()) {
                            String sz = rsOrd.getString("Size");
                            int ord = rsOrd.getInt("QtyOrd");
                            if (sz != null && !sz.trim().isEmpty()) {
                                String key = sz.trim();
                                orderQtyBySize.put(key, orderQtyBySize.getOrDefault(key, 0) + ord);
                            }
                        }
                    }
                }
                for (SewingOutputDto s : sewingOutput) {
                    String key = s.getSize() != null ? s.getSize().trim() : "";
                    s.setQtyPo(orderQtyBySize.getOrDefault(key, 0));
                }
            } catch (Exception ignored) {}

            return AutoDeliveryDataResponse.builder()
                    .sewingOutput(sewingOutput)
                    .packingPlan(packingPlan)
                    .lockedPlasticCodes(lockedPlasticCodes)
                    .build();
        });
    }

    public boolean saveDeliveryData(SavePackQueueRequest req) {
        if (req.getItems() == null || req.getItems().isEmpty()) {
            throw new RuntimeException("Danh sách thùng hàng chờ đang trống!");
        }

        // Chặn tuyệt đối PlasticCode rỗng / khoảng trắng
        for (PackQueueItemDto item : req.getItems()) {
            if (item.getCrateBarcode() == null || item.getCrateBarcode().trim().isEmpty()) {
                throw new RuntimeException("Thùng #" + item.getCartonNo() + " bị thiếu mã thùng nhựa (PlasticCode)!");
            }
            if (item.getPackTypeCode() == null || item.getPackTypeCode().trim().isEmpty()) {
                throw new RuntimeException("Thùng #" + item.getCartonNo() + " chưa chọn loại vách (PartitionType)!");
            }
        }

        try {
            // 0. Chỉ khi bấm Lưu mới ghi log (cũ -> mới) & tự xả PlasticCode cũ chưa đóng gói (Ext2='LineDelete', IsActive=0)
            Set<String> processedBarcodes = new LinkedHashSet<>();
            for (PackQueueItemDto item : req.getItems()) {
                String code = item.getCrateBarcode().trim();
                if (!processedBarcodes.add(code)) continue;

                // Ghi audit log nếu PlasticCode này đang có dòng cũ chưa đóng gói chuẩn bị bị xả
                try {
                    List<Map<String, Object>> oldRows = jdbcTemplate.queryForList(
                            "SELECT Id, Factory, PONo, CTNSeriNo, ManuSize, PackedQty, TypePartition, CreatedBy, SysCreateDate " +
                            "FROM dbo.EnlineAgvDataCapture WITH (NOLOCK) " +
                            "WHERE PlasticCode = ? AND IsActive = 1 AND Ext1 IS NULL AND CTNBarCode IS NULL",
                            code
                    );
                    if (!oldRows.isEmpty()) {
                        String newSizes = "";
                        if (item.getSizes() != null && !item.getSizes().isEmpty()) {
                            StringBuilder sb = new StringBuilder();
                            for (PackingPlanSizeDetailDto s : item.getSizes()) {
                                if (sb.length() > 0) sb.append(", ");
                                sb.append(s.getSize());
                            }
                            newSizes = sb.toString();
                        }
                        for (Map<String, Object> old : oldRows) {
                            jdbcTemplate.update(
                                    "INSERT INTO dbo.EnlineAgvPlasticReleaseLog (" +
                                    "PlasticCode, ActionBy, ActionFacLine, ActionTime, " +
                                    "OldCaptureId, OldFactory, OldPONo, OldCTNSeriNo, OldManuSize, OldPackedQty, OldTypePartition, OldCreatedBy, OldSysCreateDate, " +
                                    "NewPONo, NewCTNSeriNo, NewManuSize, NewPackedQty, NewTypePartition" +
                                    ") VALUES (?, ?, ?, GETDATE(), ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                                    code,
                                    req.getUsername() != null ? req.getUsername().trim() : "",
                                    req.getFacLine() != null ? req.getFacLine().trim() : "",
                                    old.get("Id"),
                                    old.get("Factory"),
                                    old.get("PONo"),
                                    old.get("CTNSeriNo"),
                                    old.get("ManuSize"),
                                    old.get("PackedQty"),
                                    old.get("TypePartition"),
                                    old.get("CreatedBy"),
                                    old.get("SysCreateDate"),
                                    req.getActivePO() != null ? req.getActivePO().trim() : "",
                                    item.getCtnSeriNo() != null ? item.getCtnSeriNo().trim() : "",
                                    newSizes,
                                    item.getTotalPcs(),
                                    item.getPackTypeCode() != null ? item.getPackTypeCode().trim() : ""
                            );
                        }
                    }
                } catch (Exception logEx) {
                    System.err.println("[F2S] Failed to write EnlineAgvPlasticReleaseLog for " + code + ": " + logEx.getMessage());
                }

                jdbcTemplate.queryForList(
                        "SET NOCOUNT ON; EXEC dbo.EnlineAgvGetExistsWipCode @wipCode = ?",
                        code
                );
            }

            // 1. Build XML Structure (khớp format Xamarin uploadData)
            StringBuilder xml = new StringBuilder();
            xml.append("<root>");
            for (PackQueueItemDto item : req.getItems()) {
                String cleanBarcode = item.getCrateBarcode().trim();
                String cleanType = item.getPackTypeCode().trim();
                for (PackingPlanSizeDetailDto size : item.getSizes()) {
                    xml.append("<row>");
                    xml.append("<PONo>").append(req.getActivePO().trim()).append("</PONo>");
                    xml.append("<CTNSeriNo>").append(item.getCtnSeriNo().trim()).append("</CTNSeriNo>");
                    xml.append("<ManuSize>").append(size.getSize()).append("</ManuSize>");
                    xml.append("<PKQty>").append(size.getQty()).append("</PKQty>");
                    xml.append("<PlasticCode>").append(cleanBarcode).append("</PlasticCode>");
                    xml.append("<PartitionType>").append(cleanType).append("</PartitionType>");
                    xml.append("</row>");
                }
            }
            xml.append("</root>");
            String xmlStr = xml.toString();

            // 2. Insert into DB Capture
            jdbcTemplate.update(
                    "EXEC dbo.usp_EnlineAgvDataCapture_Insert_V1 @pFacLine = ?, @pXMLEnlineAgvDataCapture = ?, @pCreatedBy = ?",
                    req.getFacLine(), xmlStr, req.getUsername()
            );

            // 3. Call AGV External API if requested
            if (req.isCallAgv()) {
                Map<String, String> wipMapping = getWipCodeMap();
                Map<String, String> agvDatas = new LinkedHashMap<>();
                for (PackQueueItemDto item : req.getItems()) {
                    String wip = item.getCrateBarcode().trim();
                    agvDatas.put(wip, wipMapping.getOrDefault(wip, ""));
                }

                String processId = sendAgvCallRequest(req.getFacLine(), agvDatas);
                jdbcTemplate.update(
                        "EXEC dbo.usp_EnlineAgvDataCapture_AgvGet_V1 @pFacLine = ?, @pProcess = ?, @pXMLEnlineAgvDataCapture = ?",
                        req.getFacLine(), processId, xmlStr
                );
            }
            return true;
        } catch (Exception ex) {
            throw new RuntimeException(ex.getMessage(), ex);
        }
    }

    private String sendAgvCallRequest(String facLine, Map<String, String> agvDatas) {
        Map<String, Object> agvReq = new HashMap<>();
        agvReq.put("CallingPos", facLine);
        agvReq.put("Datas", agvDatas);

        RestTemplate rest = new RestTemplate();
        try {
            ResponseEntity<String> agvRes = rest.postForEntity(AGV_CALL_API_URL, agvReq, String.class);
            if (agvRes.getStatusCode().is2xxSuccessful() && agvRes.getBody() != null) {
                JsonNode root = objectMapper.readTree(agvRes.getBody());
                if (root != null && "200".equals(root.path("code").asText())) {
                    return root.path("data").asText("");
                } else {
                    throw new RuntimeException("AGV từ chối (Code != 200). Trả về: " + agvRes.getBody());
                }
            } else {
                throw new RuntimeException("Lỗi kết nối AGV Server HTTP " + agvRes.getStatusCode());
            }
        } catch (HttpStatusCodeException e) {
            throw new RuntimeException("Hệ thống AGV báo lỗi: " + e.getResponseBodyAsString());
        } catch (RuntimeException re) {
            throw re;
        } catch (Exception e) {
            throw new RuntimeException("Không gọi được API AGV: " + e.getMessage());
        }
    }

    /**
     * Khớp Xamarin btSave.LongClick: Gọi xe AGV trống tới chuyền
     */
    public String callEmptyAgv(String facLine) {
        Map<String, String> datas = new LinkedHashMap<>();
        datas.put("", "");
        return sendAgvCallRequest(facLine, datas);
    }

    /**
     * Khớp Xamarin btListCTN.Click: EXEC dbo.EndlineAGVReCallAgv @pFacLine
     */
    public List<RecallAgvItemDto> getRecallAgvList(String facLine) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "EXEC dbo.EndlineAGVReCallAgv @pFacLine = ?",
                facLine
        );
        List<RecallAgvItemDto> list = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            list.add(RecallAgvItemDto.builder()
                    .id(r.get("Id") != null ? ((Number) r.get("Id")).longValue() : null)
                    .poNo(r.get("PONo") != null ? String.valueOf(r.get("PONo")) : "")
                    .manuSize(r.get("ManuSize") != null ? String.valueOf(r.get("ManuSize")) : "")
                    .pkQty(r.get("PKQty") != null ? ((Number) r.get("PKQty")).intValue() : 0)
                    .plasticCode(r.get("PlasticCode") != null ? String.valueOf(r.get("PlasticCode")) : "")
                    .ctnSeriNo(r.get("CTNSeriNo") != null ? String.valueOf(r.get("CTNSeriNo")) : "")
                    .sysCreateDate(r.get("SysCreateDate") != null ? String.valueOf(r.get("SysCreateDate")) : "")
                    .jobNo(r.get("JobNo") != null ? String.valueOf(r.get("JobNo")) : "")
                    .partitionType(r.get("PartitionType") != null ? String.valueOf(r.get("PartitionType")) : "")
                    .rfidCode(r.get("RFIDCode") != null ? String.valueOf(r.get("RFIDCode")) : "")
                    .build());
        }
        return list;
    }

    /**
     * Khớp Xamarin ReCall AGV button inside btListCTN popup
     */
    public String recallAgv(RecallAgvRequest req) {
        if (req.getItems() == null || req.getItems().isEmpty()) {
            throw new RuntimeException("Vui lòng chọn ít nhất 1 thùng để gọi lại AGV!");
        }
        Map<String, String> agvDatas = new LinkedHashMap<>();
        StringBuilder xml = new StringBuilder();
        xml.append("<root>");
        for (RecallAgvItemDto item : req.getItems()) {
            agvDatas.put(item.getPlasticCode(), item.getRfidCode() != null ? item.getRfidCode() : "");
            xml.append("<row>");
            xml.append("<PONo>").append(item.getPoNo()).append("</PONo>");
            xml.append("<CTNSeriNo>").append(item.getCtnSeriNo()).append("</CTNSeriNo>");
            xml.append("<ManuSize>").append(item.getManuSize()).append("</ManuSize>");
            xml.append("<PKQty>").append(item.getPkQty()).append("</PKQty>");
            xml.append("<PlasticCode>").append(item.getPlasticCode()).append("</PlasticCode>");
            xml.append("<PartitionType>").append(item.getPartitionType()).append("</PartitionType>");
            xml.append("</row>");
        }
        xml.append("</root>");
        String xmlStr = xml.toString();

        String processId = sendAgvCallRequest(req.getFacLine(), agvDatas);
        jdbcTemplate.update(
                "EXEC dbo.usp_EnlineAgvDataCapture_AgvGet_V1 @pFacLine = ?, @pProcess = ?, @pXMLEnlineAgvDataCapture = ?",
                req.getFacLine(), processId, xmlStr
        );
        return processId;
    }

    /**
     * Khớp Xamarin btCheckPO.Click: EXEC dbo.InlineFGsWHCheckPOExistsFromLine @pFacLine
     */
    public List<Map<String, Object>> getLinePendingPos(String facLine) {
        return jdbcTemplate.queryForList(
                "EXEC dbo.InlineFGsWHCheckPOExistsFromLine @pFacLine = ?",
                facLine
        );
    }

    /**
     * Khớp Xamarin btHistory.LongClick: EXEC dbo.F2SDeliveryGetOutputSewing @pPO, @pFacLine
     */
    public List<Map<String, Object>> getOutputSewing(String poNo, String facLine) {
        return jdbcTemplate.queryForList(
                "EXEC dbo.F2SDeliveryGetOutputSewing @pPO = ?, @pFacLine = ?",
                poNo, facLine
        );
    }

    /**
     * Khớp Xamarin btHistory.Click: EXEC dbo.EnlineAGVGetHistory @pFacLine, @pFromDate, @pToDate
     */
    public List<Map<String, Object>> getAgvQuickHistory(String facLine, String fromDate, String toDate) {
        return jdbcTemplate.queryForList(
                "EXEC dbo.EnlineAGVGetHistory @pFacLine = ?, @pFromDate = ?, @pToDate = ?",
                facLine, fromDate, toDate
        );
    }

    public List<PackTypeDto> getPackTypes() {
        String query = "SELECT TypeName, TypePic FROM dbo.EnlineAgvTypeWipCode";
        return jdbcTemplate.query(query, (rs, rowNum) -> {
            PackTypeDto dto = new PackTypeDto();
            dto.setCode(rs.getString("TypeName"));
            dto.setName("Loại " + rs.getString("TypeName"));
            dto.setPic(rs.getString("TypePic"));
            return dto;
        });
    }

    /**
     * Tra cứu lịch sử tự xả & tái sử dụng PlasticCode (dbo.EnlineAgvPlasticReleaseLog) có phân trang server-side
     */
    public Map<String, Object> getPlasticReleaseLogs(
            String fromDate, String toDate, String plasticCode, String facLine, String poNo, String keyword, int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(200, Math.max(10, size));

        StringBuilder where = new StringBuilder(" WHERE 1=1 ");
        List<Object> params = new ArrayList<>();
        if (fromDate != null && !fromDate.trim().isEmpty()) {
            where.append("AND ActionTime >= CAST(? AS DATE) ");
            params.add(fromDate.trim());
        }
        if (toDate != null && !toDate.trim().isEmpty()) {
            where.append("AND ActionTime < DATEADD(DAY, 1, CAST(? AS DATE)) ");
            params.add(toDate.trim());
        }
        if (keyword != null && !keyword.trim().isEmpty()) {
            where.append("AND (PlasticCode LIKE ? OR OldPONo LIKE ? OR NewPONo LIKE ? OR OldCTNSeriNo LIKE ? OR NewCTNSeriNo LIKE ? OR ActionFacLine LIKE ? OR ActionBy LIKE ?) ");
            String kw = "%" + keyword.trim() + "%";
            for (int k = 0; k < 7; k++) params.add(kw);
        }
        if (plasticCode != null && !plasticCode.trim().isEmpty()) {
            where.append("AND PlasticCode LIKE ? ");
            params.add("%" + plasticCode.trim() + "%");
        }
        if (facLine != null && !facLine.trim().isEmpty()) {
            where.append("AND (ActionFacLine LIKE ? OR OldFactory LIKE ?) ");
            String lp = "%" + facLine.trim() + "%";
            params.add(lp);
            params.add(lp);
        }
        if (poNo != null && !poNo.trim().isEmpty()) {
            where.append("AND (OldPONo LIKE ? OR NewPONo LIKE ?) ");
            String pp = "%" + poNo.trim() + "%";
            params.add(pp);
            params.add(pp);
        }

        String countSql = "SELECT COUNT(*) FROM dbo.EnlineAgvPlasticReleaseLog WITH (NOLOCK)" + where;
        Integer totalObj = jdbcTemplate.queryForObject(countSql, Integer.class, params.toArray());
        int totalItems = totalObj != null ? totalObj : 0;

        int startRow = safePage * safeSize + 1;
        int endRow = (safePage + 1) * safeSize;

        String dataSql =
                "SELECT Id, PlasticCode, ActionBy, ActionFacLine, ActionTime, " +
                "OldCaptureId, OldFactory, OldPONo, OldCTNSeriNo, OldManuSize, OldPackedQty, OldTypePartition, OldCreatedBy, OldSysCreateDate, " +
                "NewPONo, NewCTNSeriNo, NewManuSize, NewPackedQty, NewTypePartition " +
                "FROM (" +
                "  SELECT ROW_NUMBER() OVER (ORDER BY ActionTime DESC, Id DESC) AS rn, " +
                "  Id, PlasticCode, ActionBy, ActionFacLine, ActionTime, " +
                "  OldCaptureId, OldFactory, OldPONo, OldCTNSeriNo, OldManuSize, OldPackedQty, OldTypePartition, OldCreatedBy, OldSysCreateDate, " +
                "  NewPONo, NewCTNSeriNo, NewManuSize, NewPackedQty, NewTypePartition " +
                "  FROM dbo.EnlineAgvPlasticReleaseLog WITH (NOLOCK)" + where +
                ") t WHERE t.rn BETWEEN ? AND ? ORDER BY t.rn ASC";

        List<Object> dataParams = new ArrayList<>(params);
        dataParams.add(startRow);
        dataParams.add(endRow);

        List<Map<String, Object>> data = jdbcTemplate.queryForList(dataSql, dataParams.toArray());
        int totalPages = (int) Math.ceil((double) totalItems / safeSize);

        Map<String, Object> result = new HashMap<>();
        result.put("data", data);
        result.put("totalItems", totalItems);
        result.put("currentPage", safePage);
        result.put("totalPages", totalPages);
        return result;
    }
}
