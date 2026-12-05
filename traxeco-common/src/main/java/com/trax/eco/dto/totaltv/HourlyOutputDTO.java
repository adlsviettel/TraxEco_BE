package com.trax.eco.dto.totaltv;

public class HourlyOutputDTO {
    private Integer hour;
    private String timeRange;
    private Integer targetPcs;
    private Integer actualPcs;
    private Integer workers;
    private Double rftRate;
    private Double effRate;

    public HourlyOutputDTO() {}

    public HourlyOutputDTO(Integer hour, String timeRange, Integer targetPcs, Integer actualPcs, Integer workers, Double rftRate, Double effRate) {
        this.hour = hour;
        this.timeRange = timeRange;
        this.targetPcs = targetPcs;
        this.actualPcs = actualPcs;
        this.workers = workers;
        this.rftRate = rftRate;
        this.effRate = effRate;
    }

    public HourlyOutputDTO(Integer hour, String timeRange, Integer targetPcs, Integer actualPcs, Double rftRate, Double effRate) {
        this(hour, timeRange, targetPcs, actualPcs, null, rftRate, effRate);
    }

    public Integer getHour() { return hour; }
    public void setHour(Integer hour) { this.hour = hour; }

    public String getTimeRange() { return timeRange; }
    public void setTimeRange(String timeRange) { this.timeRange = timeRange; }

    public Integer getTargetPcs() { return targetPcs; }
    public void setTargetPcs(Integer targetPcs) { this.targetPcs = targetPcs; }

    public Integer getActualPcs() { return actualPcs; }
    public void setActualPcs(Integer actualPcs) { this.actualPcs = actualPcs; }

    public Integer getWorkers() { return workers; }
    public void setWorkers(Integer workers) { this.workers = workers; }

    public Double getRftRate() { return rftRate; }
    public void setRftRate(Double rftRate) { this.rftRate = rftRate; }

    public Double getEffRate() { return effRate; }
    public void setEffRate(Double effRate) { this.effRate = effRate; }
}
