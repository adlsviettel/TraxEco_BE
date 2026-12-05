package com.trax.eco.controller;

import com.trax.eco.payload.response.ApiResponse;
import com.trax.eco.payload.response.PackingPlanResponse;
import com.trax.eco.security.annotation.CurrentUser;
import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.PackingPlanService;
import com.trax.eco.service.PackingPlanUploadService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/packing-plan")
public class PackingPlanController {

    @Autowired
    private PackingPlanService packingPlanService;

    @Autowired
    private PackingPlanUploadService uploadService;

    @GetMapping
    public ResponseEntity<ApiResponse<PackingPlanResponse>> getPackingPlan(
            @RequestParam String po,
            @CurrentUser UserDetailsImpl userDetails) {
        
        String userName = userDetails.getUsername();
        String factory = userDetails.getFactory() != null ? userDetails.getFactory() : "";

        PackingPlanResponse response = packingPlanService.getPackingPlan(po, userName, factory);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    /** GET /api/packing-plan/search?planRefNo=xxx&poNo=yyy */
    @GetMapping("/search")
    public ResponseEntity<ApiResponse<Object>> search(
            @RequestParam(required = false) String planRefNo,
            @RequestParam(required = false) String poNo) {
        
        if ((planRefNo == null || planRefNo.isBlank()) && (poNo == null || poNo.isBlank())) {
            throw new IllegalArgumentException("Please provide PlanRefNo or PONo");
        }
        return ResponseEntity.ok(ApiResponse.success(packingPlanService.searchByPlanOrPo(planRefNo, poNo)));
    }

    /**
     * POST /api/packing-plan/upload/preview
     * Parse multiple PDF / Excel files and return preview rows before committing to SQL.
     */
    @PostMapping(value = "/upload/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<Map<String, Object>>> previewUpload(
            @RequestParam("files") MultipartFile[] files,
            @RequestParam(defaultValue = "PDF_TRANS4M") String mode,
            @RequestParam(defaultValue = "Adidas") String customer,
            @RequestParam(defaultValue = "") String factory,
            @CurrentUser UserDetailsImpl userDetails) {

        String username = userDetails != null ? userDetails.getUsername() : "unknown";
        String fac = (factory != null && !factory.isBlank())
                ? factory
                : (userDetails != null && userDetails.getFactory() != null ? userDetails.getFactory() : "");

        Map<String, Object> preview = uploadService.previewFiles(files, mode, customer, fac, username);
        return ResponseEntity.ok(ApiResponse.success(preview));
    }

    /**
     * POST /api/packing-plan/upload/commit
     * Bulk insert previewed rows into temp table PLyyMMddHHmmss and execute original V3 Stored Procedure.
     */
    @SuppressWarnings("unchecked")
    @PostMapping("/upload/commit")
    public ResponseEntity<ApiResponse<Map<String, Object>>> commitUpload(
            @RequestBody Map<String, Object> payload,
            @CurrentUser UserDetailsImpl userDetails) {

        String username = userDetails != null ? userDetails.getUsername() : "unknown";
        List<Map<String, Object>> rows = (List<Map<String, Object>>) payload.get("rows");
        String mode = payload.get("mode") != null ? payload.get("mode").toString() : "PDF_TRANS4M";
        String customer = payload.get("customer") != null ? payload.get("customer").toString() : "Adidas";
        String factory = payload.get("factory") != null ? payload.get("factory").toString() : "";
        boolean reload = payload.get("reload") != null && Boolean.parseBoolean(payload.get("reload").toString());

        Map<String, Object> result = uploadService.commitUpload(rows, mode, customer, factory, reload, username);
        return ResponseEntity.ok(ApiResponse.success(result));
    }
}
