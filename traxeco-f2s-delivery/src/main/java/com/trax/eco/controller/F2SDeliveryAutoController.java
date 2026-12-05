package com.trax.eco.controller;

import com.trax.eco.payload.AutoDeliveryDto.*;
import com.trax.eco.payload.PackTypeDto;
import com.trax.eco.payload.response.ApiResponse;
import com.trax.eco.security.annotation.CurrentUser;
import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.F2SDeliveryAutoService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/f2s-delivery/auto")
public class F2SDeliveryAutoController {

    @Autowired
    private F2SDeliveryAutoService autoService;

    @GetMapping("/search-po")
    public ResponseEntity<ApiResponse<List<String>>> searchPOs(
            @RequestParam(defaultValue = "") String poNo,
            @RequestParam(defaultValue = "FGS") String facLine) {

        List<String> listPO = autoService.searchPOs(facLine, poNo);
        return ResponseEntity.ok(ApiResponse.success(listPO));
    }

    @GetMapping("/data")
    public ResponseEntity<ApiResponse<AutoDeliveryDataResponse>> getAutoDeliveryData(
            @RequestParam String poNo,
            @RequestParam(defaultValue = "FGS") String facLine) {

        AutoDeliveryDataResponse data = autoService.getAutoDeliveryData(poNo, facLine);
        return ResponseEntity.ok(ApiResponse.success(data));
    }

    @GetMapping("/check-po-lock")
    public ResponseEntity<ApiResponse<PoLockCheckResponse>> checkPoLock(
            @RequestParam String poNo,
            @RequestParam(defaultValue = "FGS") String facLine) {

        return ResponseEntity.ok(ApiResponse.success(autoService.checkPoLock(facLine, poNo)));
    }

    @PostMapping("/request-unlock-po")
    public ResponseEntity<ApiResponse<String>> requestUnlockPo(
            @RequestParam String poNo,
            @RequestParam(defaultValue = "FGS") String facLine,
            @CurrentUser UserDetailsImpl user) {

        try {
            String requester = user != null ? user.getUsername() : "";
            String res = autoService.requestUnlockPo(facLine, poNo, requester);
            return ResponseEntity.ok(ApiResponse.success("Đã gửi yêu cầu mở khóa PO!", res));
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(400, e.getMessage()));
        }
    }

    @GetMapping("/pack-types")
    public ResponseEntity<ApiResponse<List<PackTypeDto>>> getPackTypes() {
        return ResponseEntity.ok(ApiResponse.success(autoService.getPackTypes()));
    }

    @GetMapping("/validate-crate")
    public ResponseEntity<ApiResponse<ValidateCrateResponse>> validateCrateBarcode(@RequestParam String barcode) {
        return ResponseEntity.ok(ApiResponse.success(autoService.validateCrateBarcode(barcode)));
    }

    @PostMapping("/save")
    public ResponseEntity<ApiResponse<Boolean>> savePackQueue(
            @RequestBody SavePackQueueRequest req,
            @CurrentUser UserDetailsImpl user) {

        req.setUsername(user.getUsername());
        boolean success = autoService.saveDeliveryData(req);

        if (success) {
            return ResponseEntity.ok(ApiResponse.success("Đã lưu và xử lý thành công!", true));
        } else {
            return ResponseEntity.badRequest().body(ApiResponse.error(400, "Xử lý thất bại."));
        }
    }

    @PostMapping("/call-empty-agv")
    public ResponseEntity<ApiResponse<String>> callEmptyAgv(@RequestParam String facLine) {
        String processId = autoService.callEmptyAgv(facLine);
        return ResponseEntity.ok(ApiResponse.success("Đã gọi xe AGV thành công!", processId));
    }

    @GetMapping("/recall-list")
    public ResponseEntity<ApiResponse<List<RecallAgvItemDto>>> getRecallAgvList(@RequestParam String facLine) {
        return ResponseEntity.ok(ApiResponse.success(autoService.getRecallAgvList(facLine)));
    }

    @PostMapping("/recall-agv")
    public ResponseEntity<ApiResponse<String>> recallAgv(@RequestBody RecallAgvRequest req) {
        String processId = autoService.recallAgv(req);
        return ResponseEntity.ok(ApiResponse.success("Đã gọi lại xe AGV thành công!", processId));
    }

    @GetMapping("/line-pending-pos")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getLinePendingPos(@RequestParam String facLine) {
        return ResponseEntity.ok(ApiResponse.success(autoService.getLinePendingPos(facLine)));
    }

    @GetMapping("/output-sewing")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getOutputSewing(
            @RequestParam String poNo,
            @RequestParam String facLine) {

        return ResponseEntity.ok(ApiResponse.success(autoService.getOutputSewing(poNo, facLine)));
    }

    @GetMapping("/quick-history")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getAgvQuickHistory(
            @RequestParam String facLine,
            @RequestParam String fromDate,
            @RequestParam String toDate) {

        return ResponseEntity.ok(ApiResponse.success(autoService.getAgvQuickHistory(facLine, fromDate, toDate)));
    }

    @GetMapping("/plastic-release-log")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getPlasticReleaseLogs(
            @RequestParam(required = false) String fromDate,
            @RequestParam(required = false) String toDate,
            @RequestParam(required = false) String plasticCode,
            @RequestParam(required = false) String facLine,
            @RequestParam(required = false) String poNo,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {

        return ResponseEntity.ok(ApiResponse.success(
                autoService.getPlasticReleaseLogs(fromDate, toDate, plasticCode, facLine, poNo, keyword, page, size)));
    }
}
