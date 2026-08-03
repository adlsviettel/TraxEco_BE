package com.trax.eco.dto.request.qcfb;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class UpdateFieldRequest {
    @NotBlank(message = "qrCode cannot be blank")
    private String qrCode;

    @NotBlank(message = "field cannot be blank")
    private String field;

    @NotBlank(message = "value cannot be blank")
    private String value;
}
