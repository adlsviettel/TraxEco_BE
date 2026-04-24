package com.trax.eco.payload;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

public class AutoDeliveryDto {

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class AutoDeliveryDataResponse {
        private List<SewingOutputDto> sewingOutput;
        private List<PackingPlanDto> packingPlan;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SewingOutputDto {
        private String size;
        private int qtyPo;
        private int qtyScanOut;
        private int qtyPacked;
        private int balance;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class PackingPlanDto {
        private int cartonNo;
        private String cartonIndex;
        private String ctnSeriNo;
        private List<PackingPlanSizeDetailDto> sizes;
        private int totalPcs;
        private String packStt;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PackingPlanSizeDetailDto {
        private String size;
        private String custSize;
        private int qty;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SavePackQueueRequest {
        private String activePO;
        private String facLine;
        private String username;
        private boolean callAgv;
        private List<PackQueueItemDto> items;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PackQueueItemDto {
        private int cartonNo;
        private String ctnSeriNo;
        private String packTypeCode;
        private String crateBarcode;
        private int totalPcs;
        private List<PackingPlanSizeDetailDto> sizes;
    }
}
