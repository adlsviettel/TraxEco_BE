package com.trax.eco.controller;

import com.trax.eco.dto.CooErpMaterialDTO;
import com.trax.eco.payload.response.ApiResponse;
import com.trax.eco.service.CooService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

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
            return ResponseEntity.ok(ApiResponse.success("Imported customs data successfully", null));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.badRequest().body(ApiResponse.error(400, "Error importing customs data: " + e.getMessage()));
        }
    }

    @PostMapping("/import/consumption")
    public ResponseEntity<?> importConsumption(@RequestParam("file") MultipartFile[] files) {
        try {
            for (MultipartFile file : files) {
                cooService.importConsumptionData(file);
            }
            return ResponseEntity.ok(ApiResponse.success("Imported consumption data successfully", null));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.badRequest().body(ApiResponse.error(400, "Error importing consumption data: " + e.getMessage()));
        }
    }

    @GetMapping("/erp-materials")
    public ResponseEntity<?> getErpMaterials(@RequestParam String poNumber) {
        try {
            return ResponseEntity.ok(cooService.getErpMaterialsWithTiming(poNumber));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(java.util.Map.of("error", e.getMessage() != null ? e.getMessage() : e.toString()));
        }
    }

    @GetMapping("/scale/read-lan")
    public ResponseEntity<?> readScaleLan(
            @RequestParam(defaultValue = "192.168.1.150") String scaleIp,
            @RequestParam(defaultValue = "8100") int port) {
        try {
            return ResponseEntity.ok(cooService.readScaleLan(scaleIp, port));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(java.util.Map.of("error", e.getMessage() != null ? e.getMessage() : e.toString()));
        }
    }

    @GetMapping("/customs")
    public ResponseEntity<?> getCustomsData(@RequestParam(required = false) String search, @RequestParam(required = false) Integer limit) {
        try {
            return ResponseEntity.ok(cooService.getCustomsDataList(search, limit));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(java.util.Map.of("error", e.getMessage() != null ? e.getMessage() : e.toString()));
        }
    }

    @GetMapping("/consumption")
    public ResponseEntity<?> getConsumptionData(@RequestParam(required = false) String search, @RequestParam(required = false) Integer limit) {
        try {
            return ResponseEntity.ok(cooService.getConsumptionDataList(search, limit));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(java.util.Map.of("error", e.getMessage() != null ? e.getMessage() : e.toString()));
        }
    }
}
