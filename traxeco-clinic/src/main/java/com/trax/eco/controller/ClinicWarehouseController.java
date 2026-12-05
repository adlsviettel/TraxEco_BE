package com.trax.eco.controller;

import com.trax.eco.dto.ClinicTransferRequest;
import com.trax.eco.dto.ClinicWarehouseStockDTO;
import com.trax.eco.entity.ClinicMedicine;
import com.trax.eco.entity.ClinicStockImport;
import com.trax.eco.entity.ClinicSupplier;
import com.trax.eco.entity.ClinicWarehouse;
import com.trax.eco.service.ClinicWarehouseService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/clinic")
@Tag(name = "Clinic Warehouse", description = "Endpoints for Clinic Warehouse Management")
public class ClinicWarehouseController {

    @Autowired
    private com.trax.eco.service.ClinicCurrentUser currentUser;

    @Autowired
    private ClinicWarehouseService warehouseService;

    @GetMapping("/suppliers")
    @Operation(summary = "Get list of all suppliers")
    public ResponseEntity<List<ClinicSupplier>> getSuppliers() {
        return ResponseEntity.ok(warehouseService.getAllSuppliers());
    }

    @PostMapping("/medicine")
    @Operation(summary = "Create a new medicine catalog item")
    public ResponseEntity<?> createMedicine(@RequestBody ClinicMedicine medicine) {
        try {
            return ResponseEntity.ok(warehouseService.createMedicine(medicine));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @PostMapping("/suppliers")
    @Operation(summary = "Create a new supplier")
    public ResponseEntity<?> createSupplier(@RequestBody ClinicSupplier supplier,
                                            @RequestHeader(value = "User-Id", defaultValue = "Admin") String userId) {
        try {
            return ResponseEntity.ok(warehouseService.createSupplier(supplier, currentUser.resolve(userId)));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @GetMapping("/warehouse/stock")
    @Operation(summary = "Get main warehouse stock (factory = 'MAIN')")
    public ResponseEntity<List<ClinicWarehouseStockDTO>> getMainStock() {
        return ResponseEntity.ok(warehouseService.getMainStock());
    }

    @GetMapping("/warehouse/factory-stock")
    @Operation(summary = "Get all factory workshop stocks (factory in F1, F2, F3, F4)")
    public ResponseEntity<List<ClinicWarehouseStockDTO>> getFactoryStock() {
        return ResponseEntity.ok(warehouseService.getFactoryStock());
    }

    @GetMapping("/warehouse/imports")
    @Operation(summary = "Get list of all stock imports")
    public ResponseEntity<List<ClinicStockImport>> getImports() {
        return ResponseEntity.ok(warehouseService.getImports());
    }

    @PostMapping("/warehouse/import")
    @Operation(summary = "Import new stock into MAIN warehouse")
    public ResponseEntity<?> importMedicine(@RequestBody ClinicStockImport stockImport,
                                            @RequestHeader(value = "User-Id", defaultValue = "Admin") String userId) {
        try {
            ClinicStockImport result = warehouseService.importMedicine(stockImport, currentUser.resolve(userId));
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @PostMapping("/warehouse/transfer")
    @Operation(summary = "Transfer stock from MAIN warehouse to workshops (F1, F2, F3, F4)")
    public ResponseEntity<?> transferMedicine(@RequestBody ClinicTransferRequest request,
                                              @RequestHeader(value = "User-Id", defaultValue = "Admin") String userId) {
        try {
            warehouseService.transferMedicine(request.getMedicineId(), request.getToFactory(), request.getQuantity(), currentUser.resolve(userId), request.getStockId());
            return ResponseEntity.ok("Success");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @DeleteMapping("/warehouse/import/{importId}")
    @Operation(summary = "Delete an import record and revert the stock")
    public ResponseEntity<?> deleteImport(@PathVariable("importId") Integer importId) {
        try {
            warehouseService.deleteImport(importId);
            return ResponseEntity.ok("Success");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @DeleteMapping("/warehouse/stock/{stockId}")
    @Operation(summary = "Delete a stock row")
    public ResponseEntity<?> deleteStock(@PathVariable("stockId") Integer stockId) {
        try {
            warehouseService.deleteStock(stockId);
            return ResponseEntity.ok("Success");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @DeleteMapping("/warehouse/factory-stock/{stockId}")
    @Operation(summary = "Revert factory stock back to MAIN warehouse and delete lot")
    public ResponseEntity<?> deleteFactoryLot(@PathVariable("stockId") Integer stockId) {
        try {
            warehouseService.deleteFactoryLot(stockId);
            return ResponseEntity.ok("Success");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }
}
