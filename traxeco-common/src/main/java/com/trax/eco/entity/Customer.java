package com.trax.eco.entity;

import jakarta.persistence.*;
import lombok.Data;

@Entity
@Table(name = "InlineFGsWHCTNCustmMgnt")
@Data
public class Customer {

    @Id
    @Column(name = "CustmID")
    private Integer custmId;

    @Column(name = "CustmName", length = 100)
    private String custmName;

    @Column(name = "CTNCodeMnLn")
    private Integer ctnCodeMnLn;

    @Column(name = "CTNCodeMxLn")
    private Integer ctnCodeMxLn;

    @Column(name = "PONoMnLn")
    private Integer poNoMnLn;

    @Column(name = "PONoMxLn")
    private Integer poNoMxLn;

    @Column(name = "GmtUPCMnLn")
    private Integer gmtUpcMnLn;

    @Column(name = "GmtUPCMxLn")
    private Integer gmtUpcMxLn;

    @Column(name = "CTNPOCdMnLn")
    private Integer ctnPoCdMnLn;

    @Column(name = "CTNPOCdMxLn")
    private Integer ctnPoCdMxLn;

    @Column(name = "CTNSeriStrPos")
    private Integer ctnSeriStrPos;

    @Column(name = "CTNSeriCdLn")
    private Integer ctnSeriCdLn;
}
