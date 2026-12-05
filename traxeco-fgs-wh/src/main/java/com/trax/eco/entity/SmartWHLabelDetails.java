package com.trax.eco.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "SmartWHLabelDetails")
@Data
@NoArgsConstructor
public class SmartWHLabelDetails {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "RecNo")
    private Integer recNo;

    @Column(name = "CustNo")
    private String custNo;

    @Column(name = "CTNL")
    private String ctnL;

    @Column(name = "CTNW")
    private String ctnW;

    @Column(name = "CTNH")
    private String ctnH;

    @Column(name = "PosX")
    private BigDecimal posX;

    @Column(name = "PosY")
    private BigDecimal posY;

    @Column(name = "Area")
    private String area;

    @Column(name = "ShipDest")
    private String shipDest;

    @Column(name = "Customer")
    private String customer;

    @Column(name = "SealMethod")
    private String sealMethod;

    @Column(name = "Ext1")
    private String ext1;

    @Column(name = "Ext2")
    private String ext2;

    @Column(name = "Ext3")
    private String ext3;

    @Column(name = "CreatedBy")
    private String createdBy;

    @Column(name = "SysCreateDate")
    private LocalDateTime sysCreateDate;

    @Column(name = "LabelId")
    private Integer labelId;

    @Column(name = "ShippingMarkId")
    private Integer shippingMarkId;
}
