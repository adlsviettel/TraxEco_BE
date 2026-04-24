package com.trax.eco.controller;

import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.F2SDeliveryScanService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/f2s-delivery/receive")
public class F2SDeliveryReceiveController {

    @Autowired
    private F2SDeliveryScanService scanService;

    private UserDetailsImpl getCurrentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof UserDetailsImpl) {
            return (UserDetailsImpl) auth.getPrincipal();
        }
        throw new RuntimeException("Unauthorized or missing credentials");
    }

    /**
     * Lấy danh sách hàng giao chờ nhận
     * GET /api/f2s-delivery/receive/pending?factory=F1&page=0&size=50
     */
    @GetMapping("/pending")
    public ResponseEntity<?> getPendingReceive(
            @RequestParam String factory,
            @RequestParam(required = false) String po,
            @RequestParam(required = false) String job,
            @RequestParam(required = false) String line,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        try {
            var result = scanService.getPendingReceive(factory, po, job, line, page, size);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * Xác nhận nhận hàng kho
     * POST /api/f2s-delivery/receive/confirm
     * Body: { "barcode": "...", "actualQty": 100 }
     */
    @PostMapping("/confirm")
    public ResponseEntity<?> confirmReceive(@RequestBody Map<String, Object> payload) {
        try {
            Object barcodeObj = payload.get("barcode");
            Object actualQtyObj = payload.get("actualQty");
            
            if (barcodeObj == null || actualQtyObj == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "Missing barcode or actualQty"));
            }
            String barcode = barcodeObj.toString();

            UserDetailsImpl user = getCurrentUser();
            String username = user.getUsername();

            int rows = scanService.confirmReceive(barcode, actualQtyObj.toString(), username);
            if (rows > 0) {
                return ResponseEntity.ok(Map.of("success", true, "message", "Đã xác nhận nhận hàng"));
            } else {
                return ResponseEntity.status(404).body(Map.of("error", "Không tìm thấy dữ liệu để cập nhật"));
            }
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * Lấy lịch sử cập nhật số lượng của một dòng
     * GET /api/f2s-delivery/receive/{barcode}/history
     */
    @GetMapping("/{barcode}/history")
    public ResponseEntity<?> getReceiveHistory(@PathVariable String barcode) {
        try {
            var history = scanService.getReceiveHistory(barcode);
            return ResponseEntity.ok(Map.of("success", true, "data", history));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }
}
