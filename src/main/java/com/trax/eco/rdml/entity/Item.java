package com.trax.eco.rdml.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "rdml_item")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Item {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "master_item_id", nullable = true)
    private MasterItem masterItem;

    @Column(name = "item_type", nullable = false, length = 50)
    private String itemType;

    @Column(name = "item_code", length = 100)
    private String itemCode;

    @Column(length = 255)
    private String name;

    @Column(columnDefinition = "NVARCHAR(MAX)")
    private String description;

    // Images
    @Column(name = "sticker_image", length = 500)
    private String stickerImage;

    @Column(name = "main_image", length = 500)
    private String mainImage;

    // Classification
    @Column(length = 100)
    private String category;

    // Supplier
    @Column(name = "supplier_name", length = 255)
    private String supplierName;

    @Column(length = 100)
    private String origin;

    // Finance
    private BigDecimal price;

    @Builder.Default
    @Column(length = 10)
    private String currency = "USD";

    @Column(name = "price_unit", length = 50)
    private String priceUnit;

    @Column(name = "moq_mcq", length = 100)
    private String moqMcq;

    @Column(name = "moq_mcq_unit", length = 50)
    private String moqMcqUnit;

    @Column(name = "mcq_surcharge")
    private BigDecimal mcqSurcharge;

    @Column(name = "moq_surcharge")
    private BigDecimal moqSurcharge;

    @Column(name = "lead_time", length = 100)
    private String leadTime;

    @Column(name = "surcharge_str", length = 255)
    private String surchargeStr;

    @Column(name = "leadtime_with_greige", length = 255)
    private String leadtimeWithGreige;

    @Column(name = "leadtime_without_greige", length = 255)
    private String leadtimeWithoutGreige;

    @Column(length = 255)
    private String customer;

    @Column(name = "price_history", columnDefinition = "NVARCHAR(MAX)")
    private String priceHistory;

    // Inventory
    private BigDecimal quantity;

    @Column(name = "quantity_unit", length = 50)
    private String quantityUnit;

    @Builder.Default
    @Column(name = "borrowed_qty")
    private BigDecimal borrowedQty = BigDecimal.ZERO;

    @Column(length = 255)
    private String location;

    @Column(length = 255)
    private String holder;

    @Column(columnDefinition = "NVARCHAR(MAX)")
    private String remark;

    // Self-reference (Yardage → Fabric parent)
    @Column(name = "parent_id")
    private Long parentId;

    // Status
    @Builder.Default
    @Column(name = "is_deleted", nullable = false)
    private Boolean isDeleted = false;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Column(name = "created_by", length = 100)
    private String createdBy;

    @Column(name = "updated_by", length = 100)
    private String updatedBy;

    // QR Code — UUID, auto-generated at DB level via DEFAULT NEWID()
    @Column(name = "qr_code", unique = true, updatable = false,
            columnDefinition = "UNIQUEIDENTIFIER DEFAULT NEWID()")
    private UUID qrCode;

    // Extension Mappings
    @OneToOne(mappedBy = "item", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    private ItemFabric fabric;

    @OneToOne(mappedBy = "item", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    private ItemAccessory accessory;

    @OneToOne(mappedBy = "item", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    private ItemPattern pattern;

    @OneToOne(mappedBy = "item", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    private ItemProduct product;

    @OneToOne(mappedBy = "item", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    private ItemCatalog catalog;

    @PrePersist
    public void prePersist() {
        if (qrCode == null) qrCode = UUID.randomUUID();
        if (isDeleted == null) isDeleted = false;
    }
}

