package com.trax.eco.rdml.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

@Entity
@Table(name = "rdml_item_accessory")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ItemAccessory {

    @Id
    @Column(name = "item_id")
    private Long itemId;

    @OneToOne(fetch = FetchType.LAZY)
    @MapsId
    @JoinColumn(name = "item_id")
    private Item item;

    @Column(name = "category", length = 255)
    private String specification;

    @Column(length = 255)
    private String composition;

    // Mindmap: Description (Manual input) under Specification
    @Column(columnDefinition = "NVARCHAR(MAX)")
    private String description;

    @Column(length = 100)
    private String size;

    @Column(length = 100)
    private String color;

    @Column(name = "weight_gsm", precision = 10, scale = 2)
    private BigDecimal weightGsm;
}
