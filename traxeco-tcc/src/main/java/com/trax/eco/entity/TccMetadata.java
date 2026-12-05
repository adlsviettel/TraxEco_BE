package com.trax.eco.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "TCC_Metadata")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TccMetadata {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "Id")
    private Long id;

    @Column(name = "Category", length = 50, nullable = false)
    private String category;

    @Column(name = "Value", length = 200, nullable = false)
    private String value;

    @Column(name = "SortOrder")
    private Integer sortOrder;

    @Column(name = "IsActive")
    private Boolean isActive;
    
    @PrePersist
    protected void onCreate() {
        if (sortOrder == null) sortOrder = 0;
        if (isActive == null) isActive = true;
    }
}
