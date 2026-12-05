package com.trax.eco.payload.request;

import java.util.List;
import java.util.Map;

public class PackAndPrintRequest {
    private String poNo;
    private String ctnBarCode;       // CTNSeriNo
    private int ctnNo;               // CartonNo
    private int packedQty;           // PackedQty
    private String facLine;          // default "F1A00"
    private String ctnSeriNo;        // CTNSeriNo

    // Scanned items: code -> qty
    private List<ScannedItem> scannedItems;

    public static class ScannedItem {
        private String garmentBarcode; // the scanned code
        private int qty;              // quantity scanned

        public String getGarmentBarcode() { return garmentBarcode; }
        public void setGarmentBarcode(String garmentBarcode) { this.garmentBarcode = garmentBarcode; }
        public int getQty() { return qty; }
        public void setQty(int qty) { this.qty = qty; }
    }

    // Getters and Setters
    public String getPoNo() { return poNo; }
    public void setPoNo(String poNo) { this.poNo = poNo; }
    public String getCtnBarCode() { return ctnBarCode; }
    public void setCtnBarCode(String ctnBarCode) { this.ctnBarCode = ctnBarCode; }
    public int getCtnNo() { return ctnNo; }
    public void setCtnNo(int ctnNo) { this.ctnNo = ctnNo; }
    public int getPackedQty() { return packedQty; }
    public void setPackedQty(int packedQty) { this.packedQty = packedQty; }
    public String getFacLine() { return facLine; }
    public void setFacLine(String facLine) { this.facLine = facLine; }
    public String getCtnSeriNo() { return ctnSeriNo; }
    public void setCtnSeriNo(String ctnSeriNo) { this.ctnSeriNo = ctnSeriNo; }
    public List<ScannedItem> getScannedItems() { return scannedItems; }
    public void setScannedItems(List<ScannedItem> scannedItems) { this.scannedItems = scannedItems; }
}
