package com.trax.eco.payload.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
public class JwtResponse {
    private String token;
    private String type = "Bearer";
    private String employeeCode;
    private String employeeName;
    private String factory;
    private String dept;
    private String section;
    private Integer roleLevel;
    private String roleLabel;

    @JsonProperty("isSuperAdmin")
    private boolean isSuperAdmin;

    @JsonProperty("isAdmin")
    private boolean isAdmin;

    private boolean mustChangePassword;

    private List<Map<String, Object>> permissions;

    public JwtResponse(String accessToken, String employeeCode, String employeeName,
                       String factory, String dept, String section, Integer roleLevel, String roleLabel,
                       boolean isSuperAdmin, boolean isAdmin, boolean mustChangePassword,
                       List<Map<String, Object>> permissions) {
        this.token = accessToken;
        this.employeeCode = employeeCode;
        this.employeeName = employeeName;
        this.factory = factory;
        this.dept = dept;
        this.section = section;
        this.roleLevel = roleLevel;
        this.roleLabel = roleLabel;
        this.isSuperAdmin = isSuperAdmin;
        this.isAdmin = isAdmin;
        this.mustChangePassword = mustChangePassword;
        this.permissions = permissions;
    }
}
