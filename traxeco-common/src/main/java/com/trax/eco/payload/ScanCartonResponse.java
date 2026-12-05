package com.trax.eco.payload;

import java.util.List;
import java.util.Map;

/**
 * Response from scanning a carton barcode.
 * Maps to the 5 result sets from EXEC InlineFGsWHScanCTN:
 *   Tables[0] = carton info (PONo, CTNNo, CTNSeriNo, PackedQty, PlanRefNo)
 *   Tables[1] = PkList summary
 *   Tables[2] = current location data
 *   Tables[3] = insert status
 *   Tables[4] = final inspection flag
 */
public class ScanCartonResponse {
    private String id;
    private String poNo;
    private String ctnNo;
    private String ctnSeriNo;
    private String packedQty;
    private String planRefNo;
    private String ctnBarCode;
    private String ctnLocation; // Added specifically for the actual carton's location
    private String factory;
    private boolean newInsert;
    private boolean finalInspection;
    private List<Map<String, Object>> pkListItems;
    private List<Map<String, Object>> curLocationItems;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getPoNo() { return poNo; }
    public void setPoNo(String poNo) { this.poNo = poNo; }

    public String getCtnNo() { return ctnNo; }
    public void setCtnNo(String ctnNo) { this.ctnNo = ctnNo; }

    public String getCtnSeriNo() { return ctnSeriNo; }
    public void setCtnSeriNo(String ctnSeriNo) { this.ctnSeriNo = ctnSeriNo; }

    public String getPackedQty() { return packedQty; }
    public void setPackedQty(String packedQty) { this.packedQty = packedQty; }

    public String getPlanRefNo() { return planRefNo; }
    public void setPlanRefNo(String planRefNo) { this.planRefNo = planRefNo; }

    public String getCtnBarCode() { return ctnBarCode; }
    public void setCtnBarCode(String ctnBarCode) { this.ctnBarCode = ctnBarCode; }

    public String getCtnLocation() { return ctnLocation; }
    public void setCtnLocation(String ctnLocation) { this.ctnLocation = ctnLocation; }

    public String getFactory() { return factory; }
    public void setFactory(String factory) { this.factory = factory; }

    public boolean isNewInsert() { return newInsert; }
    public void setNewInsert(boolean newInsert) { this.newInsert = newInsert; }

    public boolean isFinalInspection() { return finalInspection; }
    public void setFinalInspection(boolean finalInspection) { this.finalInspection = finalInspection; }

    public List<Map<String, Object>> getPkListItems() { return pkListItems; }
    public void setPkListItems(List<Map<String, Object>> pkListItems) { this.pkListItems = pkListItems; }

    public List<Map<String, Object>> getCurLocationItems() { return curLocationItems; }
    public void setCurLocationItems(List<Map<String, Object>> curLocationItems) { this.curLocationItems = curLocationItems; }
}
