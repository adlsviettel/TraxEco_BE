package com.trax.eco.rdml.entity;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "rdml_item_catalog")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ItemCatalog {

    @Id
    @Column(name = "item_id")
    private Long itemId;

    @OneToOne(fetch = FetchType.LAZY)
    @MapsId
    @JoinColumn(name = "item_id")
    private Item item;

    @Column(name = "catalog_code", length = 100)
    private String catalogCode;

    // Mindmap: Category (pre-defined: Elastic Zipper, Button, ...)
    @Column(length = 100)
    private String category;

    @Column(columnDefinition = "NVARCHAR(MAX)")
    private String description;
}
