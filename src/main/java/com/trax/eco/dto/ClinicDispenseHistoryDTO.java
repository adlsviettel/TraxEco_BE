package com.trax.eco.dto;

import lombok.Data;
import java.util.Date;
import java.util.List;

@Data
public class ClinicDispenseHistoryDTO {
    private String code;
    private String type;
    private String employeeCode;
    private String employeeName;
    private String idSick;
    private String sicknessName;
    private Date sysCreateDate;
    private String createdBy;
    private String factory;
    private List<MedicineDetail> medicines;

    @Data
    public static class MedicineDetail {
        private String idMed;
        private String nameMed;
        private Integer qty;
    }
}
