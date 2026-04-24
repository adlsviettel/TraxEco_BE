package com.trax.eco.rdml.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

@Entity
@Table(name = "rdml_item_fabric")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ItemFabric {

    @Id
    @Column(name = "item_id")
    private Long itemId;

    @OneToOne(fetch = FetchType.LAZY)
    @MapsId
    @JoinColumn(name = "item_id")
    private Item item;

    @Column(length = 255)
    private String structure;

    @Column(name = "fabric_name", length = 255)
    private String fabricName;

    @Column(length = 255)
    private String composition;

    @Column(name = "`function`", length = 255)
    private String function;

    @Column(name = "weight_gsm", precision = 10, scale = 2)
    private BigDecimal weightGsm;

    @Column(name = "cuttable_width", precision = 10, scale = 2)
    private BigDecimal cuttableWidth;

    @Column(name = "color_name", length = 100)
    private String colorName;

    // Mindmap: Specification > Description (pre-defined option box, e.g. "30% POLYESTER 50% NYLON 20% SPANDEX")
    // This is DIFFERENT from Composition (Synthetic/Natural/Natural blend)
    @Column(name = "composition_detail", columnDefinition = "NVARCHAR(MAX)")
    private String compositionDetail;
}

