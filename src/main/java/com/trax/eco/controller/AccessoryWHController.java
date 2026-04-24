package com.trax.eco.controller;

import com.trax.eco.service.AccessoryWHService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/accessory-wh")
public class AccessoryWHController {

    @Autowired
    private AccessoryWHService accessoryWHService;

    /**
     * GET /api/accessory-wh/check-result?itemNumber=xxx&color=xxx&batchNumber=xxx
     * Check inspection result (Pass/Fail) for a given Item/Color/Batch combination.
     * SQL query will be plugged in later; currently returns hardcoded "Pass".
     */
    @GetMapping("/check-result")
    public ResponseEntity<?> checkResult(
            @RequestParam(required = false) String itemNumber,
            @RequestParam(required = false) String color,
            @RequestParam(required = false) String batchNumber) {
        try {
            Map<String, Object> result = accessoryWHService.checkResult(itemNumber, color, batchNumber);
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
}
