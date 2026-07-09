package com.trax.eco.rdml.entity;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "rdml_system_option")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SystemOption {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100)
    private String category;

    @Column(name = "option_value", nullable = false, length = 255)
    private String optionValue;

    @Builder.Default
    @Column(name = "is_active", nullable = false)
    private Boolean isActive = true;
}
