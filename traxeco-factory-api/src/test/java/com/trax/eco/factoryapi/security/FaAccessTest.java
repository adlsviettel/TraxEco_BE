package com.trax.eco.factoryapi.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.trax.eco.factoryapi.security.FaAccess.FaForbiddenException;
import com.trax.eco.security.RoleLevel;
import com.trax.eco.security.services.UserDetailsImpl;

/** Quy tắc phân quyền phải khớp frontend (authService.hasPageAccess). */
class FaAccessTest {

    private JdbcTemplate jdbc;
    private FaAccess access;

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        access = new FaAccess(jdbc);
    }

    private static UserDetailsImpl user(String code, int roleLevel) {
        return new UserDetailsImpl(code, code, "F1", "IT", "S", roleLevel, true, false, "x", List.of());
    }

    private void grant(String code, String condition, String page, int count) {
        when(jdbc.queryForObject(eq("SELECT COUNT(*) FROM dbo.Permissions WHERE EmployeeCode = ? AND " + condition),
                eq(Integer.class), eq(code), eq(page))).thenReturn(count);
    }

    @Test
    void anonymousUserIsDenied() {
        assertThat(access.canView(null, FaAccess.PAGE_SPECS)).isFalse();
        assertThat(access.canExport(null)).isFalse();
        assertThat(access.canManageSync(null)).isFalse();
        assertThatThrownBy(() -> access.requireView(null, FaAccess.PAGE_SPECS)).isInstanceOf(FaForbiddenException.class);
    }

    @Test
    void adminSeesEverythingWithoutDbLookup() {
        UserDetailsImpl admin = user("A1", RoleLevel.ADMIN);
        for (String p : FaAccess.ALL_PAGES) {
            assertThat(access.canView(admin, p)).isTrue();
        }
        assertThat(access.canExport(admin)).isTrue();
        verify(jdbc, never()).queryForObject(anyString(), eq(Integer.class), anyString(), anyString());
    }

    @Test
    void supervisorGetsAdminPageButNeedsGrantForDataPages() {
        UserDetailsImpl sup = user("S1", RoleLevel.SUPERVISOR);
        grant("S1", "PageCode = ? AND CanView = 1", FaAccess.PAGE_SPECS, 0);
        assertThat(access.canView(sup, FaAccess.PAGE_ADMIN)).isTrue();
        assertThat(access.canView(sup, FaAccess.PAGE_SPECS)).isFalse();
        assertThat(access.canManageSync(sup)).isTrue();
    }

    @Test
    void staffNeedsCanViewPerPage() {
        UserDetailsImpl staff = user("E1", RoleLevel.STAFF);
        grant("E1", "PageCode = ? AND CanView = 1", FaAccess.PAGE_SPECS, 1);
        grant("E1", "PageCode = ? AND CanView = 1", FaAccess.PAGE_SYNC, 0);
        assertThat(access.canView(staff, FaAccess.PAGE_SPECS)).isTrue();
        assertThat(access.canView(staff, FaAccess.PAGE_SYNC)).isFalse();
        assertThat(access.canView(staff, FaAccess.PAGE_ADMIN)).isFalse();
        assertThatThrownBy(() -> access.requireView(staff, FaAccess.PAGE_SYNC)).isInstanceOf(FaForbiddenException.class);
    }

    @Test
    void staffCanViewAnyWhenAtLeastOnePageGranted() {
        UserDetailsImpl staff = user("E2", RoleLevel.STAFF);
        grant("E2", "PageCode = ? AND CanView = 1", FaAccess.PAGE_STYLES, 0);
        grant("E2", "PageCode = ? AND CanView = 1", FaAccess.PAGE_SPECS, 0);
        grant("E2", "PageCode = ? AND CanView = 1", FaAccess.PAGE_SYNC, 1);
        assertThat(access.canViewAny(staff, FaAccess.ALL_PAGES)).isTrue();
    }

    @Test
    void exportRequiresCanExportOnSpecs() {
        UserDetailsImpl staff = user("E3", RoleLevel.STAFF);
        grant("E3", "PageCode = ? AND CanExport = 1", FaAccess.PAGE_SPECS, 0);
        assertThat(access.canExport(staff)).isFalse();
        assertThatThrownBy(() -> access.requireExport(staff)).isInstanceOf(FaForbiddenException.class);

        UserDetailsImpl exporter = user("E4", RoleLevel.STAFF);
        grant("E4", "PageCode = ? AND CanExport = 1", FaAccess.PAGE_SPECS, 1);
        assertThat(access.canExport(exporter)).isTrue();
    }
}
