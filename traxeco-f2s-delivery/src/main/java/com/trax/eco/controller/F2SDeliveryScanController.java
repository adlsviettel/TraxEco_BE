package com.trax.eco.controller;

import com.trax.eco.payload.response.ApiResponse;
import com.trax.eco.security.annotation.CurrentUser;
import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.F2SDeliveryScanService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/f2s-delivery/scan")
public class F2SDeliveryScanController {

    @Autowired
    private F2SDeliveryScanService scanService;

    @GetMapping("/po")
    public ResponseEntity<ApiResponse<Object>> getListPO(
            @RequestParam String searchValue,
            @CurrentUser UserDetailsImpl user) {
        
        String facLine = user.getDept(); // Pấy Dept làm FacLine
        var result = scanService.getListPO(facLine, searchValue);
        return ResponseEntity.ok(ApiResponse.success(result));
    }

    @GetMapping("/so")
    public ResponseEntity<ApiResponse<Object>> getListSO(
            @RequestParam String searchValue,
            @CurrentUser UserDetailsImpl user) {
        
        String facLine = user.getDept();
        var result = scanService.getListSO(facLine, searchValue);
        return ResponseEntity.ok(ApiResponse.success(result));
    }

    @GetMapping("/po-details")
    public ResponseEntity<ApiResponse<Object>> getDetailsPO(
            @RequestParam String po,
            @CurrentUser UserDetailsImpl user) {
        
        String facLine = user.getDept();
        var result = scanService.getDetailsPO(facLine, po);
        return ResponseEntity.ok(ApiResponse.success(result));
    }

    @GetMapping("/so-details")
    public ResponseEntity<ApiResponse<Object>> getDetailsSO(
            @RequestParam String so,
            @CurrentUser UserDetailsImpl user) {
        
        String facLine = user.getDept();
        var result = scanService.getDetailsSO(facLine, so);
        return ResponseEntity.ok(ApiResponse.success(result));
    }

    /**
     * POST /api/f2s-delivery/scan/confirm
     * Body: { "xmlData": "<root><row ... /></root>" }
     */
    @PostMapping("/confirm")
    public ResponseEntity<ApiResponse<Object>> confirmDelivery(
            @RequestBody Map<String, String> payload,
            @CurrentUser UserDetailsImpl user) {
        
        String xmlData = payload.get("xmlData");
        if (xmlData == null || xmlData.isEmpty()) {
            throw new IllegalArgumentException("Missing xmlData in payload");
        }

        String username = user.getUsername(); // @pExporter passes logged in user

        var result = scanService.confirmDelivery(username, xmlData);
        return ResponseEntity.ok(ApiResponse.success(result));
    }

    /**
     * POST /api/f2s-delivery/scan/update-delete
     * Body: { "action": 0 or 1, "xmlData": "<root><row>...</row></root>" }
     * action=0 -> Xóa, action=1 -> Sửa
     */
    @PostMapping("/update-delete")
    public ResponseEntity<ApiResponse<Object>> updateOrDeleteDelivery(
            @RequestBody Map<String, Object> payload,
            @CurrentUser UserDetailsImpl user) {
        
        Object actionObj = payload.get("action");
        String xmlData = (String) payload.get("xmlData");

        if (actionObj == null || xmlData == null || xmlData.isEmpty()) {
            throw new IllegalArgumentException("Missing action or xmlData");
        }

        int action = Integer.parseInt(actionObj.toString());
        String username = user.getUsername();

        var result = scanService.updateOrDeleteDelivery(action, xmlData, username);
        return ResponseEntity.ok(ApiResponse.success(result));
    }

    @GetMapping("/line-pos")
    public ResponseEntity<ApiResponse<Object>> getAllLinePOs(@CurrentUser UserDetailsImpl user) {
        return ResponseEntity.ok(ApiResponse.success(scanService.getAllLinePOs(user.getDept())));
    }

    @GetMapping("/job-data")
    public ResponseEntity<ApiResponse<Object>> getJobData(
            @RequestParam String job,
            @CurrentUser UserDetailsImpl user) {
        return ResponseEntity.ok(ApiResponse.success(scanService.getJobData(user.getDept(), job)));
    }

    @PostMapping("/update-qty")
    public ResponseEntity<ApiResponse<Object>> updateQtyByRecNo(
            @RequestBody Map<String, Object> payload,
            @CurrentUser UserDetailsImpl user) {
        int recNo = Integer.parseInt(String.valueOf(payload.get("recNo")));
        int qty = Integer.parseInt(String.valueOf(payload.get("qty")));
        return ResponseEntity.ok(ApiResponse.success(scanService.updateQtyByRecNo(recNo, qty, user.getUsername())));
    }

    @PostMapping("/verify-importer")
    public ResponseEntity<ApiResponse<Object>> verifyImporter(
            @RequestBody Map<String, String> payload,
            @CurrentUser UserDetailsImpl user) {
        String staffId = payload.getOrDefault("username", "").trim();
        String password = payload.getOrDefault("password", "").trim();
        return ResponseEntity.ok(ApiResponse.success(scanService.verifyImporter(user.getDept(), staffId, password)));
    }

    @GetMapping("/factory-lines")
    public ResponseEntity<ApiResponse<Object>> getFactoryLines(@CurrentUser UserDetailsImpl user) {
        return ResponseEntity.ok(ApiResponse.success(scanService.getFactoryLines(user.getDept())));
    }

    @PostMapping("/finalize-sign")
    @SuppressWarnings("unchecked")
    public ResponseEntity<ApiResponse<Object>> finalizeWithSignatures(
            @RequestBody Map<String, Object> payload,
            @CurrentUser UserDetailsImpl user) {
        String importerId = payload.get("importerId") != null ? String.valueOf(payload.get("importerId")) : "";
        String remark = payload.get("remark") != null ? String.valueOf(payload.get("remark")) : "";
        String exporterSign = payload.get("exporterSignBase64") != null ? String.valueOf(payload.get("exporterSignBase64")) : "";
        String importerSign = payload.get("importerSignBase64") != null ? String.valueOf(payload.get("importerSignBase64")) : "";
        java.util.List<Object> rawRecNos = (java.util.List<Object>) payload.get("recNos");
        java.util.List<Integer> recNos = new java.util.ArrayList<>();
        if (rawRecNos != null) {
            for (Object o : rawRecNos) {
                recNos.add(Integer.parseInt(String.valueOf(o)));
            }
        }
        return ResponseEntity.ok(ApiResponse.success(scanService.finalizeWithSignatures(
                user.getDept(), user.getUsername(), importerId, remark, recNos, exporterSign, importerSign
        )));
    }

    @GetMapping("/manual-history")
    public ResponseEntity<ApiResponse<Object>> searchManualHistoryPopup(
            @RequestParam(defaultValue = "0") int action,
            @RequestParam String fromDate,
            @RequestParam String toDate,
            @RequestParam(defaultValue = "") String po,
            @CurrentUser UserDetailsImpl user) {
        return ResponseEntity.ok(ApiResponse.success(
                scanService.searchManualHistoryPopup(user.getDept(), action, fromDate, toDate, po)
        ));
    }
}
