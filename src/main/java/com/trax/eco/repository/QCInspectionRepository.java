package com.trax.eco.repository;

import com.trax.eco.dto.DefectDTO;
import com.trax.eco.dto.MeasurementUpdateRequest;
import com.trax.eco.dto.RollDataDTO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;

@Repository
public class QCInspectionRepository {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    public RollDataDTO getRollData(String qrCode) {
        String query = "SELECT a.InvoiceNo, a.SupCode, a.QrCode, a.OrderNumber, a.RollItem, a.Color, a.BatchNo, a.RollNo, " +
                "a.ShipLength, a.Width, a.NW, a.GW, " +
                "b.ItemMoisture, " +
                "d.RollLocation, " +
                "i.InsptWidthB, i.InsptWidthM, i.InsptWidthE, i.InsptWidthEx, i.InsptLenght, " +
                "i.Actual_Measured_Moisture, i.GSM, i.ColorApp, i.Handfeel, i.OdorTest, i.Status, p.InsptReslt " +
                "FROM InlineFBWHPkList a " +
                "LEFT JOIN InlineFBStandardMoisture b ON CHARINDEX(b.ItemCode, a.RollItem) > 0 " +
                "LEFT JOIN InlineFBRollDataDtl d ON a.QrCode = d.RollNameID " +
                "LEFT JOIN InlineFBRollInspt i ON a.QrCode = i.RollNameID " +
                "LEFT JOIN InlineFBPassRoll p ON a.QrCode = p.RollNameID " +
                "WHERE a.QrCode = ?";

        List<RollDataDTO> results = jdbcTemplate.query(query, new Object[]{qrCode}, (rs, rowNum) -> {
            RollDataDTO dto = new RollDataDTO();
            dto.setInvoiceNo(rs.getString("InvoiceNo"));
            dto.setSupCode(rs.getString("SupCode"));
            dto.setQrCode(rs.getString("QrCode"));
            dto.setOrderNumber(rs.getString("OrderNumber"));
            dto.setRollItem(rs.getString("RollItem"));
            dto.setColor(rs.getString("Color"));
            dto.setBatchNo(rs.getString("BatchNo"));
            dto.setRollNo(rs.getString("RollNo"));
            dto.setShipLength(rs.getDouble("ShipLength"));
            dto.setWidth(rs.getDouble("Width"));
            dto.setNw(rs.getDouble("NW"));
            dto.setGw(rs.getDouble("GW"));
            dto.setItemMoisture(rs.getDouble("ItemMoisture"));
            dto.setRollLocation(rs.getString("RollLocation"));
            
            dto.setInsptWidthB(rs.getDouble("InsptWidthB"));
            dto.setInsptWidthM(rs.getDouble("InsptWidthM"));
            dto.setInsptWidthE(rs.getDouble("InsptWidthE"));
            dto.setInsptWidthEx(rs.getDouble("InsptWidthEx"));
            dto.setInsptLenght(rs.getDouble("InsptLenght"));
            dto.setActualMeasuredMoisture(rs.getDouble("Actual_Measured_Moisture"));
            dto.setGsm(rs.getDouble("GSM"));
            dto.setColorApp(rs.getString("ColorApp"));
            dto.setHandfeel(rs.getString("Handfeel"));
            dto.setOdorTest(rs.getString("OdorTest"));
            dto.setStatus(rs.getString("Status"));
            dto.setInsptReslt(rs.getString("InsptReslt"));
            return dto;
        });

        return results.isEmpty() ? null : results.get(0);
    }

    public List<DefectDTO> getDefects(String qrCode) {
        String query = "SELECT a.RecNo, b.DefectCode, b.DefectName, a.QtyDefect, a.DefectPoint, a.PicLink, a.YrdsDefect " +
                "FROM InlineFBRollInsptDefct a " +
                "INNER JOIN InlineFBDefect b ON a.DefectCode = b.DefectCode " +
                "WHERE a.RollNameID = ?";

        return jdbcTemplate.query(query, new Object[]{qrCode}, (rs, rowNum) -> {
            DefectDTO dto = new DefectDTO();
            dto.setId(rs.getInt("RecNo"));
            dto.setDefectCode(rs.getString("DefectCode"));
            dto.setDefectName(rs.getString("DefectName"));
            dto.setQtyDefect(rs.getInt("QtyDefect"));
            dto.setDefectPoint(rs.getInt("DefectPoint"));
            dto.setPicLink(rs.getString("PicLink"));
            dto.setYrdsDefect(rs.getString("YrdsDefect"));
            return dto;
        });
    }

    public List<DefectDTO> getMasterDefects() {
        String query = "SELECT DefectCode, DefectName FROM InlineFBDefect ORDER BY DefectName ASC";
        return jdbcTemplate.query(query, (rs, rowNum) -> {
            DefectDTO dto = new DefectDTO();
            dto.setDefectCode(rs.getString("DefectCode"));
            dto.setDefectName(rs.getString("DefectName"));
            return dto;
        });
    }

    public void updateMeasurements(String qrCode, MeasurementUpdateRequest req) {
        String query = "UPDATE InlineFBRollInspt SET " +
                "InsptWidthB = ?, " +
                "InsptWidthM = ?, " +
                "InsptWidthE = ?, " +
                "InsptWidthEx = ROUND((ISNULL(?,0) + ISNULL(?,0) + ISNULL(?,0)) / 3.0, 0), " +
                "InsptLenght = ?, " +
                "Actual_Measured_Moisture = ?, " +
                "GSM = ?, " +
                "ColorApp = ?, " +
                "Handfeel = ?, " +
                "OdorTest = ?, " +
                "Status = 'COMPLETED', " +
                "RecoredDate = GETDATE() " +
                "WHERE RollNameID = ?";

        jdbcTemplate.update(query,
                req.getWidthB(), req.getWidthM(), req.getWidthE(),
                req.getWidthB(), req.getWidthM(), req.getWidthE(),
                req.getYard(), req.getMoisture(), req.getGsm(),
                req.getColor(), req.getHandfeel(), req.getOdor(),
                qrCode);
    }

    public void updateScanStatus(String qrCode, String status) {
        String query = "UPDATE InlineFBRollInspt SET Status = ?, RecoredDate = GETDATE() WHERE RollNameID = ?";
        jdbcTemplate.update(query, status, qrCode);
    }

    public String getLatestActiveScan() {
        String query = "SELECT TOP 1 RollNameID FROM InlineFBRollInspt WHERE Status = 'IN_PROGRESS' ORDER BY RecoredDate DESC";
        List<String> results = jdbcTemplate.queryForList(query, String.class);
        return results.isEmpty() ? null : results.get(0);
    }

    public DefectDTO addDefect(String qrCode, DefectDTO dto) {
        String query = "INSERT INTO InlineFBRollInsptDefct (RollNameID, DefectCode, QtyDefect, DefectPoint, YrdsDefect, RecoredDate) VALUES (?, ?, ?, ?, ?, GETDATE())";
        KeyHolder keyHolder = new GeneratedKeyHolder();

        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(query, Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, qrCode);
            ps.setString(2, dto.getDefectCode());
            ps.setInt(3, dto.getQtyDefect() != null ? dto.getQtyDefect() : 1);
            ps.setInt(4, dto.getDefectPoint() != null ? dto.getDefectPoint() : 0);
            ps.setString(5, dto.getYrdsDefect() != null ? dto.getYrdsDefect() : "0");
            return ps;
        }, keyHolder);

        if (keyHolder.getKey() != null) {
            dto.setId(keyHolder.getKey().intValue());
        }
        return dto;
    }

    public void deleteDefect(Integer id) {
        String query = "DELETE FROM InlineFBRollInsptDefct WHERE RecNo = ?";
        jdbcTemplate.update(query, id);
    }
}
