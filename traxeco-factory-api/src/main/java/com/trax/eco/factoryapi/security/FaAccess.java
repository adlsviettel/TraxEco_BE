package com.trax.eco.factoryapi.security;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.trax.eco.security.RoleLevel;
import com.trax.eco.security.services.UserDetailsImpl;

/**
 * Phân quyền module TechPack — khớp đúng quy tắc của frontend (authService.hasPageAccess):
 *  - Xem trang: SuperAdmin / Admin (roleLevel &lt;= ADMIN) xem tất cả; trang *_admin cho thêm Supervisor;
 *    còn lại cần CanView = 1 trên PageCode trong dbo.Permissions.
 *  - Xuất Excel: roleLevel &lt;= ADMIN hoặc CanExport = 1 trên 'fa_specs'.
 *  - Quản trị đồng bộ (chạy tay / đổi lịch / cảnh báo): roleLevel &lt;= SUPERVISOR,
 *    hoặc CanEdit trên 'fa_sync', hoặc CanView trên 'fa_admin'.
 */
@Component
public class FaAccess {

    public static final String PAGE_STYLES = "fa_styles";
    public static final String PAGE_SPECS = "fa_specs";
    public static final String PAGE_SYNC = "fa_sync";
    public static final String PAGE_ADMIN = "fa_admin";
    public static final List<String> ALL_PAGES = List.of(PAGE_STYLES, PAGE_SPECS, PAGE_SYNC, PAGE_ADMIN);

    public static class FaForbiddenException extends RuntimeException {
        public FaForbiddenException(String msg) {
            super(msg);
        }
    }

    private final JdbcTemplate jdbc;

    public FaAccess(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ------------------------------------------------------------------ view

    public boolean canView(UserDetailsImpl user, String pageCode) {
        if (user == null || pageCode == null) return false;
        Integer rl = user.getRoleLevel();
        if (rl != null && rl <= RoleLevel.ADMIN) return true;
        if (rl != null && rl <= RoleLevel.SUPERVISOR && pageCode.toLowerCase().endsWith("admin")) return true;
        return countPerm(user, "PageCode = ? AND CanView = 1", pageCode) > 0;
    }

    /** Có quyền xem ít nhất 1 trong các trang được liệt kê. */
    public boolean canViewAny(UserDetailsImpl user, List<String> pageCodes) {
        for (String p : pageCodes) {
            if (canView(user, p)) return true;
        }
        return false;
    }

    public void requireView(UserDetailsImpl user, String pageCode) {
        if (!canView(user, pageCode)) {
            throw new FaForbiddenException("Bạn chưa được cấp quyền xem trang này. Vui lòng liên hệ quản trị TechPack để được cấp quyền.");
        }
    }

    public void requireViewAny(UserDetailsImpl user, List<String> pageCodes) {
        if (!canViewAny(user, pageCodes)) {
            throw new FaForbiddenException("Bạn chưa được cấp quyền truy cập TechPack. Vui lòng liên hệ quản trị để được cấp quyền.");
        }
    }

    // ---------------------------------------------------------------- export

    public boolean canExport(UserDetailsImpl user) {
        if (user == null) return false;
        Integer rl = user.getRoleLevel();
        if (rl != null && rl <= RoleLevel.ADMIN) return true;
        return countPerm(user, "PageCode = ? AND CanExport = 1", PAGE_SPECS) > 0;
    }

    public void requireExport(UserDetailsImpl user) {
        if (!canExport(user)) {
            throw new FaForbiddenException("Bạn chưa được cấp quyền xuất Excel trang PO / Tech Spec.");
        }
    }

    // ---------------------------------------------------------------- manage

    public boolean canManageSync(UserDetailsImpl user) {
        if (user == null) return false;
        Integer rl = user.getRoleLevel();
        if (rl != null && rl <= RoleLevel.SUPERVISOR) return true;
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.Permissions WHERE EmployeeCode = ? AND "
                        + "((PageCode = 'fa_sync' AND CanEdit = 1) OR (PageCode = 'fa_admin' AND CanView = 1))",
                Integer.class, user.getEmployeeCode());
        return n != null && n > 0;
    }

    public void requireManageSync(UserDetailsImpl user) {
        if (!canManageSync(user)) {
            throw new FaForbiddenException("Bạn không có quyền quản trị đồng bộ TechPack (cần quyền Sửa trang 'Đồng bộ dữ liệu').");
        }
    }

    public static String who(UserDetailsImpl user) {
        return user == null ? "unknown" : user.getEmployeeCode();
    }

    private int countPerm(UserDetailsImpl user, String condition, String pageCode) {
        if (user.getEmployeeCode() == null) return 0;
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.Permissions WHERE EmployeeCode = ? AND " + condition,
                Integer.class, user.getEmployeeCode(), pageCode);
        return n == null ? 0 : n;
    }
}
