package com.trax.eco.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.util.Date;

@Entity
@Table(name = "clinic_stock")
@Data
public class ClinicWarehouse {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "stock_id")
    private Integer stockId;

    @Column(name = "medicine_id")
    private Integer medicineId;

    @Column(name = "factory", length = 10)
    private String factory;

    @Column(name = "quantity")
    private Integer quantity;

    @Column(name = "unit_price")
    private Integer unitPrice;

    @Column(name = "mfg_date")
    @Temporal(TemporalType.TIMESTAMP)
    private Date mfgDate;

    @Column(name = "exp_date")
    @Temporal(TemporalType.TIMESTAMP)
    private Date expDate;
}
