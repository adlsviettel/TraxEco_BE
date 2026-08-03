package com.trax.eco.controller;

import com.trax.eco.service.InswErpService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/insw/erp")
public class InswErpController {

    @Autowired
    private InswErpService erpService;

    /**
     * GET /api/insw/erp/stock-opname — Fetch ERP Stock Opname transactions by category & 5AM Cut-off Date
     */
    @GetMapping("/stock-opname")
    public ResponseEntity<?> getStockOpnameData(
            @RequestParam(value = "category", required = false, defaultValue = "wip") String category,
            @RequestParam(value = "targetDate", required = false) String targetDate) {
        List<Map<String, Object>> data = erpService.getStockOpnameData(category, targetDate);
        return ResponseEntity.ok(Map.of("success", true, "count", data.size(), "data", data));
    }

    /**
     * GET /api/insw/erp/adjustment — Fetch ERP Movement Journal / Adjustment transactions
     */
    @GetMapping("/adjustment")
    public ResponseEntity<?> getAdjustmentData(
            @RequestParam(value = "targetDate", required = false) String targetDate) {
        List<Map<String, Object>> data = erpService.getAdjustmentData(targetDate);
        return ResponseEntity.ok(Map.of("success", true, "count", data.size(), "data", data));
    }
}
