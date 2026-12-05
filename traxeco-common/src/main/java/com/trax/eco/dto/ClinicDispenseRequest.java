package com.trax.eco.dto;

import lombok.Data;
import java.util.List;

@Data
public class ClinicDispenseRequest {
    private String employeeCode;
    private String idSick;
    private String type; // "MED" or "CABIN"
    private String factory;
    private List<ClinicDispenseDetailRequest> items;
}
