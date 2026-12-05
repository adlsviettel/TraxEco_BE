package com.trax.eco.rdml.dto;

import java.time.LocalDateTime;
import java.math.BigDecimal;

public class ScanLogDto {
    private Long id;
    private Long itemId;
    private String itemCode;
    private String itemName;
    private String itemType;
    private BigDecimal qtyChanged;
    private String holder;
    private String note;
    private LocalDateTime scannedAt;
    private String action;
    private String photoUrl;

    // Constructor WITHOUT action (backward-compatible with existing JPQL queries)
    public ScanLogDto(Long id, Long itemId, String itemCode, String itemName, String itemType, BigDecimal qtyChanged, String holder, String note, LocalDateTime scannedAt) {
        this.id = id;
        this.itemId = itemId;
        this.itemCode = itemCode;
        this.itemName = itemName;
        this.itemType = itemType;
        this.qtyChanged = qtyChanged;
        this.holder = holder;
        this.note = note;
        this.scannedAt = scannedAt;
        // Infer action from qtyChanged sign
        this.action = (qtyChanged != null && qtyChanged.compareTo(BigDecimal.ZERO) < 0) ? "SCAN_OUT" : "SCAN_IN";
    }

    // Constructor WITH action
    public ScanLogDto(Long id, Long itemId, String itemCode, String itemName, String itemType, BigDecimal qtyChanged, String holder, String note, LocalDateTime scannedAt, String action) {
        this.id = id;
        this.itemId = itemId;
        this.itemCode = itemCode;
        this.itemName = itemName;
        this.itemType = itemType;
        this.qtyChanged = qtyChanged;
        this.holder = holder;
        this.note = note;
        this.scannedAt = scannedAt;
        this.action = action;
    }

    // Constructor WITH action AND photoUrl
    public ScanLogDto(Long id, Long itemId, String itemCode, String itemName, String itemType, BigDecimal qtyChanged, String holder, String note, LocalDateTime scannedAt, String action, String photoUrl) {
        this.id = id;
        this.itemId = itemId;
        this.itemCode = itemCode;
        this.itemName = itemName;
        this.itemType = itemType;
        this.qtyChanged = qtyChanged;
        this.holder = holder;
        this.note = note;
        this.scannedAt = scannedAt;
        this.action = action;
        this.photoUrl = photoUrl;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getItemId() { return itemId; }
    public void setItemId(Long itemId) { this.itemId = itemId; }
    public String getItemCode() { return itemCode; }
    public void setItemCode(String itemCode) { this.itemCode = itemCode; }
    public String getItemName() { return itemName; }
    public void setItemName(String itemName) { this.itemName = itemName; }
    public String getItemType() { return itemType; }
    public void setItemType(String itemType) { this.itemType = itemType; }
    public BigDecimal getQtyChanged() { return qtyChanged; }
    public void setQtyChanged(BigDecimal qtyChanged) { this.qtyChanged = qtyChanged; }
    public String getHolder() { return holder; }
    public void setHolder(String holder) { this.holder = holder; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
    public LocalDateTime getScannedAt() { return scannedAt; }
    public void setScannedAt(LocalDateTime scannedAt) { this.scannedAt = scannedAt; }
    public String getAction() { return action; }
    public void setAction(String action) { this.action = action; }
    public String getPhotoUrl() { return photoUrl; }
    public void setPhotoUrl(String photoUrl) { this.photoUrl = photoUrl; }
}

