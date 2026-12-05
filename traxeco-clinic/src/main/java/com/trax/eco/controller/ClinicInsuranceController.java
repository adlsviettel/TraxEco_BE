package com.trax.eco.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.text.SimpleDateFormat;
import java.util.*;

@RestController
@RequestMapping("/api/clinic/insurance")
@Tag(name = "Clinic Social Insurance", description = "APIs quản lý hồ sơ nghỉ hưởng BHXH")
public class ClinicInsuranceController {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private com.trax.eco.service.ClinicCurrentUser currentUser;

    @GetMapping("/master")
    @Operation(summary = "Lấy toàn bộ danh mục phục vụ form BHXH")
    public ResponseEntity<Map<String, Object>> getMaster() {
        Map<String, Object> result = new HashMap<>();

        result.put("diseaseTypes", jdbcTemplate.queryForList(
                "SELECT disease_type_id AS id, disease_type_code AS code, disease_type_name AS name " +
                "FROM clinic_disease_types WHERE is_active = 1 ORDER BY disease_type_id"));

        result.put("insuranceTypes", jdbcTemplate.queryForList(
                "SELECT insurance_id AS id, insurance_code AS code, insurance_name AS name, " +
                "COALESCE(insurance_type, '') AS type " +
                "FROM clinic_insurance_types WHERE is_active = 1 ORDER BY insurance_id"));

        result.put("documentTypes", jdbcTemplate.queryForList(
                "SELECT doc_type_id AS id, doc_type_code AS code, type_document AS name, " +
                "COALESCE(type_sick, '') AS sickType " +
                "FROM clinic_document_types WHERE is_active = 1 ORDER BY doc_type_id"));

        result.put("documents", jdbcTemplate.queryForList(
                "SELECT document_id AS id, document_code AS code, document_name AS name " +
                "FROM clinic_documents WHERE is_active = 1 ORDER BY document_id"));

        return ResponseEntity.ok(result);
    }

    @GetMapping
    @Operation(summary = "Lấy danh sách hồ sơ nghỉ hưởng BHXH")
    public ResponseEntity<List<Map<String, Object>>> getList(
            @RequestParam(value = "factory", required = false) String factory,
            @RequestParam(value = "fromDate", required = false) String fromDate,
            @RequestParam(value = "toDate", required = false) String toDate,
            @RequestParam(value = "search", required = false) String search,
            @RequestParam(value = "limit", defaultValue = "300") int limit) {

        int safeLimit = Math.min(Math.max(limit, 1), 2000);
        StringBuilder sql = new StringBuilder(
                "SELECT TOP (" + safeLimit + ") " +
                "t.tracking_id AS id, " +
                "t.employee_code AS employeeId, " +
                "COALESCE(s.fullname COLLATE DATABASE_DEFAULT, t.employee_code) AS fullName, " +
                "LTRIM(RTRIM(COALESCE(t.factory, s.cpcode COLLATE DATABASE_DEFAULT, ''))) AS factory, " +
                "COALESCE(s.id_dept COLLATE DATABASE_DEFAULT, '') AS dept, " +
                "t.disease_type_id AS diseaseTypeId, " +
                "COALESCE(dt.disease_type_name, '') AS diseaseGroupName, " +
                "COALESCE(t.sick_name, '') AS sickness, " +
                "t.insurance_id AS insuranceId, " +
                "COALESCE(ins.insurance_code, '') AS insuranceCode, " +
                "COALESCE(ins.insurance_name, '') AS insuranceName, " +
                "COALESCE(ins.insurance_type, '') AS insuranceType, " +
                "t.doc_type_id AS docTypeId, " +
                "COALESCE(doc.type_document, '') AS docTypeName, " +
                "COALESCE(doc.type_sick, '') AS treatmentType, " +
                "t.document_list_id AS documentListId, " +
                "CONVERT(VARCHAR(10), t.date_off_from, 23) AS offFrom, " +
                "CONVERT(VARCHAR(10), t.date_off_to, 23) AS offTo, " +
                "CONVERT(VARCHAR(10), t.date_of_birth, 23) AS childDob, " +
                "COALESCE(t.child_social_insurance_code, '') AS childInsuranceCode, " +
                "COALESCE(t.sub_employee_code, '') AS submitterCode, " +
                "COALESCE(sub.fullname COLLATE DATABASE_DEFAULT, t.sub_employee_code, '') AS submitterName, " +
                "COALESCE(t.sub_employee_phone, '') AS submitterPhone, " +
                "COALESCE(t.remark, '') AS remark, " +
                "COALESCE(t.created_by, '') AS createdBy, " +
                "(SELECT COUNT(*) FROM clinic_employee_documents ed WHERE ed.document_list_id = t.document_list_id) AS docCount " +
                "FROM clinic_insurance_tracking t " +
                "LEFT JOIN HR.dbo.staff s ON s.id_staff COLLATE DATABASE_DEFAULT = t.employee_code COLLATE DATABASE_DEFAULT " +
                "LEFT JOIN HR.dbo.staff sub ON sub.id_staff COLLATE DATABASE_DEFAULT = t.sub_employee_code COLLATE DATABASE_DEFAULT " +
                "LEFT JOIN clinic_disease_types dt ON dt.disease_type_id = t.disease_type_id " +
                "LEFT JOIN clinic_insurance_types ins ON ins.insurance_id = t.insurance_id " +
                "LEFT JOIN clinic_document_types doc ON doc.doc_type_id = t.doc_type_id " +
                "WHERE t.is_active = 1 "
        );

        List<Object> params = new ArrayList<>();

        if (factory != null && !factory.trim().isEmpty() && !factory.equalsIgnoreCase("ALL")) {
            sql.append("AND t.factory = ? ");
            params.add(factory.trim());
        }
        if (fromDate != null && !fromDate.trim().isEmpty()) {
            sql.append("AND t.date_off_from >= ? ");
            params.add(fromDate.trim());
        }
        if (toDate != null && !toDate.trim().isEmpty()) {
            sql.append("AND t.date_off_to <= ? ");
            params.add(toDate.trim());
        }
        if (search != null && !search.trim().isEmpty()) {
            sql.append("AND (t.employee_code LIKE ? OR s.fullname COLLATE DATABASE_DEFAULT LIKE ? OR t.sick_name LIKE ?) ");
            String like = "%" + search.trim() + "%";
            params.add(like);
            params.add(like);
            params.add(like);
        }

        sql.append("ORDER BY t.tracking_id DESC");

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), params.toArray());
        return ResponseEntity.ok(rows);
    }

    @PostMapping
    @Transactional
    @Operation(summary = "Tạo hồ sơ nghỉ hưởng BHXH mới")
    public ResponseEntity<?> create(
            @RequestBody Map<String, Object> body,
            @RequestHeader(value = "User-Id", defaultValue = "Admin") String userId) {
        try {
            String employeeCode = str(body.get("employeeCode"));
            String factory = str(body.get("factory"));
            Integer diseaseTypeId = toInt(body.get("diseaseTypeId"));
            String sickName = str(body.get("sickness"));
            Integer insuranceId = toInt(body.get("insuranceId"));
            Integer docTypeId = toInt(body.get("docTypeId"));
            String offFrom = str(body.get("offFrom"));
            String offTo = str(body.get("offTo"));
            String childDob = str(body.get("childDob"));
            String childInsuranceCode = str(body.get("childInsuranceCode"));
            String submitterCode = str(body.get("submitterCode"));
            String submitterPhone = str(body.get("submitterPhone"));
            String remark = str(body.get("remark"));

            if (employeeCode.isEmpty()) {
                return ResponseEntity.badRequest().body("Mã nhân viên không được để trống");
            }
            if (sickName.isEmpty()) {
                return ResponseEntity.badRequest().body("Tên bệnh lý không được để trống");
            }
            if (factory.isEmpty()) factory = "F2";
            if (submitterCode.length() > 10) submitterCode = submitterCode.substring(0, 10);
            if (submitterPhone.length() > 15) submitterPhone = submitterPhone.substring(0, 15);
            if (remark.length() > 250) remark = remark.substring(0, 250);
            String createdBy = currentUser.resolve(userId);

            String docListId = "L" + new SimpleDateFormat("yyyyMMddHHmmss").format(new Date());

            String sql = "INSERT INTO clinic_insurance_tracking " +
                    "(employee_code, factory, disease_type_id, sick_name, insurance_id, doc_type_id, " +
                    "document_list_id, date_off_from, date_off_to, date_of_birth, child_social_insurance_code, " +
                    "sub_employee_code, sub_employee_phone, remark, is_active, created_by, created_date) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?, GETDATE())";

            KeyHolder keyHolder = new GeneratedKeyHolder();
            final String fFac = factory;
            final String fSubCode = submitterCode.isEmpty() ? null : submitterCode;
            final String fSubPhone = submitterPhone.isEmpty() ? null : submitterPhone;
            final String fRemark = remark.isEmpty() ? null : remark;
            final String fCreatedBy = createdBy;

            jdbcTemplate.update(con -> {
                PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
                ps.setString(1, employeeCode);
                ps.setString(2, fFac);
                if (diseaseTypeId != null) ps.setInt(3, diseaseTypeId); else ps.setNull(3, java.sql.Types.INTEGER);
                ps.setString(4, sickName);
                if (insuranceId != null) ps.setInt(5, insuranceId); else ps.setNull(5, java.sql.Types.INTEGER);
                if (docTypeId != null) ps.setInt(6, docTypeId); else ps.setNull(6, java.sql.Types.INTEGER);
                ps.setString(7, docListId);
                if (!offFrom.isEmpty()) ps.setDate(8, java.sql.Date.valueOf(offFrom)); else ps.setNull(8, java.sql.Types.DATE);
                if (!offTo.isEmpty()) ps.setDate(9, java.sql.Date.valueOf(offTo)); else ps.setNull(9, java.sql.Types.DATE);
                if (!childDob.isEmpty()) ps.setDate(10, java.sql.Date.valueOf(childDob)); else ps.setNull(10, java.sql.Types.DATE);
                ps.setString(11, childInsuranceCode.isEmpty() ? null : childInsuranceCode);
                ps.setString(12, fSubCode);
                ps.setString(13, fSubPhone);
                ps.setString(14, fRemark);
                ps.setString(15, fCreatedBy);
                return ps;
            }, keyHolder);

            // Insert attached document checklist items
            Object docIdsObj = body.get("documentIds");
            if (docIdsObj instanceof List<?>) {
                for (Object item : (List<?>) docIdsObj) {
                    Integer docId = toInt(item);
                    if (docId != null) {
                        jdbcTemplate.update(
                                "INSERT INTO clinic_employee_documents (document_list_id, document_id, created_by, created_date) " +
                                "VALUES (?, ?, ?, GETDATE())",
                                docListId, docId, fCreatedBy
                        );
                    }
                }
            }

            Number newId = keyHolder.getKey();
            Map<String, Object> resp = new HashMap<>();
            resp.put("id", newId != null ? newId.intValue() : 0);
            resp.put("documentListId", docListId);
            return ResponseEntity.ok(resp);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Xóa (ẩn) hồ sơ BHXH")
    public ResponseEntity<?> delete(@PathVariable("id") Integer id) {
        int updated = jdbcTemplate.update("UPDATE clinic_insurance_tracking SET is_active = 0 WHERE tracking_id = ?", id);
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
