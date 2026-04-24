package com.trax.eco.security.services;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.trax.eco.entity.UserQc;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public class UserDetailsImpl implements UserDetails {
    private static final long serialVersionUID = 1L;

    private String employeeCode;
    private String employeeName;

    @JsonIgnore
    private String password;

    private String factory;
    private String dept;
    private String section;
    private Integer roleLevel;
    private Boolean active;
    private Boolean mustChangePassword;

    private Collection<? extends GrantedAuthority> authorities;

    public UserDetailsImpl(String employeeCode, String employeeName, String factory, String dept, String section,
                           Integer roleLevel, Boolean active, Boolean mustChangePassword, String password,
                           Collection<? extends GrantedAuthority> authorities) {
        this.employeeCode = employeeCode;
        this.employeeName = employeeName;
        this.factory = factory;
        this.dept = dept;
        this.section = section;
        this.roleLevel = roleLevel;
        this.active = active;
        this.mustChangePassword = mustChangePassword;
        this.password = password;
        this.authorities = authorities;
    }

    public static UserDetailsImpl build(UserQc user) {
        List<GrantedAuthority> authorities = Collections.singletonList(new SimpleGrantedAuthority("ROLE_USER"));

        return new UserDetailsImpl(
                user.getEmployeeCode(),
                user.getEmployeeName(),
                user.getFactory(),
                user.getDept(),
                user.getSection(),
                user.getRoleLevel(),
                user.getIsActive(),
                user.getMustChangePassword(),
                user.getPassword(),
                authorities);
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return authorities;
    }

    public String getEmployeeCode() {
        return employeeCode;
    }

    public String getEmployeeName() {
        return employeeName;
    }

    public String getFactory() {
        return factory;
    }

    public String getDept() {
        return dept;
    }

    public String getSection() {
        return section;
    }

    public Integer getRoleLevel() {
        return roleLevel;
    }

    public Boolean getMustChangePassword() {
        return mustChangePassword != null && mustChangePassword;
    }

    @Override
    public String getPassword() {
        return password;
    }

    @Override
    public String getUsername() {
        return employeeCode;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return active != null && active;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o)
            return true;
        if (o == null || getClass() != o.getClass())
            return false;
        UserDetailsImpl user = (UserDetailsImpl) o;
        return Objects.equals(employeeCode, user.employeeCode);
    }
}
