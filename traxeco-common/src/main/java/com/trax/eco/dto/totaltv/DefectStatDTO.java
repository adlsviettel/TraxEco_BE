package com.trax.eco.dto.totaltv;

public class DefectStatDTO {
    private String code;
    private String name;
    private Integer count;
    private Double percentage;

    public DefectStatDTO() {}

    public DefectStatDTO(String code, String name, Integer count, Double percentage) {
        this.code = code;
        this.name = name;
        this.count = count;
        this.percentage = percentage;
    }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public Integer getCount() { return count; }
    public void setCount(Integer count) { this.count = count; }

    public Double getPercentage() { return percentage; }
    public void setPercentage(Double percentage) { this.percentage = percentage; }
}
