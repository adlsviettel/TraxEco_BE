package com.trax.eco.controller;

import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.ScanHistoryService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/scan-history")

public class ScanHistoryController {

    @Autowired
    private ScanHistoryService scanHistoryService;

    /**
     * GET /api/scan-history?date=2026-03-13&poNo=xxx&factory=F2&appCode=FGS_WH
     */
    @GetMapping
    public ResponseEntity<?> getScanHistory(
            @RequestParam(required = false) String date,
            @RequestParam(required = false) String poNo,
            @RequestParam(required = false) String factory,
            @RequestParam(defaultValue = "FGS_WH") String appCode) {
        try {
            UserDetailsImpl user = getCurrentUser();
            var result = scanHistoryService.getScanHistory(
                    user.getUsername(),
                    user.getRoleLevel(),
                    user.getFactory(),
                    appCode,
                    date,
                    poNo,
                    factory
            );
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * GET /api/scan-history/summary?date=2026-03-13&poNo=xxx&appCode=FGS_WH
     * If poNo provided, filters by PO (ignores date). Otherwise filters by date.
     */
    @GetMapping("/summary")
    public ResponseEntity<?> getSummary(
            @RequestParam(required = false) String date,
            @RequestParam(required = false) String poNo,
            @RequestParam(defaultValue = "FGS_WH") String appCode) {
        try {
            UserDetailsImpl user = getCurrentUser();
            var result = scanHistoryService.getSummary(
                    user.getUsername(),
                    user.getRoleLevel(),
                    user.getFactory(),
                    appCode,
                    date,
                    poNo
            );
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    /** GET /api/scan-history/po-summary?poNo=xxx — PO summary (Yes button) */
    @GetMapping("/po-summary")
    public ResponseEntity<?> getPoSummary(
            @RequestParam String poNo,
            @RequestParam(defaultValue = "FGS_WH") String appCode) {
        try {
            UserDetailsImpl user = getCurrentUser();
            return ResponseEntity.ok(scanHistoryService.getPoSummary(
                    poNo, user.getUsername(), user.getRoleLevel(),
                    user.getFactory(), appCode));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    /** GET /api/scan-history/po-detail?poNo=xxx — PO CTN detail (No button) */
    @GetMapping("/po-detail")
    public ResponseEntity<?> getPoDetail(
            @RequestParam String poNo,
            @RequestParam(defaultValue = "FGS_WH") String appCode) {
        try {
            UserDetailsImpl user = getCurrentUser();
            return ResponseEntity.ok(scanHistoryService.getPoDetail(
                    poNo, user.getUsername(), user.getRoleLevel(),
                    user.getFactory(), appCode));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * PUT /api/scan-history/factory — Update Factory for a row
     * Body: { "recNo": 123, "factory": "F3" }
     */
    @PutMapping("/factory")
    public ResponseEntity<?> updateFactory(@RequestBody Map<String, Object> body) {
        try {
            int recNo = ((Number) body.get("recNo")).intValue();
            String newFactory = (String) body.get("factory");
            if (newFactory == null || newFactory.isBlank()) {
                return ResponseEntity.badRequest().body(Map.of("error", "Factory is required"));
            }
            scanHistoryService.updateFactory(recNo, newFactory.trim());
            return ResponseEntity.ok(Map.of("message", "Factory updated", "recNo", recNo, "factory", newFactory));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * POST /api/scan-history/delete — Soft-delete rows (batch)
     * Body: { "recNos": [1, 2, 3] }
     */
    @PostMapping("/delete")
    public ResponseEntity<?> softDeleteRows(@RequestBody Map<String, Object> body) {
        try {
            @SuppressWarnings("unchecked")
            List<Integer> recNos = ((List<Number>) body.get("recNos"))
                    .stream().map(Number::intValue).toList();
            if (recNos.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "No rows selected"));
            }
            UserDetailsImpl user = getCurrentUser();
            int affected = scanHistoryService.softDeleteRows(recNos, user.getUsername());
            return ResponseEntity.ok(Map.of("message", "Deleted", "affected", affected));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    private UserDetailsImpl getCurrentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return (UserDetailsImpl) auth.getPrincipal();
    }
}
