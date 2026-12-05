package com.trax.eco.dto;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class F2SCartonDetailsDTO {
    private String planRefNo;
    private String poNo;
    private String ctnNo;
    private String ctnSeriNo;
    private String ctnBarCode;
    private Integer packedQty;
    private String custSize;
    private String manuSize;
    private String createdBy;
    private String factory;
    private LocalDateTime sysCreateDate;
    private String recNo;
    private String ctnLocation;
    private String shipStatus;
    private String reScan;
    private String comment1;
}
