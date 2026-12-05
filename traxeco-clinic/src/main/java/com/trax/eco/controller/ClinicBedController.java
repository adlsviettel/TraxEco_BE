package com.trax.eco.controller;

import com.trax.eco.entity.ClinicBed;
import com.trax.eco.entity.ClinicBedHistory;
import com.trax.eco.service.ClinicBedService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.Data;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Date;
import java.util.List;

@RestController
@RequestMapping("/api/clinic")
@Tag(name = "Clinic Bed Management", description = "APIs quản lý giường bệnh phòng y tế")
public class ClinicBedController {

    @Autowired
    private ClinicBedService bedService;

    @GetMapping("/beds")
    @Operation(summary = "Lấy danh sách tất cả các giường bệnh")
    public ResponseEntity<List<ClinicBed>> getAllBeds() {
        return ResponseEntity.ok(bedService.getAllBeds());
    }

    @PostMapping("/beds/{bedId}/admit")
    @Operation(summary = "Nhận bệnh nhân vào giường bệnh")
    public ResponseEntity<?> admitPatient(
            @PathVariable("bedId") Integer bedId,
            @RequestBody AdmitRequest request) {
        try {
            ClinicBed bed = bedService.admitPatient(
                    bedId,
                    request.getEmployeeCode(),
                    request.getEmployeeName(),
                    request.getSickness(),
                    request.getFactory()
            );
            return ResponseEntity.ok(bed);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @PostMapping("/beds/{bedId}/discharge")
    @Operation(summary = "Cho bệnh nhân xuất giường (xuất viện)")
    public ResponseEntity<?> dischargePatient(@PathVariable("bedId") Integer bedId) {
        try {
            ClinicBed bed = bedService.dischargePatient(bedId);
            return ResponseEntity.ok(bed);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @GetMapping("/beds/history")
    @Operation(summary = "Lọc lịch sử sử dụng giường bệnh")
    public ResponseEntity<List<ClinicBedHistory>> getHistory(
            @RequestParam(value = "factory", required = false) String factory,
            @RequestParam(value = "fromDate", required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") Date fromDate,
            @RequestParam(value = "toDate", required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") Date toDate) {
        return ResponseEntity.ok(bedService.getHistory(factory, fromDate, toDate));
    }

    @Data
    public static class AdmitRequest {
        private String employeeCode;
        private String employeeName;
        private String sickness;
        private String factory;
    }
}
