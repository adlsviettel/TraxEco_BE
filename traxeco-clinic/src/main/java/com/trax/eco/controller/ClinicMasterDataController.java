package com.trax.eco.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/clinic/master")
@Tag(name = "Clinic Master Data", description = "APIs CRUD danh mục Thuốc, Nhóm thuốc, Nhà cung cấp, Loại bệnh")
public class ClinicMasterDataController {

    @Autowired
    private com.trax.eco.service.ClinicCurrentUser currentUser;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    // ─── 1. MEDICINES ───
    @GetMapping("/medicines")
    @Operation(summary = "Danh mục thuốc")
    public ResponseEntity<List<Map<String, Object>>> getMedicines() {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT m.medicine_id AS id, COALESCE(m.medicine_code, '') AS code, " +
                "COALESCE(m.medicine_name, '') AS name, m.group_id AS groupId, " +
                "COALESCE(g.group_name, '') AS groupName, COALESCE(m.unit, '') AS unit, " +
                "COALESCE(m.[package], '') AS packageType, COALESCE(m.unit_price, 0) AS unitPrice " +
                "FROM clinic_medicines m " +
                "LEFT JOIN clinic_medicine_groups g ON g.group_id = m.group_id " +
                "WHERE m.is_active = 1 " +
                "ORDER BY m.medicine_name ASC"
        );
        return ResponseEntity.ok(rows);
    }

    @PostMapping("/medicines")
    public ResponseEntity<?> createMedicine(@RequestBody Map<String, Object> body) {
        try {
            String name = str(body.get("name"));
            if (name.isEmpty()) return ResponseEntity.badRequest().body("Tên thuốc không được để trống");
            String code = str(body.get("code"));
            if (code.isEmpty()) code = "MED" + (System.currentTimeMillis() % 1000000);
            Integer groupId = toInt(body.get("groupId"));
            String unit = str(body.get("unit"));
            String pkg = str(body.get("packageType"));
            Integer price = toInt(body.get("unitPrice"));
            if (price == null) price = 0;

            jdbcTemplate.update(
                    "INSERT INTO clinic_medicines (medicine_code, medicine_name, group_id, unit, [package], unit_price) VALUES (?, ?, ?, ?, ?, ?)",
                    code, name, groupId, unit, pkg.isEmpty() ? unit : pkg, price
            );
            return ResponseEntity.ok("Success");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @PutMapping("/medicines/{id}")
    public ResponseEntity<?> updateMedicine(@PathVariable("id") Integer id, @RequestBody Map<String, Object> body) {
        try {
            String name = str(body.get("name"));
            if (name.isEmpty()) return ResponseEntity.badRequest().body("Tên thuốc không được để trống");
            String code = str(body.get("code"));
            Integer groupId = toInt(body.get("groupId"));
            String unit = str(body.get("unit"));
            String pkg = str(body.get("packageType"));
            Integer price = toInt(body.get("unitPrice"));
            if (price == null) price = 0;

            int updated = jdbcTemplate.update(
                    "UPDATE clinic_medicines SET medicine_code = ?, medicine_name = ?, group_id = ?, unit = ?, [package] = ?, unit_price = ? WHERE medicine_id = ?",
                    code, name, groupId, unit, pkg, price, id
            );
            if (updated == 0) return ResponseEntity.notFound().build();
            return ResponseEntity.ok("Success");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @DeleteMapping("/medicines/{id}")
    public ResponseEntity<?> deleteMedicine(@PathVariable("id") Integer id) {
        // Soft delete: medicines are referenced by stock and dispense history, so never hard-delete
        int updated = jdbcTemplate.update("UPDATE clinic_medicines SET is_active = 0 WHERE medicine_id = ?", id);
        if (updated == 0) return ResponseEntity.notFound().build();
        return ResponseEntity.ok("Success");
    }

    // ─── 2. MEDICINE GROUPS ───
    @GetMapping("/medicine-groups")
    public ResponseEntity<List<Map<String, Object>>> getMedicineGroups() {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT group_id AS id, COALESCE(group_code, '') AS code, COALESCE(group_name, '') AS name " +
                "FROM clinic_medicine_groups WHERE is_active = 1 ORDER BY group_id DESC"
        );
        return ResponseEntity.ok(rows);
    }

    @PostMapping("/medicine-groups")
    public ResponseEntity<?> createMedicineGroup(
            @RequestBody Map<String, Object> body,
            @RequestHeader(value = "User-Id", defaultValue = "Admin") String userId) {
        try {
            String name = str(body.get("name"));
            if (name.isEmpty()) return ResponseEntity.badRequest().body("Tên nhóm thuốc không được để trống");
            String code = str(body.get("code"));
            if (code.isEmpty()) code = "GRP" + (System.currentTimeMillis() % 1000000);
            jdbcTemplate.update(
                    "INSERT INTO clinic_medicine_groups (group_code, group_name, group_type, is_active, created_by, created_date) VALUES (?, ?, 1, 1, ?, GETDATE())",
                    code, name, currentUser.resolve(userId)
            );
            return ResponseEntity.ok("Success");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @PutMapping("/medicine-groups/{id}")
    public ResponseEntity<?> updateMedicineGroup(
            @PathVariable("id") Integer id,
            @RequestBody Map<String, Object> body,
            @RequestHeader(value = "User-Id", defaultValue = "Admin") String userId) {
        try {
            String name = str(body.get("name"));
            if (name.isEmpty()) return ResponseEntity.badRequest().body("Tên nhóm thuốc không được để trống");
            String code = str(body.get("code"));
            int updated = jdbcTemplate.update(
                    "UPDATE clinic_medicine_groups SET group_code = ?, group_name = ?, modified_by = ?, modified_date = GETDATE() WHERE group_id = ?",
                    code, name, currentUser.resolve(userId), id
            );
            if (updated == 0) return ResponseEntity.notFound().build();
            return ResponseEntity.ok("Success");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @DeleteMapping("/medicine-groups/{id}")
    public ResponseEntity<?> deleteMedicineGroup(@PathVariable("id") Integer id) {
        int updated = jdbcTemplate.update("UPDATE clinic_medicine_groups SET is_active = 0 WHERE group_id = ?", id);
        if (updated == 0) return ResponseEntity.notFound().build();
        return ResponseEntity.ok("Success");
    }

    // ─── 3. SUPPLIERS ───
    @GetMapping("/suppliers")
    public ResponseEntity<List<Map<String, Object>>> getSuppliers() {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT supplier_id AS id, COALESCE(supplier_code, '') AS code, COALESCE(supplier_name, '') AS name, " +
                "COALESCE(phone, '') AS phone, COALESCE(email, '') AS email, COALESCE(address, '') AS address " +
                "FROM clinic_suppliers WHERE is_active = 1 ORDER BY supplier_id DESC"
        );
        return ResponseEntity.ok(rows);
    }

    @PostMapping("/suppliers")
    public ResponseEntity<?> createSupplier(
            @RequestBody Map<String, Object> body,
            @RequestHeader(value = "User-Id", defaultValue = "Admin") String userId) {
        try {
            String name = str(body.get("name"));
            if (name.isEmpty()) return ResponseEntity.badRequest().body("Tên nhà cung cấp không được để trống");
            String code = str(body.get("code"));
            if (code.isEmpty()) code = "SUP" + (System.currentTimeMillis() % 1000000);
            jdbcTemplate.update(
                    "INSERT INTO clinic_suppliers (supplier_code, supplier_name, phone, email, address, is_active, created_by, created_date) " +
                    "VALUES (?, ?, ?, ?, ?, 1, ?, GETDATE())",
                    code, name, str(body.get("phone")), str(body.get("email")), str(body.get("address")), currentUser.resolve(userId)
            );
            return ResponseEntity.ok("Success");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @PutMapping("/suppliers/{id}")
    public ResponseEntity<?> updateSupplier(
            @PathVariable("id") Integer id,
            @RequestBody Map<String, Object> body,
            @RequestHeader(value = "User-Id", defaultValue = "Admin") String userId) {
        try {
            String name = str(body.get("name"));
            if (name.isEmpty()) return ResponseEntity.badRequest().body("Tên nhà cung cấp không được để trống");
            int updated = jdbcTemplate.update(
                    "UPDATE clinic_suppliers SET supplier_code = ?, supplier_name = ?, phone = ?, email = ?, address = ?, modified_by = ?, modified_date = GETDATE() WHERE supplier_id = ?",
                    str(body.get("code")), name, str(body.get("phone")), str(body.get("email")), str(body.get("address")), currentUser.resolve(userId), id
            );
            if (updated == 0) return ResponseEntity.notFound().build();
            return ResponseEntity.ok("Success");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @DeleteMapping("/suppliers/{id}")
    public ResponseEntity<?> deleteSupplier(@PathVariable("id") Integer id) {
        int updated = jdbcTemplate.update("UPDATE clinic_suppliers SET is_active = 0 WHERE supplier_id = ?", id);
        if (updated == 0) return ResponseEntity.notFound().build();
        return ResponseEntity.ok("Success");
    }

    // ─── 4. DISEASES / SICKNESSES ───
    @GetMapping("/diseases")
    public ResponseEntity<List<Map<String, Object>>> getDiseases() {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT d.disease_id AS id, COALESCE(d.disease_code, '') AS code, COALESCE(d.disease_name, '') AS name, " +
                "d.disease_type_id AS diseaseTypeId, COALESCE(dt.disease_type_name, '') AS diseaseTypeName " +
                "FROM clinic_diseases d " +
                "LEFT JOIN clinic_disease_types dt ON dt.disease_type_id = d.disease_type_id " +
                "WHERE d.is_active = 1 ORDER BY d.disease_id DESC"
        );
        return ResponseEntity.ok(rows);
    }

    @PostMapping("/diseases")
    public ResponseEntity<?> createDisease(
            @RequestBody Map<String, Object> body,
            @RequestHeader(value = "User-Id", defaultValue = "Admin") String userId) {
        try {
            String name = str(body.get("name"));
            if (name.isEmpty()) return ResponseEntity.badRequest().body("Tên bệnh không được để trống");
            String code = str(body.get("code"));
            if (code.isEmpty()) code = "DIS" + (System.currentTimeMillis() % 1000000);
            Integer typeId = toInt(body.get("diseaseTypeId"));
            jdbcTemplate.update(
                    "INSERT INTO clinic_diseases (disease_code, disease_name, disease_type_id, is_active, created_by, created_date) " +
                    "VALUES (?, ?, ?, 1, ?, GETDATE())",
                    code, name, typeId, currentUser.resolve(userId)
            );
            return ResponseEntity.ok("Success");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @PutMapping("/diseases/{id}")
    public ResponseEntity<?> updateDisease(@PathVariable("id") Integer id, @RequestBody Map<String, Object> body) {
        try {
            String name = str(body.get("name"));
            if (name.isEmpty()) return ResponseEntity.badRequest().body("Tên bệnh không được để trống");
            Integer typeId = toInt(body.get("diseaseTypeId"));
            int updated = jdbcTemplate.update(
                    "UPDATE clinic_diseases SET disease_code = ?, disease_name = ?, disease_type_id = ? WHERE disease_id = ?",
                    str(body.get("code")), name, typeId, id
            );
            if (updated == 0) return ResponseEntity.notFound().build();
            return ResponseEntity.ok("Success");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @DeleteMapping("/diseases/{id}")
    public ResponseEntity<?> deleteDisease(@PathVariable("id") Integer id) {
        int updated = jdbcTemplate.update("UPDATE clinic_diseases SET is_active = 0 WHERE disease_id = ?", id);
        if (updated == 0) return ResponseEntity.notFound().build();
        return ResponseEntity.ok("Success");
    }

    private String str(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }

    private Integer toInt(Object o) {
        if (o == null) return null;
        try {
            String s = String.valueOf(o).trim();
            return s.isEmpty() ? null : Integer.parseInt(s);
        } catch (Exception e) {
            return null;
        }
    }
}
