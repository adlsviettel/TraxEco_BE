package com.trax.eco.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "TCC_AppConfig")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TccAppConfig {

    @Id
    @Column(name = "ConfigKey", length = 100, nullable = false)
    private String configKey;

    @Column(name = "ConfigValue", columnDefinition = "NVARCHAR(MAX)")
    private String configValue;

    @Column(name = "Description", length = 255)
    private String description;

    @Column(name = "UpdatedBy", length = 50)
    private String updatedBy;

    @Column(name = "UpdatedAt")
    private java.time.LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    protected void onUpdate() {
        updatedAt = java.time.LocalDateTime.now();
    }
}
