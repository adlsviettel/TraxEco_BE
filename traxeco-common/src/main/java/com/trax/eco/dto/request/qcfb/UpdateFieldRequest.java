package com.trax.eco.dto.request.qcfb;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class UpdateFieldRequest {
    @NotBlank(message = "qrCode cannot be blank")
    private String qrCode;

    @NotBlank(message = "field cannot be blank")
    private String field;

    /** Cho phép null / rỗng để xoá giá trị của field. */
    private String value;

    private String customer;
}
