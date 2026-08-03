package com.trax.eco.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "TCC_MachineTemplates")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TccMachineTemplate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "Id")
    private Long id;

    @Column(name = "Factory", length = 100, nullable = false)
    private String factory;

    @Column(name = "MachineType", length = 100, nullable = false)
    private String machineType;

    @Column(name = "MachineDimension", length = 100, nullable = false)
    private String machineDimension;

    @Column(name = "IsActive")
    private Boolean isActive;

    @PrePersist
    protected void onCreate() {
        if (isActive == null) isActive = true;
    }
}
