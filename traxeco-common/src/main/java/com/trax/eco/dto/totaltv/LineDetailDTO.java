package com.trax.eco.dto.totaltv;

import java.util.List;

public class LineDetailDTO {
    private String line;
    private List<HourlyOutputDTO> hourly;
    private List<DefectStatDTO> inlineDefects;
    private List<DefectStatDTO> endlineDefects;

    public LineDetailDTO() {}

    public LineDetailDTO(String line, List<HourlyOutputDTO> hourly,
                         List<DefectStatDTO> inlineDefects, List<DefectStatDTO> endlineDefects) {
        this.line = line;
        this.hourly = hourly;
        this.inlineDefects = inlineDefects;
        this.endlineDefects = endlineDefects;
    }

    public String getLine() { return line; }
    public void setLine(String line) { this.line = line; }

    public List<HourlyOutputDTO> getHourly() { return hourly; }
    public void setHourly(List<HourlyOutputDTO> hourly) { this.hourly = hourly; }

    public List<DefectStatDTO> getInlineDefects() { return inlineDefects; }
    public void setInlineDefects(List<DefectStatDTO> inlineDefects) { this.inlineDefects = inlineDefects; }

    public List<DefectStatDTO> getEndlineDefects() { return endlineDefects; }
    public void setEndlineDefects(List<DefectStatDTO> endlineDefects) { this.endlineDefects = endlineDefects; }
}
