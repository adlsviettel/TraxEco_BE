package com.trax.eco.dto.totaltv;

import java.util.List;

public class TotalTvDashboardDTO {
    private String factory;
    private String date;
    private FactorySummaryKPIsDTO summary;
    private List<LinePerformanceDTO> lines;
    private List<SubDepartmentWipDTO> subDepartments;
    private List<SpmkWipDTO> spmkWip;
    private List<HistoryDayDTO> history;

    public TotalTvDashboardDTO() {}

    public TotalTvDashboardDTO(String factory, String date, FactorySummaryKPIsDTO summary,
                               List<LinePerformanceDTO> lines, List<SubDepartmentWipDTO> subDepartments,
                               List<SpmkWipDTO> spmkWip, List<HistoryDayDTO> history) {
        this.factory = factory;
        this.date = date;
        this.summary = summary;
        this.lines = lines;
        this.subDepartments = subDepartments;
        this.spmkWip = spmkWip;
        this.history = history;
    }

    public String getFactory() { return factory; }
    public void setFactory(String factory) { this.factory = factory; }

    public String getDate() { return date; }
    public void setDate(String date) { this.date = date; }

    public FactorySummaryKPIsDTO getSummary() { return summary; }
    public void setSummary(FactorySummaryKPIsDTO summary) { this.summary = summary; }

    public List<LinePerformanceDTO> getLines() { return lines; }
    public void setLines(List<LinePerformanceDTO> lines) { this.lines = lines; }

    public List<SubDepartmentWipDTO> getSubDepartments() { return subDepartments; }
    public void setSubDepartments(List<SubDepartmentWipDTO> subDepartments) { this.subDepartments = subDepartments; }

    public List<SpmkWipDTO> getSpmkWip() { return spmkWip; }
    public void setSpmkWip(List<SpmkWipDTO> spmkWip) { this.spmkWip = spmkWip; }

    public List<HistoryDayDTO> getHistory() { return history; }
    public void setHistory(List<HistoryDayDTO> history) { this.history = history; }
}
