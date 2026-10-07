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
     * GET /api/insw/erp/stock-opname — Fetch ERP Stock Opname transactions by category & 5AM Cut-off Date / Date Range
     */
    @GetMapping("/stock-opname")
    public ResponseEntity<?> getStockOpnameData(
            @RequestParam(value = "category", required = false, defaultValue = "wip") String category,
            @RequestParam(value = "targetDate", required = false) String targetDate,
            @RequestParam(value = "fromDate", required = false) String fromDate,
            @RequestParam(value = "toDate", required = false) String toDate,
            @RequestParam(value = "poNumbers", required = false) String poNumbers,
            @RequestParam(value = "poNumber", required = false) String poNumber,
            @RequestParam(value = "itemCodes", required = false) String itemCodes,
            @RequestParam(value = "itemCode", required = false) String itemCode) {
        if ((fromDate == null || fromDate.isEmpty()) && targetDate != null) fromDate = targetDate;
        if ((toDate == null || toDate.isEmpty()) && targetDate != null) toDate = targetDate;
        String combinedPos = poNumbers != null && !poNumbers.trim().isEmpty() ? poNumbers : poNumber;
        String combinedItems = itemCodes != null && !itemCodes.trim().isEmpty() ? itemCodes : itemCode;
        List<Map<String, Object>> data = erpService.getStockOpnameData(category, fromDate, toDate, combinedPos, combinedItems);
        return ResponseEntity.ok(Map.of("success", true, "count", data.size(), "data", data));
    }

    /**
     * GET /api/insw/erp/adjustment — Fetch ERP Movement Journal / Adjustment transactions
     */
    @GetMapping("/adjustment")
    public ResponseEntity<?> getAdjustmentData(
            @RequestParam(value = "targetDate", required = false) String targetDate,
            @RequestParam(value = "fromDate", required = false) String fromDate,
            @RequestParam(value = "toDate", required = false) String toDate,
            @RequestParam(value = "poNumbers", required = false) String poNumbers,
            @RequestParam(value = "poNumber", required = false) String poNumber,
            @RequestParam(value = "itemCodes", required = false) String itemCodes,
            @RequestParam(value = "itemCode", required = false) String itemCode) {
        if ((fromDate == null || fromDate.isEmpty()) && targetDate != null) fromDate = targetDate;
        if ((toDate == null || toDate.isEmpty()) && targetDate != null) toDate = targetDate;
        String combinedPos = poNumbers != null && !poNumbers.trim().isEmpty() ? poNumbers : poNumber;
        String combinedItems = itemCodes != null && !itemCodes.trim().isEmpty() ? itemCodes : itemCode;
        List<Map<String, Object>> data = erpService.getAdjustmentData(fromDate, toDate, combinedPos, combinedItems);
        return ResponseEntity.ok(Map.of("success", true, "count", data.size(), "data", data));
    }
}
