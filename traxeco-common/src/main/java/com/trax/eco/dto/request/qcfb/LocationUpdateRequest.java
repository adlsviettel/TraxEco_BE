package com.trax.eco.dto.request.qcfb;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;

@Data
public class LocationUpdateRequest {
    @NotEmpty(message = "qrCodes cannot be empty")
    private List<String> qrCodes;

    @NotBlank(message = "location cannot be blank")
    private String location;
}
