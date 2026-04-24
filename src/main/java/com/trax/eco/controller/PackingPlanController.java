package com.trax.eco.controller;

import com.trax.eco.payload.response.PackingPlanResponse;
import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.PackingPlanService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/packing-plan")

public class PackingPlanController {

    @Autowired
    private PackingPlanService packingPlanService;

    @GetMapping
    public ResponseEntity<PackingPlanResponse> getPackingPlan(@RequestParam String po) {
        // Get current user info from JWT token
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        UserDetailsImpl userDetails = (UserDetailsImpl) auth.getPrincipal();

        String userName = userDetails.getUsername();
        String factory = userDetails.getFactory() != null ? userDetails.getFactory() : "";

        PackingPlanResponse response = packingPlanService.getPackingPlan(po, userName, factory);
        return ResponseEntity.ok(response);
    }

    /** GET /api/packing-plan/search?planRefNo=xxx&poNo=yyy */
    @GetMapping("/search")
    public ResponseEntity<?> search(
            @RequestParam(required = false) String planRefNo,
            @RequestParam(required = false) String poNo) {
        try {
            if ((planRefNo == null || planRefNo.isBlank()) && (poNo == null || poNo.isBlank())) {
                return ResponseEntity.badRequest().body(java.util.Map.of("error", "Please provide PlanRefNo or PONo"));
            }
            return ResponseEntity.ok(packingPlanService.searchByPlanOrPo(planRefNo, poNo));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(java.util.Map.of("error", e.getMessage()));
        }
    }
}
