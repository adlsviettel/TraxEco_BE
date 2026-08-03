package com.trax.eco.controller;

import com.trax.eco.entity.SmartWHLabelDetails;
import com.trax.eco.service.LabelConfigService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v2/label-config")
@CrossOrigin(origins = "*", allowedHeaders = "*")
public class LabelConfigController {

    @Autowired
    private LabelConfigService service;

    @GetMapping
    public ResponseEntity<?> getAllConfigs() {
        try {
            return ResponseEntity.ok(Map.of("code", 200, "msg", "success", "data", service.getAllConfigs()));
        } catch (Exception e) {
            return ResponseEntity.ok(Map.of("code", 500, "msg", e.getMessage()));
        }
    }

    @PostMapping
    public ResponseEntity<?> saveConfig(@RequestBody SmartWHLabelDetails config) {
        try {
            SmartWHLabelDetails saved = service.saveConfig(config);
            return ResponseEntity.ok(Map.of("code", 200, "msg", "success", "data", saved));
        } catch (Exception e) {
            return ResponseEntity.ok(Map.of("code", 500, "msg", e.getMessage()));
        }
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> deleteConfig(@PathVariable("id") Integer id) {
        try {
            service.deleteConfig(id);
            return ResponseEntity.ok(Map.of("code", 200, "msg", "success"));
        } catch (Exception e) {
            return ResponseEntity.ok(Map.of("code", 500, "msg", e.getMessage()));
        }
    }

    @GetMapping("/po-config-info/{poNo}")
    public ResponseEntity<?> getPoConfigInfo(@PathVariable("poNo") String poNo) {
        try {
            return ResponseEntity.ok(Map.of("code", 200, "success", true, "data", service.getPoConfigInfo(poNo)));
        } catch (Exception e) {
            return ResponseEntity.ok(Map.of("code", 500, "msg", e.getMessage(), "success", false));
        }
    }

    @PostMapping("/po-manual-config")
    public ResponseEntity<?> savePoManualConfig(@RequestBody Map<String, String> payload) {
        try {
            String poNo = payload.get("poNo");
            String customerInitial = payload.get("customerInitial");
            String portOfDestination = payload.get("portOfDestination");
            String customerCoNo = payload.get("customerCoNo");
            String ultimateCustomerCoNo = payload.get("ultimateCustomerCoNo");
            
            if (poNo == null || poNo.trim().isEmpty()) {
                return ResponseEntity.badRequest().body("PO No is required");
            }
            
            service.savePoManualConfig(poNo, customerInitial, portOfDestination, customerCoNo, ultimateCustomerCoNo);
            return ResponseEntity.ok(Map.of("message", "Lưu cấu hình thủ công cho PO thành công!"));
        } catch (Exception e) {
            return ResponseEntity.ok(Map.of("code", 500, "msg", e.getMessage()));
        }
    }

    @GetMapping("/shipping-marks")
    public ResponseEntity<?> getShippingMarks() {
        try {
            return ResponseEntity.ok(Map.of("code", 200, "success", true, "data", service.getShippingMarks()));
        } catch (Exception e) {
            return ResponseEntity.ok(Map.of("code", 500, "msg", e.getMessage(), "success", false));
        }
    }
}
