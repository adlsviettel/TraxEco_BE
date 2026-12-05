package com.trax.eco.dto.totaltv;

public class SpmkWipDTO {
    private String facLine;
    private Long wipQty;

    public SpmkWipDTO() {}

    public SpmkWipDTO(String facLine, Long wipQty) {
        this.facLine = facLine;
        this.wipQty = wipQty;
    }

    public String getFacLine() { return facLine; }
    public void setFacLine(String facLine) { this.facLine = facLine; }

    public Long getWipQty() { return wipQty; }
    public void setWipQty(Long wipQty) { this.wipQty = wipQty; }
}
