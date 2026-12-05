package com.trax.eco.dto;

import lombok.Data;

@Data
public class PoPackingStatusDTO {
    private String jobNo;
    private String jobDetId;
    private String inseamId;
    private String color;
    private String colorId;
    private String sizx;
    private String sizeId;
    private String upcCode;
    private String poNo;
    private String shipNo;
    private Integer qty;
    private Integer ttlQty;
    private String custNo;
    private Integer sumOutput;
    private Integer balance;
    private String dim3Id;
    private String dim3;
    private String orderDetId;
    private String country;
    private String garmentType;
    private String facLine;
}
