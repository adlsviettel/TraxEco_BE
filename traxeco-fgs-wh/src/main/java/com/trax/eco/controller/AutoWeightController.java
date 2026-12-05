package com.trax.eco.controller;

import com.trax.eco.security.annotation.CurrentUser;
import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.AutoWeightService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/pack/auto-weight")
public class AutoWeightController {

    @Autowired
    private AutoWeightService autoWeightService;

    @PostMapping("/record")
    public ResponseEntity<?> recordWeight(
            @RequestBody Map<String, Object> payload,
            @CurrentUser UserDetailsImpl userDetails) {
        try {
            String username = userDetails != null ? userDetails.getUsername() : "unknown";
            Map<String, Object> result = autoWeightService.recordWeight(payload, username);
            return ResponseEntity.ok(result);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("success", false, "error", e.getMessage()));
        }
    }

    @GetMapping("/today")
    public ResponseEntity<?> getTodayHistory(
            @RequestParam(required = false) String date,
            @RequestParam(required = false) String facNm,
            @RequestParam(defaultValue = "100") int limit) {
        try {
            List<Map<String, Object>> rows = autoWeightService.getTodayHistory(date, facNm, limit);
            return ResponseEntity.ok(Map.of("success", true, "data", rows));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("success", false, "error", e.getMessage()));
        }
    }

    @GetMapping("/tpro-config")
    public ResponseEntity<?> getTProConfig() {
        return ResponseEntity.ok(Map.of("success", true, "data", autoWeightService.getPublicTProConfig()));
    }

    @PostMapping("/retry-tpro")
    public ResponseEntity<?> retryTPro(
            @RequestBody Map<String, Object> payload,
            @CurrentUser UserDetailsImpl userDetails) {
        try {
            String username = userDetails != null ? userDetails.getUsername() : "unknown";
            Map<String, Object> result = autoWeightService.retryTProSync(payload, username);
            return ResponseEntity.ok(Map.of("success", true, "data", result));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("success", false, "error", e.getMessage()));
        }
    }
}
