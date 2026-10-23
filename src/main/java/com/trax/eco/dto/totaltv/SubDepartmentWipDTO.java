package com.trax.eco.dto.totaltv;

public class SubDepartmentWipDTO {
    private String name;
    private Long wipQty;
    private Long targetQty;
    private Double completionRate;
    private String status; // 'good' | 'warning' | 'critical'

    public SubDepartmentWipDTO() {}

    public SubDepartmentWipDTO(String name, Long wipQty, Long targetQty, Double completionRate, String status) {
        this.name = name;
        this.wipQty = wipQty;
        this.targetQty = targetQty;
        this.completionRate = completionRate;
        this.status = status;
    }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public Long getWipQty() { return wipQty; }
    public void setWipQty(Long wipQty) { this.wipQty = wipQty; }

    public Long getTargetQty() { return targetQty; }
    public void setTargetQty(Long targetQty) { this.targetQty = targetQty; }

    public Double getCompletionRate() { return completionRate; }
    public void setCompletionRate(Double completionRate) { this.completionRate = completionRate; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}
