package com.trax.eco.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.util.Date;

@Entity
@Table(name = "clinic_beds")
@Data
public class ClinicBed {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Integer id;

    @Column(name = "bed_code", length = 50)
    private String bedCode;

    @Column(name = "bed_name", length = 100)
    private String bedName;

    @Column(name = "is_occupied")
    private Boolean isOccupied;

    @Column(name = "employee_code", length = 50)
    private String employeeCode;

    @Column(name = "employee_name", length = 255)
    private String employeeName;

    @Column(name = "sickness", length = 255)
    private String sickness;

    @Column(name = "admit_time")
    @Temporal(TemporalType.TIMESTAMP)
    private Date admitTime;

    @Column(name = "factory", length = 100)
    private String factory;
}
