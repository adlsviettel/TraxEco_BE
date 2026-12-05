package com.trax.eco.payload.request;

public class RollItemDto {
    private String qrCode;
    private String batchNo;
    private String rollItem;
    private String rollNo;
    private String shipLength;

    public String getQrCode() { return qrCode; }
    public void setQrCode(String qrCode) { this.qrCode = qrCode; }
    public String getBatchNo() { return batchNo; }
    public void setBatchNo(String batchNo) { this.batchNo = batchNo; }
    public String getRollItem() { return rollItem; }
    public void setRollItem(String rollItem) { this.rollItem = rollItem; }
    public String getRollNo() { return rollNo; }
    public void setRollNo(String rollNo) { this.rollNo = rollNo; }
    public String getShipLength() { return shipLength; }
    public void setShipLength(String shipLength) { this.shipLength = shipLength; }
}
