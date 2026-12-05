package com.trax.eco.dto.qcaccessory;

import java.util.List;

public class PickItemsRequest {
    private List<String> ids;
    private String userName;
    private String fac;

    public List<String> getIds() { return ids; }
    public void setIds(List<String> ids) { this.ids = ids; }

    public String getUserName() { return userName; }
    public void setUserName(String userName) { this.userName = userName; }

    public String getFac() { return fac; }
    public void setFac(String fac) { this.fac = fac; }
}
