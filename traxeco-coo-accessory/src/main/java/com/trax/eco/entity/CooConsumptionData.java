package com.trax.eco.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.time.LocalDateTime;

@Entity
@Table(name = "COO_ConsumptionData")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CooConsumptionData {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "Id")
    private Long id;

    @Column(name = "ImportDate")
    private LocalDateTime importDate;

    @PrePersist
    protected void onCreate() {
        importDate = LocalDateTime.now();
    }

    @Column(name = "Col0", length = 500)
    private String col0;
    @Column(name = "Col1", length = 500)
    private String col1;
    @Column(name = "Col2", length = 500)
    private String col2;
    @Column(name = "Col3", length = 500)
    private String col3;
    @Column(name = "Col4", length = 500)
    private String col4;
    @Column(name = "Col5", length = 500)
    private String col5;
    @Column(name = "Có xuất xứ", length = 500)
    private String coxuatxu;
    @Column(name = "Không có xuất xứ", length = 500)
    private String khongcoxuatxu;
    @Column(name = "Col8", length = 500)
    private String col8;
    @Column(name = "Số", length = 500)
    private String so;
    @Column(name = "Ngày", length = 500)
    private String ngay;
    @Column(name = "Số_1", length = 500)
    private String so1;
    @Column(name = "Ngày_1", length = 500)
    private String ngay1;
    @Column(name = "Customer order No.", length = 500)
    private String customerorderno;
    @Column(name = "Unit Of FG", length = 500)
    private String unitoffg;
    @Column(name = "Customs code", length = 500)
    private String customscode;
    @Column(name = "Viet Nam name FG", length = 500)
    private String vietnamnamefg;
    @Column(name = "Material Code", length = 500)
    private String materialcode;
    @Column(name = "Eng name FG", length = 500)
    private String engnamefg;
    @Column(name = "PO+Customs Code", length = 500)
    private String pocustomscode;
}
