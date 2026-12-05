package com.trax.eco.controller;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import com.trax.eco.service.FinalInspectionService;

import java.util.Map;

@RestController
@RequestMapping("/api/inspection")
public class FinalInspectionController {
    @org.springframework.beans.factory.annotation.Autowired
    private com.trax.eco.service.FgsAuditTracker auditTracker;

    @Autowired
    private FinalInspectionService service;

    @GetMapping("/packing-lists")
    public ResponseEntity<?> getPackingLists(@RequestParam(required = false, defaultValue = "") String search,
                                             @RequestParam(required = false, defaultValue = "Date") String searchType) {
        return ResponseEntity.ok(service.getPackingLists(search, searchType));
    }

    @GetMapping("/carton-details")
    public ResponseEntity<?> getCartonDetails(@RequestParam String poNo, @RequestParam String refNo) {
        return ResponseEntity.ok(service.getCartonDetails(poNo, refNo));
    }

    @PostMapping("/submit-qa")
    public ResponseEntity<?> submitQA(@RequestBody Map<String, Object> payload) {
        service.submitQA(payload);
        auditTracker.log("UPDATE", String.format("Kiểm hàng Final QA PO=%s, PKL=%s, Kết quả=%s", payload.getOrDefault("poNo", ""), payload.getOrDefault("pkListRef", ""), payload.getOrDefault("result", "")));
        return ResponseEntity.ok(Map.of("success", true, "message", "Phê duyệt QA thành công"));
    }

    @GetMapping("/final-comment")
    public ResponseEntity<?> getFinalComment(@RequestParam String poNo) {
        return ResponseEntity.ok(service.getFinalComment(poNo));
    }

    @PostMapping("/final-comment")
    public ResponseEntity<?> saveFinalComment(@RequestBody Map<String, Object> payload) {
        service.saveFinalComment(payload);
        auditTracker.log("UPDATE", String.format("Lưu Final Comment PO=%s (Final=%s, Comment=%s)", payload.getOrDefault("poNo", ""), payload.getOrDefault("finalStatus", ""), payload.getOrDefault("comment", "")));
        return ResponseEntity.ok(Map.of("success", true));
    }
}
