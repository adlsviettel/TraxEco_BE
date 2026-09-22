package com.trax.eco.controller;

import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.QCFBService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import com.trax.eco.payload.request.BulkPassFailRequest;
import java.util.Map;

@RestController
@RequestMapping("/api/qcfb")
public class QCFBController {

    @Autowired
    private QCFBService qcfbService;

    private UserDetailsImpl getCurrentUser() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof UserDetailsImpl) {
            return (UserDetailsImpl) auth.getPrincipal();
        }
        return null;
    }

    /**
     * GET /api/qcfb/daily-report
     */
    @GetMapping("/daily-report")
    public ResponseEntity<?> getDailyReport(
            @RequestParam(required = false) String factory,
            @RequestParam(required = false) String fromDate,
            @RequestParam(required = false) String toDate,
            @RequestParam(required = false) String invoiceNo,
            @RequestParam(required = false) String poNo,
            @RequestParam(required = false) String itemNo,
            @RequestParam(required = false) String color,
            @RequestParam(required = false) String batch,
            @RequestParam(required = false) String rollNo
    ) {
        UserDetailsImpl user = getCurrentUser();
        String targetFactory = factory;
        boolean isAdmin = false;

        if (targetFactory != null && !targetFactory.isEmpty()) {
            // Provided via Public Dashboard UI
            isAdmin = true; // Bypass user role checks for public dashboard requests if they specify a factory
        } else if (user != null) {
            targetFactory = user.getFactory();
            // Chỉ SuperAdmin (RoleLevel = 1) mới được bypass màng lọc Factory
            // Các Role khác (Kể cả Admin RoleLevel 2) nếu có Factory thì vẫn phải filter
            isAdmin = user.getRoleLevel() != null && user.getRoleLevel() == 1;
        }

        return ResponseEntity.ok(qcfbService.getDailyReport(
            targetFactory, isAdmin,
            fromDate, toDate, invoiceNo, poNo, itemNo, color, batch, rollNo
        ));
    }

    @Autowired
    private com.trax.eco.service.QCFBInspectionService qcfbInspectionService;

    /**
     * GET /api/qcfb/defects
     * If qrCode is provided, returns defects for that roll.
     * Otherwise, returns the master list of defects.
     */
    @GetMapping("/defects")
    public ResponseEntity<?> getDefects(@RequestParam(required = false) String qrCode) {
        if (qrCode != null && !qrCode.trim().isEmpty()) {
            return ResponseEntity.ok(qcfbService.getDefectList(qrCode));
        }
        return ResponseEntity.ok(qcfbInspectionService.getDefectMasters());
    }

    /**
     * GET /api/qcfb/packing-list-summary
     */
    @GetMapping("/packing-list-summary")
    public ResponseEntity<?> getPackingListSummary(
            @RequestParam(required = false) String invoiceNo,
            @RequestParam(required = false) String poNo,
            @RequestParam(required = false) String itemNo,
            @RequestParam(required = false) String color
    ) {
        UserDetailsImpl user = getCurrentUser();
        String factory = null;
        boolean isSuperAdmin = false;

        if (user != null) {
            factory = user.getFactory();
            isSuperAdmin = user.getRoleLevel() != null && user.getRoleLevel() == 1;
        }

        return ResponseEntity.ok(qcfbService.getPackingListSummary(
            factory, isSuperAdmin, invoiceNo, poNo, itemNo, color
        ));
    }

    /**
     * GET /api/qcfb/packing-list-detail
     */
    @GetMapping("/packing-list-detail")
    public ResponseEntity<?> getPackingListDetail(
            @RequestParam String invoiceNo,
            @RequestParam String supCode,
            @RequestParam String orderNumber,
            @RequestParam String color,
            @RequestParam String rollItem
    ) {
        return ResponseEntity.ok(qcfbService.getPackingListDetail(
            invoiceNo, supCode, orderNumber, color, rollItem
        ));
    }

    /**
     * GET /api/qcfb/report-pass-fail
     */
    @GetMapping("/report-pass-fail")
    public ResponseEntity<?> getReportPassFail(
            @RequestParam(required = false) String fromDate,
            @RequestParam(required = false) String toDate,
            @RequestParam(required = false) String invoiceNo,
            @RequestParam(required = false) String poNo,
            @RequestParam(required = false) String itemNo
    ) {
        return ResponseEntity.ok(qcfbService.getReportPassFail(fromDate, toDate, invoiceNo, poNo, itemNo));
    }

    /**
     * GET /api/qcfb/report-defect
     */
    @GetMapping("/report-defect")
    public ResponseEntity<?> getReportDefect(
            @RequestParam(required = false) String factory,
            @RequestParam(required = false) String fromDate,
            @RequestParam(required = false) String toDate,
            @RequestParam(required = false) String invoiceNo,
            @RequestParam(required = false) String poNo,
            @RequestParam(required = false) String itemNo
    ) {
        UserDetailsImpl user = getCurrentUser();
        String targetFactory = factory;
        boolean isSuperAdmin = false;

        if (targetFactory != null && !targetFactory.isEmpty()) {
            isSuperAdmin = true;
        } else if (user != null) {
            targetFactory = user.getFactory();
            isSuperAdmin = user.getRoleLevel() != null && user.getRoleLevel() == 1;
        }

        return ResponseEntity.ok(qcfbService.getReportDefect(
            targetFactory, isSuperAdmin, fromDate, toDate, invoiceNo, poNo, itemNo
        ));
    }

    /**
     * POST /api/qcfb/pass-fail
     */
    @PostMapping("/pass-fail")
    public ResponseEntity<?> bulkPassFail(@RequestBody BulkPassFailRequest request) {
        UserDetailsImpl user = getCurrentUser();
        String factory = user != null ? user.getFactory() : "Fac";
        String username = user != null ? user.getUsername() : "User";

        qcfbService.bulkPassFail(request, username, factory);
        return ResponseEntity.ok("Success");
    }

    /**
     * GET /api/qcfb/status-update/lots
     * Tra cứu & chọn Lô vải tiếp nhận (Mục 1)
     */
    @GetMapping("/status-update/lots")
    public ResponseEntity<?> getStatusUpdateLots(
            @RequestParam(required = false) String po,
            @RequestParam(required = false) String item,
            @RequestParam(required = false) String color,
            @RequestParam(required = false) String supplier,
            @RequestParam(required = false) String batch,
            @RequestParam(required = false) String quickSearch
    ) {
        return ResponseEntity.ok(qcfbService.getStatusUpdateLots(
            po, item, color, supplier, batch, quickSearch
        ));
    }

    /**
     * POST /api/qcfb/status-update/save
     * Cập nhật thông tin QC & Phân bổ sản xuất (Mục 2)
     */
    @PostMapping("/status-update/save")
    public ResponseEntity<?> saveStatusUpdate(@RequestBody Map<String, Object> payload) {
        UserDetailsImpl user = getCurrentUser();
        String username = user != null ? user.getUsername() : "User";
        return ResponseEntity.ok(qcfbService.saveStatusUpdate(payload, username));
    }

    /**
     * GET /api/qcfb/status-update/history
     * Lịch sử duyệt & Cập nhật tình trạng vải (Mục 3)
     */
    @GetMapping("/status-update/history")
    public ResponseEntity<?> getStatusUpdateHistory(
            @RequestParam(required = false) String fromDate,
            @RequestParam(required = false) String toDate,
            @RequestParam(required = false) String po,
            @RequestParam(required = false) String item,
            @RequestParam(required = false) String supplier,
            @RequestParam(required = false) String keyword
    ) {
        return ResponseEntity.ok(qcfbService.getStatusUpdateHistory(fromDate, toDate, po, item, supplier, keyword));
    }
}
