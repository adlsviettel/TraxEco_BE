package com.trax.eco.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.web.bind.annotation.*;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.util.*;

@RestController
@RequestMapping("/api/clinic/early-leaving")
@Tag(name = "Clinic Early Leaving", description = "APIs quản lý công nhân về sớm phòng y tế")
public class ClinicEarlyLeavingController {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private com.trax.eco.service.ClinicCurrentUser currentUser;

    @GetMapping
    @Operation(summary = "Lấy danh sách công nhân về sớm")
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
                "COALESCE(NULLIF(LTRIM(RTRIM(t.remark)), ''), d.disease_name, '') AS sickness, " +
                "t.date_release AS leavingTime, " +
                "COALESCE(t.created_by, '') AS createdBy, " +
                "COALESCE(doc.fullname COLLATE DATABASE_DEFAULT, t.created_by, '') AS doctorInCharge, " +
                "CASE WHEN EXISTS (SELECT 1 FROM clinic_visits v " +
                "  WHERE v.employee_code = t.employee_code " +
                "  AND CAST(v.visit_date AS DATE) = CAST(COALESCE(t.date_release, t.created_date) AS DATE)) " +
                "  THEN 1 ELSE 0 END AS hasMedicine, " +
                "t.created_date AS createdDate " +
                "FROM clinic_leaving_tracking t " +
                // HR.dbo.staff uses a different collation (Chinese_Taiwan_Stroke_BIN) -> must COLLATE on join
                "LEFT JOIN HR.dbo.staff s ON s.id_staff COLLATE DATABASE_DEFAULT = t.employee_code COLLATE DATABASE_DEFAULT " +
                "OUTER APPLY (SELECT TOP 1 s2.fullname FROM HR.dbo.staff s2 " +
                "  WHERE s2.code COLLATE DATABASE_DEFAULT = t.created_by COLLATE DATABASE_DEFAULT) doc " +
                "LEFT JOIN clinic_diseases d ON d.disease_id = t.disease_id " +
                "WHERE t.is_active = 1 "
        );

        List<Object> params = new ArrayList<>();

        if (factory != null && !factory.trim().isEmpty() && !factory.equalsIgnoreCase("ALL")) {
            sql.append("AND t.factory = ? ");
            params.add(factory.trim());
        }
        if (fromDate != null && !fromDate.trim().isEmpty()) {
            sql.append("AND CAST(COALESCE(t.date_release, t.created_date) AS DATE) >= ? ");
            params.add(fromDate.trim());
        }
        if (toDate != null && !toDate.trim().isEmpty()) {
            sql.append("AND CAST(COALESCE(t.date_release, t.created_date) AS DATE) <= ? ");
            params.add(toDate.trim());
        }
        if (search != null && !search.trim().isEmpty()) {
            sql.append("AND (t.employee_code LIKE ? OR s.fullname COLLATE DATABASE_DEFAULT LIKE ? OR t.remark LIKE ?) ");
            String like = "%" + search.trim() + "%";
            params.add(like);
            params.add(like);
            params.add(like);
        }

        sql.append("ORDER BY COALESCE(t.date_release, t.created_date) DESC, t.tracking_id DESC");

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), params.toArray());
        return ResponseEntity.ok(rows);
    }

    @PostMapping
    @Operation(summary = "Tạo phiếu cho công nhân về sớm")
    public ResponseEntity<?> create(
            @RequestBody Map<String, Object> body,
            @RequestHeader(value = "User-Id", defaultValue = "Admin") String userId) {
        try {
            String employeeCode = str(body.get("employeeCode"));
            String factory = str(body.get("factory"));
            String sickness = str(body.get("sickness"));
            String leavingTimeStr = str(body.get("leavingTime"));

            if (employeeCode.isEmpty()) {
                return ResponseEntity.badRequest().body("Mã nhân viên không được để trống");
            }
            if (sickness.isEmpty()) {
                return ResponseEntity.badRequest().body("Triệu chứng / lý do không được để trống");
            }
            if (factory.isEmpty()) {
                factory = "F2";
            }

            Timestamp releaseTs = parseTimestamp(leavingTimeStr);
            // Legacy rows store the approving user's employee code in created_by (e.g. "29115")
            String createdBy = currentUser.resolve(userId);
            if (sickness.length() > 200) sickness = sickness.substring(0, 200);

            String sql = "INSERT INTO clinic_leaving_tracking " +
                    "(employee_code, factory, date_release, remark, is_active, created_by, created_date) " +
                    "VALUES (?, ?, ?, ?, 1, ?, GETDATE())";

            KeyHolder keyHolder = new GeneratedKeyHolder();
            final String fEmp = employeeCode;
            final String fFac = factory;
            final String fSick = sickness;
            final String fCreatedBy = createdBy;

            jdbcTemplate.update(con -> {
                PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
                ps.setString(1, fEmp);
                ps.setString(2, fFac);
                ps.setTimestamp(3, releaseTs);
                ps.setString(4, fSick);
                ps.setString(5, fCreatedBy);
                return ps;
            }, keyHolder);

            Number newId = keyHolder.getKey();
            Map<String, Object> resp = new HashMap<>();
            resp.put("id", newId != null ? newId.intValue() : 0);
            resp.put("message", "Success");
            return ResponseEntity.ok(resp);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Xóa (ẩn) phiếu về sớm")
    public ResponseEntity<?> delete(@PathVariable("id") Integer id) {
        int updated = jdbcTemplate.update("UPDATE clinic_leaving_tracking SET is_active = 0 WHERE tracking_id = ?", id);
        if (updated == 0) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok("Success");
    }

    private String str(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }

    private Timestamp parseTimestamp(String s) {
        if (s == null || s.trim().isEmpty()) {
            return new Timestamp(System.currentTimeMillis());
        }
        // FE sends datetime-local "yyyy-MM-ddTHH:mm". Strict parsing so a partial match can't yield a wrong date.
        String[] patterns = {
                "yyyy-MM-dd'T'HH:mm:ss",
                "yyyy-MM-dd'T'HH:mm",
                "yyyy-MM-dd HH:mm:ss",
                "yyyy-MM-dd HH:mm",
                "dd/MM/yyyy HH:mm:ss",
                "HH:mm:ss dd/MM/yyyy",
                "yyyy-MM-dd"
        };
        String input = s.trim();
        for (String p : patterns) {
            try {
                SimpleDateFormat sdf = new SimpleDateFormat(p);
                sdf.setLenient(false);
                java.text.ParsePosition pos = new java.text.ParsePosition(0);
                java.util.Date d = sdf.parse(input, pos);
                if (d != null && pos.getIndex() == input.length()) {
                    return new Timestamp(d.getTime());
                }
            } catch (Exception ignored) {
            }
        }
        throw new IllegalArgumentException("Thời gian ra về không hợp lệ: " + input);
    }
}
