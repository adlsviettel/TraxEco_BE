package com.trax.eco.dto.totaltv;

import java.util.List;

public class SubDepartmentWipDTO {
    private String name;
    private Long wipQty;
    private Long targetQty;
    private Double completionRate;
    private String status; // 'good' | 'warning' | 'critical'
    private List<DeptDayEffDTO> history;

    public SubDepartmentWipDTO() {}

    public SubDepartmentWipDTO(String name, Long wipQty, Long targetQty, Double completionRate, String status) {
        this.name = name;
        this.wipQty = wipQty;
        this.targetQty = targetQty;
        this.completionRate = completionRate;
        this.status = status;
    }

    public SubDepartmentWipDTO(String name, Long wipQty, Long targetQty, Double completionRate, String status, List<DeptDayEffDTO> history) {
        this.name = name;
        this.wipQty = wipQty;
        this.targetQty = targetQty;
        this.completionRate = completionRate;
        this.status = status;
        this.history = history;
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

    public List<DeptDayEffDTO> getHistory() { return history; }
    public void setHistory(List<DeptDayEffDTO> history) { this.history = history; }
}
