package com.trax.eco.service;

import com.trax.eco.security.RoleLevel;
import com.trax.eco.security.services.UserDetailsImpl;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collection;
import java.util.List;
import java.util.Map;

@Service
public class AdminPolicyService {

    public record Target(String employeeCode, int roleLevel, String factory) {}

    @Autowired
    private DataSource dataSource;

    @Autowired
    private AppPermissionService appPermissionService;

    public Target loadTarget(String employeeCode) {
        if (employeeCode == null || employeeCode.isBlank()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND");
        }
        String sql = "SELECT EmployeeCode, RoleLevel, Factory FROM dbo.Accounts WHERE EmployeeCode = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, employeeCode.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    int role = rs.getObject("RoleLevel") != null ? rs.getInt("RoleLevel") : RoleLevel.WORKER;
                    String factory = rs.getString("Factory");
                    return new Target(rs.getString("EmployeeCode").trim(), role, factory);
                }
            }
        } catch (SQLException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "DB_ERROR: " + e.getMessage());
        }
        throw new ResponseStatusException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND");
    }

    public int getActorLevel(UserDetailsImpl actor) {
        return actor.getRoleLevel() != null ? actor.getRoleLevel() : RoleLevel.WORKER;
    }

    public void assertCanManageUser(UserDetailsImpl actor, Target target) {
        int a = getActorLevel(actor);
        if (actor.getUsername().equalsIgnoreCase(target.employeeCode())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "SELF_MODIFY_NOT_ALLOWED");
        }
        if (a == RoleLevel.SUPER_ADMIN) {
            return;
        }
        if (target.roleLevel() <= a) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "TARGET_ROLE_TOO_HIGH");
        }
        if (a >= RoleLevel.SUPERVISOR) {
            String actorFactory = actor.getFactory();
            String targetFactory = target.factory();
            if (actorFactory != null && !actorFactory.isBlank() && targetFactory != null && !targetFactory.isBlank()) {
                if (!actorFactory.trim().equalsIgnoreCase(targetFactory.trim())) {
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "TARGET_OUTSIDE_FACTORY");
                }
            }
        }
    }

    public void assertCanAssignRole(UserDetailsImpl actor, int newRole) {
        int a = getActorLevel(actor);
        if (a == RoleLevel.SUPER_ADMIN) {
            return;
        }
        if (newRole <= a) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "ROLE_ASSIGN_TOO_HIGH");
        }
    }

    public void assertCanAssignApps(UserDetailsImpl actor, Collection<String> appCodes) {
        int a = getActorLevel(actor);
        if (a <= RoleLevel.ADMIN) {
            return;
        }
        List<String> myApps = appPermissionService.getUserAppCodes(actor.getUsername());
        for (String code : appCodes) {
            if (!myApps.contains(code.trim())) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "CANNOT_ASSIGN_UNOWNED_APP: " + code);
            }
        }
    }

    public void assertCanGrant(UserDetailsImpl actor, Target target, String pageCode, Map<String, Boolean> flags) {
        int a = getActorLevel(actor);
        assertCanManageUser(actor, target);

        // Bypass check: only SuperAdmin and Admin
        boolean hasBypass = Boolean.TRUE.equals(flags.get("canBypassCheck")) ||
                Boolean.TRUE.equals(flags.get("bypassQC")) ||
                Boolean.TRUE.equals(flags.get("bypassRelax")) ||
                Boolean.TRUE.equals(flags.get("bypassLabTest")) ||
                Boolean.TRUE.equals(flags.get("bypassSunrise"));

        if (hasBypass && a > RoleLevel.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "BYPASS_REQUIRES_ADMIN");
        }

        if (a <= RoleLevel.ADMIN) {
            return;
        }

        // Supervisor: check that the page belongs to an app that the actor has access to
        String appCodeOfPage = getAppCodeForPage(pageCode);
        if (appCodeOfPage != null && !appCodeOfPage.isBlank()) {
            List<String> myApps = appPermissionService.getUserAppCodes(actor.getUsername());
            if (!myApps.contains(appCodeOfPage)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "PAGE_OUTSIDE_ALLOWED_APPS");
            }
        }
    }

    public String getAppCodeForPage(String pageCode) {
        if (pageCode == null) return null;
        String sql = "SELECT AppCode FROM dbo.Pages WHERE PageCode = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, pageCode.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getString("AppCode");
                }
            }
        } catch (SQLException ignored) {}
        return null;
    }
}
