package com.trax.eco.controller;

import com.trax.eco.dto.MeasurementUpdateRequest;
import com.trax.eco.dto.RollDataDTO;
import com.trax.eco.service.QCInspectionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequestMapping("/api/qc")
@CrossOrigin(origins = "*")
public class QCInspectionController {

    @Autowired
    private QCInspectionService qcService;

    @Autowired
    private SimpMessagingTemplate messagingTemplate;

    @Autowired
    private com.trax.eco.repository.QCInspectionRepository qcRepository;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    @GetMapping("/active-rolls")
    public ResponseEntity<?> getActiveRolls(@RequestParam(required = false) String factory) {
        // MUST LIMIT to today's active rolls to prevent legacy uncompleted rolls from flooding the UI
        String sql = "SELECT TOP 50 a.RollNameID FROM InlineFBRollInspt a WITH(NOLOCK) WHERE (a.Status IS NULL OR a.Status <> 'COMPLETED') AND a.RecoredDate >= CAST(GETDATE() AS DATE) ";
        java.util.List<Object> params = new java.util.ArrayList<>();
        if (factory != null && !factory.trim().isEmpty()) {
            sql += " AND a.Fac = ?";
            params.add(factory);
        }
        sql += " ORDER BY a.RecoredDate DESC";
        
        java.util.List<String> activeQrCodes = jdbcTemplate.queryForList(sql, params.toArray(), String.class);
        
        java.util.List<RollDataDTO> result = new java.util.ArrayList<>();
        for (String code : activeQrCodes) {
            RollDataDTO roll = qcService.getRollInformation(code);
            if (roll != null) result.add(roll);
        }
        return ResponseEntity.ok(result);
    }

    @PostMapping("/scans")
    public ResponseEntity<String> receiveScan(@RequestBody Map<String, String> payload) {
        String qrCode = payload.get("qrCode");
        if (qrCode == null || qrCode.trim().isEmpty()) {
            return ResponseEntity.badRequest().body("qrCode is required in JSON body");
        }
        qcRepository.updateScanStatus(qrCode, "IN_PROGRESS");
        messagingTemplate.convertAndSend("/topic/qc-scans", qrCode);
        return ResponseEntity.ok("Broadcasted QR to /topic/qc-scans");
    }

    @GetMapping("/scans/latest")
    public ResponseEntity<Map<String, String>> getLatestScan() {
        String activeScan = qcRepository.getLatestActiveScan();
        if (activeScan == null) {
            return ResponseEntity.ok(java.util.Map.of("qrCode", ""));
        }
        return ResponseEntity.ok(java.util.Map.of("qrCode", activeScan));
    }

    @GetMapping("/rolls/{qrCode}")
    public ResponseEntity<RollDataDTO> getRollData(@PathVariable("qrCode") String qrCode) {
        RollDataDTO roll = qcService.getRollInformation(qrCode);
        if (roll == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(roll);
    }

    @PostMapping("/inspections/{qrCode}/measurements")
    public ResponseEntity<String> updateMeasurements(@PathVariable("qrCode") String qrCode, @RequestBody MeasurementUpdateRequest request) {
        qcService.updateMeasurements(qrCode, request);
        return ResponseEntity.ok("Measurements updated successfully");
    }

    @GetMapping("/defects-master")
    public ResponseEntity<java.util.List<com.trax.eco.dto.DefectDTO>> getMasterDefects() {
        return ResponseEntity.ok(qcService.getMasterDefects());
    }

    @PostMapping("/inspections/{qrCode}/defects")
    public ResponseEntity<com.trax.eco.dto.DefectDTO> addDefect(@PathVariable("qrCode") String qrCode, @RequestBody com.trax.eco.dto.DefectDTO defect) {
        return ResponseEntity.ok(qcService.addDefect(qrCode, defect));
    }

    @DeleteMapping("/inspections/{qrCode}/defects/{id}")
    public ResponseEntity<Void> deleteDefect(@PathVariable("qrCode") String qrCode, @PathVariable("id") Integer id) {
        qcService.deleteDefect(qrCode, id);
        return ResponseEntity.ok().build();
    }

    @GetMapping(value = "/images/{filename}", produces = {org.springframework.http.MediaType.IMAGE_JPEG_VALUE, org.springframework.http.MediaType.IMAGE_PNG_VALUE})
    public ResponseEntity<byte[]> serveQCImage(@PathVariable("filename") String filename) {
        try {
            if (!filename.toLowerCase().endsWith(".jpg") && !filename.toLowerCase().endsWith(".png")) {
                filename += ".jpg";
            }
            java.nio.file.Path filePath = java.nio.file.Paths.get("\\\\192.168.1.248\\qc f1\\FbwarehouseImg").resolve(filename).normalize();
            if (!java.nio.file.Files.exists(filePath)) {
                return ResponseEntity.notFound().build();
            }
            byte[] imageBytes = java.nio.file.Files.readAllBytes(filePath);
            org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
            headers.setCacheControl(org.springframework.http.CacheControl.maxAge(3600, java.util.concurrent.TimeUnit.SECONDS).cachePublic());
            return new ResponseEntity<>(imageBytes, headers, org.springframework.http.HttpStatus.OK);
        } catch (Exception e) {
            return ResponseEntity.status(org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }
}
