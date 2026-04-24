package com.trax.eco.controller;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import com.trax.eco.service.FinalInspectionService;

import java.util.Map;

@RestController
@RequestMapping("/api/inspection")
public class FinalInspectionController {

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
        return ResponseEntity.ok(Map.of("success", true, "message", "Phê duyệt QA thành công"));
    }

    @GetMapping("/final-comment")
    public ResponseEntity<?> getFinalComment(@RequestParam String poNo) {
        return ResponseEntity.ok(service.getFinalComment(poNo));
    }

    @PostMapping("/final-comment")
    public ResponseEntity<?> saveFinalComment(@RequestBody Map<String, Object> payload) {
        service.saveFinalComment(payload);
        return ResponseEntity.ok(Map.of("success", true));
    }
}
