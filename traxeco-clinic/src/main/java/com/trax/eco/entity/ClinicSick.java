package com.trax.eco.entity;

import jakarta.persistence.*;
import lombok.Data;

@Entity
@Table(name = "clinic_diseases")
@Data
public class ClinicSick {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "disease_id")
    private Integer diseaseId;

    @Column(name = "disease_code", length = 30)
    private String diseaseCode;

    @Column(name = "disease_name", length = 200)
    private String diseaseName;

    @Column(name = "is_active", insertable = false, updatable = false)
    private Boolean isActive;
}
