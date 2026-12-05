package com.trax.eco.dto.request;

import lombok.Data;
import java.time.LocalDate;

@Data
public class TccUpdateProgressRequest {
    private LocalDate materialReceivedDate;
    private LocalDate paperPatternReceivedDate;
    private LocalDate trimReceivedDate;
    private LocalDate fabricReceivedDate;
    private LocalDate sampleSketchReceivedDate;
    private LocalDate startDate;
    private LocalDate finishedDate;
    private LocalDate expectedDeliveryDate;
    private String status;
    private String developerName;
    private String delayRemakeReason;
    private Integer templateQty;
    private String templateType;
    private String remarks;
    private String comments;
    private LocalDate releasedDate;

    // Flags to explicitly clear dates
    private Boolean clearMaterialReceivedDate;
    private Boolean clearPaperPatternReceivedDate;
    private Boolean clearTrimReceivedDate;
    private Boolean clearFabricReceivedDate;
    private Boolean clearSampleSketchReceivedDate;
    private Boolean clearStartDate;
    private Boolean clearFinishedDate;
    private Boolean clearExpectedDeliveryDate;
    private Boolean clearReleasedDate;
    private Boolean clearConfirmDeliveryDate;

    private LocalDate confirmDeliveryDate;
    private String confirmStatus;

    // Request Details fields (editable via toggle)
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
    private Boolean clearFabricDeliveryDate;
    private Boolean clearPaperPatternDeliveryDate;
    private Boolean clearTrimDeliveryDate;
    private Boolean clearSampleSketchDeliveryDate;
    private String queueStatus;
}
