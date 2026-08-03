package com.trax.eco.controller;

import com.trax.eco.service.AccessoryWHService;
import com.trax.eco.payload.response.ApiResponse;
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
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> checkResult(
            @RequestParam(required = false) String itemNumber,
            @RequestParam(required = false) String color,
            @RequestParam(required = false) String batchNumber) {
        
        Map<String, Object> result = accessoryWHService.checkResult(itemNumber, color, batchNumber);
        return ResponseEntity.ok(ApiResponse.success(List.of(result)));
    }
}
