package com.trax.eco.entity;

import jakarta.persistence.*;
import lombok.Data;

@Entity
@Table(name = "clinic_medicine_groups")
@Data
public class ClinicMedicineGroup {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "group_id")
    private Integer groupId;

    @Column(name = "group_code", length = 30)
    private String groupCode;

    @Column(name = "group_name", length = 200)
    private String groupName;

    @Column(name = "is_active", insertable = false, updatable = false)
    private Boolean isActive;
}
