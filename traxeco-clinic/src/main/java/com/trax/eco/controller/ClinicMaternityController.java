package com.trax.eco.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.web.bind.annotation.*;

import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Types;
import java.util.*;

@RestController
@RequestMapping("/api/clinic/maternity")
@Tag(name = "Clinic Maternity", description = "APIs quản lý chế độ thai sản")
public class ClinicMaternityController {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private com.trax.eco.service.ClinicCurrentUser currentUser;

    @GetMapping
    @Operation(summary = "Lấy danh sách hồ sơ thai sản")
    public ResponseEntity<List<Map<String, Object>>> getList(
            @RequestParam(value = "factory", required = false) String factory,
            @RequestParam(value = "fromDate", required = false) String fromDate,
            @RequestParam(value = "toDate", required = false) String toDate,
            @RequestParam(value = "search", required = false) String search,
            @RequestParam(value = "limit", defaultValue = "300") int limit) {

        int safeLimit = Math.min(Math.max(limit, 1), 2000);
        StringBuilder sql = new StringBuilder(
                "SELECT TOP (" + safeLimit + ") " +
                "t.tracking_id AS stt, " +
                "t.employee_code AS employeeId, " +
                "COALESCE(s.fullname COLLATE DATABASE_DEFAULT, t.employee_code) AS fullName, " +
                "LTRIM(RTRIM(COALESCE(t.factory, s.cpcode COLLATE DATABASE_DEFAULT, ''))) AS factory, " +
                "COALESCE(s.id_dept COLLATE DATABASE_DEFAULT, '') AS dept, " +
                "COALESCE(t.labor_type, 'Direct') AS laborType, " +
                "CONVERT(VARCHAR(10), t.created_date, 23) AS registrationDate, " +
                "CONVERT(VARCHAR(10), t.ultrasound_date, 23) AS ultrasoundDate, " +
                "COALESCE(t.num_of_weeks, 0) AS numOfWeeks, " +
                "COALESCE(t.num_of_days, 0) AS numOfDays, " +
                "CONVERT(VARCHAR(10), t.date_of_pregnancy, 23) AS dateOfPregnancy, " +
                "CONVERT(VARCHAR(10), t.early_leave_benefit_date, 23) AS earlyLeaveBenefitDate, " +
                "CONVERT(VARCHAR(10), COALESCE(t.early_maternity_leave_end_date, t.est_date_of_birth), 23) AS earlyMaternityLeaveEndDate, " +
                "CONVERT(VARCHAR(10), t.est_date_of_birth, 23) AS estDateOfBirth, " +
                "CONVERT(VARCHAR(10), t.examination_date_1, 23) AS examinationDate1, " +
                "CONVERT(VARCHAR(10), t.examination_date_2, 23) AS examinationDate2, " +
                "CONVERT(VARCHAR(10), t.examination_date_3, 23) AS examinationDate3, " +
                "CONVERT(VARCHAR(10), t.examination_date_4, 23) AS examinationDate4, " +
                "CONVERT(VARCHAR(10), t.examination_date_5, 23) AS examinationDate5, " +
                "CONVERT(VARCHAR(10), t.baby_date_of_birth, 23) AS babyDateOfBirth, " +
                "COALESCE(t.method_of_birth, '') AS methodOfBirth, " +
                "CONVERT(VARCHAR(10), t.postpartum_rest_from, 23) AS postpartumRestFrom, " +
                "CONVERT(VARCHAR(10), t.postpartum_rest_to, 23) AS postpartumRestTo, " +
                "CONVERT(VARCHAR(10), t.child_support_end_date, 23) AS childSupportEndDate, " +
                "COALESCE(t.remark, '') AS remark, " +
                "CASE WHEN t.status = 'Done' OR t.is_active = 0 THEN 'Done' ELSE 'Active' END AS status, " +
                "COALESCE(t.created_by, '') AS createdBy " +
                "FROM clinic_maternity_tracking t " +
                "LEFT JOIN HR.dbo.staff s ON s.id_staff COLLATE DATABASE_DEFAULT = t.employee_code COLLATE DATABASE_DEFAULT " +
                "WHERE 1 = 1 "
        );

        List<Object> params = new ArrayList<>();

        if (factory != null && !factory.trim().isEmpty() && !factory.equalsIgnoreCase("ALL")) {
            sql.append("AND t.factory = ? ");
            params.add(factory.trim());
        }
        if (search != null && !search.trim().isEmpty()) {
            sql.append("AND (t.employee_code LIKE ? OR s.fullname COLLATE DATABASE_DEFAULT LIKE ?) ");
            String like = "%" + search.trim() + "%";
            params.add(like);
            params.add(like);
        } else {
            if (fromDate != null && !fromDate.trim().isEmpty()) {
                sql.append("AND CAST(COALESCE(t.ultrasound_date, t.created_date) AS DATE) >= ? ");
                params.add(fromDate.trim());
            }
            if (toDate != null && !toDate.trim().isEmpty()) {
                sql.append("AND CAST(COALESCE(t.ultrasound_date, t.created_date) AS DATE) <= ? ");
                params.add(toDate.trim());
            }
        }

        sql.append("ORDER BY t.tracking_id DESC");

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), params.toArray());
        return ResponseEntity.ok(rows);
    }

    @PostMapping
    @Operation(summary = "Đăng ký hồ sơ thai sản mới")
    public ResponseEntity<?> create(
            @RequestBody Map<String, Object> body,
            @RequestHeader(value = "User-Id", defaultValue = "Admin") String userId) {
        try {
            String employeeCode = str(body.get("employeeId"));
            if (employeeCode.isEmpty()) employeeCode = str(body.get("employeeCode"));
            if (employeeCode.isEmpty()) {
                return ResponseEntity.badRequest().body("Mã nhân viên không được để trống");
            }
            String factory = str(body.get("factory")).replace("Xưởng ", "");
            if (factory.isEmpty()) factory = "F2";
            String laborType = str(body.get("laborType"));
            // Legacy values in clinic_maternity_tracking.labor_type are exactly 'Direct' / 'Non-Direct'
            String ltLower = laborType.toLowerCase();
            laborType = (ltLower.contains("non") || ltLower.contains("indirect")) ? "Non-Direct" : "Direct";
            String status = str(body.get("status"));
            if (status.isEmpty()) status = "Active";
            String createdBy = currentUser.resolve(userId);

            String sql = "INSERT INTO clinic_maternity_tracking (" +
                    "employee_code, factory, labor_type, ultrasound_date, num_of_weeks, num_of_days, " +
                    "date_of_pregnancy, est_date_of_birth, early_leave_benefit_date, " +
                    "examination_date_1, examination_date_2, examination_date_3, examination_date_4, examination_date_5, " +
                    "early_maternity_leave_end_date, baby_date_of_birth, method_of_birth, " +
                    "postpartum_rest_from, postpartum_rest_to, child_support_end_date, " +
                    "remark, status, is_active, created_by, created_date) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?, GETDATE())";

            KeyHolder keyHolder = new GeneratedKeyHolder();
            final String fEmp = employeeCode;
            final String fFac = factory;
            final String fLabor = laborType;
            final String fStatus = status;
            final String fUser = createdBy;

            jdbcTemplate.update(con -> {
                PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
                ps.setString(1, fEmp);
                ps.setString(2, fFac);
                ps.setString(3, fLabor);
                setDate(ps, 4, body.get("ultrasoundDate"));
                setInt(ps, 5, body.get("numOfWeeks"));
                setInt(ps, 6, body.get("numOfDays"));
                setDate(ps, 7, body.get("dateOfPregnancy"));
                setDate(ps, 8, body.get("estDateOfBirth"));
                setDate(ps, 9, body.get("earlyLeaveBenefitDate"));
                setDate(ps, 10, body.get("examinationDate1"));
                setDate(ps, 11, body.get("examinationDate2"));
                setDate(ps, 12, body.get("examinationDate3"));
                setDate(ps, 13, body.get("examinationDate4"));
                setDate(ps, 14, body.get("examinationDate5"));
                setDate(ps, 15, body.get("earlyMaternityLeaveEndDate"));
                setDate(ps, 16, body.get("babyDateOfBirth"));
                ps.setString(17, emptyToNull(str(body.get("methodOfBirth"))));
                setDate(ps, 18, body.get("postpartumRestFrom"));
                setDate(ps, 19, body.get("postpartumRestTo"));
                setDate(ps, 20, body.get("childSupportEndDate"));
                ps.setString(21, emptyToNull(str(body.get("remark"))));
                ps.setString(22, fStatus);
                ps.setString(23, fUser);
                return ps;
            }, keyHolder);

            Number newId = keyHolder.getKey();
            Map<String, Object> resp = new HashMap<>();
            resp.put("stt", newId != null ? newId.intValue() : 0);
            return ResponseEntity.ok(resp);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @PutMapping("/{id}")
    @Operation(summary = "Cập nhật hồ sơ thai sản")
    public ResponseEntity<?> update(
            @PathVariable("id") Integer id,
            @RequestBody Map<String, Object> body,
            @RequestHeader(value = "User-Id", defaultValue = "Admin") String userId) {
        try {
            String status = str(body.get("status"));
            if (status.isEmpty()) status = "Active";
            String modifiedBy = currentUser.resolve(userId);

            String sql = "UPDATE clinic_maternity_tracking SET " +
                    "ultrasound_date = ?, num_of_weeks = ?, num_of_days = ?, " +
                    "date_of_pregnancy = ?, est_date_of_birth = ?, early_leave_benefit_date = ?, " +
                    "examination_date_1 = ?, examination_date_2 = ?, examination_date_3 = ?, examination_date_4 = ?, examination_date_5 = ?, " +
                    "early_maternity_leave_end_date = ?, baby_date_of_birth = ?, method_of_birth = ?, " +
                    "postpartum_rest_from = ?, postpartum_rest_to = ?, child_support_end_date = ?, " +
                    "remark = ?, status = ?, modified_by = ?, modified_date = GETDATE() " +
                    "WHERE tracking_id = ?";

            final String fStatus = status;
            final String fUser = modifiedBy;

            int updated = jdbcTemplate.update(con -> {
                PreparedStatement ps = con.prepareStatement(sql);
                setDate(ps, 1, body.get("ultrasoundDate"));
                setInt(ps, 2, body.get("numOfWeeks"));
                setInt(ps, 3, body.get("numOfDays"));
                setDate(ps, 4, body.get("dateOfPregnancy"));
                setDate(ps, 5, body.get("estDateOfBirth"));
                setDate(ps, 6, body.get("earlyLeaveBenefitDate"));
                setDate(ps, 7, body.get("examinationDate1"));
                setDate(ps, 8, body.get("examinationDate2"));
                setDate(ps, 9, body.get("examinationDate3"));
                setDate(ps, 10, body.get("examinationDate4"));
                setDate(ps, 11, body.get("examinationDate5"));
                setDate(ps, 12, body.get("earlyMaternityLeaveEndDate"));
                setDate(ps, 13, body.get("babyDateOfBirth"));
                ps.setString(14, emptyToNull(str(body.get("methodOfBirth"))));
                setDate(ps, 15, body.get("postpartumRestFrom"));
                setDate(ps, 16, body.get("postpartumRestTo"));
                setDate(ps, 17, body.get("childSupportEndDate"));
                ps.setString(18, emptyToNull(str(body.get("remark"))));
                ps.setString(19, fStatus);
                ps.setString(20, fUser);
                ps.setInt(21, id);
                return ps;
            });

            if (updated == 0) return ResponseEntity.notFound().build();

            String lt = str(body.get("laborType")).toLowerCase();
            if (!lt.isEmpty()) {
                jdbcTemplate.update("UPDATE clinic_maternity_tracking SET labor_type = ? WHERE tracking_id = ?",
                        (lt.contains("non") || lt.contains("indirect")) ? "Non-Direct" : "Direct", id);
            }
            return ResponseEntity.ok("Success");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @PostMapping("/{id}/end")
    @Operation(summary = "Kết thúc chế độ thai sản")
    public ResponseEntity<?> endRegime(
            @PathVariable("id") Integer id,
            @RequestHeader(value = "User-Id", defaultValue = "Admin") String userId) {
        String modifiedBy = currentUser.resolve(userId);
        int updated = jdbcTemplate.update(
                "UPDATE clinic_maternity_tracking SET status = 'Done', modified_by = ?, modified_date = GETDATE() WHERE tracking_id = ?",
                modifiedBy, id
        );
        if (updated == 0) return ResponseEntity.notFound().build();
        return ResponseEntity.ok("Success");
    }

    private String str(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }

    private String emptyToNull(String s) {
        return (s == null || s.trim().isEmpty()) ? null : s.trim();
    }

    private void setDate(PreparedStatement ps, int idx, Object val) throws java.sql.SQLException {
        String s = str(val);
        if (s.isEmpty()) {
            ps.setNull(idx, Types.DATE);
        } else {
            ps.setDate(idx, Date.valueOf(s.length() >= 10 ? s.substring(0, 10) : s));
        }
    }

    private void setInt(PreparedStatement ps, int idx, Object val) throws java.sql.SQLException {
        String s = str(val);
        if (s.isEmpty()) {
            ps.setNull(idx, Types.INTEGER);
        } else {
            ps.setInt(idx, Integer.parseInt(s));
        }
    }
}
