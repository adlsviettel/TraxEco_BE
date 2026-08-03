package com.trax.eco.dto;

import lombok.Data;
import java.util.List;

@Data
public class RollDataDTO {
    private String invoiceNo;
    private String supCode;
    private String qrCode;
    private String orderNumber;
    private String rollItem;
    private String color;
    private String batchNo;
    private String rollNo;
    private Double shipLength;
    private Double width;
    private Double nw;
    private Double gw;
    private Double itemMoisture;
    private String rollLocation;

    // QC Inspection Input Fields
    private Double insptWidthB;
    private Double insptWidthM;
    private Double insptWidthE;
    private Double insptWidthEx;
    private Double insptLenght;
    private Double actualMeasuredMoisture;
    private Double gsm;
    private String colorApp;
    private String handfeel;
    private String odorTest;
    private String status;
    private String insptReslt;

    private List<DefectDTO> defects;
}
