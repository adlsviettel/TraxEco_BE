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
            return ResponseEntity.ok(Map.of("message", "L\u01b0u c\u1ea5u h\u00ecnh th\u1ee7 c\u00f4ng cho PO th\u00e0nh c\u00f4ng!"));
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

    @PostMapping("/shipping-marks")
    public ResponseEntity<?> createShippingMark(@RequestBody Map<String, Object> payload) {
        try {
            Integer requestedId = null;
            Object rawId = payload.get("shippingMarkId");
            if (rawId != null && !rawId.toString().trim().isEmpty()) {
                requestedId = Integer.parseInt(rawId.toString().trim());
            }
            String pic = payload.get("shippingMarkPicture") != null ? payload.get("shippingMarkPicture").toString() : "";
            Map<String, Object> created = service.createShippingMark(requestedId, pic);
            return ResponseEntity.ok(Map.of("code", 200, "success", true, "msg", "Th\u00eam lo\u1ea1i nh\u00e3n th\u00e0nh c\u00f4ng!", "data", created));
        } catch (Exception e) {
            return ResponseEntity.ok(Map.of("code", 500, "msg", e.getMessage(), "success", false));
        }
    }

    @PutMapping("/shipping-marks/{id}")
    public ResponseEntity<?> updateShippingMark(@PathVariable("id") Integer id, @RequestBody Map<String, Object> payload) {
        try {
            String pic = payload.get("shippingMarkPicture") != null ? payload.get("shippingMarkPicture").toString() : "";
            Map<String, Object> updated = service.updateShippingMark(id, pic);
            return ResponseEntity.ok(Map.of("code", 200, "success", true, "msg", "C\u1eadp nh\u1eadt lo\u1ea1i nh\u00e3n th\u00e0nh c\u00f4ng!", "data", updated));
        } catch (Exception e) {
            return ResponseEntity.ok(Map.of("code", 500, "msg", e.getMessage(), "success", false));
        }
    }

    @DeleteMapping("/shipping-marks/{id}")
    public ResponseEntity<?> deleteShippingMark(@PathVariable("id") Integer id) {
        try {
            service.deleteShippingMark(id);
            return ResponseEntity.ok(Map.of("code", 200, "success", true, "msg", "X\u00f3a lo\u1ea1i nh\u00e3n th\u00e0nh c\u00f4ng!"));
        } catch (Exception e) {
            return ResponseEntity.ok(Map.of("code", 500, "msg", e.getMessage(), "success", false));
        }
    }
}