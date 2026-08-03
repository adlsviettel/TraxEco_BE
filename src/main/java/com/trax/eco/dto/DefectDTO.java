package com.trax.eco.dto;

import lombok.Data;

@Data
public class DefectDTO {
    private Integer id;
    private String defectCode;
    private String defectName;
    private Integer qtyDefect;
    private Integer defectPoint;
    private String picLink;
    private String yrdsDefect;
}
