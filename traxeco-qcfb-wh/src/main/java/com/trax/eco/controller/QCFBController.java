package com.trax.eco.controller;

import com.trax.eco.security.RoleLevel;
import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.QCFBService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.trax.eco.payload.request.BulkPassFailRequest;
import com.trax.eco.payload.request.PackingListBulkInsertRequest;
import com.trax.eco.payload.request.PackingListRollItem;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/qcfb")
public class QCFBController {

    @Autowired
    private QCFBService qcfbService;

    @Value("${app.api-key.qcfb:trax_sec_qc_9f82a1bc34e8d2e1}")
    private String expectedApiKey;

    private UserDetailsImpl getCurrentUser() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof UserDetailsImpl) {
            return (UserDetailsImpl) auth.getPrincipal();
        }
        return null;
    }

    /**
     * GET /api/qcfb/daily-report
     */
    @GetMapping("/daily-report")
    public ResponseEntity<?> getDailyReport(
            @RequestParam(required = false) String factory,
            @RequestParam(required = false) String fromDate,
            @RequestParam(required = false) String toDate,
            @RequestParam(required = false) String invoiceNo,
            @RequestParam(required = false) String poNo,
            @RequestParam(required = false) String itemNo,
            @RequestParam(required = false) String color,
            @RequestParam(required = false) String batch,
            @RequestParam(required = false) String rollNo
    ) {
        UserDetailsImpl user = getCurrentUser();
        String targetFactory = factory;
        boolean canViewAll = user != null && user.getRoleLevel() != null && user.getRoleLevel() <= RoleLevel.ADMIN;
        boolean isAdmin = false;

        if (targetFactory != null && !targetFactory.isEmpty()) {
            // Provided via Public Dashboard UI: lọc ĐÚNG theo factory được truyền (trước đây bị bỏ qua bộ lọc hoàn toàn).
            // Chỉ giá trị "ALL" mới xem tất cả nhà máy.
            isAdmin = "ALL".equalsIgnoreCase(targetFactory.trim());
        } else if (user != null) {
            targetFactory = user.getFactory();
            // Admin hoặc SuperAdmin (RoleLevel <= 1) được bypass màng lọc Factory để xem toàn bộ
            isAdmin = canViewAll;
        }

        return ResponseEntity.ok(qcfbService.getDailyReport(
            targetFactory, isAdmin,
            fromDate, toDate, invoiceNo, poNo, itemNo, color, batch, rollNo
        ));
    }

    @Autowired
    private com.trax.eco.service.QCFBInspectionService qcfbInspectionService;

    /**
     * GET /api/qcfb/defects
     * If qrCode is provided, returns defects for that roll.
     * Otherwise, returns the master list of defects.
     */
    @GetMapping("/defects")
    public ResponseEntity<?> getDefects(@RequestParam(required = false) String qrCode) {
        if (qrCode != null && !qrCode.trim().isEmpty()) {
            return ResponseEntity.ok(qcfbService.getDefectList(qrCode));
        }
        return ResponseEntity.ok(qcfbInspectionService.getDefectMasters());
    }

    /**
     * GET /api/qcfb/packing-list-summary
     */
    @GetMapping("/packing-list-summary")
    public ResponseEntity<?> getPackingListSummary(
            @RequestParam(required = false) String invoiceNo,
            @RequestParam(required = false) String poNo,
            @RequestParam(required = false) String itemNo,
            @RequestParam(required = false) String color
    ) {
        UserDetailsImpl user = getCurrentUser();
        String factory = null;
        boolean isSuperAdmin = false;

        if (user != null) {
            factory = user.getFactory();
            isSuperAdmin = user.getRoleLevel() != null && user.getRoleLevel() <= RoleLevel.ADMIN;
        }

        return ResponseEntity.ok(qcfbService.getPackingListSummary(
            factory, isSuperAdmin, invoiceNo, poNo, itemNo, color
        ));
    }

    /**
     * GET /api/qcfb/packing-list-detail
     */
    @GetMapping("/packing-list-detail")
    public ResponseEntity<?> getPackingListDetail(
            @RequestParam String invoiceNo,
            @RequestParam String supCode,
            @RequestParam String orderNumber,
            @RequestParam String color,
            @RequestParam String rollItem
    ) {
        return ResponseEntity.ok(qcfbService.getPackingListDetail(
            invoiceNo, supCode, orderNumber, color, rollItem
        ));
    }

    /**
     * GET /api/qcfb/report-pass-fail
     */
    @GetMapping("/report-pass-fail")
    public ResponseEntity<?> getReportPassFail(
            @RequestParam(required = false) String fromDate,
            @RequestParam(required = false) String toDate,
            @RequestParam(required = false) String invoiceNo,
            @RequestParam(required = false) String poNo,
            @RequestParam(required = false) String itemNo
    ) {
        return ResponseEntity.ok(qcfbService.getReportPassFail(fromDate, toDate, invoiceNo, poNo, itemNo));
    }

    /**
     * GET /api/qcfb/report-defect
     */
    @GetMapping("/report-defect")
    public ResponseEntity<?> getReportDefect(
            @RequestParam(required = false) String factory,
            @RequestParam(required = false) String fromDate,
            @RequestParam(required = false) String toDate,
            @RequestParam(required = false) String invoiceNo,
            @RequestParam(required = false) String poNo,
            @RequestParam(required = false) String itemNo
    ) {
        UserDetailsImpl user = getCurrentUser();
        String targetFactory = factory;
        boolean isSuperAdmin = false;

        if (targetFactory != null && !targetFactory.isEmpty()) {
            // Lọc đúng theo factory được truyền; chỉ "ALL" mới xem tất cả.
            isSuperAdmin = "ALL".equalsIgnoreCase(targetFactory.trim());
        } else if (user != null) {
            targetFactory = user.getFactory();
            isSuperAdmin = user.getRoleLevel() != null && user.getRoleLevel() <= RoleLevel.ADMIN;
        }

        return ResponseEntity.ok(qcfbService.getReportDefect(
            targetFactory, isSuperAdmin, fromDate, toDate, invoiceNo, poNo, itemNo
        ));
    }

    /**
     * POST /api/qcfb/pass-fail
     */
    @PostMapping("/pass-fail")
    public ResponseEntity<?> bulkPassFail(@RequestBody BulkPassFailRequest request) {
        UserDetailsImpl user = getCurrentUser();
        String factory = user != null ? user.getFactory() : "Fac";
        String username = user != null ? user.getUsername() : "User";

        qcfbService.bulkPassFail(request, username, factory);
        return ResponseEntity.ok("Success");
    }

    /**
     * GET /api/qcfb/status-update/lots
     * Tra cứu & chọn Lô vải tiếp nhận (Mục 1)
     */
    @GetMapping("/status-update/lots")
    public ResponseEntity<?> getStatusUpdateLots(
            @RequestParam(required = false) String po,
            @RequestParam(required = false) String item,
            @RequestParam(required = false) String color,
            @RequestParam(required = false) String supplier,
            @RequestParam(required = false) String batch,
            @RequestParam(required = false) String quickSearch
    ) {
        return ResponseEntity.ok(qcfbService.getStatusUpdateLots(
            po, item, color, supplier, batch, quickSearch
        ));
    }

    /**
     * POST /api/qcfb/status-update/save
     * Cập nhật thông tin QC & Phân bổ sản xuất (Mục 2)
     */
    @PostMapping("/status-update/save")
    public ResponseEntity<?> saveStatusUpdate(@RequestBody Map<String, Object> payload) {
        UserDetailsImpl user = getCurrentUser();
        if (user == null) {
            // Endpoint nằm trong nhóm permitAll (/status-update/**) nên phải tự chặn ghi khi chưa đăng nhập
            return unauthorizedResponse();
        }
        return ResponseEntity.ok(qcfbService.saveStatusUpdate(payload, user.getUsername()));
    }

    /**
     * GET /api/qcfb/status-update/lot-rolls
     * Lấy danh sách chi tiết các cuộn vải thuộc Lô để phân bổ Group (Mục 2)
     */
    @GetMapping("/status-update/lot-rolls")
    public ResponseEntity<?> getLotRolls(
            @RequestParam String po,
            @RequestParam String item,
            @RequestParam(required = false) String colorCode,
            @RequestParam(required = false) String colorName,
            @RequestParam(required = false) String batch,
            @RequestParam(required = false) String invoice
    ) {
        return ResponseEntity.ok(qcfbService.getLotRolls(po, item, colorCode, colorName, batch, invoice));
    }

    /**
     * GET /api/qcfb/status-update/history
     * Lịch sử duyệt & Cập nhật tình trạng vải (Mục 3)
     */
    @GetMapping("/status-update/history")
    public ResponseEntity<?> getStatusUpdateHistory(
            @RequestParam(required = false) String fromDate,
            @RequestParam(required = false) String toDate,
            @RequestParam(required = false) String po,
            @RequestParam(required = false) String item,
            @RequestParam(required = false) String supplier,
            @RequestParam(required = false) String keyword
    ) {
        return ResponseEntity.ok(qcfbService.getStatusUpdateHistory(fromDate, toDate, po, item, supplier, keyword));
    }

    /**
     * GET /api/qcfb/status-update/remark-jobs
     * Tra cứu Remark & JobJson theo PO, Item, ColorCode, ColorName, Invoice, Batch, RollNo
     */
    @GetMapping("/status-update/remark-jobs")
    public ResponseEntity<?> getRemarkAndJobs(
            @RequestHeader(value = "X-API-KEY", required = false) String apiKeyHeader,
            @RequestHeader(value = "x-api-key", required = false) String apiKeyHeaderLower,
            @RequestParam(required = false) String apiKey,
            @RequestParam(required = false) String po,
            @RequestParam(required = false) String item,
            @RequestParam(required = false) String colorCode,
            @RequestParam(required = false) String colorName,
            @RequestParam(required = false) String invoice,
            @RequestParam(required = false) String batch,
            @RequestParam(required = false) String rollNo,
            @RequestParam(required = false) String roll
    ) {
        String key = apiKeyHeader != null && !apiKeyHeader.trim().isEmpty() ? apiKeyHeader : apiKeyHeaderLower;
        if (!isAuthorized(key, apiKey)) {
            return unauthorizedResponse();
        }
        String targetRoll = (rollNo != null && !rollNo.trim().isEmpty()) ? rollNo : roll;
        return ResponseEntity.ok(qcfbService.getRemarkAndJobs(po, item, colorCode, colorName, invoice, batch, targetRoll));
    }

    /**
     * POST /api/qcfb/status-update/remark-jobs
     * Tra cứu Remark & JobJson theo Body JSON
     */
    @PostMapping("/status-update/remark-jobs")
    public ResponseEntity<?> getRemarkAndJobsPost(
            @RequestHeader(value = "X-API-KEY", required = false) String apiKeyHeader,
            @RequestHeader(value = "x-api-key", required = false) String apiKeyHeaderLower,
            @RequestBody(required = false) Map<String, Object> body
    ) {
        String key = apiKeyHeader != null && !apiKeyHeader.trim().isEmpty() ? apiKeyHeader : apiKeyHeaderLower;
        String bodyApiKey = body != null ? getStringValue(body, "apiKey", "ApiKey", "api_key", "key") : null;
        if (!isAuthorized(key, bodyApiKey)) {
            return unauthorizedResponse();
        }

        if (body == null) {
            return ResponseEntity.badRequest().body(Map.of("found", false, "message", "JSON body cannot be empty"));
        }

        String po = getStringValue(body, "po", "PO", "poNo", "PoNo", "orderNumber", "OrderNumber");
        String item = getStringValue(body, "item", "Item", "rollItem", "RollItem");
        String colorCode = getStringValue(body, "colorCode", "ColorCode", "color", "Color");
        String colorName = getStringValue(body, "colorName", "ColorName");
        String invoice = getStringValue(body, "invoice", "Invoice", "invoiceNo", "InvoiceNo");
        String batch = getStringValue(body, "batch", "Batch", "batchNo", "BatchNo");
        String rollNo = getStringValue(body, "rollNo", "roll", "RollNo", "Roll", "roll_no");

        return ResponseEntity.ok(qcfbService.getRemarkAndJobs(po, item, colorCode, colorName, invoice, batch, rollNo));
    }

    /**
     * POST /api/qcfb/packing-list/bulk-insert
     * Thêm danh sách cuộn vải vào InlineFBWHPkList kèm tự động kiểm tra chống trùng.
     * Trả về kết quả tối giản: { "success": true, "message": "Thành công" } hoặc báo lỗi hệ thống.
     */
    @PostMapping("/packing-list/bulk-insert")
    public ResponseEntity<?> bulkInsertPackingList(
            @RequestHeader(value = "X-API-KEY", required = false) String apiKeyHeader,
            @RequestHeader(value = "x-api-key", required = false) String apiKeyHeaderLower,
            @RequestBody(required = false) JsonNode bodyNode
    ) {
        String key = apiKeyHeader != null && !apiKeyHeader.trim().isEmpty() ? apiKeyHeader : apiKeyHeaderLower;
        String bodyApiKey = null;
        if (bodyNode != null && bodyNode.has("apiKey")) {
            bodyApiKey = bodyNode.get("apiKey").asText(null);
        }
        if (!isAuthorized(key, bodyApiKey)) {
            return unauthorizedResponse();
        }

        if (bodyNode == null || bodyNode.isNull() || (bodyNode.isArray() && bodyNode.isEmpty())) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", "Request body cannot be empty"));
        }

        try {
            ObjectMapper mapper = com.fasterxml.jackson.databind.json.JsonMapper.builder()
                    .configure(com.fasterxml.jackson.databind.MapperFeature.ACCEPT_CASE_INSENSITIVE_PROPERTIES, true)
                    .configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
                    .build();
            List<PackingListRollItem> rollItems = new ArrayList<>();
            String defaultFactory = null;
            String defaultCreatedBy = null;

            UserDetailsImpl user = getCurrentUser();
            if (user != null) {
                defaultFactory = user.getFactory();
                defaultCreatedBy = user.getUsername();
            }

            if (bodyNode.isArray()) {
                rollItems = mapper.convertValue(bodyNode, new TypeReference<List<PackingListRollItem>>() {});
            } else if (bodyNode.isObject()) {
                PackingListBulkInsertRequest wrapper = mapper.treeToValue(bodyNode, PackingListBulkInsertRequest.class);
                if (wrapper != null) {
                    if (wrapper.getFactory() != null && !wrapper.getFactory().trim().isEmpty()) {
                        defaultFactory = wrapper.getFactory().trim();
                    }
                    if (wrapper.getCreatedBy() != null && !wrapper.getCreatedBy().trim().isEmpty()) {
                        defaultCreatedBy = wrapper.getCreatedBy().trim();
                    }
                    if (wrapper.getItems() != null) {
                        rollItems = wrapper.getItems();
                    }
                }
            }

            Map<String, Object> result = qcfbService.insertBulkPackingList(rollItems, defaultFactory, defaultCreatedBy);
            boolean success = Boolean.TRUE.equals(result.get("success"));
            if (success) {
                return ResponseEntity.ok(result);
            } else {
                return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(result);
            }

        } catch (Exception e) {
            Map<String, Object> err = new HashMap<>();
            err.put("success", false);
            err.put("message", "Internal server error: " + (e.getMessage() != null ? e.getMessage() : e.toString()));
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(err);
        }
    }

    private boolean isAuthorized(String headerKey, String queryOrBodyKey) {
        String provided = (headerKey != null && !headerKey.trim().isEmpty()) ? headerKey.trim() : queryOrBodyKey;
        if (provided != null && expectedApiKey != null && provided.trim().equals(expectedApiKey.trim())) {
            return true;
        }
        // Cho phép user nội bộ đã đăng nhập JWT từ giao diện web
        UserDetailsImpl user = getCurrentUser();
        return user != null;
    }

    private ResponseEntity<?> unauthorizedResponse() {
        Map<String, Object> err = new HashMap<>();
        err.put("found", false);
        err.put("status", 401);
        err.put("error", "Unauthorized");
        err.put("message", "Unauthorized: Invalid or missing X-API-KEY header");
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(err);
    }

    private String getStringValue(Map<String, Object> map, String... keys) {
        for (String key : keys) {
            Object val = map.get(key);
            if (val != null && !val.toString().trim().isEmpty()) {
                return val.toString().trim();
            }
        }
        return null;
    }
}
