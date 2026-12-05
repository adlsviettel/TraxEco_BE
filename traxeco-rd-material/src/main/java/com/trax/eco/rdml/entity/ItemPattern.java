package com.trax.eco.rdml.entity;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "rdml_item_pattern")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ItemPattern {

    @Id
    @Column(name = "item_id")
    private Long itemId;

    @OneToOne(fetch = FetchType.LAZY)
    @MapsId
    @JoinColumn(name = "item_id")
    private Item item;

    @Column(name = "style_no", length = 100)
    private String styleNo;

    @Column(length = 100)
    private String size;

    @Column(length = 255)
    private String location;
}
