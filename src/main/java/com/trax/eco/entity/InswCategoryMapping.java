package com.trax.eco.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Data;

@Data
@Entity
@Table(name = "InswCategoryMapping")
public class InswCategoryMapping {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "Id")
    private Long id;

    @Column(name = "Keyword", nullable = false)
    private String keyword;

    @Column(name = "InswCode", nullable = false)
    private String inswCode;

    @Column(name = "Description")
    private String description;
}
