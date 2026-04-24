package com.trax.eco.payload;

import java.util.List;

public class UpdateLocationRequest {
    private String locationCode;
    private String palletNm;
    private List<String> barCodes;

    public String getLocationCode() {
        return locationCode;
    }
    public void setLocationCode(String locationCode) {
        this.locationCode = locationCode;
    }
    public String getPalletNm() {
        return palletNm;
    }
    public void setPalletNm(String palletNm) {
        this.palletNm = palletNm;
    }
    public List<String> getBarCodes() {
        return barCodes;
    }
    public void setBarCodes(List<String> barCodes) {
        this.barCodes = barCodes;
    }
}
