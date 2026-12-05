package com.trax.eco.dto;

import lombok.Data;

@Data
public class ClinicDispenseDetailRequest {
    private String idMed;
    private Integer qty;
}
