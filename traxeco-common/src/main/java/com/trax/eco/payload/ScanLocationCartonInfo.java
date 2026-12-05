package com.trax.eco.payload;

public class ScanLocationCartonInfo {
    private String id;
    private String ctnBarCode;
    private String poNo;
    private String ctnNo;
    private String ctnSeriNo;
    private String packedQty;

    // Getters and Setters
    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getCtnBarCode() { return ctnBarCode; }
    public void setCtnBarCode(String ctnBarCode) { this.ctnBarCode = ctnBarCode; }

    public String getPoNo() { return poNo; }
    public void setPoNo(String poNo) { this.poNo = poNo; }

    public String getCtnNo() { return ctnNo; }
    public void setCtnNo(String ctnNo) { this.ctnNo = ctnNo; }

    public String getCtnSeriNo() { return ctnSeriNo; }
    public void setCtnSeriNo(String ctnSeriNo) { this.ctnSeriNo = ctnSeriNo; }

    public String getPackedQty() { return packedQty; }
    public void setPackedQty(String packedQty) { this.packedQty = packedQty; }
}
