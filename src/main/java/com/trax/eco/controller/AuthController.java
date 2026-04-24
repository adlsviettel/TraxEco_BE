package com.trax.eco.controller;

import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import com.trax.eco.payload.request.LoginRequest;
import com.trax.eco.payload.response.JwtResponse;
import com.trax.eco.security.jwt.JwtUtils;
import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.PermissionService;
import com.trax.eco.service.AppPermissionService;

import java.util.Collections;
import java.util.List;
import java.util.Map;


@RestController
@RequestMapping("/api/auth")
public class AuthController {
    @Autowired
    AuthenticationManager authenticationManager;

    @Autowired
    JwtUtils jwtUtils;

    @Autowired
    PermissionService permissionService;

    @Autowired
    AppPermissionService appPermissionService;

    @PostMapping("/login")
    public ResponseEntity<?> authenticateUser(@Valid @RequestBody LoginRequest loginRequest) {

        Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(loginRequest.getUsername(), loginRequest.getPassword()));

        SecurityContextHolder.getContext().setAuthentication(authentication);
        String jwt = jwtUtils.generateJwtToken(authentication);
        
        UserDetailsImpl userDetails = (UserDetailsImpl) authentication.getPrincipal();

        Integer roleLevel = userDetails.getRoleLevel();
        boolean isSuperAdmin = permissionService.isSuperAdmin(roleLevel);
        boolean isAdmin = permissionService.isAdminOrAbove(roleLevel);
        String roleLabel = permissionService.getRoleLabel(roleLevel);

        // Check app access (SuperAdmin bypasses)
        String appCode = loginRequest.getAppCode();
        if (appCode != null && !appCode.isBlank() && !isSuperAdmin) {
            if (!appPermissionService.hasAppAccess(userDetails.getUsername(), appCode)) {
                return ResponseEntity.status(403).body(Map.of("error", "You do not have access to this application"));
            }
        }

        List<Map<String, Object>> permissions;
        if (isSuperAdmin) {
            permissions = Collections.emptyList();
        } else {
            permissions = permissionService.getUserPermissions(userDetails.getUsername());
        }

        return ResponseEntity.ok(new JwtResponse(
                jwt,
                userDetails.getEmployeeCode(),
                userDetails.getEmployeeName(),
                userDetails.getFactory(),
                userDetails.getDept(),
                userDetails.getSection(),
                roleLevel,
                roleLabel,
                isSuperAdmin,
                isAdmin,
                userDetails.getMustChangePassword(),
                permissions));
    }

    /**
     * Refresh token — takes current valid JWT and returns a new one with fresh expiration.
     * Frontend should call this before the token expires.
     */
    @PostMapping("/refresh")
    public ResponseEntity<?> refreshToken(@RequestHeader("Authorization") String authHeader) {
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            return ResponseEntity.status(401).body(Map.of("error", "No token provided"));
        }
        String oldToken = authHeader.substring(7);
        if (!jwtUtils.validateJwtToken(oldToken)) {
            return ResponseEntity.status(401).body(Map.of("error", "Token is invalid or expired"));
        }
        String username = jwtUtils.getUserNameFromJwtToken(oldToken);
        String newToken = jwtUtils.generateTokenFromUsername(username);
        return ResponseEntity.ok(Map.of("token", newToken));
    }
}
