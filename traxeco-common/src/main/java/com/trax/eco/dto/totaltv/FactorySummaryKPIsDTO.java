package com.trax.eco.dto.totaltv;

public class FactorySummaryKPIsDTO {
    private Double targetEff;
    private Double actualEff;
    private Long totalOutput;
    private Double rftRate;
    private Double wftRate;
    private Integer totalDowntime;
    private Integer activeLines;
    private Integer totalWorkers;

    public FactorySummaryKPIsDTO() {}

    public FactorySummaryKPIsDTO(Double targetEff, Double actualEff, Long totalOutput, Double rftRate,
                                 Double wftRate, Integer totalDowntime, Integer activeLines, Integer totalWorkers) {
        this.targetEff = targetEff;
        this.actualEff = actualEff;
        this.totalOutput = totalOutput;
        this.rftRate = rftRate;
        this.wftRate = wftRate;
        this.totalDowntime = totalDowntime;
        this.activeLines = activeLines;
        this.totalWorkers = totalWorkers;
    }

    public Double getTargetEff() { return targetEff; }
    public void setTargetEff(Double targetEff) { this.targetEff = targetEff; }

    public Double getActualEff() { return actualEff; }
    public void setActualEff(Double actualEff) { this.actualEff = actualEff; }

    public Long getTotalOutput() { return totalOutput; }
    public void setTotalOutput(Long totalOutput) { this.totalOutput = totalOutput; }

    public Double getRftRate() { return rftRate; }
    public void setRftRate(Double rftRate) { this.rftRate = rftRate; }

    public Double getWftRate() { return wftRate; }
    public void setWftRate(Double wftRate) { this.wftRate = wftRate; }

    public Integer getTotalDowntime() { return totalDowntime; }
    public void setTotalDowntime(Integer totalDowntime) { this.totalDowntime = totalDowntime; }

    public Integer getActiveLines() { return activeLines; }
    public void setActiveLines(Integer activeLines) { this.activeLines = activeLines; }

    public Integer getTotalWorkers() { return totalWorkers; }
    public void setTotalWorkers(Integer totalWorkers) { this.totalWorkers = totalWorkers; }
}
