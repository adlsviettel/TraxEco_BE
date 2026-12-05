package com.trax.eco.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.util.Date;

@Entity
@Table(name = "clinic_visit_medicines")
@Data
public class ClinicHistoryMed {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "visit_med_id")
    private Integer visitMedId;

    @Column(name = "visit_id")
    private Integer visitId;

    @Column(name = "medicine_id")
    private Integer medicineId;

    @Column(name = "quantity")
    private Integer quantity;

    @Column(name = "factory", length = 10)
    private String factory;

    @Column(name = "created_date")
    @Temporal(TemporalType.TIMESTAMP)
    private Date createdDate;
}
