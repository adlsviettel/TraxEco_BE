package com.trax.eco.rdml.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

@Entity
@Table(name = "rdml_item_product")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ItemProduct {

    @Id
    @Column(name = "item_id")
    private Long itemId;

    @OneToOne(fetch = FetchType.LAZY)
    @MapsId
    @JoinColumn(name = "item_id")
    private Item item;

    @Column(name = "project_name", length = 255)
    private String projectName;

    @Column(name = "garment_category", length = 100)
    private String garmentCategory;

    @Column(name = "sport_category", length = 100)
    private String sportCategory;

    @Column(name = "style_name", length = 255)
    private String styleName;

    @Column(name = "style_no", length = 100)
    private String styleNo;

    @Column(name = "sample_stage", length = 100)
    private String sampleStage;

    @Column(length = 100)
    private String color;

    @Column(length = 50)
    private String size;

    @Column(length = 50)
    private String gender;

    @Column(name = "pattern_marker", length = 100)
    private String patternMarker;

    @Column(length = 100)
    private String allocation;

    @Column(name = "main_composition", columnDefinition = "NVARCHAR(MAX)")
    private String mainComposition;

    @Column(name = "lining_composition", columnDefinition = "NVARCHAR(MAX)")
    private String liningComposition;

    @Column(name = "fob_price", precision = 12, scale = 2)
    private BigDecimal fobPrice;

    @Column(name = "garment_test")
    private Boolean garmentTest;

    @Column(length = 255)
    private String technology;

    @Column(name = "sample_tag_config", columnDefinition = "NVARCHAR(MAX)")
    private String sampleTagConfig;
}
