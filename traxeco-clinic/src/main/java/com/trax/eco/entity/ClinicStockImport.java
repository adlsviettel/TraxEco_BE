package com.trax.eco.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.util.Date;

@Entity
@Table(name = "clinic_stock_imports")
@Data
public class ClinicStockImport {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "import_id")
    private Integer importId;

    @Column(name = "import_code", length = 50)
    private String importCode;

    @Column(name = "medicine_id", nullable = false)
    private Integer medicineId;

    @Column(name = "supplier_id")
    private Integer supplierId;

    @Column(name = "factory", length = 10, nullable = false)
    private String factory;

    @Column(name = "quantity", nullable = false)
    private Integer quantity;

    @Column(name = "buy_price")
    private Double buyPrice;

    @Column(name = "mfg_date")
    @Temporal(TemporalType.DATE)
    private Date mfgDate;

    @Column(name = "exp_date")
    @Temporal(TemporalType.DATE)
    private Date expDate;

    @Column(name = "import_date", nullable = false)
    @Temporal(TemporalType.TIMESTAMP)
    private Date importDate;

    @Column(name = "created_by", length = 30)
    private String createdBy;

    @Column(name = "created_date", nullable = false)
    @Temporal(TemporalType.TIMESTAMP)
    private Date createdDate;

    @Column(name = "remark", length = 200)
    private String remark;
}
