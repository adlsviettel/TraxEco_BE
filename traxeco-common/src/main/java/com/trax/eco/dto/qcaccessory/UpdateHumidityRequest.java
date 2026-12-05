package com.trax.eco.dto.qcaccessory;

import java.util.List;

public class UpdateHumidityRequest {
    private List<String> ids;
    private int humidity;

    public List<String> getIds() { return ids; }
    public void setIds(List<String> ids) { this.ids = ids; }

    public int getHumidity() { return humidity; }
    public void setHumidity(int humidity) { this.humidity = humidity; }
}
