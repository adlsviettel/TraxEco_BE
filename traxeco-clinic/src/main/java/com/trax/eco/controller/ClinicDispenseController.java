package com.trax.eco.controller;

import com.trax.eco.dto.*;
import com.trax.eco.entity.ClinicEmployee;
import com.trax.eco.entity.ClinicMedicineGroup;
import com.trax.eco.entity.ClinicSick;
import com.trax.eco.service.ClinicDispenseService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/clinic")
@Tag(name = "Clinic Dispense", description = "Endpoints for Clinic Medicine Dispensing POS")
public class ClinicDispenseController {

    @Autowired
    private com.trax.eco.service.ClinicCurrentUser currentUser;

    @Autowired
    private ClinicDispenseService service;

    @GetMapping("/employee/search")
    @Operation(summary = "Search HR Employee by ID")
    public ResponseEntity<ClinicEmployee> searchEmployee(@RequestParam("id") String id) {
        ClinicEmployee emp = service.searchEmployee(id);
        if (emp != null) return ResponseEntity.ok(emp);
        return ResponseEntity.notFound().build();
    }

    @GetMapping("/medicine")
    @Operation(summary = "Get list of medicines with balance for a factory")
    public ResponseEntity<List<ClinicMedicineDTO>> getMedicines(@RequestParam(value = "factory", defaultValue = "F2") String factory) {
        return ResponseEntity.ok(service.getMedicinesWithBalance(factory));
    }
    
    @GetMapping("/medicine-public")
    @Operation(summary = "Get list of medicines (Public Test)")
    public ResponseEntity<List<ClinicMedicineDTO>> getMedicinesPublic(@RequestParam(value = "factory", defaultValue = "F2") String factory) {
        return ResponseEntity.ok(service.getMedicinesWithBalance(factory));
    }
    
    @GetMapping("/medicine-group")
    @Operation(summary = "Get list of medicine groups")
    public ResponseEntity<List<ClinicMedicineGroup>> getMedicineGroups() {
        return ResponseEntity.ok(service.getAllMedicineGroups());
    }

    @GetMapping("/sickness")
    @Operation(summary = "Get list of sicknesses")
    public ResponseEntity<List<ClinicSick>> getSickness() {
        return ResponseEntity.ok(service.getAllSickness());
    }

    @PostMapping("/dispense")
    @Operation(summary = "Submit a new dispense record and deduct inventory")
    public ResponseEntity<String> submitDispense(@RequestBody ClinicDispenseRequest request, @RequestHeader(value = "User-Id", defaultValue = "Admin") String userId) {
        try {
            service.submitDispense(request, currentUser.resolve(userId));
            return ResponseEntity.ok("Success");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @GetMapping("/dispense")
    @Operation(summary = "Get dispense history")
    public ResponseEntity<List<ClinicDispenseHistoryDTO>> getHistory(
            @RequestParam(value = "factory", defaultValue = "F2") String factory,
            @RequestParam(value = "limit", defaultValue = "50") int limit,
            @RequestParam(value = "employeeCode", required = false) String employeeCode) {
        return ResponseEntity.ok(service.getHistory(factory, limit, employeeCode));
    }

    @DeleteMapping("/dispense/{visitCode}")
    @Operation(summary = "Delete a dispense record and rollback inventory")
    public ResponseEntity<String> deleteDispense(@PathVariable("visitCode") String visitCode, @RequestHeader(value = "User-Id", defaultValue = "Admin") String userId) {
        try {
            service.deleteDispense(visitCode, currentUser.resolve(userId));
            return ResponseEntity.ok("Success");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @PutMapping("/dispense/{visitCode}")
    @Operation(summary = "Edit a dispense record and update/rollback inventory balance")
    public ResponseEntity<String> editDispense(@PathVariable("visitCode") String visitCode, @RequestBody ClinicDispenseRequest request, @RequestHeader(value = "User-Id", defaultValue = "Admin") String userId) {
        try {
            service.editDispense(visitCode, request, currentUser.resolve(userId));
            return ResponseEntity.ok("Success");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }
}
