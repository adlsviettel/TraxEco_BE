package com.trax.eco.entity;

import jakarta.persistence.*;
import lombok.Data;

@Entity
@Table(name = "staff", catalog = "HR", schema = "dbo")
@Data
public class ClinicEmployee {

    @Id
    @Column(name = "id_staff", length = 50)
    private String globalId;

    @Column(name = "code", length = 50)
    private String code;

    @Column(name = "fullname", length = 200)
    private String fullname;

    @Column(name = "id_dept", length = 200)
    private String department;

    @Column(name = "brith")
    private java.util.Date dob;

    @Column(name = "gander", length = 50)
    private String gender;

    @Column(name = "type", length = 50)
    private String laborType;

    @Column(name = "cpcode", length = 50)
    private String factory;

    @Transient
    private String part;
}
