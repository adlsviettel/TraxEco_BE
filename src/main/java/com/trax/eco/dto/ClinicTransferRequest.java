package com.trax.eco.dto;

import lombok.Data;

@Data
public class ClinicTransferRequest {
    private Integer medicineId;
    private String toFactory;
    private Integer quantity;
}
