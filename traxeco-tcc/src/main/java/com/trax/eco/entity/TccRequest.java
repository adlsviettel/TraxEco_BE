package com.trax.eco.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "TCC_Requests")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TccRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "Id")
    private Long id;

    @Column(name = "RequestId", length = 50, nullable = false, unique = true)
    private String requestId;

    @Column(name = "CreatedAt", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "MonthYear", length = 30)
    private String monthYear;

    @Column(name = "RequesterName", length = 100, nullable = false)
    private String requesterName;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "CustomerId")
    @com.fasterxml.jackson.annotation.JsonIgnore
    private TccMetadata customerEntity;

    @Transient
    @com.fasterxml.jackson.annotation.JsonProperty("customer")
    public String getCustomer() {
        return customerEntity != null ? customerEntity.getValue() : null;
    }

    @Transient
    @com.fasterxml.jackson.annotation.JsonProperty("customerId")
    public Long getCustomerId() {
        return customerEntity != null ? customerEntity.getId() : null;
    }

    @Column(name = "Season", length = 50)
    private String season;

    @Column(name = "StyleNumber", length = 100)
    private String styleNumber;

    @Column(name = "ProductType", length = 100)
    private String productType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "SampleStageId")
    @com.fasterxml.jackson.annotation.JsonIgnore
    private TccMetadata sampleStageEntity;

    @Transient
    @com.fasterxml.jackson.annotation.JsonProperty("sampleStage")
    public String getSampleStage() {
        return sampleStageEntity != null ? sampleStageEntity.getValue() : null;
    }

    @Transient
    @com.fasterxml.jackson.annotation.JsonProperty("sampleStageId")
    public Long getSampleStageId() {
        return sampleStageEntity != null ? sampleStageEntity.getId() : null;
    }

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "FactoryId")
    @com.fasterxml.jackson.annotation.JsonIgnore
    private TccMetadata factoryEntity;

    @Transient
    @com.fasterxml.jackson.annotation.JsonProperty("factory")
    public String getFactory() {
        return factoryEntity != null ? factoryEntity.getValue() : null;
    }

    @Transient
    @com.fasterxml.jackson.annotation.JsonProperty("factoryId")
    public Long getFactoryId() {
        return factoryEntity != null ? factoryEntity.getId() : null;
    }

    @Column(name = "MaterialSentDate")
    private LocalDate fabricDeliveryDate;

    @Column(name = "FabricNoNeed")
    private Boolean fabricNoNeed;

    @Column(name = "PaperPatternDeliveryDate")
    private LocalDate paperPatternDeliveryDate;

    @Column(name = "PaperPatternNoNeed")
    private Boolean paperPatternNoNeed;

    @Column(name = "TrimDeliveryDate")
    private LocalDate trimDeliveryDate;

    @Column(name = "TrimNoNeed")
    private Boolean trimNoNeed;

    @Column(name = "SampleSketchDeliveryDate")
    private LocalDate sampleSketchDeliveryDate;

    @Column(name = "SampleSketchNoNeed")
    private Boolean sampleSketchNoNeed;

    @Column(name = "ProcessType", length = 50, nullable = false)
    private String processType;

    @Column(name = "OperationDescription", length = 500)
    private String operationDescription;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "MachineTemplateId")
    @com.fasterxml.jackson.annotation.JsonIgnore
    private TccMachineTemplate machineTemplateEntity;

    @Transient
    @com.fasterxml.jackson.annotation.JsonProperty("machineType")
    public String getMachineType() {
        return machineTemplateEntity != null ? machineTemplateEntity.getMachineType() : null;
    }

    @Transient
    @com.fasterxml.jackson.annotation.JsonProperty("machineDimension")
    public String getMachineDimension() {
        return machineTemplateEntity != null ? machineTemplateEntity.getMachineDimension() : null;
    }

    @Transient
    @com.fasterxml.jackson.annotation.JsonProperty("machineTemplateId")
    public Long getMachineTemplateId() {
        return machineTemplateEntity != null ? machineTemplateEntity.getId() : null;
    }

    @Column(name = "SizesRequired", length = 100)
    private String sizesRequired;

    @Column(name = "IsPriority")
    private Boolean isPriority;

    @Column(name = "PriorityReason", length = 500)
    private String priorityReason;

    @Column(name = "ExpectedDeliveryDate")
    private LocalDate expectedDeliveryDate;

    @Column(name = "LineQuantity", length = 100)
    private String lineQuantity;

    // TCC Admin fields
    @Column(name = "MaterialReceivedDate")
    private LocalDate fabricReceivedDate;

    @Transient
    @com.fasterxml.jackson.annotation.JsonProperty("materialReceivedDate")
    public LocalDate getMaterialReceivedDate() {
        return fabricReceivedDate;
    }

    public void setMaterialReceivedDate(LocalDate date) {
        this.fabricReceivedDate = date;
    }

    @Column(name = "PaperPatternReceivedDate")
    private LocalDate paperPatternReceivedDate;

    @Column(name = "TrimReceivedDate")
    private LocalDate trimReceivedDate;

    @Column(name = "SampleSketchReceivedDate")
    private LocalDate sampleSketchReceivedDate;

    @Column(name = "StartDate")
    private LocalDate startDate;

    @Column(name = "FinishedDate")
    private LocalDate finishedDate;

    @Column(name = "Status", length = 50)
    private String status;

    @Column(name = "DelayRemakeReason", length = 500)
    private String delayRemakeReason;

    @Column(name = "TemplateQty")
    private Integer templateQty;

    @Column(name = "TemplateType", length = 100)
    private String templateType;

    @Column(name = "QueueStatus", length = 50)
    private String queueStatus;

    @Column(name = "ReleasedDate")
    private LocalDate releasedDate;

    @Column(name = "ConfirmDeliveryDate")
    private LocalDate confirmDeliveryDate;

    @Column(name = "ConfirmStatus", length = 50)
    private String confirmStatus;

    @Column(name = "DeveloperName", length = 100)
    private String developerName;

    @Column(name = "Comments", columnDefinition = "NVARCHAR(MAX)")
    private String comments;

    @Column(name = "Remarks", columnDefinition = "NVARCHAR(MAX)")
    private String remarks;

    @Column(name = "UpdatedAt")
    private LocalDateTime updatedAt;

    @Column(name = "UpdatedBy", length = 100)
    private String updatedBy;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        if (isPriority == null) {
            isPriority = false;
        }
        if (status == null) {
            status = "Not Started";
        }
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public String getQueueStatus() {
        return queueStatus;
    }

    public void setQueueStatus(String queueStatus) {
        this.queueStatus = queueStatus;
    }
}
