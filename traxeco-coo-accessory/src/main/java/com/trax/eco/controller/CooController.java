package com.trax.eco.controller;

import com.trax.eco.service.CooService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

@RestController
@RequestMapping("/api/coo")
@RequiredArgsConstructor
public class CooController {

    private final CooService cooService;

    @PostMapping("/import/customs")
    public ResponseEntity<?> importCustoms(@RequestParam("file") MultipartFile[] files) {
        try {
            for (MultipartFile file : files) {
                cooService.importCustomsData(file);
            }
            return ResponseEntity.ok(Map.of("message", "Imported customs data successfully"));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.badRequest().body(Map.of("error", "Error importing customs data: " + e.getMessage()));
        }
    }

    @PostMapping("/import/consumption")
    public ResponseEntity<?> importConsumption(@RequestParam("file") MultipartFile[] files) {
        try {
            for (MultipartFile file : files) {
                cooService.importConsumptionData(file);
            }
            return ResponseEntity.ok(Map.of("message", "Imported consumption data successfully"));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.badRequest().body(Map.of("error", "Error importing consumption data: " + e.getMessage()));
        }
    }

    @GetMapping("/erp-materials")
    public ResponseEntity<?> getErpMaterials(@RequestParam("poNumber") String poNumber) {
        try {
            return ResponseEntity.ok(cooService.getErpMaterialsWithTiming(poNumber));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(java.util.Map.of("error", e.getMessage() != null ? e.getMessage() : e.toString()));
        }
    }

    @GetMapping("/scale/read-lan")
    public ResponseEntity<?> readScaleLan(
            @RequestParam(value = "scaleIp", defaultValue = "192.168.1.150") String scaleIp,
            @RequestParam(value = "port", defaultValue = "8100") int port) {
        try {
            return ResponseEntity.ok(cooService.readScaleLan(scaleIp, port));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(java.util.Map.of("error", e.getMessage() != null ? e.getMessage() : e.toString()));
        }
    }

    @GetMapping("/customs")
    public ResponseEntity<?> getCustomsData(
            @RequestParam(value = "search", required = false) String search,
            @RequestParam(value = "limit", required = false) Integer limit,
            @RequestParam(value = "page", required = false) Integer page,
            @RequestParam(value = "size", required = false) Integer size,
            @RequestParam(value = "dateFilter", required = false) String dateFilter) {
        try {
            if (page != null) {
                return ResponseEntity.ok(cooService.getCustomsDataPaged(search, page, size != null ? size : 50, dateFilter));
            }
            return ResponseEntity.ok(cooService.getCustomsDataList(search, limit));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(java.util.Map.of("error", e.getMessage() != null ? e.getMessage() : e.toString()));
        }
    }

    @GetMapping("/consumption")
    public ResponseEntity<?> getConsumptionData(
            @RequestParam(value = "search", required = false) String search,
            @RequestParam(value = "limit", required = false) Integer limit,
            @RequestParam(value = "page", required = false) Integer page,
            @RequestParam(value = "size", required = false) Integer size,
            @RequestParam(value = "dateFilter", required = false) String dateFilter) {
        try {
            if (page != null) {
                return ResponseEntity.ok(cooService.getConsumptionDataPaged(search, page, size != null ? size : 50, dateFilter));
            }
            return ResponseEntity.ok(cooService.getConsumptionDataList(search, limit));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(java.util.Map.of("error", e.getMessage() != null ? e.getMessage() : e.toString()));
        }
    }
}
