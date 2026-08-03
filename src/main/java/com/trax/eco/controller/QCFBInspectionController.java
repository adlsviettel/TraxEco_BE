package com.trax.eco.controller;

import com.trax.eco.dto.request.qcfb.AddDefectRequest;
import com.trax.eco.dto.request.qcfb.DeleteDefectRequest;
import com.trax.eco.dto.request.qcfb.QrCodeRequest;
import com.trax.eco.dto.request.qcfb.UpdateFieldRequest;
import com.trax.eco.payload.response.ApiResponse;
import com.trax.eco.security.annotation.CurrentUser;
import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.QCFBInspectionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/qcfb")
@RequiredArgsConstructor
public class QCFBInspectionController {

    private final QCFBInspectionService qcfbInspectionService;
    private final SimpMessagingTemplate messagingTemplate;

    @PostMapping("/roll/check")
    public ResponseEntity<ApiResponse<Object>> checkRoll(@Valid @RequestBody QrCodeRequest req) {
        return ResponseEntity.ok(ApiResponse.success(qcfbInspectionService.checkRoll(req.getQrCode())));
    }

    @PostMapping("/roll/init")
    public ResponseEntity<ApiResponse<Void>> initRoll(@Valid @RequestBody QrCodeRequest req, @CurrentUser UserDetailsImpl user) {
        String factory = user.getFactory() != null ? user.getFactory() : "A1A";
        qcfbInspectionService.initRoll(req.getQrCode(), user.getUsername(), factory);
        messagingTemplate.convertAndSend("/topic/qc-scans", req.getQrCode());
        return ResponseEntity.ok(ApiResponse.success("Successfully initialized roll", null));
    }

    @PostMapping("/roll/info")
    public ResponseEntity<ApiResponse<Object>> getRollInfo(@Valid @RequestBody QrCodeRequest req) {
        return ResponseEntity.ok(ApiResponse.success(qcfbInspectionService.getRollInfo(req.getQrCode())));
    }

    @PutMapping("/roll/update")
    public ResponseEntity<ApiResponse<Void>> updateField(@Valid @RequestBody UpdateFieldRequest req) {
        qcfbInspectionService.updateField(req.getQrCode(), req.getField(), req.getValue());
        return ResponseEntity.ok(ApiResponse.success("Successfully updated field", null));
    }

    @PostMapping("/defect/add")
    public ResponseEntity<ApiResponse<Void>> addDefect(@Valid @RequestBody AddDefectRequest req, @CurrentUser UserDetailsImpl user) {
        qcfbInspectionService.addDefect(req, user.getUsername());
        return ResponseEntity.ok(ApiResponse.success("Successfully added defect", null));
    }

    @PostMapping("/defect/list")
    public ResponseEntity<ApiResponse<Object>> getDefects(@Valid @RequestBody QrCodeRequest req) {
        return ResponseEntity.ok(ApiResponse.success(qcfbInspectionService.getRollInfo(req.getQrCode()).get("defects")));
    }

    @DeleteMapping("/defect/delete")
    public ResponseEntity<ApiResponse<Void>> deleteDefect(@Valid @RequestBody DeleteDefectRequest req) {
        qcfbInspectionService.deleteDefect(req.getQrCode(), req.getDefectCode(), req.getDefectPoint());
        return ResponseEntity.ok(ApiResponse.success("Successfully deleted defect", null));
    }

    @DeleteMapping("/defect/delete-all")
    public ResponseEntity<ApiResponse<Void>> clearAllDefects(@Valid @RequestBody QrCodeRequest req) {
        qcfbInspectionService.clearAllDefects(req.getQrCode());
        return ResponseEntity.ok(ApiResponse.success("Successfully cleared all defects", null));
    }

    @GetMapping("/defects-master")
    public ResponseEntity<ApiResponse<Object>> getDefectMasters() {
        return ResponseEntity.ok(ApiResponse.success(qcfbInspectionService.getDefectMasters()));
    }

    @PostMapping("/roll/complete")
    public ResponseEntity<ApiResponse<Void>> completeInspection(@Valid @RequestBody QrCodeRequest req) {
        qcfbInspectionService.completeInspection(req.getQrCode());
        messagingTemplate.convertAndSend("/topic/qc-complete", req.getQrCode());
        return ResponseEntity.ok(ApiResponse.success("Successfully completed inspection", null));
    }
}
