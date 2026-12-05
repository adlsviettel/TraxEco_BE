package com.trax.eco.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.util.Date;

@Entity
@Table(name = "clinic_bed_history")
@Data
public class ClinicBedHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Integer id;

    @Column(name = "bed_name", length = 100)
    private String bedName;

    @Column(name = "employee_code", length = 50)
    private String employeeCode;

    @Column(name = "employee_name", length = 255)
    private String employeeName;

    @Column(name = "sickness", length = 255)
    private String sickness;

    @Column(name = "admit_time")
    @Temporal(TemporalType.TIMESTAMP)
    private Date admitTime;

    @Column(name = "discharge_time")
    @Temporal(TemporalType.TIMESTAMP)
    private Date dischargeTime;

    @Column(name = "factory", length = 100)
    private String factory;
}
