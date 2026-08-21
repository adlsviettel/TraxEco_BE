package com.trax.eco.dto;

public class PendingPoOutputDTO {
    private String facLine;
    private String jobNo;
    private String poNo;
    private String custNo;
    private Long totalOrderQty;
    private Long totalOutputQty;
    private Long balanceQty;
    private String lastScanDate;
    private String firstSpmkScanDate;
    private String lastSpmkScanDate;
    private Double completionRate;

    public PendingPoOutputDTO() {
    }

    public PendingPoOutputDTO(String facLine, String jobNo, String poNo, String custNo, 
                               Long totalOrderQty, Long totalOutputQty, Long balanceQty, String lastScanDate) {
        this.facLine = facLine;
        this.jobNo = jobNo;
        this.poNo = poNo;
        this.custNo = custNo;
        this.totalOrderQty = totalOrderQty;
        this.totalOutputQty = totalOutputQty;
        this.balanceQty = balanceQty;
        this.lastScanDate = lastScanDate;
        calculateCompletionRate();
    }

    public void calculateCompletionRate() {
        if (totalOrderQty != null && totalOrderQty > 0 && totalOutputQty != null) {
            this.completionRate = Math.min(100.0, Math.round((double) totalOutputQty / totalOrderQty * 1000.0) / 10.0);
        } else {
            this.completionRate = 0.0;
        }
    }

    public String getFacLine() {
        return facLine;
    }

    public void setFacLine(String facLine) {
        this.facLine = facLine;
    }

    public String getJobNo() {
        return jobNo;
    }

    public void setJobNo(String jobNo) {
        this.jobNo = jobNo;
    }

    public String getPoNo() {
        return poNo;
    }

    public void setPoNo(String poNo) {
        this.poNo = poNo;
    }

    public String getCustNo() {
        return custNo;
    }

    public void setCustNo(String custNo) {
        this.custNo = custNo;
    }

    public Long getTotalOrderQty() {
        return totalOrderQty;
    }

    public void setTotalOrderQty(Long totalOrderQty) {
        this.totalOrderQty = totalOrderQty;
        calculateCompletionRate();
    }

    public Long getTotalOutputQty() {
        return totalOutputQty;
    }

    public void setTotalOutputQty(Long totalOutputQty) {
        this.totalOutputQty = totalOutputQty;
        calculateCompletionRate();
    }

    public Long getBalanceQty() {
        return balanceQty;
    }

    public void setBalanceQty(Long balanceQty) {
        this.balanceQty = balanceQty;
    }

    public String getLastScanDate() {
        return lastScanDate;
    }

    public void setLastScanDate(String lastScanDate) {
        this.lastScanDate = lastScanDate;
    }

    public String getFirstSpmkScanDate() {
        return firstSpmkScanDate;
    }

    public void setFirstSpmkScanDate(String firstSpmkScanDate) {
        this.firstSpmkScanDate = firstSpmkScanDate;
    }

    public String getLastSpmkScanDate() {
        return lastSpmkScanDate;
    }

    public void setLastSpmkScanDate(String lastSpmkScanDate) {
        this.lastSpmkScanDate = lastSpmkScanDate;
    }

    public Double getCompletionRate() {
        return completionRate;
    }

    public void setCompletionRate(Double completionRate) {
        this.completionRate = completionRate;
    }
}
