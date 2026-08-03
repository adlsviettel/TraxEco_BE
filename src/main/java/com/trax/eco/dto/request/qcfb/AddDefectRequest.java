package com.trax.eco.dto.request.qcfb;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class AddDefectRequest {
    @NotBlank(message = "qrCode cannot be blank")
    private String qrCode;

    @NotBlank(message = "defectCode cannot be blank")
    private String defectCode;

    @NotBlank(message = "point cannot be blank")
    private String point;

    @Min(value = 1, message = "qty must be greater than 0")
    private int qty;
}
