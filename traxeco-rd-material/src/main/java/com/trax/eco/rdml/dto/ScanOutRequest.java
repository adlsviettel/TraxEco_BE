package com.trax.eco.rdml.dto;

import lombok.Data;

import java.math.BigDecimal;

@Data
public class ScanOutRequest {
    private String holder;           // required
    private BigDecimal qtyChanged;   // required, positive = taken out
    private String note;
    private String photoUrl;
}

