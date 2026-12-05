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
    @org.springframework.beans.factory.annotation.Autowired
    private com.trax.eco.service.FgsAuditTracker auditTracker;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    public List<Map<String, Object>> getUnshipInfo(String facCode) {
        String sql = "EXEC sp_FGS_GetUnshipInfo ?";
        return jdbcTemplate.queryForList(sql, facCode);
    }

    public List<Map<String, Object>> getTruckTracking() {
        String sql = "EXEC sp_FGS_GetTruckTracking";
        return jdbcTemplate.queryForList(sql);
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

        String safePlateNo = plateNo1.length() > 13 ? plateNo1.substring(0, 13) : plateNo1;
        String shipMarks = safePlateNo + strDateTime;
        String tableName = "A" + strDateTime;
        String barcodesCsv = String.join(",", barcodes);

        String execConfirm = "EXEC dbo.sp_FGS_ConfirmShip_V2 ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?";
        jdbcTemplate.update(execConfirm, 
            plateNo1, plateNo2, driverName, phoneNo, 
            sealNo1, sealNo2, sealNo3, username, deviceId, 
            shipMarks, number, barcodesCsv, tableName);
        auditTracker.log(username, "SHIP", String.format("Xuất hàng lên xe %s%s (Tài xế=%s, ShipStatus=%s, Số thùng=%d)", plateNo1, (plateNo2 != null && !plateNo2.isBlank()) ? ("/" + plateNo2) : "", driverName, shipMarks, barcodes.size()));
    }
}
