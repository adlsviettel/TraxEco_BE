package com.trax.eco.controller;

import com.trax.eco.dto.PoPackingStatusDTO;
import com.trax.eco.payload.response.ApiResponse;
import com.trax.eco.service.F2SPoPackingStatusService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/f2s-delivery/po-status")
public class F2SPoPackingStatusController {

    @Autowired
    private F2SPoPackingStatusService packingService;

    @GetMapping
    public ResponseEntity<ApiResponse<List<PoPackingStatusDTO>>> getPackingStatus(@RequestParam("po") String po) {
        if (po == null || po.isEmpty()) {
            throw new IllegalArgumentException("PO number is required");
        }
        List<PoPackingStatusDTO> data = packingService.getPackingStatusByPo(po);
        return ResponseEntity.ok(ApiResponse.success(data));
    }

    @GetMapping("/crates")
    public ResponseEntity<ApiResponse<Object>> getPlasticCrates(@RequestParam("po") String po) {
        if (po == null || po.isEmpty()) {
            throw new IllegalArgumentException("PO number is required");
        }
        return ResponseEntity.ok(ApiResponse.success(packingService.getPlasticCratesByPo(po)));
    }

    @GetMapping("/cartons")
    public ResponseEntity<ApiResponse<Object>> getCartonDetails(@RequestParam("po") String po) {
        if (po == null || po.isEmpty()) {
            throw new IllegalArgumentException("PO number is required");
        }
        return ResponseEntity.ok(ApiResponse.success(packingService.getCartonDetailsByPo(po)));
    }

    @PostMapping("/sync-crates")
    public ResponseEntity<ApiResponse<Object>> syncCrates(@RequestParam("po") String po) {
        if (po == null || po.isEmpty()) {
            throw new IllegalArgumentException("PO number is required");
        }
        int rowsAffected = packingService.syncPlasticCrates(po);
        return ResponseEntity.ok(ApiResponse.success(java.util.Map.of("message", "Synced " + rowsAffected + " records.", "rows", rowsAffected)));
    }

    @GetMapping("/search-po")
    public ResponseEntity<ApiResponse<List<String>>> searchPoNumbers(@RequestParam("query") String query) {
        if (query == null || query.length() < 2) {
            return ResponseEntity.ok(ApiResponse.success(java.util.List.of()));
        }
        return ResponseEntity.ok(ApiResponse.success(packingService.searchPoNumbers(query)));
    }
}
