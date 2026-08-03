package com.trax.eco.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.util.Date;

@Entity
@Table(name = "clinic_visits")
@Data
public class ClinicHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "visit_id")
    private Integer visitId;

    @Column(name = "visit_code", length = 100)
    private String visitCode;

    @Column(name = "visit_type", length = 10)
    private String visitType;

    @Column(name = "employee_code", length = 15)
    private String employeeCode;

    @Column(name = "disease_id")
    private Integer diseaseId;

    @Column(name = "factory", length = 10)
    private String factory;

    @Column(name = "visit_date")
    @Temporal(TemporalType.TIMESTAMP)
    private Date visitDate;

    @Column(name = "created_by", length = 30)
    private String createdBy;

    @Column(name = "remark", length = 500)
    private String remark;
}
