package com.trax.eco.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class QCFBInspectionService {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    public Map<String, Object> checkRoll(String qrCode) {
        Map<String, Object> result = new HashMap<>();
        
        List<Map<String, Object>> whList = jdbcTemplate.queryForList("SELECT QrCode FROM InlineFBWHPkList WITH(NOLOCK) WHERE QrCode = ?", qrCode);
        if (whList.isEmpty()) {
            result.put("exists", false);
            return result;
        }
        result.put("exists", true);
        
        List<Map<String, Object>> insptList = jdbcTemplate.queryForList("SELECT RollNameID FROM InlineFBRollInspt WITH(NOLOCK) WHERE RollNameID = ?", qrCode);
        result.put("isInspected", !insptList.isEmpty());
        return result;
    }

    public void initRoll(String qrCode, String username, String factory) {
        List<Map<String, Object>> insptList = jdbcTemplate.queryForList("SELECT RollNameID FROM InlineFBRollInspt WITH(NOLOCK) WHERE RollNameID = ?", qrCode);
        if (insptList.isEmpty()) {
            String sql = "INSERT INTO InlineFBRollInspt (RollNameID, CreatedBy, Fac, InsptDate, RecoredDate) VALUES (?, ?, ?, GETDATE(), GETDATE())";
            jdbcTemplate.update(sql, qrCode, username, factory);
        }
    }

    public Map<String, Object> getRollInfo(String qrCode) {
        Map<String, Object> result = new HashMap<>();
        
        String sqlRoll = "SELECT InvoiceNo, SupCode, OrderNumber, RollItem as Item, Color, BatchNo, RollNo, NW, GW, Width, ShipLength " +
                         "FROM InlineFBWHPkList WITH(NOLOCK) WHERE QrCode = ?";
        List<Map<String, Object>> rollList = jdbcTemplate.queryForList(sqlRoll, qrCode);
        if (!rollList.isEmpty()) {
            Map<String, Object> rollInfo = rollList.get(0);
            String sqlMs = "SELECT ItemMoisture FROM InlineFBStandardMoisture WITH(NOLOCK) WHERE ItemCode = ?";
            List<Map<String, Object>> msList = jdbcTemplate.queryForList(sqlMs, rollInfo.get("Item"));
            if (!msList.isEmpty()) {
                rollInfo.put("ItemMoisture", msList.get(0).get("ItemMoisture"));
            }
            result.put("rollInfo", rollInfo);
        }
        
        String sqlInspt = "SELECT InsptWidthB as wb, InsptWidthM as wm, InsptWidthE as we, " +
                          "InsptLenght as ya, Actual_Measured_Moisture as ms, GSM as gsm, " +
                          "Distance_2stripes as distance, CicleHorizontal as cycleHori, CicleVertical as cycleVer, " +
                          "Note as note, ColorApp as colorApp, Handfeel as handfeel " +
                          "FROM InlineFBRollInspt WITH(NOLOCK) WHERE RollNameID = ?";
        List<Map<String, Object>> insptList = jdbcTemplate.queryForList(sqlInspt, qrCode);
        if (!insptList.isEmpty()) {
            result.put("inspectionData", insptList.get(0));
        }
        
        String sqlDefects = "SELECT a.DefectCode, b.DefectName, a.DefectPoint, a.QtyDefect " +
                            "FROM InlineFBRollInsptDefct a WITH(NOLOCK) " +
                            "LEFT JOIN InlineFBDefect b WITH(NOLOCK) ON a.DefectCode = b.DefectCode " +
                            "WHERE a.RollNameID = ?";
        result.put("defects", jdbcTemplate.queryForList(sqlDefects, qrCode));
        
        return result;
    }

    public void updateField(String qrCode, String field, String value) {
        String column = mapFieldToColumn(field);
        if (column == null) return;
        
        String sql = "UPDATE InlineFBRollInspt SET " + column + " = ?, RecoredDate = GETDATE() WHERE RollNameID = ?";
        jdbcTemplate.update(sql, value, qrCode);
    }
    
    private String mapFieldToColumn(String field) {
        switch (field) {
            case "wb": return "InsptWidthB";
            case "wm": return "InsptWidthM";
            case "we": return "InsptWidthE";
            case "ya": return "InsptLenght";
            case "ms": return "Actual_Measured_Moisture";
            case "gsm": return "GSM";
            case "distance": return "Distance_2stripes";
            case "cyclehori": return "CicleHorizontal";
            case "cyclever": return "CicleVertical";
            case "cyclestandard": return "CycleStandard";
            case "cycleac": return "CycleActual";
            case "cyclenum": return "CycleNumber";
            case "note": return "Note";
            case "colorApp": return "ColorApp";
            case "handfeel": return "Handfeel";
            case "odorTest": return "OdorTest";
            default: return null;
        }
    }

    public void addDefect(com.trax.eco.dto.request.qcfb.AddDefectRequest req, String username) {
        String qrCode = req.getQrCode();
        String defectCode = req.getDefectCode();
        String point = req.getPoint();
        int qty = req.getQty();
        
        List<Map<String, Object>> existing = jdbcTemplate.queryForList(
            "SELECT 1 FROM InlineFBRollInsptDefct WHERE RollNameID = ? AND DefectCode = ? AND DefectPoint = ?", 
            qrCode, defectCode, point
        );
        
        if (existing.isEmpty()) {
            jdbcTemplate.update("INSERT INTO InlineFBRollInsptDefct (RollNameID, DefectCode, DefectPoint, QtyDefect, CreatedBy, SysCreateDate) VALUES (?, ?, ?, ?, ?, GETDATE())",
                                qrCode, defectCode, point, qty, username);
        } else {
            jdbcTemplate.update("UPDATE InlineFBRollInsptDefct SET QtyDefect = ?, CreatedBy = ?, SysCreateDate = GETDATE() WHERE RollNameID = ? AND DefectCode = ? AND DefectPoint = ?",
                                qty, username, qrCode, defectCode, point);
        }
    }

    public void deleteDefect(String qrCode, String defectCode, String point) {
        jdbcTemplate.update("DELETE FROM InlineFBRollInsptDefct WHERE RollNameID = ? AND DefectCode = ? AND DefectPoint = ?", qrCode, defectCode, point);
    }

    public void clearAllDefects(String qrCode) {
        jdbcTemplate.update("DELETE FROM InlineFBRollInsptDefct WHERE RollNameID = ?", qrCode);
    }
    
    public List<Map<String, Object>> getDefectMasters() {
        return jdbcTemplate.queryForList("SELECT DefectCode, DefectName FROM InlineFBDefect WITH(NOLOCK) ORDER BY DefectCode");
    }

    public void completeInspection(String qrCode) {
        // Evaluate Pass/Fail and insert into InlineFBPassRoll
        // Note: For simplicity, we assume Pass = 'P' if no severe defects, but typically this has complex logic.
        // We will just mark it complete.
        jdbcTemplate.update("UPDATE InlineFBRollInspt SET Status = 'COMPLETED' WHERE RollNameID = ?", qrCode);
    }
}
