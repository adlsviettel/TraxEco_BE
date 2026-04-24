package com.trax.eco.controller;

import com.trax.eco.payload.AutoDeliveryDto.AutoDeliveryDataResponse;
import com.trax.eco.service.F2SDeliveryAutoService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/f2s-delivery/auto")
public class F2SDeliveryAutoController {

    @Autowired
    private F2SDeliveryAutoService autoService;

    @GetMapping("/search-po")
    public ResponseEntity<List<String>> searchPOs(
            @RequestParam String poNo,
            @RequestParam(defaultValue = "FGS") String facLine) {
            
        List<String> listPO = autoService.searchPOs(facLine, poNo);
        return ResponseEntity.ok(listPO);
    }

    @GetMapping("/data")
    public ResponseEntity<AutoDeliveryDataResponse> getAutoDeliveryData(
            @RequestParam String poNo,
            @RequestParam(defaultValue = "FGS") String facLine) {
            
        AutoDeliveryDataResponse data = autoService.getAutoDeliveryData(poNo, facLine);
        return ResponseEntity.ok(data);
    }

    @GetMapping("/pack-types")
    public ResponseEntity<List<com.trax.eco.payload.PackTypeDto>> getPackTypes() {
        return ResponseEntity.ok(autoService.getPackTypes());
    }

    @GetMapping("/validate-crate")
    public ResponseEntity<Boolean> validateCrateBarcode(@RequestParam String barcode) {
        return ResponseEntity.ok(autoService.validateCrateBarcode(barcode));
    }

    @PostMapping("/save")
    public ResponseEntity<java.util.Map<String, Object>> savePackQueue(@RequestBody com.trax.eco.payload.AutoDeliveryDto.SavePackQueueRequest req) {
        try {
            boolean success = autoService.saveDeliveryData(req);
            return ResponseEntity.ok(java.util.Map.of("success", success, "message", "Đã lưu và xử lý thành công!"));
        } catch (Exception e) {
            return ResponseEntity.ok(java.util.Map.of("success", false, "message", "Lỗi: " + e.getMessage()));
        }
    }
}
