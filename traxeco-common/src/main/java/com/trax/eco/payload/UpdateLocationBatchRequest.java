package com.trax.eco.payload;

import java.util.List;

/**
 * Batch request for saving locations - each carton can have its own shelf + pallet.
 * Matches Xamarin behavior where dtCrTempLoc stores per-row CurShelf + CurPall.
 */
public class UpdateLocationBatchRequest {
    private List<Item> items;

    public List<Item> getItems() { return items; }
    public void setItems(List<Item> items) { this.items = items; }

    public static class Item {
        private String barCode;
        private String locationCode;
        private String palletNm;

        public String getBarCode() { return barCode; }
        public void setBarCode(String barCode) { this.barCode = barCode; }

        public String getLocationCode() { return locationCode; }
        public void setLocationCode(String locationCode) { this.locationCode = locationCode; }

        public String getPalletNm() { return palletNm; }
        public void setPalletNm(String palletNm) { this.palletNm = palletNm; }

        private String factory;
        public String getFactory() { return factory; }
        public void setFactory(String factory) { this.factory = factory; }

        private String updatedBy;
        public String getUpdatedBy() { return updatedBy; }
        public void setUpdatedBy(String updatedBy) { this.updatedBy = updatedBy; }
    }
}
