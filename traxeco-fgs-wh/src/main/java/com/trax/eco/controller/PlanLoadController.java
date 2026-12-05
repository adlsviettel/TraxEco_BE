package com.trax.eco.controller;

import com.trax.eco.service.PlanLoadService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/plan-load")

public class PlanLoadController {

    @Autowired
    private PlanLoadService planLoadService;

    @Autowired
    private com.trax.eco.service.FgsAuditTracker auditTracker;

    /**
     * GET /api/plan-load?date=20260313&customer=Adidas
     */
    @GetMapping
    public ResponseEntity<?> getPlanLoad(
            @RequestParam("date") String date,
            @RequestParam(value = "customer", defaultValue = "Adidas") String customer) {
        try {
            var result = planLoadService.getPlanLoad(date, customer);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/comment/{poNo}")
    public ResponseEntity<?> getComment(@PathVariable("poNo") String poNo) {
        try {
            return ResponseEntity.ok(planLoadService.getComment(poNo));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/comment")
    public ResponseEntity<?> saveComment(@RequestBody Map<String, Object> payload) {
        try {
            planLoadService.saveComment(payload);
            auditTracker.log("UPDATE", String.format("Cập nhật PlanLoad PO=%s (Final=%s, Location=%s, InCTN=%s, Comment=%s)", payload.getOrDefault("FullPONo", ""), payload.getOrDefault("Final", ""), payload.getOrDefault("POLocation", ""), payload.getOrDefault("InCTNQty", ""), payload.getOrDefault("Comment1", "")));
            return ResponseEntity.ok(Map.of("message", "Success"));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }
}
