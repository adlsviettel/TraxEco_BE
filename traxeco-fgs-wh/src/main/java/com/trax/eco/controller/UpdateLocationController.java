package com.trax.eco.controller;

import com.trax.eco.payload.ScanCartonResponse;
import com.trax.eco.payload.TradeLineRequest;
import com.trax.eco.payload.UpdateLocationBatchRequest;
import com.trax.eco.service.UpdateLocationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/location")
public class UpdateLocationController {
    @org.springframework.beans.factory.annotation.Autowired
    private com.trax.eco.service.FgsAuditTracker auditTracker;

    @Autowired
    private UpdateLocationService updateLocationService;

    /**
     * Fetch FGS shelf layout from InlineWH location master tables
     */
    @GetMapping("/shelves")
    public ResponseEntity<?> getShelves(
            @RequestParam(required = false) String factory,
            @RequestParam(required = false) String poNo) {
        try {
            return ResponseEntity.ok(updateLocationService.getShelfHierarchy(factory != null ? factory : "", poNo));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    /**
     * Save / update FGS warehouse map layout (zones, labels, cells, deletions)
     */
    @PostMapping("/shelves/save")
    public ResponseEntity<?> saveShelves(@RequestBody Map<String, Object> payload) {
        try {
            var res = updateLocationService.saveShelfLayout(payload);
            auditTracker.log("UPDATE", "Lưu sơ đồ kệ Bản đồ kho (Warehouse Map)");
            return ResponseEntity.ok(res);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage() != null ? e.getMessage() : "Failed to save shelf layout"));
        }
    }

    @GetMapping("/cartons")
    public ResponseEntity<?> getLocationCartons(
            @RequestParam String location,
            @RequestParam(required = false) String factory) {
        try {
            return ResponseEntity.ok(updateLocationService.getCartonsByLocation(location, factory != null ? factory : ""));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    /**
     * Scan barcode: calls SP InlineFGsWHScanCTN, returns carton info + PkList + CurLocation.
     */
    @GetMapping("/scan")
    public ResponseEntity<?> scanCarton(
            @RequestParam String barcode,
            @RequestParam(required = false) String username,
            @RequestParam(required = false) String factory) {
        try {
            ScanCartonResponse info = updateLocationService.scanCartonForLocation(barcode, username, factory);
            return ResponseEntity.ok(info);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    /**
     * Batch save locations - each carton has its own shelf + pallet.
     */
    @PostMapping("/update")
    public ResponseEntity<?> updateLocations(@RequestBody UpdateLocationBatchRequest request) {
        try {
            int count = updateLocationService.saveLocationsBatch(request.getItems());
            auditTracker.log("UPDATE", "Cập nhật vị trí kệ cho " + count + " thùng");
            return ResponseEntity.ok("Updated " + count + " cartons successfully");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    /**
     * TradeLine: Trả ra (mode=2Ln) / Nhận lại (mode=null)
     */
    @PostMapping("/tradeline")
    public ResponseEntity<?> tradeLine(@RequestBody TradeLineRequest request) {
        try {
            updateLocationService.tradeLine(request.getBarcodes(), request.getTradeMode());
            auditTracker.log("UPDATE", "TradeLine (mode=" + request.getTradeMode() + ") cho " + (request.getBarcodes() != null ? request.getBarcodes().size() : 0) + " thùng");
            return ResponseEntity.ok("TradeLine executed successfully");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }
}
