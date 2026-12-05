package com.trax.eco.controller;

import com.trax.eco.exception.BadRequestException;
import com.trax.eco.payload.response.ApiResponse;
import com.trax.eco.scoring.ExpressionEvaluator;
import com.trax.eco.scoring.QCFBScoringService;
import com.trax.eco.security.annotation.CurrentUser;
import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.PermissionService;
import com.trax.eco.service.QCFBInspectionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/qcfb/scoring-configs")
@RequiredArgsConstructor
public class QCFBScoringController {

    private final QCFBScoringService scoringService;
    private final PermissionService permissionService;
    private final QCFBInspectionService inspectionService;

    @GetMapping
    public ResponseEntity<ApiResponse<Object>> getAllConfigs() {
        return ResponseEntity.ok(ApiResponse.builder()
                .code(200)
                .message("Success")
                .data(scoringService.getAllConfigs())
                .build());
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<Object>> getConfig(@PathVariable("id") int id) {
        return ResponseEntity.ok(ApiResponse.builder()
                .code(200)
                .message("Success")
                .data(scoringService.getConfig(id))
                .build());
    }

    @PostMapping
    public ResponseEntity<ApiResponse<Object>> saveConfig(@RequestBody Map<String, Object> body,
                                                          @CurrentUser UserDetailsImpl user) {
        checkEditPermission(user);
        String username = user != null ? user.getUsername() : "SYSTEM";
        Map<String, Object> saved = scoringService.saveConfig(body, username);
        return ResponseEntity.ok(ApiResponse.builder()
                .code(200)
                .message("Đã lưu cấu hình chấm điểm thành công")
                .data(saved)
                .build());
    }

    @GetMapping("/{id}/history")
    public ResponseEntity<ApiResponse<Object>> getConfigHistory(@PathVariable("id") int id) {
        return ResponseEntity.ok(ApiResponse.builder()
                .code(200)
                .message("Success")
                .data(scoringService.getConfigHistory(id))
                .build());
    }

    @PostMapping("/validate")
    public ResponseEntity<ApiResponse<Object>> validate(@RequestBody Map<String, Object> body) {
        String scoreExpr = body.get("scoreExpr") != null ? body.get("scoreExpr").toString().trim() : null;
        String passExpr = body.get("passExpr") != null ? body.get("passExpr").toString().trim() : null;

        Map<String, Object> result = new LinkedHashMap<>();
        if (scoreExpr != null && !scoreExpr.isEmpty()) {
            try {
                ExpressionEvaluator.validateSyntax(scoreExpr);
                result.put("scoreValid", true);
            } catch (Exception e) {
                result.put("scoreValid", false);
                result.put("scoreError", e.getMessage());
            }
        }
        if (passExpr != null && !passExpr.isEmpty()) {
            try {
                ExpressionEvaluator.validateSyntax(passExpr);
                result.put("passValid", true);
            } catch (Exception e) {
                result.put("passValid", false);
                result.put("passError", e.getMessage());
            }
        }
        return ResponseEntity.ok(ApiResponse.builder()
                .code(200)
                .message("Success")
                .data(result)
                .build());
    }

    @PostMapping("/preview")
    public ResponseEntity<ApiResponse<Object>> preview(@RequestBody Map<String, Object> body) {
        return ResponseEntity.ok(ApiResponse.builder()
                .code(200)
                .message("Success")
                .data(scoringService.preview(body))
                .build());
    }

    private void checkEditPermission(UserDetailsImpl user) {
        if (user == null) {
            throw new BadRequestException("Vui lòng đăng nhập để thực hiện thao tác");
        }
        Integer roleLevel = user.getRoleLevel();
        if (roleLevel != null && roleLevel <= 2) {
            return;
        }
        List<Map<String, Object>> perms = permissionService.getUserPermissions(user.getUsername());
        for (Map<String, Object> p : perms) {
            String pageCode = (String) p.get("pageCode");
            if ("qcfb-scoring-config".equalsIgnoreCase(pageCode) && Boolean.TRUE.equals(p.get("canEdit"))) {
                return;
            }
        }
        throw new BadRequestException("Bạn không có quyền chỉnh sửa cấu hình chấm điểm (cần RoleLevel <= 2 hoặc quyền CanEdit trên qcfb-scoring-config)");
    }
}
