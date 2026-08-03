package com.trax.eco.dto.request;

import lombok.Data;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
public class TccImportRequest {
    private String requestId;
    private LocalDateTime createdAt;
    private String monthYear;
    private String requesterName;
    private String customer;
    private String season;
    private String styleNumber;
    private String productType;
    private String sampleStage;
    private String factory;
    private LocalDate fabricDeliveryDate;
    private Boolean fabricNoNeed;
    private LocalDate paperPatternDeliveryDate;
    private Boolean paperPatternNoNeed;
    private LocalDate trimDeliveryDate;
    private Boolean trimNoNeed;
    private LocalDate sampleSketchDeliveryDate;
    private Boolean sampleSketchNoNeed;
    private String processType;
    private String operationDescription;
    private String machineType;
    private String machineDimension;
    private String sizesRequired;
    private Boolean isPriority;
    private String priorityReason;
    private LocalDate expectedDeliveryDate;
    private String lineQuantity;
    private LocalDate materialReceivedDate;
    private LocalDate startDate;
    private LocalDate finishedDate;
    private String status;
    private String delayRemakeReason;
    private Integer templateQty;
    private LocalDate releasedDate;
    private String developerName;
    private String comments;
    private String remarks;
}
