package com.trax.eco.controller;

import com.trax.eco.payload.response.ApiResponse;
import com.trax.eco.payload.response.PackingPlanResponse;
import com.trax.eco.security.annotation.CurrentUser;
import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.PackingPlanService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/packing-plan")
public class PackingPlanController {

    @Autowired
    private PackingPlanService packingPlanService;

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
}
