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
        private List<String> lockedPlasticCodes;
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
        private String ctnSize;
        private String suggestedPartitionType;
        private String buyerItem;
        private String style;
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

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class ValidateCrateResponse {
        private boolean valid;
        private String message;
        private String rfidCode;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class PoLockCheckResponse {
        private boolean lineLocked;
        private boolean poBlocked;
        private boolean alreadyRequested;
        private String requestedAt;
        private String unlockApiUrl;
        private String message;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class RecallAgvItemDto {
        private Long id;
        private String poNo;
        private String manuSize;
        private int pkQty;
        private String plasticCode;
        private String ctnSeriNo;
        private String sysCreateDate;
        private String jobNo;
        private String partitionType;
        private String rfidCode;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RecallAgvRequest {
        private String facLine;
        private List<RecallAgvItemDto> items;
    }
}
