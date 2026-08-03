package com.trax.eco.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TccLeadTimeConfigResponse {
    private Long id;
    private String factoryCategory;
    private String factoryName;
    private String processType;
    private Integer leadTimeDays;
}
