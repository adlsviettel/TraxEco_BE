package com.trax.eco.controller;

import com.trax.eco.dto.request.qcfb.AddDefectRequest;
import com.trax.eco.dto.request.qcfb.DeleteDefectRequest;
import com.trax.eco.dto.request.qcfb.LocationUpdateRequest;
import com.trax.eco.dto.request.qcfb.QrCodeRequest;
import com.trax.eco.dto.request.qcfb.ReportImageRequest;
import com.trax.eco.dto.request.qcfb.UpdateFieldRequest;
import com.trax.eco.exception.BadRequestException;
import com.trax.eco.payload.response.ApiResponse;
import com.trax.eco.security.RoleLevel;
import com.trax.eco.security.annotation.CurrentUser;
import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.QCFBInspectionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

/**
 * Fabric Inspection API (thay thế app Xamarin QCFW). Tất cả endpoint yêu cầu JWT.
 * Mọi thao tác ghi đều trả về RollState đầy đủ (rollInfo, inspectionData, defects, result) để FE render từ server.
 */
@RestController
@RequestMapping("/api/qcfb")
@RequiredArgsConstructor
public class QCFBInspectionController {

    private final QCFBInspectionService qcfbInspectionService;
    private final SimpMessagingTemplate messagingTemplate;

    // ---------------- Roll lifecycle ----------------

    @PostMapping("/roll/check")
    public ResponseEntity<ApiResponse<Object>> checkRoll(@Valid @RequestBody QrCodeRequest req) {
        return ok(qcfbInspectionService.checkRoll(req.getQrCode()));
    }

    @PostMapping("/roll/init")
    public ResponseEntity<ApiResponse<Object>> initRoll(@Valid @RequestBody QrCodeRequest req, @CurrentUser UserDetailsImpl user) {
        Map<String, Object> state = qcfbInspectionService.initRoll(req.getQrCode(), username(user), factory(user), req.getCustomer());
        messagingTemplate.convertAndSend("/topic/qc-scans", req.getQrCode().trim());
        return ok(state);
    }

    @PostMapping("/roll/reinspect")
    public ResponseEntity<ApiResponse<Object>> reinspect(@Valid @RequestBody QrCodeRequest req, @CurrentUser UserDetailsImpl user) {
        return ok(qcfbInspectionService.reinspect(req.getQrCode(), username(user), factory(user), req.getCustomer()));
    }

    @PostMapping("/roll/info")
    public ResponseEntity<ApiResponse<Object>> getRollInfo(@Valid @RequestBody QrCodeRequest req) {
        return ok(qcfbInspectionService.getRollState(req.getQrCode(), req.getCustomer()));
    }

    @PutMapping("/roll/update")
    public ResponseEntity<ApiResponse<Object>> updateField(@Valid @RequestBody UpdateFieldRequest req, @CurrentUser UserDetailsImpl user) {
        return ok(qcfbInspectionService.updateField(req.getQrCode(), req.getField(), req.getValue(),
                username(user), factory(user), req.getCustomer()));
    }

    @PostMapping("/roll/report-image")
    public ResponseEntity<ApiResponse<Object>> attachReportImage(@Valid @RequestBody ReportImageRequest req) {
        return ok(qcfbInspectionService.attachReportImage(req.getQrCode(), req.getImgName(), req.getCustomer()));
    }

    @DeleteMapping("/roll/report-image")
    public ResponseEntity<ApiResponse<Object>> deleteReportImage(@Valid @RequestBody ReportImageRequest req) {
        return ok(qcfbInspectionService.deleteReportImage(req.getQrCode(), req.getImgName(), req.getCustomer()));
    }

    @PostMapping("/roll/complete")
    public ResponseEntity<ApiResponse<Object>> completeInspection(@Valid @RequestBody QrCodeRequest req) {
        Map<String, Object> state = qcfbInspectionService.completeInspection(req.getQrCode(), req.getCustomer());
        messagingTemplate.convertAndSend("/topic/qc-complete", req.getQrCode().trim());
        return ok(state);
    }

    // ---------------- Defects ----------------

    @PostMapping("/defect/add")
    public ResponseEntity<ApiResponse<Object>> addDefect(@Valid @RequestBody AddDefectRequest req, @CurrentUser UserDetailsImpl user) {
        return ok(qcfbInspectionService.addDefect(req, username(user), factory(user)));
    }

    @PutMapping("/defect/change-qty")
    public ResponseEntity<ApiResponse<Object>> changeDefectQty(@Valid @RequestBody DeleteDefectRequest req) {
        return ok(qcfbInspectionService.changeDefectQty(req.getQrCode(), req.getDefectCode(), req.getDefectPoint(),
                req.getNewQty(), req.getCustomer()));
    }

    @PostMapping("/defect/list")
    public ResponseEntity<ApiResponse<Object>> getDefects(@Valid @RequestBody QrCodeRequest req) {
        return ok(qcfbInspectionService.getHistoryDefects(req.getQrCode()));
    }

    @DeleteMapping("/defect/delete")
    public ResponseEntity<ApiResponse<Object>> deleteDefect(@Valid @RequestBody DeleteDefectRequest req) {
        return ok(qcfbInspectionService.deleteDefect(req.getQrCode(), req.getDefectCode(), req.getDefectPoint(), req.getCustomer()));
    }

    @DeleteMapping("/defect/delete-all")
    public ResponseEntity<ApiResponse<Object>> clearAllDefects(@Valid @RequestBody QrCodeRequest req) {
        return ok(qcfbInspectionService.clearAllDefects(req.getQrCode(), req.getCustomer()));
    }

    @PostMapping("/defect/image")
    public ResponseEntity<ApiResponse<Object>> attachDefectImage(@Valid @RequestBody DeleteDefectRequest req) {
        return ok(qcfbInspectionService.attachDefectImage(req.getQrCode(), req.getDefectCode(), req.getDefectPoint(),
                req.getImgName(), req.getCustomer()));
    }

    @DeleteMapping("/defect/image")
    public ResponseEntity<ApiResponse<Object>> deleteDefectImage(@Valid @RequestBody DeleteDefectRequest req) {
        return ok(qcfbInspectionService.deleteDefectImage(req.getQrCode(), req.getDefectCode(), req.getDefectPoint(),
                req.getImgName(), req.getCustomer()));
    }

    // ---------------- Master data ----------------

    @GetMapping("/defects-master")
    public ResponseEntity<ApiResponse<Object>> getDefectMasters() {
        return ok(qcfbInspectionService.getDefectMasters());
    }

    @GetMapping("/customers")
    public ResponseEntity<ApiResponse<Object>> getCustomers() {
        return ok(qcfbInspectionService.getCustomers());
    }

    @GetMapping("/notes")
    public ResponseEntity<ApiResponse<Object>> getNotes(@CurrentUser UserDetailsImpl user) {
        boolean canViewAll = user != null && user.getRoleLevel() != null && user.getRoleLevel() <= RoleLevel.ADMIN;
        return ok(qcfbInspectionService.getNotes(canViewAll ? null : factory(user)));
    }

    @GetMapping("/locations")
    public ResponseEntity<ApiResponse<Object>> getLocations(@CurrentUser UserDetailsImpl user) {
        boolean canViewAll = user != null && user.getRoleLevel() != null && user.getRoleLevel() <= RoleLevel.ADMIN;
        return ok(qcfbInspectionService.getLocations(canViewAll ? null : factory(user)));
    }

    // ---------------- Images ----------------

    @PostMapping(value = "/image/upload", consumes = "multipart/form-data")
    public ResponseEntity<ApiResponse<Object>> uploadImage(@RequestParam("file") MultipartFile file, @CurrentUser UserDetailsImpl user) {
        return ok(qcfbInspectionService.uploadImage(file, username(user), factory(user)));
    }

    @GetMapping("/image-base-url")
    public ResponseEntity<ApiResponse<Object>> getImageBaseUrl() {
        return ok(Map.of("baseUrl", qcfbInspectionService.getImageBaseUrl()));
    }

    // ---------------- History & location ----------------

    @GetMapping("/history")
    public ResponseEntity<ApiResponse<Object>> getHistory(
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(defaultValue = "true") boolean mine,
            @RequestParam(defaultValue = "false") boolean noPallet,
            @RequestParam(required = false) String po,
            @RequestParam(required = false) String invoice,
            @RequestParam(required = false) String item,
            @RequestParam(required = false) String color,
            @RequestParam(required = false) String batchNo,
            @RequestParam(required = false) String rollNo,
            @RequestParam(required = false) String qrCode,
            @RequestParam(required = false) String result,
            @RequestParam(required = false) String pallet,
            @RequestParam(required = false) String location,
            @RequestParam(required = false) String inspector,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String supplier,
            @RequestParam(required = false) String factory,
            @CurrentUser UserDetailsImpl user) {
        boolean canViewAll = user != null && user.getRoleLevel() != null && user.getRoleLevel() <= RoleLevel.ADMIN;
        String targetFactory = factory;
        if (targetFactory != null && !targetFactory.isBlank()) {
            targetFactory = "ALL".equalsIgnoreCase(targetFactory.trim()) ? null : targetFactory.trim();
        } else if (!canViewAll) {
            targetFactory = factory(user);
        } else {
            targetFactory = null; // Admin hoặc SuperAdmin (RoleLevel <= 1) xem all xưởng mặc định
        }
        return ok(qcfbInspectionService.getHistory(from, to, mine, noPallet,
                po, invoice, item, color, batchNo, rollNo, qrCode, result, pallet, location, inspector, status, supplier,
                username(user), targetFactory, canViewAll));
    }

    @GetMapping("/history/defects")
    public ResponseEntity<ApiResponse<Object>> getHistoryDefects(@RequestParam String qrCode) {
        return ok(qcfbInspectionService.getHistoryDefects(qrCode));
    }

    @PostMapping("/location/update")
    public ResponseEntity<ApiResponse<Object>> updateLocations(@Valid @RequestBody LocationUpdateRequest req, @CurrentUser UserDetailsImpl user) {
        return ok(qcfbInspectionService.updateLocations(req.getQrCodes(), req.getLocation(), username(user), factory(user)));
    }

    // ---------------- Helpers ----------------

    private static ResponseEntity<ApiResponse<Object>> ok(Object data) {
        return ResponseEntity.ok(ApiResponse.success(data));
    }

    private static String username(UserDetailsImpl user) {
        if (user == null || user.getUsername() == null) throw new BadRequestException("Phiên đăng nhập không hợp lệ");
        return user.getUsername();
    }

    private static String factory(UserDetailsImpl user) {
        return user == null ? null : user.getFactory();
    }
}
