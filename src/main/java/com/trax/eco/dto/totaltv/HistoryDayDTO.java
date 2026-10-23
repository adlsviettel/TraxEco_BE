package com.trax.eco.dto.totaltv;

public class HistoryDayDTO {
    private String dateLabel;
    private Double actualEff;
    private Long outputPcs;
    private Double rftRate;
    private Double wftRate;
    private Integer downtime;
    private Boolean isToday;

    public HistoryDayDTO() {}

    public HistoryDayDTO(String dateLabel, Double actualEff, Long outputPcs, Double rftRate,
                         Double wftRate, Integer downtime, Boolean isToday) {
        this.dateLabel = dateLabel;
        this.actualEff = actualEff;
        this.outputPcs = outputPcs;
        this.rftRate = rftRate;
        this.wftRate = wftRate;
        this.downtime = downtime;
        this.isToday = isToday;
    }

    public String getDateLabel() { return dateLabel; }
    public void setDateLabel(String dateLabel) { this.dateLabel = dateLabel; }

    public Double getActualEff() { return actualEff; }
    public void setActualEff(Double actualEff) { this.actualEff = actualEff; }

    public Long getOutputPcs() { return outputPcs; }
    public void setOutputPcs(Long outputPcs) { this.outputPcs = outputPcs; }

    public Double getRftRate() { return rftRate; }
    public void setRftRate(Double rftRate) { this.rftRate = rftRate; }

    public Double getWftRate() { return wftRate; }
    public void setWftRate(Double wftRate) { this.wftRate = wftRate; }

    public Integer getDowntime() { return downtime; }
    public void setDowntime(Integer downtime) { this.downtime = downtime; }

    public Boolean getIsToday() { return isToday; }
    public void setIsToday(Boolean isToday) { this.isToday = isToday; }
}
