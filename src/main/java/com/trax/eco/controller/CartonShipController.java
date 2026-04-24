package com.trax.eco.controller;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import com.trax.eco.service.CartonShipService;

import java.util.Map;

@RestController
@RequestMapping("/api/shipping")
public class CartonShipController {

    @Autowired
    private CartonShipService service;

    @GetMapping("/unship")
    public ResponseEntity<?> getUnshipInfo(@RequestParam(defaultValue = "1") String facCode) {
        return ResponseEntity.ok(service.getUnshipInfo(facCode));
    }

    @GetMapping("/tracking")
    public ResponseEntity<?> getTruckTracking() {
        return ResponseEntity.ok(service.getTruckTracking());
    }

    @PostMapping("/confirm")
    public ResponseEntity<?> confirmShip(@RequestBody Map<String, Object> payload) {
        try {
            service.confirmShip(payload);
            return ResponseEntity.ok(Map.of("success", true, "message", "Xác nhận xuất hàng thành công"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", e.getMessage()));
        }
    }
}
