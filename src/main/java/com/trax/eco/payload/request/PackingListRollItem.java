package com.trax.eco.payload.request;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class PackingListRollItem {

    @JsonAlias({"OrderNumber", "po", "poNo", "PoNo"})
    private String orderNumber;

    @JsonAlias({"SupCode", "sup", "supplier", "supplierCode"})
    private String supCode;

    @JsonAlias({"InvoiceNo", "invoice", "inv", "ivn"})
    private String invoiceNo;

    @JsonAlias({"InvoiceDate", "invDate"})
    private String invoiceDate;

    @JsonAlias({"QrCode", "qr", "qr_code"})
    private String qrCode;

    @JsonAlias({"RollItem", "item", "itemCode", "materialCode"})
    private String rollItem;

    @JsonAlias({"Color", "colorName"})
    private String color;

    @JsonAlias({"ColorCode", "color_code"})
    private String colorCode;

    @JsonAlias({"BatchNo", "batch", "lot", "lotNo"})
    private String batchNo;

    @JsonAlias({"RollNo", "roll", "roll_no"})
    private String rollNo;

    @JsonAlias({"ShipLength", "yard", "length", "ship_length", "qty"})
    private Double shipLength;

    @JsonAlias({"NW", "nw", "netWeight"})
    private Double nw;

    @JsonAlias({"GW", "gw", "grossWeight"})
    private Double gw;

    @JsonAlias({"Width", "width"})
    private Double width;

    @JsonAlias({"OrderNoFac", "order_no_fac", "facOrderNo"})
    private String orderNoFac;

    @JsonAlias({"Factory", "fac", "factoryCode"})
    private String factory;

    @JsonAlias({"CreatedBy", "created_by", "user"})
    private String createdBy;

    @JsonAlias({"Customer", "cust"})
    private String customer;

    @JsonAlias({"MaterialDescription", "materialDesc", "description"})
    private String materialDescription;

    @JsonAlias({"Location", "whLocation", "loc"})
    private String location;

    @JsonAlias({"Qc", "qcStatus"})
    private String qc;

    @JsonAlias({"PrintStt", "print_stt"})
    private Integer printStt;

    @JsonAlias({"TranferSupp", "tranfer_supp"})
    private String tranferSupp;

    @JsonAlias({"NumPrint", "num_print"})
    private Integer numPrint;

    @JsonAlias({"BarCode", "barCode", "barcode"})
    private String barCode;

    @JsonAlias({"Invoice2", "invoice_2"})
    private String invoice2;

    @JsonAlias({"Remark2", "remark", "remark_2"})
    private String remark2;

    @JsonAlias({"T2Code", "t2_code"})
    private String t2Code;
}
