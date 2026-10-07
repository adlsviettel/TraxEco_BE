package com.trax.eco.dto.request.qcfb;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * Request thao tác trên một dòng lỗi đã có (xoá / đổi số lượng / gắn ảnh).
 * Khoá dòng lỗi: (qrCode, defectCode, defectPoint) — giống SP InlineFBGetData.
 */
@Data
public class DeleteDefectRequest {
    @NotBlank(message = "qrCode cannot be blank")
    private String qrCode;

    @NotBlank(message = "defectCode cannot be blank")
    private String defectCode;

    @NotNull(message = "defectPoint cannot be null")
    private Integer defectPoint;

    /** Dùng cho /defect/change-qty. <= 0 sẽ xoá dòng lỗi. */
    private Integer newQty;

    /** Dùng cho /defect/image. */
    private String imgName;

    private String customer;
}
