package com.trax.eco.dto;

import lombok.Data;
import java.util.Date;

@Data
public class ClinicWarehouseStockDTO {
    private Integer stockId;
    private Integer medicineId;
    private String medicineName;
    private String factory;
    private Integer quantity;
    private Integer unitPrice;
    private Date mfgDate;
    private Date expDate;
}
