package com.trax.eco.controller;

import com.trax.eco.payload.ScanCartonResponse;
import com.trax.eco.payload.TradeLineRequest;
import com.trax.eco.payload.UpdateLocationBatchRequest;
import com.trax.eco.service.UpdateLocationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/location")
public class UpdateLocationController {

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
            return ResponseEntity.ok(updateLocationService.getShelfHierarchy(factory != null ? factory : "F2", poNo));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @GetMapping("/cartons")
    public ResponseEntity<?> getLocationCartons(
            @RequestParam String location,
            @RequestParam(required = false) String factory) {
        try {
            return ResponseEntity.ok(updateLocationService.getCartonsByLocation(location, factory != null ? factory : "F2"));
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
            return ResponseEntity.ok("TradeLine executed successfully");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }
}
