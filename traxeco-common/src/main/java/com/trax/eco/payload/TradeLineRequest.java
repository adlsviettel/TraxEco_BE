package com.trax.eco.payload;

import java.util.List;

public class TradeLineRequest {
    private List<String> barcodes;
    private String tradeMode; // "2Ln" for Trả ra, null for Nhận lại

    public List<String> getBarcodes() {
        return barcodes;
    }

    public void setBarcodes(List<String> barcodes) {
        this.barcodes = barcodes;
    }

    public String getTradeMode() {
        return tradeMode;
    }

    public void setTradeMode(String tradeMode) {
        this.tradeMode = tradeMode;
    }
}
