package com.trax.eco.dto.qcaccessory;

import java.util.List;

public class ApprovalRequest {
    private List<String> ids;
    private String status;
    private String userName;

    public List<String> getIds() { return ids; }
    public void setIds(List<String> ids) { this.ids = ids; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getUserName() { return userName; }
    public void setUserName(String userName) { this.userName = userName; }
}
