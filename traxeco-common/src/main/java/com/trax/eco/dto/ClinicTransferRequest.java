package com.trax.eco.dto;

import lombok.Data;

@Data
public class ClinicTransferRequest {
    private Integer medicineId;
    private String toFactory;
    private Integer quantity;
    /** Optional: the specific MAIN lot (clinic_stock.stock_id) to deduct from. If null, FIFO across MAIN lots. */
    private Integer stockId;
}
