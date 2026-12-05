package com.trax.eco.controller;

import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.FabricInventoryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;

@RestController
@RequestMapping("/api/fabric-wh")

public class FabricInventoryController {

    private static final Logger logger = LoggerFactory.getLogger(FabricInventoryController.class);

    public static class RollDisabledException extends RuntimeException {
        public RollDisabledException() { super("ROLL_DISABLED"); }
    }

    @Autowired
    private FabricInventoryService fabricInventoryService;

    @Autowired
    private com.trax.eco.service.PermissionService permissionService;

    /**
     * GET /api/fabric-wh/inventory?invoiceNo=&orderNumber=&rollItem=&color=&batchNo=&rollNo=
     * Factory is extracted from the authenticated user's JWT.
     */
    @GetMapping("/inventory")
    public ResponseEntity<?> getInventory(
            @RequestParam(required = false) String invoiceNo,
            @RequestParam(required = false) String orderNumber,
            @RequestParam(required = false) String rollItem,
            @RequestParam(required = false) String color,
            @RequestParam(required = false) String batchNo,
            @RequestParam(required = false) String rollNo,
            @RequestParam(required = false) String barCode) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl userDetails = (UserDetailsImpl) auth.getPrincipal();
            String factory = userDetails.getFactory() != null ? userDetails.getFactory() : "";

            // SuperAdmin (roleLevel 0) and Admin (roleLevel 1) get ALL data
            Integer roleLevel = userDetails.getRoleLevel();
            boolean isAdminOrAbove = (roleLevel != null && roleLevel <= 1);
            String effectiveFactory = isAdminOrAbove ? null : factory;

            List<Map<String, Object>> data = fabricInventoryService.getInventory(
                    effectiveFactory, invoiceNo, orderNumber, rollItem, color, batchNo, rollNo, barCode);

            return ResponseEntity.ok(Map.of("data", data, "total", data.size()));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/dashboard-stats")
    public ResponseEntity<?> getDashboardStats() {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl userDetails = (UserDetailsImpl) auth.getPrincipal();
            String factory = userDetails.getFactory() != null ? userDetails.getFactory() : "";

            Integer roleLevel = userDetails.getRoleLevel();
            boolean isAdminOrAbove = (roleLevel != null && roleLevel <= 1);
            String effectiveFactory = isAdminOrAbove ? null : factory;

            Map<String, Object> stats = fabricInventoryService.getDashboardStats(effectiveFactory);
            return ResponseEntity.ok(stats);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * GET /api/fabric-wh/issue-fabric/scan-roll?qrCode=XYZ
     * Scan roll and perform validations using optimized query.
     * Permission bypass: SuperAdmin/Admin always bypass, OR user has CanBypassCheck=1 on fb_issue.
     */
    @GetMapping("/issue-fabric/scan-roll")
    public ResponseEntity<?> scanFabricRoll(
            @RequestParam String qrCode,
            @RequestParam(required = false, defaultValue = "Issue") String issueType) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl userDetails = (UserDetailsImpl) auth.getPrincipal();
            String factory = userDetails.getFactory() != null ? userDetails.getFactory() : "A1A";
            
            // Check bypass: Admin/SuperAdmin always bypass, or user has dedicated Bypass on fb_issue
            Integer roleLevel = userDetails.getRoleLevel();
            boolean isAdminOrAbove = (roleLevel != null && roleLevel <= 1);
            Map<String, Boolean> perms = permissionService.getBypassPermissions(
                userDetails.getUsername(), com.trax.eco.service.PermissionService.PAGE_ISSUE_FABRIC
            );

            boolean bypassQC = isAdminOrAbove || perms.getOrDefault("bypassQC", false);
            boolean bypassLab = isAdminOrAbove || perms.getOrDefault("bypassLabTest", false);
            boolean bypassRelax = isAdminOrAbove || perms.getOrDefault("bypassRelax", false);
            boolean bypassSunrise = isAdminOrAbove || perms.getOrDefault("bypassSunrise", false);

            Map<String, Object> data = fabricInventoryService.scanFabricRoll(factory, qrCode, issueType, bypassQC, bypassLab, bypassRelax, bypassSunrise);
            return ResponseEntity.ok(data);
        } catch (IllegalArgumentException e) {
            // Business logic validation error
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * POST /api/fabric-wh/issue-fabric/batch-issue
     * Batch save issued rolls replacing the legacy InlineFBRollIssued logic.
     */
    @PostMapping("/issue-fabric/batch-issue")
    public ResponseEntity<?> batchIssueFabric(@RequestBody Map<String, Object> payload) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl userDetails = (UserDetailsImpl) auth.getPrincipal();
            String factory = userDetails.getFactory() != null ? userDetails.getFactory() : "A1A";
            String username = userDetails.getUsername();

            @SuppressWarnings("unchecked")
            List<Map<String, Object>> rolls = (List<Map<String, Object>>) payload.get("rolls");
            boolean isRecut = Boolean.TRUE.equals(payload.get("isRecut"));
            String issueType = payload.get("issueType") != null ? payload.get("issueType").toString() : "Issue";
            String targetFactory = payload.get("targetFactory") != null ? payload.get("targetFactory").toString() : "";
            String comment = payload.get("comment") != null ? payload.get("comment").toString() : "";

            if (rolls == null || rolls.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "No rolls provided for issue/transfer."));
            }

            List<Map<String, Object>> newQrs = fabricInventoryService.batchIssue(rolls, username, factory, isRecut, issueType, targetFactory, comment);
            
            String msg = "ChangeFac".equalsIgnoreCase(issueType) 
                    ? "Đã điều chuyển xưởng thành công cho " + rolls.size() + " cuộn vải." 
                    : "Đã chốt phiếu xuất kho thành công cho " + rolls.size() + " cuộn vải.";
                    
            return ResponseEntity.ok(Map.of("message", msg, "newQrs", newQrs));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * GET /api/fabric-wh/target-factories
     * Fetch list of target factories for transfer, excluding user's own factory.
     */
    @GetMapping("/target-factories")
    public ResponseEntity<?> getTargetFactories() {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl userDetails = (UserDetailsImpl) auth.getPrincipal();
            String userFactory = userDetails.getFactory() != null ? userDetails.getFactory() : "A1A";

            List<String> factories = fabricInventoryService.getTargetFactories(userFactory);
            return ResponseEntity.ok(factories);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * GET /api/fabric-wh/putaway/scan-roll
     */
    @GetMapping("/putaway/scan-roll")
    public ResponseEntity<?> scanRollForPutaway(@RequestParam String qrCode) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl userDetails = (UserDetailsImpl) auth.getPrincipal();
            String facCode = userDetails.getFactory() != null ? userDetails.getFactory() : "F2";
            String username = userDetails.getUsername();

            Map<String, Object> data = fabricInventoryService.scanRollForPutaway(qrCode, username, facCode);
            return ResponseEntity.ok(data);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * GET /api/fabric-wh/shelf-locations
     * Fetch list of shelf locations for the current user's factory.
     */
    @GetMapping("/shelf-locations")
    public ResponseEntity<?> getShelfLocations() {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl userDetails = (UserDetailsImpl) auth.getPrincipal();
            // Default to 'F2' if not provided (depending on environment/configuration)
            String facCode = userDetails.getFactory() != null ? userDetails.getFactory() : "F2";

            List<Map<String, Object>> locations = fabricInventoryService.getShelfLocations(facCode);
            return ResponseEntity.ok(locations);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * GET /api/fabric-wh/packing-list?invoiceNo=&po=&item=&color=&lot=&roll=
     */
    @GetMapping("/packing-list")
    public ResponseEntity<?> getPackingList(
            @RequestParam(required = false) String invoiceNo,
            @RequestParam(required = false) String po,
            @RequestParam(required = false) String item,
            @RequestParam(required = false) String color,
            @RequestParam(required = false) String lot,
            @RequestParam(required = false) String roll,
            @RequestParam(required = false) String barCode) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl userDetails = (UserDetailsImpl) auth.getPrincipal();
            String factory = userDetails.getFactory() != null ? userDetails.getFactory() : "A1A";

            List<Map<String, Object>> data = fabricInventoryService.getPackingList(
                    invoiceNo, po, item, color, lot, roll, barCode, factory);

            return ResponseEntity.ok(data);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/packing-list/pick-qc")
    public ResponseEntity<?> pickQcPackingList(@RequestBody Map<String, Object> payload) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl userDetails = (UserDetailsImpl) auth.getPrincipal();
            @SuppressWarnings("unchecked")
            List<String> qrCodes = (List<String>) payload.get("qrCodes");
            if (qrCodes == null || qrCodes.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "qrCodes is required"));
            }
            int updated = fabricInventoryService.pickQcPackingList(qrCodes, userDetails.getUsername());
            return ResponseEntity.ok(Map.of("message", "Đã cập nhật trạng thái Pick QC cho " + updated + " cuộn vải!", "updated", updated));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/print-qr")
    public ResponseEntity<?> getPrintQrCodeData(
            @RequestParam(required = false) String invoiceNo,
            @RequestParam(required = false) String po,
            @RequestParam(required = false) String item,
            @RequestParam(required = false) String color,
            @RequestParam(required = false) String lot,
            @RequestParam(required = false) String roll,
            @RequestParam(required = false) String barCode) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl userDetails = (UserDetailsImpl) auth.getPrincipal();
            String factory = userDetails.getFactory() != null ? userDetails.getFactory() : "A1A";

            List<Map<String, Object>> data = fabricInventoryService.getPrintQrCodeData(
                    factory, invoiceNo, po, item, color, lot, roll, barCode);

            return ResponseEntity.ok(data);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/print-qr/mark-printed")
    public ResponseEntity<?> markQrCodesAsPrinted(@RequestBody Map<String, Object> payload) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl userDetails = (UserDetailsImpl) auth.getPrincipal();
            String username = userDetails.getUsername();
            String userFactory = userDetails.getFactory() != null ? userDetails.getFactory() : "A1A";

            @SuppressWarnings("unchecked")
            List<Number> recNosRaw = (List<Number>) payload.get("recNos");
            if (recNosRaw == null || recNosRaw.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "Vui lòng chọn ít nhất 1 dòng"));
            }
            List<Integer> recNos = recNosRaw.stream()
                .map(Number::intValue).collect(java.util.stream.Collectors.toList());

            @SuppressWarnings("unchecked")
            List<Map<String, Object>> overridesObj = (List<Map<String, Object>>) payload.get("overrides");
            Map<Integer, Float> overrides = new java.util.HashMap<>();
            if (overridesObj != null) {
                for (Map<String, Object> o : overridesObj) {
                    overrides.put(((Number) o.get("RecNo")).intValue(), ((Number) o.get("TargetBalance")).floatValue());
                }
            }

            @SuppressWarnings("unchecked")
            List<Map<String, Object>> focObj = (List<Map<String, Object>>) payload.get("focOverrides");
            Map<Integer, Float> focOverrides = new java.util.HashMap<>();
            if (focObj != null) {
                for (Map<String, Object> f : focObj) {
                    if (f.get("RecNo") != null && f.get("FoC_ExYrds") != null) {
                        focOverrides.put(((Number) f.get("RecNo")).intValue(), ((Number) f.get("FoC_ExYrds")).floatValue());
                    }
                }
            }

            String labelFormat = payload.get("labelFormat") != null ? payload.get("labelFormat").toString() : "normal";
            int copies = payload.get("copies") instanceof Number ? ((Number) payload.get("copies")).intValue() : 1;
            boolean bold = Boolean.TRUE.equals(payload.get("bold"));
            int qrScale = payload.get("qrScale") instanceof Number ? ((Number) payload.get("qrScale")).intValue() : 6;
            String printMode = payload.get("printMode") != null ? payload.get("printMode").toString() : "browser";
            String printerIp = payload.get("printerIp") != null ? payload.get("printerIp").toString() : "";

            Map<String, Object> result = fabricInventoryService.markQrCodesAsPrinted(
                    recNos, overrides, focOverrides, username, userFactory,
                    labelFormat, copies, bold, qrScale, printMode, printerIp);
            if ("CONFLICT".equals(result.get("status"))) {
                return ResponseEntity.status(409).body(result);
            }
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/print-qr/print-temp")
    public ResponseEntity<?> printTempQr(@RequestBody Map<String, Object> payload) {
        try {
            @SuppressWarnings("unchecked")
            List<String> invoices = (List<String>) payload.get("invoices");
            if (invoices == null || invoices.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "Vui lòng cung cấp danh sách InvoiceNo"));
            }
            int copies = payload.get("copies") instanceof Number ? ((Number) payload.get("copies")).intValue() : 1;
            boolean bold = Boolean.TRUE.equals(payload.get("bold"));
            int qrScale = payload.get("qrScale") instanceof Number ? ((Number) payload.get("qrScale")).intValue() : 6;
            String printMode = payload.get("printMode") != null ? payload.get("printMode").toString() : "browser";
            String printerIp = payload.get("printerIp") != null ? payload.get("printerIp").toString() : "";

            Map<String, Object> result = fabricInventoryService.printTempInvoiceQr(
                    invoices, copies, bold, qrScale, printMode, printerIp);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/packing-list/upload")
    public ResponseEntity<?> uploadPackingList(@RequestBody List<Map<String, String>> records, 
                                               @RequestParam(required = false, defaultValue = "false") boolean isSupplier) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            String username = ((UserDetailsImpl) auth.getPrincipal()).getUsername();

            fabricInventoryService.uploadPackingList(records, username, isSupplier);
            return ResponseEntity.ok(Map.of("message", "Upload thành công " + records.size() + " dòng dữ liệu!"));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", "Lỗi Upload: " + e.getMessage()));
        }
    }

    @DeleteMapping("/packing-list/{recNo}")
    public ResponseEntity<?> deletePackingListRecord(@PathVariable("recNo") int recNo) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            String username = ((UserDetailsImpl) auth.getPrincipal()).getUsername();
            fabricInventoryService.deletePackingListRecords(java.util.List.of(recNo), username);
            return ResponseEntity.ok(Map.of("message", "Đã xóa thành công dòng RecNo " + recNo));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/packing-list/delete-bulk")
    public ResponseEntity<?> deletePackingListBulk(@RequestBody Map<String, Object> payload) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            String username = ((UserDetailsImpl) auth.getPrincipal()).getUsername();
            @SuppressWarnings("unchecked")
            List<Integer> recNos = ((List<Number>) payload.get("recNos")).stream()
                .map(Number::intValue).collect(java.util.stream.Collectors.toList());
            if (recNos.isEmpty()) return ResponseEntity.badRequest().body(Map.of("error", "Không có dòng nào được chọn"));
            fabricInventoryService.deletePackingListRecords(recNos, username);
            return ResponseEntity.ok(Map.of("message", "Đã xóa thành công " + recNos.size() + " dòng!"));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/issue-report/delete-bulk")
    public ResponseEntity<?> deleteIssueReportBulk(@RequestBody Map<String, Object> payload) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl user = (UserDetailsImpl) auth.getPrincipal();
            String username = user.getUsername();
            String factory = user.getFactory() != null ? user.getFactory() : "A1A";
            
            @SuppressWarnings("unchecked")
            List<Integer> recNos = ((List<Number>) payload.get("recNos")).stream()
                .map(Number::intValue).collect(java.util.stream.Collectors.toList());
            if (recNos.isEmpty()) return ResponseEntity.badRequest().body(Map.of("error", "No rows selected"));
            
            int successCount = 0;
            for (int recNo : recNos) {
                boolean ok = fabricInventoryService.updateIssueQty(recNo, 0.0, username, factory);
                if (ok) successCount++;
            }
            return ResponseEntity.ok(Map.of("success", true, "message", "Deleted " + successCount + " issue records"));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/inventory/update-comment")
    public ResponseEntity<?> updateInventoryComment(@RequestBody Map<String, Object> payload) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            String username = ((UserDetailsImpl) auth.getPrincipal()).getUsername();

            String qrCode = (String) payload.get("qrCode");
            String comment = (String) payload.get("comment");
            if (qrCode == null) throw new IllegalArgumentException("Vui lòng cung cấp QrCode");

            fabricInventoryService.updateCommentByQrCode(qrCode, comment, username);
            return ResponseEntity.ok(Map.of("message", "Updated comment successfully"));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/inventory/update-wh-location")
    public ResponseEntity<?> updateInventoryWHLocation(@RequestBody Map<String, Object> payload) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            String username = ((UserDetailsImpl) auth.getPrincipal()).getUsername();

            String qrCode = (String) payload.get("qrCode");
            String location = (String) payload.get("location");
            if (qrCode == null) throw new IllegalArgumentException("Vui lòng cung cấp QrCode");

            fabricInventoryService.updateWHLocationByQrCode(qrCode, location, username);
            return ResponseEntity.ok(Map.of("message", "Updated WH-Location successfully"));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @PutMapping("/packing-list/{recNo}")
    public ResponseEntity<?> updatePackingListField(@PathVariable("recNo") int recNo, @RequestBody Map<String, Object> payload) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl userDetails = (UserDetailsImpl) auth.getPrincipal();
            String username = userDetails.getUsername();

            String field = (String) payload.get("field");
            Object value = payload.get("value");
            boolean forceEnable = payload.containsKey("forceEnable") && (Boolean) payload.get("forceEnable");
            
            fabricInventoryService.updatePackingListField(recNo, field, value, username, forceEnable);
            return ResponseEntity.ok(Map.of("message", "Updated successfully"));
        } catch (RollDisabledException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                "requiresConfirmation", true,
                "message", "Cuộn vải này đã disable. Bạn có muốn hiển thị lại với số Yard vừa nhập không ?"
            ));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", "Internal Server Error: " + e.getMessage()));
        }
    }

    @GetMapping("/config-mapping")
    public ResponseEntity<?> getConfigMapping(@RequestParam String moduleType) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl userDetails = (UserDetailsImpl) auth.getPrincipal();
            String username = userDetails.getUsername(); // using employeeCode theoretically but inside UserDetails it's getUsername()

            String jsonAttr = fabricInventoryService.getConfigMapping(username, moduleType);
            return ResponseEntity.ok(Map.of("mappingJson", jsonAttr != null ? jsonAttr : ""));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/config-mapping")
    public ResponseEntity<?> saveConfigMapping(@RequestBody Map<String, Object> payload) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl userDetails = (UserDetailsImpl) auth.getPrincipal();
            String username = userDetails.getUsername();

            String moduleType = (String) payload.get("moduleType");
            String mappingJson = (String) payload.get("mappingJson");

            if (moduleType == null || mappingJson == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "Vui lòng truyền moduleType và mappingJson"));
            }

            fabricInventoryService.saveConfigMapping(username, moduleType, mappingJson);
            return ResponseEntity.ok(Map.of("message", "Lưu mapping thành công!"));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/packing-list/check-duplicates")
    public ResponseEntity<?> checkDuplicates(@RequestBody List<Map<String, String>> records) {
        try {
            List<Integer> existingIndexes = fabricInventoryService.checkDuplicateRolls(records);
            return ResponseEntity.ok(Map.of("existingIndexes", existingIndexes));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * GET /api/fabric-wh/location-history?rollNameId=xxx
     */
    @GetMapping("/location-history")
    public ResponseEntity<?> getLocationHistory(@RequestParam String rollNameId) {
        try {
            List<Map<String, Object>> data = fabricInventoryService.getLocationHistory(rollNameId);
            return ResponseEntity.ok(data);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * POST /api/fabric-wh/delete
     * Soft-delete: sets Remark = '<username>-<datetime>' on InlineFBRollDataDtl
     * Body: { "recNos": [1, 2, 3] }
     */
    @PostMapping("/delete")
    public ResponseEntity<?> softDeleteRolls(@RequestBody Map<String, Object> body) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl user = (UserDetailsImpl) auth.getPrincipal();

            @SuppressWarnings("unchecked")
            List<Number> recNos = (List<Number>) body.get("recNos");
            if (recNos == null || recNos.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "recNos is required"));
            }

            List<Integer> ids = recNos.stream().map(Number::intValue).toList();
            int affected = fabricInventoryService.softDeleteRolls(ids, user.getUsername());
            return ResponseEntity.ok(Map.of("message", "Deleted " + affected + " record(s)", "affected", affected));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * POST /api/fabric-wh/location/update
     * Body: { "qrCodes": ["A", "B"], "newLocation": "loc" }
     */
    @PostMapping("/location/update")
    public ResponseEntity<?> updateLocation(@RequestBody Map<String, Object> body) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl user = (UserDetailsImpl) auth.getPrincipal();
            
            @SuppressWarnings("unchecked")
            List<String> qrCodes = (List<String>) body.get("qrCodes");
            String newLocation = (String) body.get("newLocation");
            if (qrCodes == null || qrCodes.isEmpty() || newLocation == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "qrCodes and newLocation are required"));
            }
            
            fabricInventoryService.changeLocation(qrCodes, newLocation, user.getUsername(), user.getFactory());
            return ResponseEntity.ok(Map.of("message", "Location updated successfully"));
        } catch (Exception e) {
            logger.error("Error in fabric-wh operation", e);
            return ResponseEntity.status(500).body(Collections.singletonMap("error", e.getMessage() != null ? e.getMessage() : e.toString()));
        }
    }

    /**
     * POST /api/fabric-wh/balance/update
     * Body: { "recNo": 123, "balance": 0.5, "isZero": false }
     */
    @PostMapping("/balance/update")
    public ResponseEntity<?> updateBalance(@RequestBody Map<String, Object> body) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl user = (UserDetailsImpl) auth.getPrincipal();
            
            Object recNoObj = body.get("recNo");
            Object balanceObj = body.get("balance");
            Object isZeroObj = body.get("isZero");
            
            if (recNoObj == null || balanceObj == null || isZeroObj == null) {
                return ResponseEntity.badRequest().body(Collections.singletonMap("error", "recNo, balance, and isZero are required"));
            }
            
            int recNo = ((Number) recNoObj).intValue();
            float balance = ((Number) balanceObj).floatValue();
            boolean isZero = (Boolean) isZeroObj;
            
            fabricInventoryService.editBalance(recNo, balance, isZero, user.getUsername());
            return ResponseEntity.ok(Collections.singletonMap("message", "Balance updated successfully"));
        } catch (Exception e) {
            logger.error("Error in fabric-wh operation", e);
            String errorMsg = e.getMessage() != null ? e.getMessage() : e.toString();
            return ResponseEntity.status(500).body(Collections.singletonMap("error", errorMsg));
        }
    }

    @PostMapping("/length/update")
    public ResponseEntity<?> updateLength(@RequestBody Map<String, Object> body) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl user = (UserDetailsImpl) auth.getPrincipal();
            
            Object recNoObj = body.get("recNo");
            Object lengthObj = body.get("length");
            
            if (recNoObj == null || lengthObj == null) {
                return ResponseEntity.badRequest().body(Collections.singletonMap("error", "recNo and length are required"));
            }
            
            int recNo = ((Number) recNoObj).intValue();
            float length = ((Number) lengthObj).floatValue();
            
            fabricInventoryService.editLength(recNo, length, user.getUsername());
            return ResponseEntity.ok(Collections.singletonMap("message", "Length updated successfully"));
        } catch (Exception e) {
            logger.error("Error in fabric-wh operation", e);
            String errorMsg = e.getMessage() != null ? e.getMessage() : e.toString();
            return ResponseEntity.status(500).body(Collections.singletonMap("error", errorMsg));
        }
    }

    /**
     * GET /api/fabric-wh/pallets
     */
    @GetMapping("/pallets")
    public ResponseEntity<?> getPallets() {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl user = (UserDetailsImpl) auth.getPrincipal();
            List<Map<String, String>> data = fabricInventoryService.getPalletList(user.getFactory() != null ? user.getFactory() : "");
            return ResponseEntity.ok(data);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * GET /api/fabric-wh/audit-logs
     */
    @GetMapping("/audit-logs")
    public ResponseEntity<?> getAuditLogs(
            @RequestParam(required = false, defaultValue = "") String fromDate,
            @RequestParam(required = false, defaultValue = "") String toDate) {
        try {
            return ResponseEntity.ok(fabricInventoryService.getAuditLogs(fromDate, toDate));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * GET /api/fabric-wh/relax
     */
    @GetMapping("/relax")
    public ResponseEntity<?> getRelaxReport(
            @RequestParam(required = false, defaultValue = "") String fromDate,
            @RequestParam(required = false, defaultValue = "") String toDate) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl user = (UserDetailsImpl) auth.getPrincipal();
            String factory = user.getFactory() != null ? user.getFactory() : "A1A";
            
            List<Map<String, Object>> data = fabricInventoryService.getRelaxReport(factory, fromDate, toDate);
            return ResponseEntity.ok(data);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/relax/scan")
    public ResponseEntity<?> scanForRelax(@RequestParam String qrCode) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl user = (UserDetailsImpl) auth.getPrincipal();
            String username = user.getUsername();
            String factory = user.getFactory() != null ? user.getFactory() : "A1A";

            Map<String, Object> data = fabricInventoryService.scanForRelax(qrCode, username, factory);
            return ResponseEntity.ok(data);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * GET /api/fabric-wh/issue-report
     */
    @GetMapping("/issue-report")
    public ResponseEntity<?> getIssueReport(
            @RequestParam(required = false, defaultValue = "") String fromDate,
            @RequestParam(required = false, defaultValue = "") String toDate,
            @RequestParam(required = false) String invoiceNo,
            @RequestParam(required = false) String orderNumber,
            @RequestParam(required = false) String rollItem,
            @RequestParam(required = false) String color,
            @RequestParam(required = false) String batchNo,
            @RequestParam(required = false) String rollNo,
            @RequestParam(required = false) String jobNo) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl user = (UserDetailsImpl) auth.getPrincipal();
            String factory = user.getFactory() != null ? user.getFactory() : "A1A";
            
            List<Map<String, Object>> data = fabricInventoryService.getIssueReport(
                    factory, fromDate, toDate, invoiceNo, orderNumber, rollItem, color, batchNo, rollNo, jobNo);
            return ResponseEntity.ok(data);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/issue-report/update-job")
    public ResponseEntity<?> updateIssueJobs(@RequestBody Map<String, Object> body) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl user = (UserDetailsImpl) auth.getPrincipal();

            @SuppressWarnings("unchecked")
            List<Number> recNosRaw = (List<Number>) body.get("recNos");
            String newJob = body.get("newJob") != null ? body.get("newJob").toString().trim() : "";
            if (recNosRaw == null || recNosRaw.isEmpty() || newJob.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "recNos and newJob are required"));
            }
            List<Integer> recNos = recNosRaw.stream().map(Number::intValue).collect(java.util.stream.Collectors.toList());
            int updated = fabricInventoryService.updateIssueJobBulk(recNos, newJob, user.getUsername(), user.getFactory());
            return ResponseEntity.ok(Map.of("message", "Đã cập nhật Job thành công cho " + updated + " dòng xuất kho!", "updated", updated));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * PUT /api/fabric-wh/issue-report/qty
     */
    @PutMapping("/issue-report/qty")
    public ResponseEntity<?> updateIssueQty(@RequestBody Map<String, Object> body) {
        try {
            Object recNoObj = body.get("recNo");
            Object qtyObj = body.get("qtyOut");
            
            if (recNoObj == null || qtyObj == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "recNo and qtyOut are required"));
            }
            
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl user = (UserDetailsImpl) auth.getPrincipal();
            
            int recNo = ((Number) recNoObj).intValue();
            double qtyOut = ((Number) qtyObj).doubleValue();
            
            boolean success = fabricInventoryService.updateIssueQty(recNo, qtyOut, user.getUsername(), user.getFactory());
            if (success) {
                return ResponseEntity.ok(Map.of("message", "Quantity updated successfully"));
            } else {
                return ResponseEntity.status(404).body(Map.of("error", "Record not found"));
            }
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/relax/update-time")
    public ResponseEntity<?> updateRelaxTime(@RequestBody Map<String, Object> body) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl user = (UserDetailsImpl) auth.getPrincipal();
            
            Object recNoObj = body.get("recNo");
            Object qrCodeObj = body.get("qrCode");
            Object newDateTimeObj = body.get("newDateTime");
            
            if (recNoObj == null || qrCodeObj == null || newDateTimeObj == null) {
                 return ResponseEntity.badRequest().body(Collections.singletonMap("error", "recNo, qrCode, and newDateTime are required"));
            }
            
            int recNo = ((Number) recNoObj).intValue();
            String qrCode = qrCodeObj.toString();
            String newDateTime = newDateTimeObj.toString();
            
            fabricInventoryService.updateRelaxTime(recNo, qrCode, newDateTime, user.getUsername());
            return ResponseEntity.ok(Collections.singletonMap("message", "Relax time updated successfully"));
        } catch (Exception e) {
            logger.error("Error in fabric-wh operation", e);
            return ResponseEntity.status(500).body(Collections.singletonMap("error", e.getMessage() != null ? e.getMessage() : e.toString()));
        }
    }

    @GetMapping("/relax/history")
    public ResponseEntity<?> getRelaxHistory() {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl userDetails = (UserDetailsImpl) auth.getPrincipal();
            String username = userDetails.getUsername();
            String facCode = userDetails.getFactory() != null ? userDetails.getFactory() : "F2";

            List<Map<String, Object>> data = fabricInventoryService.getRelaxHistory(username, facCode);
            return ResponseEntity.ok(data);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/relax/start")
    public ResponseEntity<?> startRelaxTime(@RequestBody Map<String, String> payload) {
        try {
            String qrCode = payload.get("qrCode");
            if (qrCode == null || qrCode.trim().isEmpty()) {
                throw new IllegalArgumentException("Vui lòng cung cấp qrCode.");
            }
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl userDetails = (UserDetailsImpl) auth.getPrincipal();
            String username = userDetails.getUsername();
            String facCode = userDetails.getFactory() != null ? userDetails.getFactory() : "F2";

            fabricInventoryService.startRelaxTime(qrCode, username, facCode);
            return ResponseEntity.ok(Map.of("message", "Đã lưu giờ bắt đầu xả vải"));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/relax/end")
    public ResponseEntity<?> endRelaxAndSaveMeasurement(@RequestBody Map<String, Object> payload) {
        try {
            String qrCode = (String) payload.get("qrCode");
            if (qrCode == null || qrCode.trim().isEmpty()) {
                throw new IllegalArgumentException("Vui lòng cung cấp qrCode.");
            }
            
            double widthB = payload.containsKey("widthBegin") ? Double.parseDouble(payload.get("widthBegin").toString()) : 0;
            double widthM = payload.containsKey("widthMiddle") ? Double.parseDouble(payload.get("widthMiddle").toString()) : 0;
            double widthE = payload.containsKey("widthEnd") ? Double.parseDouble(payload.get("widthEnd").toString()) : 0;
            double actualYard = payload.containsKey("actualYard") ? Double.parseDouble(payload.get("actualYard").toString()) : 0;

            fabricInventoryService.endRelaxAndSaveMeasurement(qrCode, widthB, widthM, widthE, actualYard);
            return ResponseEntity.ok(Map.of("message", "Đã lưu kết quả đo đạc xả vải"));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/relax/cancel-old")
    public ResponseEntity<?> cancelOldRelax(@RequestBody Map<String, Object> payload) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl userDetails = (UserDetailsImpl) auth.getPrincipal();
            
            String qrCode = (String) payload.get("qrCode");
            if (qrCode == null || qrCode.trim().isEmpty()) {
                throw new IllegalArgumentException("Vui lòng cung cấp qrCode.");
            }
            String username = userDetails.getUsername();
            fabricInventoryService.cancelOldRelax(qrCode, username);
            return ResponseEntity.ok(Map.of("message", "Đã huỷ phiên xả cũ thành công"));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * GET /api/fabric-wh/check-result?itemNumber=xxx&color=xxx&batchNumber=xxx
     * Check inspection result (Pass/Fail) for a given Item/Color/Batch combination.
     * SQL query will be plugged in later; currently returns hardcoded "Pass".
     */
    @GetMapping("/check-result")
    public ResponseEntity<?> checkResult(
            @RequestParam(required = false) String itemNumber,
            @RequestParam(required = false) String color,
            @RequestParam(required = false) String batchNumber) {
        try {
            Map<String, Object> result = fabricInventoryService.checkResult(itemNumber, color, batchNumber);
            return ResponseEntity.ok(Map.of(
                "code", 200,
                "msg", "success",
                "data", List.of(result)
            ));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("code", 400, "msg", e.getMessage(), "data", List.of()));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("code", 500, "msg", e.getMessage(), "data", List.of()));
        }
    }

    @PostMapping("/relax/delete")
    public ResponseEntity<?> deleteRelax(@RequestBody Map<String, Object> body) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl user = (UserDetailsImpl) auth.getPrincipal();

            @SuppressWarnings("unchecked")
            List<String> qrCodes = (List<String>) body.get("qrCodes");
            @SuppressWarnings("unchecked")
            List<Number> recNosRaw = (List<Number>) body.get("recNos");

            if (qrCodes != null && !qrCodes.isEmpty()) {
                fabricInventoryService.deleteRelaxRecords(qrCodes, user.getUsername());
                return ResponseEntity.ok(Collections.singletonMap("message", "Deleted " + qrCodes.size() + " relax record(s)"));
            }
            if (recNosRaw != null && !recNosRaw.isEmpty()) {
                List<Integer> recNos = recNosRaw.stream().map(Number::intValue).collect(java.util.stream.Collectors.toList());
                int affected = fabricInventoryService.deleteRelaxByRecNos(recNos, user.getUsername());
                return ResponseEntity.ok(Map.of("message", "Deleted " + affected + " relax record(s)", "affected", affected));
            }
            return ResponseEntity.badRequest().body(Collections.singletonMap("error", "qrCodes or recNos is required"));
        } catch (Exception e) {
            logger.error("Error in fabric-wh operation", e);
            return ResponseEntity.status(500).body(Collections.singletonMap("error", e.getMessage() != null ? e.getMessage() : e.toString()));
        }
    }

    @PostMapping("/relax/shift-time")
    public ResponseEntity<?> shiftRelaxTime(@RequestBody Map<String, Object> body) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl user = (UserDetailsImpl) auth.getPrincipal();

            @SuppressWarnings("unchecked")
            List<Number> recNosRaw = (List<Number>) body.get("recNos");
            Object deltaObj = body.get("deltaHours");
            if (recNosRaw == null || recNosRaw.isEmpty() || deltaObj == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "recNos and deltaHours are required"));
            }
            List<Integer> recNos = recNosRaw.stream().map(Number::intValue).collect(java.util.stream.Collectors.toList());
            int deltaHours = ((Number) deltaObj).intValue();
            int updated = fabricInventoryService.shiftRelaxTime(recNos, deltaHours, user.getUsername());
            return ResponseEntity.ok(Map.of("message", "Đã dịch giờ xả (" + (deltaHours > 0 ? "+" : "") + deltaHours + "h) cho " + updated + " cuộn!", "updated", updated));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/relax/summary")
    public ResponseEntity<?> getRelaxSummary(
            @RequestParam(required = false, defaultValue = "") String fromDate,
            @RequestParam(required = false, defaultValue = "") String toDate) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl user = (UserDetailsImpl) auth.getPrincipal();
            String factory = user.getFactory() != null ? user.getFactory() : "A1A";
            List<Map<String, Object>> rows = fabricInventoryService.getRelaxSummary(factory, fromDate, toDate);
            return ResponseEntity.ok(rows);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/customers")
    public ResponseEntity<?> getCustomers() {
        try {
            return ResponseEntity.ok(fabricInventoryService.getCustomers());
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/factories")
    public ResponseEntity<?> getFactories() {
        try {
            return ResponseEntity.ok(fabricInventoryService.getAllFactories());
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/issue-fabric/kanban")
    public ResponseEntity<?> getKanbanList(@RequestParam(required = false, defaultValue = "") String search) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl user = (UserDetailsImpl) auth.getPrincipal();
            String factory = user.getFactory() != null ? user.getFactory() : "A1A";
            return ResponseEntity.ok(fabricInventoryService.getKanbanList(factory, search));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/issue-fabric/jobs-suggest")
    public ResponseEntity<?> suggestJobs(@RequestParam(required = false, defaultValue = "") String q) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl user = (UserDetailsImpl) auth.getPrincipal();
            String factory = user.getFactory() != null ? user.getFactory() : "A1A";
            return ResponseEntity.ok(fabricInventoryService.suggestJobs(factory, q));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/inventory-all")
    public ResponseEntity<?> getInventoryAll(
            @RequestParam(required = false) String invoiceNo,
            @RequestParam(required = false) String orderNumber,
            @RequestParam(required = false) String rollItem,
            @RequestParam(required = false) String color,
            @RequestParam(required = false) String batchNo,
            @RequestParam(required = false) String rollNo,
            @RequestParam(required = false) String factory) {
        try {
            return ResponseEntity.ok(fabricInventoryService.getInventoryAll(
                    factory, invoiceNo, orderNumber, rollItem, color, batchNo, rollNo));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/pickout-info")
    public ResponseEntity<?> getPickOutInfo(@RequestParam(required = false) String factory) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            UserDetailsImpl user = (UserDetailsImpl) auth.getPrincipal();
            String effectiveFac = (factory != null && !factory.trim().isEmpty())
                    ? factory.trim()
                    : (user.getRoleLevel() != null && user.getRoleLevel() <= 1 ? "" : (user.getFactory() != null ? user.getFactory() : ""));
            return ResponseEntity.ok(fabricInventoryService.getPickOutInfo(effectiveFac));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/erp-dimensions")
    public ResponseEntity<?> getErpDimensions(
            @RequestParam String orderNumber,
            @RequestParam String rollItem) {
        try {
            return ResponseEntity.ok(fabricInventoryService.getErpDimensions(orderNumber, rollItem));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }
}

