package com.trax.eco.service;

import com.trax.eco.dto.PoPackingStatusDTO;
import com.trax.eco.dto.F2SPlasticCrateDTO;
import com.trax.eco.dto.F2SCartonDetailsDTO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class F2SPoPackingStatusService {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    public List<PoPackingStatusDTO> getPackingStatusByPo(String poNo) {
        String sql = 
            "SELECT JobNo as jobNo, JobDetId as jobDetId, InseamId as inseamId, Color as color, " +
            "ColorId as colorId, Sizx as sizx, SizeId as sizeId, UPC_Code as upcCode, Po_No as poNo, " +
            "ShipNo as shipNo, Qty as qty, TtlQty as ttlQty, CustNo as custNo, " +
            "SumOutput as sumOutput, Qty - SumOutput as balance, Dim3ID as dim3Id, Dim3 as dim3, " +
            "OrderDetId as orderDetId, Country as country, GarmentType as garmentType, xb.FacLine as facLine " +
            "FROM " +
            "   ( " +
            "       SELECT xy.GarmentType, zz.JobNo,zz.JobDetId,zz.InseamId,zz.Color,zz.ColorId,zz.Sizx,zz.SizeId,zz.UPC_Code,zz.Po_No,zz.ShipNo,zz.Qty,zz.TtlQty,zz.CustNo, " +
            "               zz.Dim3ID,zz.Dim3,zz.OrderDetId,zz.Country,CASE WHEN zw.SumOutput IS NULL THEN 0 ELSE zw.SumOutput END SumOutput,zw.FacLine " +
            "       FROM " +
            "           (  " +
            "               SELECT  a2.OrderNo,a2.ShipNo, a2.Dim3ID,a2.Color,a2.Sizx,a2.Dim3,a2.Qty, b2.JobNo, b2.JobDetId,b2.ColorId,b2.SizeId,b2.InseamId,b2.UPC_Code, " +
            "                           b2.Po_No,b2.Country,b2.TtlQty,b2.CustNo,b2.OrderDetId " +
            "                   FROM sahasm a2 RIGHT JOIN " +
            "                       ( " +
            "                           SELECT a1.JobNo,a1.JobDetId,a1.ColorId,a1.SizeId,a1.InseamId,a1.UPC_Code, " +
            "                               b1.OrderDetId,b1.OrderShpmtId,b1.Po_No,b1.Country, b1.Origin, b1.Label, b1.Handtag, b1.Customer_Order, b1.TtlQty, b1.CustNo " +
            "                           FROM Tx_SP_JobDet_UPC a1 LEFT JOIN Tx_SP_JobDet b1 " +
            "                           ON a1.JobNo=b1.JobNo AND a1.JobDetId= b1.JobDetId " +
            "                           WHERE b1.Cust_Shipment BETWEEN CONVERT(NVARCHAR,DATEADD(DAY,-180,GETDATE()),101) AND CONVERT(NVARCHAR,DATEADD(DAY,+280,GETDATE()),101) AND UPC_Code != ''  " +
            "                       ) b2 " +
            "                   ON a2.OrderNo=b2.JobNo AND a2.ShipNo=b2.OrderShpmtId AND a2.ColorID=b2.ColorId AND a2.SizeID=b2.SizeId  " +
            "           ) zz " +
            "       LEFT JOIN " +
            "           (SELECT JobNo,JobDetId,ColorId,SizeId,CASE WHEN SUM(Qty) IS NULL THEN 0 ELSE SUM(Qty) END AS SumOutput,FacLine  " +
            "           FROM Tx_SP_FoldCheck  " +
            "           WHERE FDDate BETWEEN CONVERT(NVARCHAR,DATEADD(DAY,-90,GETDATE()),101) AND CONVERT(NVARCHAR,DATEADD(DAY,0,GETDATE()),101)  AND Type IN (1,3)  " +
            "           GROUP BY JobNo,JobDetId,ColorId,SizeId,FacLine) zw " +
            "       ON zz.OrderNo = zw.JobNo AND zz.JobDetId=zw.JobDetId AND zz.ColorId=zw.ColorId AND zz.SizeId=zw.SizeId " +
            "       LEFT JOIN Tx_CustOrderDetail xy " +
            "       ON zz.OrderNo = xy.Order_No AND zz.OrderDetId = xy.StyleId AND xy.GarmentType IS NOT NULL " +
            "   ) xb  " +
            "WHERE Po_No LIKE ? " +
            "ORDER BY xb.JobNo,xb.SizeId";

        return jdbcTemplate.query(sql, new BeanPropertyRowMapper<>(PoPackingStatusDTO.class), "%" + poNo + "%");
    }

    public List<F2SPlasticCrateDTO> getPlasticCratesByPo(String poNo) {
        String sql = 
            "SELECT Id as id, Factory as facLine, PONo as poNo, ManuSize as manuSize, " +
            "CTNSeriNo as ctnSeriNo, PackedQty as packedQty, PlasticCode as plasticCode, " +
            "CreatedBy as createdBy, SysCreateDate as sysCreateDate, Ext1 as ext1, " +
            "IsActive as isActive, CTNBarCode as ctnBarCode " +
            "FROM dbo.EnlineAgvDataCapture WITH (NOLOCK) " +
            "WHERE PONo LIKE ? " +
            "ORDER BY Id DESC";
            
        return jdbcTemplate.query(sql, new BeanPropertyRowMapper<>(F2SPlasticCrateDTO.class), "%" + poNo + "%");
    }

    public List<F2SCartonDetailsDTO> getCartonDetailsByPo(String poNo) {
        String sql = 
            "SELECT a.PlanRefNo as planRefNo, a.PONo as poNo, a.CTNNo as ctnNo, a.CTNSeriNo as ctnSeriNo, " +
            "b.CTNBarCode as ctnBarCode, a.PackedQty as packedQty, a.CustSize as custSize, " +
            "a.ManuSize as manuSize, b.CreatedBy as createdBy, b.Factory as factory, " +
            "b.SysCreateDate as sysCreateDate, b.RecNo as recNo, b.CTNLocation as ctnLocation, " +
            "b.ShipStatus as shipStatus, b.ReScan as reScan, b.Comment1 as comment1 " +
            "FROM dbo.InlineFGsWHPkList a WITH (NOLOCK) " +
            "LEFT JOIN dbo.InlineFGsWHCTNMaster b WITH (NOLOCK) ON a.PONo = b.PONo AND a.CTNSeriNo = b.CTNSeriNo " +
            "WHERE a.PONo LIKE ? " +
            "ORDER BY CAST(a.CTNNo AS INT), a.SysCreateDate";
            
        return jdbcTemplate.query(sql, new BeanPropertyRowMapper<>(F2SCartonDetailsDTO.class), "%" + poNo + "%");
    }

    public int syncPlasticCrates(String poNo) {
        String sql = 
            "UPDATE a SET a.Ext1 = b.SysCreateDate, a.Ext2 = b.SysCreateDate, " +
            "a.CTNBarCode = b.CTNBarCode, a.CTNSeriNo = b.CTNSeriNo " +
            "FROM dbo.EnlineAgvDataCapture a " +
            "INNER JOIN dbo.InlineFGsWHCTNMaster b ON a.PONo = b.PONo AND a.CTNSeriNo = b.CTNSeriNo " +
            "WHERE b.PONo = ? AND a.IsActive = 1 AND a.CTNBarCode IS NULL";
            
        return jdbcTemplate.update(sql, poNo);
    }

    public List<String> searchPoNumbers(String query) {
        String sql = "SELECT DISTINCT TOP 20 Po_No FROM Tx_SP_JobDet WHERE Po_No LIKE ? AND Po_No IS NOT NULL AND Po_No != ''";
        return jdbcTemplate.queryForList(sql, String.class, "%" + query + "%");
    }
}
