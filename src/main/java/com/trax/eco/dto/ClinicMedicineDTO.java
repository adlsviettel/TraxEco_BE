package com.trax.eco.dto;

import lombok.Data;

@Data
public class ClinicMedicineDTO {
    private String idMed;
    private String nameMed;
    private String idGroup;
    private String unit;
    private String packageType;
    private Integer balance;
}
