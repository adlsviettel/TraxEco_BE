package com.trax.eco.dto.qcaccessory;

import java.util.List;

public class UpdateResultRequest {
    private List<String> ids;
    private String result;
    private String remark;
    private int metal;
    private String userName;

    public List<String> getIds() { return ids; }
    public void setIds(List<String> ids) { this.ids = ids; }

    public String getResult() { return result; }
    public void setResult(String result) { this.result = result; }

    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }

    public int getMetal() { return metal; }
    public void setMetal(int metal) { this.metal = metal; }

    public String getUserName() { return userName; }
    public void setUserName(String userName) { this.userName = userName; }
}
