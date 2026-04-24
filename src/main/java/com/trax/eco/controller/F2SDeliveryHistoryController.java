package com.trax.eco.controller;

import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.F2SDeliveryHistoryService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/f2s-delivery/history")

public class F2SDeliveryHistoryController {

    @Autowired
    private F2SDeliveryHistoryService historyService;

    /**
     * GET /api/f2s-delivery/history/manual?fromDate=2026-01-01&toDate=2026-03-25
     * Filter: FacLine from user.factory, Comment IS NULL, DateCreate in range
     */
    @GetMapping("/manual")
    public ResponseEntity<?> getManualHistory(
            @RequestParam(required = false) String fromDate,
            @RequestParam(required = false) String toDate,
            @RequestParam(required = false) String poNo,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "100") int size) {
        try {
            UserDetailsImpl user = getCurrentUser();
            // F2S uses Dept (e.g. F2A01) as the line identifier, not Factory
            var result = historyService.getManualHistory(user.getDept(), fromDate, toDate, poNo, page, size);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * GET /api/f2s-delivery/history/auto?fromDate=2026-01-01&toDate=2026-03-25
     * Filter: Factory from user.factory, IsActive = 1, SysCreateDate in range
     */
    @GetMapping("/auto")
    public ResponseEntity<?> getAutoHistory(
            @RequestParam(required = false) String fromDate,
            @RequestParam(required = false) String toDate,
            @RequestParam(required = false) String poNo,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "100") int size) {
        try {
            UserDetailsImpl user = getCurrentUser();
            // F2S uses Dept (e.g. F2A01) as the line identifier, not Factory
            var result = historyService.getAutoHistory(user.getDept(), fromDate, toDate, poNo, page, size);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    private UserDetailsImpl getCurrentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return (UserDetailsImpl) auth.getPrincipal();
    }
}
