package com.trax.eco.dto.totaltv;

public class LinePerformanceDTO {
    private String facLine;
    private Double targetEff;
    private Double actualEff;
    private Double offsetEff;
    private Integer actualOutput;
    private Double actualRft;
    private Double actualWft;
    private Integer downtime;
    private Integer totalWorker;
    private Double totalEarned;

    public LinePerformanceDTO() {}

    public LinePerformanceDTO(String facLine, Double targetEff, Double actualEff, Double offsetEff,
                              Integer actualOutput, Double actualRft, Double actualWft,
                              Integer downtime, Integer totalWorker, Double totalEarned) {
        this.facLine = facLine;
        this.targetEff = targetEff;
        this.actualEff = actualEff;
        this.offsetEff = offsetEff;
        this.actualOutput = actualOutput;
        this.actualRft = actualRft;
        this.actualWft = actualWft;
        this.downtime = downtime;
        this.totalWorker = totalWorker;
        this.totalEarned = totalEarned;
    }

    public String getFacLine() { return facLine; }
    public void setFacLine(String facLine) { this.facLine = facLine; }

    public Double getTargetEff() { return targetEff; }
    public void setTargetEff(Double targetEff) { this.targetEff = targetEff; }

    public Double getActualEff() { return actualEff; }
    public void setActualEff(Double actualEff) { this.actualEff = actualEff; }

    public Double getOffsetEff() { return offsetEff; }
    public void setOffsetEff(Double offsetEff) { this.offsetEff = offsetEff; }

    public Integer getActualOutput() { return actualOutput; }
    public void setActualOutput(Integer actualOutput) { this.actualOutput = actualOutput; }

    public Double getActualRft() { return actualRft; }
    public void setActualRft(Double actualRft) { this.actualRft = actualRft; }

    public Double getActualWft() { return actualWft; }
    public void setActualWft(Double actualWft) { this.actualWft = actualWft; }

    public Integer getDowntime() { return downtime; }
    public void setDowntime(Integer downtime) { this.downtime = downtime; }

    public Integer getTotalWorker() { return totalWorker; }
    public void setTotalWorker(Integer totalWorker) { this.totalWorker = totalWorker; }

    public Double getTotalEarned() { return totalEarned; }
    public void setTotalEarned(Double totalEarned) { this.totalEarned = totalEarned; }
}
