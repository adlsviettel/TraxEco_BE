package com.trax.eco.rdml.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiExtractResult {
    private String itemCode;
    private String supplierName;
    private String origin;
    private String composition;
    private String compositionDetail;
    private String weightGsm;
    private String cuttableWidth;
    private String colorName;
    private String structure;
    private String remark;
    private String specification;
    private String size;
    private String fabricName;
    private String function;
    private String technology;
    private String description;
}
