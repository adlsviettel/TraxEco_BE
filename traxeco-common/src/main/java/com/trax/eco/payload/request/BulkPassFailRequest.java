package com.trax.eco.payload.request;

import java.util.List;

public class BulkPassFailRequest {
    private String status;
    private String group;
    private String remark;
    private List<RollItemDto> items;

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getGroup() { return group; }
    public void setGroup(String group) { this.group = group; }
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
    public List<RollItemDto> getItems() { return items; }
    public void setItems(List<RollItemDto> items) { this.items = items; }
}
