package com.trax.eco.rdml.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "rdml_item_scan_log")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ItemScanLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "item_id", nullable = false)
    private Item item;

    @Builder.Default
    @Column(nullable = false, length = 20)
    private String action = "SCAN_OUT";

    @Column(name = "qty_changed", nullable = false, precision = 18, scale = 2)
    private BigDecimal qtyChanged;

    @Column(nullable = false, length = 255)
    private String holder;

    @Column(name = "location_from", length = 255)
    private String locationFrom;

    @Column(length = 500)
    private String note;

    @CreationTimestamp
    @Column(name = "scanned_at", updatable = false)
    private LocalDateTime scannedAt;

    @Column(name = "scanned_by", length = 100)
    private String scannedBy;

    @Column(name = "photo_url", length = 500)
    private String photoUrl;
}

