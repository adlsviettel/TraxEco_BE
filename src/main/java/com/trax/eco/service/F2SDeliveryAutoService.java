package com.trax.eco.service;

import com.trax.eco.payload.AutoDeliveryDto.*;
import com.trax.eco.payload.PackTypeDto;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class F2SDeliveryAutoService {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    public List<String> searchPOs(String facLine, String poNo) {
        String query = "SELECT DISTINCT LEFT(PKInsNo, CHARINDEX('-', PKInsNo + '-') - 1) AS PO " +
                       "FROM dbo.Tx_SP_FoldCheck " +
                       "WHERE LEFT(FacLine, 2) = LEFT(?, 2) AND PKInsNo LIKE '%' + ? + '%'";
        return jdbcTemplate.queryForList(query, String.class, facLine, poNo);
    }

    public boolean validateCrateBarcode(String barcode) {
        String query = "SELECT COUNT(*) FROM dbo.EnlineAgvDataCapture WHERE CTNBarCode = ? AND IsActive = 1 AND Ext1 IS NULL";
        Integer count = jdbcTemplate.queryForObject(query, Integer.class, barcode);
        return count != null && count == 0;
    }

    public boolean saveDeliveryData(SavePackQueueRequest req) {
        try {
            // 1. Build XML Structure
            StringBuilder xml = new StringBuilder();
            xml.append("<root>");
            for (PackQueueItemDto item : req.getItems()) {
                for (PackingPlanSizeDetailDto size : item.getSizes()) {
                    xml.append("<row>");
                    xml.append("<PONo>").append(req.getActivePO()).append("</PONo>");
                    xml.append("<CTNSeriNo>").append(item.getCtnSeriNo()).append("</CTNSeriNo>");
                    xml.append("<ManuSize>").append(size.getSize()).append("</ManuSize>");
                    xml.append("<PKQty>").append(size.getQty()).append("</PKQty>");
                    xml.append("<PlasticCode>").append(item.getCrateBarcode()).append("</PlasticCode>");
                    xml.append("<PartitionType>").append(item.getPackTypeCode()).append("</PartitionType>");
                    xml.append("</row>");
                }
            }
            xml.append("</root>");
            String xmlStr = xml.toString();

            // 2. Insert into DB Capture
            jdbcTemplate.update("EXEC dbo.usp_EnlineAgvDataCapture_Insert_V1 @pFacLine = ?, @pXMLEnlineAgvDataCapture = ?, @pCreatedBy = ?",
                    req.getFacLine(), xmlStr, req.getUsername());

            // 3. Call AGV External API if requested
            if (req.isCallAgv()) {
                // Fetch WipCode to RFID mappings
                List<Map<String, Object>> wips = jdbcTemplate.queryForList("EXEC dbo.EndlineAGVGetListWipCode");
                Map<String, String> wipMapping = new java.util.HashMap<>();
                for (Map<String, Object> row : wips) {
                    Object[] vals = row.values().toArray();
                    if (vals.length >= 2) {
                        wipMapping.put(String.valueOf(vals[0]), String.valueOf(vals[1]));
                    }
                }

                Map<String, String> agvDatas = new java.util.LinkedHashMap<>();
                for (PackQueueItemDto item : req.getItems()) {
                    String wip = item.getCrateBarcode();
                    agvDatas.put(wip, wipMapping.getOrDefault(wip, ""));
                }

                Map<String, Object> agvReq = new java.util.HashMap<>();
                agvReq.put("CallingPos", req.getFacLine());
                agvReq.put("Datas", agvDatas);

                org.springframework.web.client.RestTemplate rest = new org.springframework.web.client.RestTemplate();
                try {
                    org.springframework.http.ResponseEntity<String> agvRes = rest.postForEntity(
                            "http://171.10.1.128:8099/api/WMS/IwmsCallLmr", 
                            agvReq, 
                            String.class
                    );

                    if (agvRes.getStatusCode().is2xxSuccessful() && agvRes.getBody() != null) {
                        com.fasterxml.jackson.databind.JsonNode root = new com.fasterxml.jackson.databind.ObjectMapper().readTree(agvRes.getBody());
                        if (root != null && "200".equals(root.path("code").asText())) {
                            String processId = root.path("data").asText();
                            // 4. Update process ID tracking
                            jdbcTemplate.update("EXEC dbo.usp_EnlineAgvDataCapture_AgvGet_V1 @pFacLine = ?, @pProcess = ?, @pXMLEnlineAgvDataCapture = ?",
                                    req.getFacLine(), processId, xmlStr);
                        } else {
                            throw new RuntimeException("AGV từ chối (Code != 200). Trả về: " + agvRes.getBody());
                        }
                    } else {
                        throw new RuntimeException("Crashed connecting to AGV Server HTTP " + agvRes.getStatusCode());
                    }
                } catch (org.springframework.web.client.HttpStatusCodeException e) {
                    throw new RuntimeException("Hệ thống AGV báo lỗi: " + e.getResponseBodyAsString());
                }
            }
            return true;
        } catch (Exception ex) {
            throw new RuntimeException(ex.getMessage(), ex);
        }
    }

    public AutoDeliveryDataResponse getAutoDeliveryData(String poNo, String facLine) {
        List<SewingOutputDto> sewingOutput = getSewingOutput(poNo, facLine);
        List<PackingPlanDto> packingPlan = getPackingPlan(poNo);

        return AutoDeliveryDataResponse.builder()
                .sewingOutput(sewingOutput)
                .packingPlan(packingPlan)
                .build();
    }

    private List<SewingOutputDto> getSewingOutput(String poNo, String facLine) {
        String query = "WITH ScanOutData AS (" +
                       "    SELECT xb.Sizx AS Size, MAX(xb.Qty) AS qtyPo, SUM(xb.SumOutput) AS qtyScanOut " +
                       "    FROM (" +
                       "        SELECT xy.GarmentType, zz.JobNo,zz.JobDetId,zz.InseamId,zz.Color,zz.ColorId,zz.Sizx,zz.SizeId,zz.UPC_Code,zz.Po_No,zz.ShipNo,zz.Qty,zz.TtlQty,zz.CustNo," +
                       "                zz.Dim3ID,zz.Dim3,zz.OrderDetId,zz.Country,CASE WHEN zw.SumOutput IS NULL THEN 0 ELSE zw.SumOutput END SumOutput,zw.FacLine " +
                       "        FROM (" +
                       "            SELECT a2.OrderNo,a2.ShipNo, a2.Dim3ID,a2.Color,a2.Sizx,a2.Dim3,a2.Qty, b2.JobNo, b2.JobDetId,b2.ColorId,b2.SizeId,b2.InseamId,b2.UPC_Code," +
                       "                   b2.Po_No,b2.Country,b2.TtlQty,b2.CustNo,b2.OrderDetId " +
                       "            FROM sahasm a2 RIGHT JOIN (" +
                       "                SELECT a1.JobNo,a1.JobDetId,a1.ColorId,a1.SizeId,a1.InseamId,a1.UPC_Code," +
                       "                       b1.OrderDetId,b1.OrderShpmtId,b1.Po_No,b1.Country, b1.Origin, b1.Label, b1.Handtag, b1.Customer_Order, b1.TtlQty, b1.CustNo " +
                       "                FROM Tx_SP_JobDet_UPC a1 LEFT JOIN Tx_SP_JobDet b1 " +
                       "                ON a1.JobNo=b1.JobNo AND a1.JobDetId= b1.JobDetId " +
                       "                WHERE b1.Cust_Shipment BETWEEN CONVERT(NVARCHAR,DATEADD(DAY,-180,GETDATE()),101) AND CONVERT(NVARCHAR,DATEADD(DAY,+280,GETDATE()),101) AND UPC_Code != ''" +
                       "            ) b2 ON a2.OrderNo=b2.JobNo AND a2.ShipNo=b2.OrderShpmtId AND a2.ColorID=b2.ColorId AND a2.SizeID=b2.SizeId" +
                       "        ) zz LEFT JOIN (" +
                       "            SELECT JobNo,JobDetId,ColorId,SizeId,CASE WHEN SUM(Qty) IS NULL THEN 0 ELSE SUM(Qty) END AS SumOutput,FacLine " +
                       "            FROM Tx_SP_FoldCheck " +
                       "            WHERE LEFT(FacLine, 2) = LEFT(?, 2) AND FDDate BETWEEN CONVERT(NVARCHAR,DATEADD(DAY,-180,GETDATE()),101) AND CONVERT(NVARCHAR,DATEADD(DAY,0,GETDATE()),101) AND Type IN (1,3) " +
                       "            GROUP BY JobNo,JobDetId,ColorId,SizeId,FacLine" +
                       "        ) zw ON zz.OrderNo = zw.JobNo AND zz.JobDetId=zw.JobDetId AND zz.ColorId=zw.ColorId AND zz.SizeId=zw.SizeId " +
                       "        LEFT JOIN Tx_CustOrderDetail xy ON zz.OrderNo = xy.Order_No AND zz.OrderDetId = xy.StyleId AND xy.GarmentType IS NOT NULL " +
                       "    ) xb " +
                       "    WHERE xb.Po_No LIKE '%' + ? " +
                       "    GROUP BY xb.Sizx " +
                       "), " +
                       "DaGiaoData AS (" +
                       "    SELECT Size, SUM(qtyPacked) AS qtyPacked FROM ( " +
                       "        SELECT ManuSize AS Size, SUM(PackedQty) AS qtyPacked " +
                       "        FROM dbo.EnlineAgvDataCapture " +
                       "        WHERE PONo = ? AND LEFT(Factory, 2) = LEFT(?, 2) AND IsActive = 1 " +
                       "        GROUP BY ManuSize " +
                       "        UNION ALL " +
                       "        SELECT PK.ManuSize AS Size, SUM(PK.PackedQty) AS qtyPacked " +
                       "        FROM dbo.InlineFGsWHCTNMaster C " +
                       "        INNER JOIN dbo.InlineFGsWHPkList PK ON C.PONo = PK.PONo AND C.CTNNo = PK.CTNNo " +
                       "        WHERE C.PONo = ? AND C.ShipStatus NOT IN ('del','Rv','Revise') AND C.ReScan IS NULL " +
                       "          AND NOT EXISTS ( " +
                       "            SELECT 1 FROM dbo.EnlineAgvDataCapture A " +
                       "            WHERE A.PONo = PK.PONo AND A.CTNSeriNo = PK.CTNSeriNo AND A.IsActive = 1 " +
                       "          ) " +
                       "        GROUP BY PK.ManuSize " +
                       "    ) combined GROUP BY Size " +
                       ") " +
                       "SELECT " +
                       "    COALESCE(S.Size, D.Size) AS size, " +
                       "    COALESCE(S.qtyPo, 0) AS qtyPo, " +
                       "    COALESCE(S.qtyScanOut, 0) AS qtyScanOut, " +
                       "    COALESCE(D.qtyPacked, 0) AS qtyPacked, " +
                       "    (COALESCE(S.qtyScanOut, 0) - COALESCE(D.qtyPacked, 0)) AS balance " +
                       "FROM ScanOutData S " +
                       "FULL OUTER JOIN DaGiaoData D ON S.Size = D.Size";

        return jdbcTemplate.query(query, (rs, rowNum) -> {
            SewingOutputDto dto = new SewingOutputDto();
            dto.setSize(rs.getString("size"));
            dto.setQtyPo(rs.getInt("qtyPo"));
            dto.setQtyScanOut(rs.getInt("qtyScanOut"));
            dto.setQtyPacked(rs.getInt("qtyPacked"));
            dto.setBalance(rs.getInt("balance"));
            return dto;
        }, facLine, poNo, poNo, facLine, poNo);
    }

    private List<PackingPlanDto> getPackingPlan(String poNo) {
        String query = "SELECT " +
                       "    P.CTNNo AS cartonNo, " +
                       "    P.ManuSize AS size, " +
                       "    P.CustSize AS custSize, " +
                       "    P.PackedQty AS qty, " +
                       "    P.CTNSeriNo AS ctnSeriNo, " +
                       "    CASE " +
                       "        WHEN A.CTNBarCode IS NOT NULL THEN 'packed' " +
                       "        WHEN C.CTNNo IS NOT NULL THEN 'packed' " +
                       "        WHEN A.Id IS NOT NULL THEN 'queued' " +
                       "        ELSE 'New' " +
                       "    END AS packStt " +
                       "FROM dbo.InlineFGsWHPkList P " +
                       "LEFT JOIN dbo.InlineFGsWHCTNMaster C " +
                       "  ON P.PONo = C.PONo AND P.CTNNo = C.CTNNo " +
                       "  AND C.ShipStatus NOT IN ('del', 'Rv', 'Revise') " +
                       "  AND C.ReScan IS NULL " +
                       "LEFT JOIN dbo.EnlineAgvDataCapture A " +
                       "  ON P.PONo = A.PONo AND P.CTNSeriNo = A.CTNSeriNo " +
                       "  AND A.IsActive = 1 " +
                       "WHERE P.PONo = ? " +
                       "ORDER BY P.CTNNo ASC";

        List<PackingPlanDto> resultList = new ArrayList<>();
        Map<Integer, PackingPlanDto> ctnMap = new LinkedHashMap<>();

        jdbcTemplate.query(query, (ResultSet rs) -> {
            while (rs.next()) {
                int ctnNo = rs.getInt("cartonNo");
                
                PackingPlanDto dto = ctnMap.computeIfAbsent(ctnNo, k -> {
                    PackingPlanDto newDto = new PackingPlanDto();
                    newDto.setCartonNo(ctnNo);
                    newDto.setCartonIndex("A"); // Placeholder index
                    try {
                        newDto.setCtnSeriNo(rs.getString("ctnSeriNo"));
                        newDto.setPackStt(rs.getString("packStt"));
                    } catch (Exception e) {}
                    newDto.setSizes(new ArrayList<>());
                    newDto.setTotalPcs(0);
                    return newDto;
                });

                String size = rs.getString("size");
                String custSize = rs.getString("custSize");
                int qty = rs.getInt("qty");
                if (size != null && qty > 0) {
                    dto.getSizes().add(new PackingPlanSizeDetailDto(size, custSize, qty));
                    dto.setTotalPcs(dto.getTotalPcs() + qty);
                }
            }
            return null;
        }, poNo);

        resultList.addAll(ctnMap.values());
        return resultList;
    }

    public List<PackTypeDto> getPackTypes() {
        String query = "SELECT TypeName, TypePic FROM dbo.EnlineAgvTypeWipCode";
        return jdbcTemplate.query(query, (rs, rowNum) -> {
            PackTypeDto dto = new PackTypeDto();
            dto.setCode(rs.getString("TypeName"));
            dto.setName("Loại " + rs.getString("TypeName"));
            dto.setPic(rs.getString("TypePic"));
            return dto;
        });
    }
}
