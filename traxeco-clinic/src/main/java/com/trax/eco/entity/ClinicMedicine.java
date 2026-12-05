package com.trax.eco.entity;

import jakarta.persistence.*;
import lombok.Data;

@Entity
@Table(name = "clinic_medicines")
@Data
public class ClinicMedicine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "medicine_id")
    private Integer medicineId;

    @Column(name = "medicine_code", length = 30)
    private String medicineCode;

    @Column(name = "medicine_name", length = 200)
    private String medicineName;

    @Column(name = "group_id")
    private Integer groupId;

    @Column(name = "supplier_id", length = 20)
    private String supplierId;

    @Column(name = "unit", length = 50)
    private String unit;

    @Column(name = "\"package\"", length = 50)
    private String packageType;

    @Column(name = "unit_price")
    private Integer unitPrice;

    @Column(name = "description", length = 500)
    private String description;

    @Column(name = "composition", length = 500)
    private String composition;

    @Column(name = "indication", length = 500)
    private String indication;

    @Column(name = "dosage", length = 500)
    private String dosage;

    @Column(name = "precaution", length = 500)
    private String precaution;

    @Column(name = "storage", length = 500)
    private String storage;

    // Read-only: DB default ((1)) applies on insert; soft-delete is done via JDBC in master data
    @Column(name = "is_active", insertable = false, updatable = false)
    private Boolean isActive;
}
