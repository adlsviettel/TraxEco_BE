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
@RequestMapping("/api/f2s-delivery/receive")
public class F2SDeliveryReceiveController {

    @Autowired
    private F2SDeliveryScanService scanService;

    /**
     * Lấy danh sách hàng giao chờ nhận
     * GET /api/f2s-delivery/receive/pending?factory=F1&page=0&size=50
     */
    @GetMapping("/pending")
    public ResponseEntity<ApiResponse<Object>> getPendingReceive(
            @RequestParam String factory,
            @RequestParam(required = false) String po,
            @RequestParam(required = false) String job,
            @RequestParam(required = false) String line,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        
        var result = scanService.getPendingReceive(factory, po, job, line, page, size);
        return ResponseEntity.ok(ApiResponse.success(result));
    }

    /**
     * Xác nhận nhận hàng kho
     * POST /api/f2s-delivery/receive/confirm
     * Body: { "barcode": "...", "actualQty": 100 }
     */
    @PostMapping("/confirm")
    public ResponseEntity<ApiResponse<Void>> confirmReceive(
            @RequestBody Map<String, Object> payload,
            @CurrentUser UserDetailsImpl user) {
        
        Object barcodeObj = payload.get("barcode");
        Object actualQtyObj = payload.get("actualQty");
        
        if (barcodeObj == null || actualQtyObj == null) {
            throw new IllegalArgumentException("Missing barcode or actualQty");
        }
        
        String barcode = barcodeObj.toString();
        String username = user.getUsername();

        int actualQty;
        try {
            actualQty = Integer.parseInt(actualQtyObj.toString().trim());
            if (actualQty < 0) {
                return ResponseEntity.badRequest().body(ApiResponse.error(400, "Số lượng thực nhận không được là số âm"));
            }
        } catch (NumberFormatException e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(400, "Số lượng thực nhận phải là số nguyên hợp lệ (không được chứa số âm hoặc số thập phân)"));
        }

        int rows = scanService.confirmReceive(barcode, String.valueOf(actualQty), username);
        if (rows > 0) {
            return ResponseEntity.ok(ApiResponse.success("Đã xác nhận nhận hàng", null));
        } else {
            return ResponseEntity.status(404).body(ApiResponse.error(404, "Không tìm thấy dữ liệu để cập nhật"));
        }
    }

    /**
     * Lấy lịch sử cập nhật số lượng của một dòng
     * GET /api/f2s-delivery/receive/{barcode}/history
     */
    @GetMapping("/{barcode}/history")
    public ResponseEntity<ApiResponse<Object>> getReceiveHistory(@PathVariable("barcode") String barcode) {
        var history = scanService.getReceiveHistory(barcode);
        return ResponseEntity.ok(ApiResponse.success(history));
    }
}
