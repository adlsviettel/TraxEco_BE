package com.trax.eco.dto;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class F2SPlasticCrateDTO {
    private Long id;
    private String facLine;
    private String poNo;
    private String manuSize;
    private String ctnSeriNo;
    private Integer packedQty;
    private String plasticCode;
    private String createdBy;
    private LocalDateTime sysCreateDate;
    private String ext1;
    private Integer isActive;
    private String ctnBarCode;
}
