package com.trax.eco.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

@Service
public class CartonShipService {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    public List<Map<String, Object>> getUnshipInfo(String facCode) {
        String qaLock = "0";
        try {
            String qALockQuery = "SELECT TOP 1 QALock FROM dbo.InlineWHFacMgnt WHERE SectionId= '3' AND FacId = (SELECT TOP 1 FacId FROM dbo.InlineWHComMgnt WHERE FacCode = ?)";
            List<Map<String, Object>> locks = jdbcTemplate.queryForList(qALockQuery, facCode);
            if (!locks.isEmpty() && locks.get(0).get("QALock") != null) {
                qaLock = locks.get(0).get("QALock").toString();
            }
        } catch (Exception e) {
            // Ignore error
        }

        String sql;
        if ("1".equals(qaLock)) {
            sql = "SELECT DISTINCT b.PONo, a.CTNBarCode, b.CTNNo, b.PlanRefNo FROM " +
                  " (SELECT DISTINCT CTNBarCode, CTNSeriNo FROM dbo.InlineFGsWHCTNMaster WHERE SysCreateDate > DATEADD(day, -270, GETDATE()) AND ShipStatus IS NULL) a " +
                  " INNER JOIN " +
                  " (SELECT PONo, CTNSeriNo, CTNNo, MIN(PlanRefNo) AS PlanRefNo FROM dbo.InlineFGsWHPkList WHERE SysCreateDate > DATEADD(day, -270, GETDATE()) GROUP BY PONo, CTNSeriNo, CTNNo) b " +
                  " ON a.CTNSeriNo = b.CTNSeriNo " +
                  " INNER JOIN " +
                  " (SELECT PkListRef, PONo FROM dbo.InlineFGsWHFinInsHis WHERE SysCreateDate > DATEADD(day,-270,GETDATE()) AND CTNInsResult ='P') c " +
                  " ON b.PONo = c.PONo AND b.PlanRefNo = c.PkListRef " +
                  " WHERE b.PONo IS NOT NULL AND b.CTNNo IS NOT NULL";
        } else {
            sql = "SELECT DISTINCT b.PONo, a.CTNBarCode, b.CTNNo, b.PlanRefNo FROM " +
                  " (SELECT DISTINCT CTNBarCode, CTNSeriNo FROM dbo.InlineFGsWHCTNMaster WHERE SysCreateDate > DATEADD(day, -270, GETDATE()) AND ShipStatus IS NULL) a " +
                  " INNER JOIN " +
                  " (SELECT PONo, CTNSeriNo, CTNNo, MIN(PlanRefNo) AS PlanRefNo FROM dbo.InlineFGsWHPkList WHERE SysCreateDate > DATEADD(day, -270, GETDATE()) GROUP BY PONo, CTNSeriNo, CTNNo) b " +
                  " ON a.CTNSeriNo = b.CTNSeriNo " +
                  " WHERE b.PONo IS NOT NULL AND b.CTNNo IS NOT NULL";
        }

        return jdbcTemplate.queryForList(sql);
    }

    public List<Map<String, Object>> getTruckTracking() {
        String str = "SELECT PlateNo1, PlateNo2, DriverName, PhoneNo, SealNo1, SealNo2, SealNo3, ShipMarks FROM dbo.InlineFGsWHShippingTrack WHERE RecordDate = CONVERT(VARCHAR(8), GETDATE(), 112)";
        return jdbcTemplate.queryForList(str);
    }

    @Transactional
    public void confirmShip(Map<String, Object> payload) {
        String plateNo1 = (String) payload.getOrDefault("plateNo1", "");
        String plateNo2 = (String) payload.getOrDefault("plateNo2", "");
        String driverName = (String) payload.getOrDefault("driverName", "");
        String phoneNo = (String) payload.getOrDefault("phoneNo", "");
        String sealNo1 = (String) payload.getOrDefault("sealNo1", "");
        String sealNo2 = (String) payload.getOrDefault("sealNo2", "");
        String sealNo3 = (String) payload.getOrDefault("sealNo3", "");
        String username = (String) payload.getOrDefault("username", "webapp");
        String deviceId = "Web_Browser";
        List<String> barcodes = (List<String>) payload.get("barcodes");

        if (barcodes == null || barcodes.isEmpty()) {
            throw new RuntimeException("No barcodes provided.");
        }

        DateTimeFormatter dtf = DateTimeFormatter.ofPattern("ddMMyyHHmmss");
        String strDateTime = dtf.format(LocalDateTime.now());
        
        int number = 1;
        String checkAgo = "SELECT TOP 1 RecordDate, NumberOut FROM dbo.InlineFGsWHShippingTrack WHERE RecordDate < CONVERT(VARCHAR(8), GETDATE(), 112) ORDER BY RecordDate DESC";
        List<Map<String, Object>> hist = jdbcTemplate.queryForList(checkAgo);
        
        if (!hist.isEmpty()) {
            Object rdObj = hist.get(0).get("RecordDate");
            Object noObj = hist.get(0).get("NumberOut");
            if (rdObj != null && java.time.LocalDate.now().getMonthValue() == java.time.LocalDate.parse(rdObj.toString().substring(0, 10)).getMonthValue()) {
                if (noObj != null && !noObj.toString().trim().isEmpty()) {
                    try {
                        number = Integer.parseInt(noObj.toString()) + 1;
                    } catch (Exception ignored) {}
                }
            }
        }

        String recordDate = java.time.LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        String safePlateNo = plateNo1.length() > 13 ? plateNo1.substring(0, 13) : plateNo1;
        String shipMarks = safePlateNo + strDateTime;

        // Execute InlineFGsWHShpTrk_1 logic directly or call SP
        // Since original C# calls the SP using inline sql with exec, we can do the same
        String execShpTrk = "EXEC dbo.InlineFGsWHShpTrk_1 ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?";
        jdbcTemplate.update(execShpTrk, plateNo1, plateNo2, sealNo1, sealNo2, sealNo3, driverName, phoneNo, username, deviceId, shipMarks, String.valueOf(number));

        // Use a temporary table logic mimicking C# or just simple dynamic SQL
        // The original C# creates a real table named 'A' + strDateTime, bulk copies, runs SP and drops.
        String tableName = "A" + strDateTime;
        jdbcTemplate.execute("CREATE TABLE " + tableName + " (CTNBarCode NVARCHAR(50))");
        
        try {
            // Insert barcodes manually
            String insertSql = "INSERT INTO " + tableName + " (CTNBarCode) VALUES (?)";
            List<Object[]> batchArgs = new ArrayList<>();
            for (String b : barcodes) {
                batchArgs.add(new Object[]{b});
            }
            jdbcTemplate.batchUpdate(insertSql, batchArgs);

            // Execute InlineFGsWHShUpdate
            String execShUpdate = "EXEC dbo.InlineFGsWHShUpdate @TableName=?, @ShipMarks=?";
            jdbcTemplate.update(execShUpdate, tableName, shipMarks);
            
        } finally {
            try {
                jdbcTemplate.execute("DROP TABLE " + tableName);
            } catch (Exception ignored) {}
        }
    }
}
