package com.trax.eco.controller;

import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.F2SDeliveryScanService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/f2s-delivery/scan")
public class F2SDeliveryScanController {

    @Autowired
    private F2SDeliveryScanService scanService;

    private UserDetailsImpl getCurrentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof UserDetailsImpl) {
            return (UserDetailsImpl) auth.getPrincipal();
        }
        throw new RuntimeException("Unauthorized or missing credentials");
    }

    @GetMapping("/po")
    public ResponseEntity<?> getListPO(
            @RequestParam String searchValue) {
        try {
            UserDetailsImpl user = getCurrentUser();
            String facLine = user.getDept(); // Pấy Dept làm FacLine
            var result = scanService.getListPO(facLine, searchValue);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/so")
    public ResponseEntity<?> getListSO(
            @RequestParam String searchValue) {
        try {
            UserDetailsImpl user = getCurrentUser();
            String facLine = user.getDept();
            var result = scanService.getListSO(facLine, searchValue);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/po-details")
    public ResponseEntity<?> getDetailsPO(
            @RequestParam String po) {
        try {
            UserDetailsImpl user = getCurrentUser();
            String facLine = user.getDept();
            var result = scanService.getDetailsPO(facLine, po);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/so-details")
    public ResponseEntity<?> getDetailsSO(
            @RequestParam String so) {
        try {
            UserDetailsImpl user = getCurrentUser();
            String facLine = user.getDept();
            var result = scanService.getDetailsSO(facLine, so);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * POST /api/f2s-delivery/scan/confirm
     * Body: { "xmlData": "<root><row ... /></root>" }
     */
    @PostMapping("/confirm")
    public ResponseEntity<?> confirmDelivery(@RequestBody Map<String, String> payload) {
        try {
            String xmlData = payload.get("xmlData");
            if (xmlData == null || xmlData.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "Missing xmlData in payload"));
            }

            UserDetailsImpl user = getCurrentUser();
            String username = user.getUsername(); // @pExporter passes logged in user

            var result = scanService.confirmDelivery(username, xmlData);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * POST /api/f2s-delivery/scan/update-delete
     * Body: { "action": 0 or 1, "xmlData": "<root><row>...</row></root>" }
     * action=0 -> Xóa, action=1 -> Sửa
     */
    @PostMapping("/update-delete")
    public ResponseEntity<?> updateOrDeleteDelivery(@RequestBody Map<String, Object> payload) {
        try {
            Object actionObj = payload.get("action");
            String xmlData = (String) payload.get("xmlData");

            if (actionObj == null || xmlData == null || xmlData.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "Missing action or xmlData"));
            }

            int action = Integer.parseInt(actionObj.toString());
            UserDetailsImpl user = getCurrentUser();
            String username = user.getUsername();

            var result = scanService.updateOrDeleteDelivery(action, xmlData, username);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }
}
