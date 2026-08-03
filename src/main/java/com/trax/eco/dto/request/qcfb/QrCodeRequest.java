package com.trax.eco.dto.request.qcfb;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class QrCodeRequest {
    @NotBlank(message = "qrCode cannot be blank")
    private String qrCode;
}
