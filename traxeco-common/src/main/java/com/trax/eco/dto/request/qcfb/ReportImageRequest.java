package com.trax.eco.dto.request.qcfb;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class ReportImageRequest {
    @NotBlank(message = "qrCode cannot be blank")
    private String qrCode;

    @NotBlank(message = "imgName cannot be blank")
    private String imgName;

    private String customer;
}
