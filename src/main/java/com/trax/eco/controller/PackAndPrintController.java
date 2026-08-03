package com.trax.eco.controller;

import com.trax.eco.payload.request.PackAndPrintRequest;
import com.trax.eco.payload.response.ApiResponse;
import com.trax.eco.security.annotation.CurrentUser;
import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.PackAndPrintService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/pack")
public class PackAndPrintController {

    @Autowired
    private PackAndPrintService packAndPrintService;

    @PostMapping("/pack-and-print")
    public ResponseEntity<ApiResponse<Object>> packAndPrint(
            @RequestBody PackAndPrintRequest request,
            @CurrentUser UserDetailsImpl userDetails) {
        
        String createdBy = userDetails.getUsername();
        String factory = userDetails.getFactory() != null ? userDetails.getFactory() : "";
        packAndPrintService.packAndPrint(request, createdBy, factory);
        return ResponseEntity.ok(ApiResponse.success(Map.of("success", true, "message", "Pack and Print completed")));
    }

    @PostMapping("/print-only")
    public ResponseEntity<ApiResponse<Object>> printOnly(
            @RequestBody PackAndPrintRequest request,
            @CurrentUser UserDetailsImpl userDetails) {
        
        String createdBy = userDetails.getUsername();
        String factory = userDetails.getFactory() != null ? userDetails.getFactory() : "";
        packAndPrintService.printOnly(request, createdBy, factory);
        return ResponseEntity.ok(ApiResponse.success(Map.of("success", true, "message", "Print completed")));
    }

    /**
     * Get scan history for a packed carton (by CTNBarCode + PONo, Remark1 IS NULL)
     */
    @GetMapping("/scan-history")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getScanHistory(
            @RequestParam String ctnBarCode, 
            @RequestParam String poNo) {
        
        List<Map<String, Object>> history = packAndPrintService.getScanHistory(ctnBarCode, poNo);
        return ResponseEntity.ok(ApiResponse.success(history));
    }

    /**
     * Get today's pack history for current user
     */
    @GetMapping("/today-history")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getTodayHistory(
            @CurrentUser UserDetailsImpl userDetails) {
        
        List<Map<String, Object>> history = packAndPrintService.getTodayHistory(userDetails.getUsername());
        return ResponseEntity.ok(ApiResponse.success(history));
    }

    /**
     * Get history by factory + date range (ReScan IS NULL)
     */
    @GetMapping("/factory-history")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getFactoryHistory(
            @RequestParam String factory,
            @RequestParam(required = false) String poNo,
            @RequestParam(required = false) String fromDate,
            @RequestParam(required = false) String toDate) {
        
        List<Map<String, Object>> history = packAndPrintService.getHistoryByFactory(factory, poNo, fromDate, toDate);
        return ResponseEntity.ok(ApiResponse.success(history));
    }

    /** GET /api/pack/faclines - distinct FacLine values */
    @GetMapping("/faclines")
    public ResponseEntity<ApiResponse<Object>> getFacLines() {
        return ResponseEntity.ok(ApiResponse.success(packAndPrintService.getDistinctFacLines()));
    }

    /** GET /api/pack/carton-info?ctnSeriNo=xxx - lookup carton info by CTNSeriNo */
    @GetMapping("/carton-info")
    public ResponseEntity<ApiResponse<Object>> getCartonInfo(@RequestParam String ctnSeriNo) {
        var info = packAndPrintService.getCartonInfo(ctnSeriNo);
        if (info == null) {
            return ResponseEntity.ok(ApiResponse.success(java.util.Map.of("found", false)));
        }
        return ResponseEntity.ok(ApiResponse.success(info));
    }
}
