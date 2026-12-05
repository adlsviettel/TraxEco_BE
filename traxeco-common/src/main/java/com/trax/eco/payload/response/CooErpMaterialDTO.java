package com.trax.eco.payload.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.sql.Date;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CooErpMaterialDTO {
    private String company;
    private String salesOrder;
    private String productionNumber;
    private String productionStatus;
    private String customerRequisition;
    private String customerReference;
    private String customerNo;
    private String customerOrderNo;
    private String fgStyle;
    private String itemFgNumber;
    private String garmentColor;
    private String itemFgSize;
    private String unitOfFg;
    private String salesOrderType;
    private String saleOrderLineStatus;
    private BigDecimal quantitySalesLine;
    
    private String matrClass;
    private String materialCode;
    private String materialName;
    private String bomConfigId;
    private String color;
    private String colorName;
    private String size;
    private String rmStyle;
    private BigDecimal requireQty;
    private BigDecimal reserveQty;
    private String unitOfRm;
    
    private String issueStatus;
    private String inventBatchIdPo;
    private String serialNumber;
    private String suppCode;
    private String supplier;
    private String purchaseOrderStatus;
    private String text;
    private BigDecimal priceRmPo;
    private String unitOfRmPo;
    private BigDecimal quantityPo;
    
    private String warehouse;
    private String location;
    private String referenceLot;
    private String countryRegion;
    private String customCode;
    private String productReceipt;
    private String declarationNumber;
    private String partName;
    private BigDecimal bomConsumption;
    
    private String purchLine;
    private Date deliveryDate;
    private BigDecimal quantityOrder;
    private BigDecimal quantityReceived;
    private String currency;
    
    private String productDescriptionOfMaterial;
    private String plantCodeField;
    private String customerNumber;
    private String trxPolat;
    
    private Boolean isMainFabric;
    private String missingFromWeekly;
    private String formType;
    private String remark;
}
