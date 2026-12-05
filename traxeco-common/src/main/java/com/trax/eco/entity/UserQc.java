package com.trax.eco.entity;

import jakarta.persistence.*;
import lombok.Data;

@Entity
@Table(name = "Accounts")
@Data
public class UserQc {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "Id")
    private Integer id;

    @Column(name = "EmployeeCode", length = 50, nullable = false, unique = true)
    private String employeeCode;

    @Column(name = "EmployeeName", length = 150)
    private String employeeName;

    @Column(name = "Password", length = 100, nullable = false)
    private String password;

    @Column(name = "Factory", length = 50)
    private String factory;

    @Column(name = "Dept", length = 50)
    private String dept;

    @Column(name = "Section", length = 50)
    private String section;

    @Column(name = "RoleLevel", nullable = false)
    private Integer roleLevel;

    @Column(name = "IsActive", nullable = false)
    private Boolean isActive;

    @Column(name = "MustChangePassword", nullable = false)
    private Boolean mustChangePassword;

    @Column(name = "CreatedBy", length = 50)
    private String createdBy;

    @Column(name = "CreatedDate")
    private java.sql.Timestamp createdDate;

    @Column(name = "UpdatedBy", length = 50)
    private String updatedBy;

    @Column(name = "UpdatedDate")
    private java.sql.Timestamp updatedDate;
}
