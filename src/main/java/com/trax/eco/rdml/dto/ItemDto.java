package com.trax.eco.rdml.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Data
public class ItemDto {
    private Long id;
    private Long masterItemId;
    private String masterItemName;
    private String itemType;
    private String itemCode;
    private String name;
    private String description;
    private String stickerImage;
    private String mainImage;
    private String category;
    private String supplierName;
    private String origin;
    private BigDecimal price;
    private String currency;
    private String priceUnit;
    private String moqMcq;
    private String moqMcqUnit;
    private BigDecimal mcqSurcharge;
    private BigDecimal moqSurcharge;
    private String leadTime;
    private String surchargeStr;
    private String leadtimeWithGreige;
    private String leadtimeWithoutGreige;
    private String customer;
    private String priceHistory;
    private BigDecimal quantity;
    private String quantityUnit;
    private String location;
    private String holder;
    private String remark;
    private Long parentId;
    private Boolean isDeleted;
    private Boolean hasSy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private UUID qrCode;

    // Nested extensions matching frontend Typescript definitions
    private FabricDto fabric;
    private AccessoryDto accessory;
    private PatternDto pattern;
    private ProductDto product;
    private CatalogDto catalog;

    @Data
    public static class FabricDto {
        private String structure;
        private String fabricName;
        private String composition;       // 3 options: Synthetic, Natural, Natural blend
        private String compositionDetail;
        private String function;
        private String technology;
        private BigDecimal weightGsm;
        private BigDecimal cuttableWidth;
        private String colorName;
        private Boolean hasSy;
    }

    @Data
    public static class AccessoryDto {
        private String specification;
        private String composition;
        private String description; // Manual input per mindmap
        private String size;
        private String color;
        private BigDecimal weightGsm;
    }

    @Data
    public static class PatternDto {
        private String styleNo;
        private String size;
        private String location; // Mindmap: Pattern has Location field
    }

    @Data
    public static class ProductDto {
        private String projectName;
        private String garmentCategory; // Mindmap: Category (Tops, Pants, Jackets, Polo)
        private String sportCategory;   // Mindmap: Sport Category (Golf, Running, Training)
        private String styleNo;         // Mindmap: Style number > Style name/size/color...
        private String styleName;
        private String sampleStage;
        private String color;
        private String size;
        private String gender;
        private String patternMarker;
        private String allocation;
        private String mainComposition;
        private String liningComposition;
        private BigDecimal fobPrice;
        private Boolean garmentTest;
        private String technology;
        private String sampleTagConfig;
    }

    @Data
    public static class CatalogDto {
        private String catalogCode;
        private String category;    // Mindmap: Category (pre-defined)
        private String description; // Mindmap: Description (Manual input)
    }
}
