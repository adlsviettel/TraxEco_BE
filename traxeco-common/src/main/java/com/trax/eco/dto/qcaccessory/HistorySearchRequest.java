package com.trax.eco.dto.qcaccessory;

public class HistorySearchRequest {
    private String fac;
    private String dateFrom;
    private String dateTo;

    public String getFac() { return fac; }
    public void setFac(String fac) { this.fac = fac; }

    public String getDateFrom() { return dateFrom; }
    public void setDateFrom(String dateFrom) { this.dateFrom = dateFrom; }

    public String getDateTo() { return dateTo; }
    public void setDateTo(String dateTo) { this.dateTo = dateTo; }
}
