package com.trax.eco.dto.request.qcfb;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class AddDefectRequest {
    @NotBlank(message = "qrCode cannot be blank")
    private String qrCode;

    @NotBlank(message = "defectCode cannot be blank")
    private String defectCode;

    /** Điểm lỗi theo hệ 4 điểm (1..4). 0 = chế độ Check Cycle (đếm lỗi, không tính điểm). */
    @NotNull(message = "point cannot be null")
    @Min(value = 0, message = "point must be between 0 and 4")
    @Max(value = 4, message = "point must be between 0 and 4")
    private Integer point;

    /** Tên ảnh lỗi (không có đuôi .jpg) đã upload qua /image/upload. */
    private String imgName;

    /** Vị trí yard của lỗi (tuỳ chọn). */
    private String yard;

    private String customer;
}
