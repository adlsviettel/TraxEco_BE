package com.trax.eco.dto;

import lombok.Data;

@Data
public class MeasurementUpdateRequest {
    private Double widthB;
    private Double widthM;
    private Double widthE;
    private Double yard;
    private Double moisture;
    private Double gsm;
    private Integer color;
    private Integer handfeel;
    private Integer odor;
}
