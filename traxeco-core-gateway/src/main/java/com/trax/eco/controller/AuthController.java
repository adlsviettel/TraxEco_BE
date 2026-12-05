package com.trax.eco.controller;

import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

import com.trax.eco.payload.request.LoginRequest;
import com.trax.eco.payload.response.JwtResponse;
import com.trax.eco.payload.response.ApiResponse;
import com.trax.eco.security.jwt.JwtUtils;
import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.PermissionService;
import com.trax.eco.service.AppPermissionService;
import com.trax.eco.service.UserSessionService;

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

    @Autowired
    UserSessionService userSessionService;

    @PostMapping("/login")
    public ResponseEntity<ApiResponse<JwtResponse>> authenticateUser(@Valid @RequestBody LoginRequest loginRequest) {

        Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(loginRequest.getUsername(), loginRequest.getPassword()));

        SecurityContextHolder.getContext().setAuthentication(authentication);
        String jwt = jwtUtils.generateJwtToken(authentication);
        
        UserDetailsImpl userDetails = (UserDetailsImpl) authentication.getPrincipal();
        userSessionService.saveSession(userDetails.getUsername(), jwt);

        Integer roleLevel = userDetails.getRoleLevel();
        boolean isSuperAdmin = permissionService.isSuperAdmin(roleLevel);
        boolean isAdmin = permissionService.isAdminOrAbove(roleLevel);
        String roleLabel = permissionService.getRoleLabel(roleLevel);

        // Check app access (SuperAdmin bypasses)
        String appCode = loginRequest.getAppCode();
        if (appCode != null && !appCode.isBlank() && !isSuperAdmin) {
            if (!appPermissionService.hasAppAccess(userDetails.getUsername(), appCode)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have access to this application");
            }
        }

        List<Map<String, Object>> permissions;
        if (isSuperAdmin) {
            permissions = Collections.emptyList();
        } else {
            permissions = permissionService.getUserPermissions(userDetails.getUsername());
        }

        JwtResponse res = new JwtResponse(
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
                permissions);
                
        return ResponseEntity.ok(ApiResponse.success(res));
    }

    /**
     * Refresh token — takes current valid JWT and returns a new one with fresh expiration.
     */
    @PostMapping("/refresh")
    public ResponseEntity<ApiResponse<Map<String, String>>> refreshToken(@RequestHeader("Authorization") String authHeader) {
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "No token provided");
        }
        String oldToken = authHeader.substring(7);
        if (!jwtUtils.validateJwtToken(oldToken)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Token is invalid or expired");
        }
        String username = jwtUtils.getUserNameFromJwtToken(oldToken);
        if (!userSessionService.isSessionActive(username, oldToken)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "SESSION_KICKED_OUT");
        }
        String newToken = jwtUtils.generateTokenFromUsername(username);
        userSessionService.saveSession(username, newToken);
        return ResponseEntity.ok(ApiResponse.success(Map.of("token", newToken)));
    }

    @ExceptionHandler(org.springframework.security.core.AuthenticationException.class)
    public ResponseEntity<ApiResponse<Object>> handleAuthenticationException(org.springframework.security.core.AuthenticationException e) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(ApiResponse.error(HttpStatus.UNAUTHORIZED.value(), e.getMessage()));
    }
}
