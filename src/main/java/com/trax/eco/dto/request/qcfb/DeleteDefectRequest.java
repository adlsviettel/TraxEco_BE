package com.trax.eco.dto.request.qcfb;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class DeleteDefectRequest {
    @NotBlank(message = "qrCode cannot be blank")
    private String qrCode;

    @NotBlank(message = "defectCode cannot be blank")
    private String defectCode;

    @NotBlank(message = "defectPoint cannot be blank")
    private String defectPoint;
}
