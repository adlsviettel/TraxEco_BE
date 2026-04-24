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

    /**
     * GET /api/plan-load?date=20260313&customer=Adidas
     */
    @GetMapping
    public ResponseEntity<?> getPlanLoad(
            @RequestParam String date,
            @RequestParam(defaultValue = "Adidas") String customer) {
        try {
            var result = planLoadService.getPlanLoad(date, customer);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }
}
