package com.trax.eco.dto.totaltv;

public class DeptDayEffDTO {
    private String date;
    private Double eff;
    private Boolean isToday;

    public DeptDayEffDTO() {}

    public DeptDayEffDTO(String date, Double eff, Boolean isToday) {
        this.date = date;
        this.eff = eff;
        this.isToday = isToday;
    }

    public String getDate() { return date; }
    public void setDate(String date) { this.date = date; }

    public Double getEff() { return eff; }
    public void setEff(Double eff) { this.eff = eff; }

    public Boolean getIsToday() { return isToday; }
    public void setIsToday(Boolean isToday) { this.isToday = isToday; }
}
