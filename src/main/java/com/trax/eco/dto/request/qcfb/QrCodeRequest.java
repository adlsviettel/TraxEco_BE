package com.trax.eco.dto.request.qcfb;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class QrCodeRequest {
    @NotBlank(message = "qrCode cannot be blank")
    private String qrCode;

    /** Khách hàng đang chọn trên màn hình kiểm (quyết định công thức tính điểm). */
    private String customer;
}
