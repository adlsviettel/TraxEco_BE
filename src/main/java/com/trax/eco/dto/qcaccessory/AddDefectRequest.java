package com.trax.eco.dto.qcaccessory;

import java.util.List;

public class AddDefectRequest {
    private List<String> ids;
    private String code;
    private int qty;
    private String image;
    private String createdBy;

    public List<String> getIds() { return ids; }
    public void setIds(List<String> ids) { this.ids = ids; }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }

    public int getQty() { return qty; }
    public void setQty(int qty) { this.qty = qty; }

    public String getImage() { return image; }
    public void setImage(String image) { this.image = image; }

    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
}
