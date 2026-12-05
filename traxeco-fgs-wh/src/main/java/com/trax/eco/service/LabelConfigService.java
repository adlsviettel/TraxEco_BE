package com.trax.eco.service;

import com.trax.eco.entity.SmartWHLabelDetails;
import com.trax.eco.repository.SmartWHLabelDetailsRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.ArrayList;

@Service
public class LabelConfigService {
    @org.springframework.beans.factory.annotation.Autowired
    private com.trax.eco.service.FgsAuditTracker auditTracker;
    
    @Autowired
    private SmartWHLabelDetailsRepository repository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    public List<SmartWHLabelDetails> getAllConfigs() {
        return repository.findAll();
    }

    @Transactional
    public SmartWHLabelDetails saveConfig(SmartWHLabelDetails config) {
        if (config.getRecNo() == null) {
            config.setSysCreateDate(LocalDateTime.now());
        } else {
            SmartWHLabelDetails existing = repository.findById(config.getRecNo()).orElse(null);
            if (existing != null) {
                config.setSysCreateDate(existing.getSysCreateDate());
            } else {
                config.setSysCreateDate(LocalDateTime.now());
            }
        }
        boolean isNew = config.getRecNo() == null;
        SmartWHLabelDetails saved = repository.save(config);
        auditTracker.log(isNew ? "CREATE" : "UPDATE", String.format("%s cấu hình in nhãn RecNo=%s (Customer=%s, ShipDest=%s, Size=%sx%sx%s, MarkId=%s)", isNew ? "Thêm mới" : "Cập nhật", saved.getRecNo(), saved.getCustomer(), saved.getShipDest(), saved.getCtnL(), saved.getCtnW(), saved.getCtnH(), saved.getShippingMarkId()));
        return saved;
    }

    @Transactional
    public void deleteConfig(Integer id) {
        SmartWHLabelDetails old = repository.findById(id).orElse(null);
        repository.deleteById(id);
        auditTracker.log("DELETE", old != null ? String.format("Xóa cấu hình in nhãn RecNo=%d (Customer=%s, ShipDest=%s, Size=%sx%sx%s, MarkId=%s)", id, old.getCustomer(), old.getShipDest(), old.getCtnL(), old.getCtnW(), old.getCtnH(), old.getShippingMarkId()) : ("Xóa cấu hình in nhãn RecNo=" + id));
    }

    public Map<String, Object> getPoConfigInfo(String po) {
        Map<String, Object> result = new HashMap<>();
        
        // 1. Fetch Label and ShipDest from saoship
        String saoQuery = "SELECT TOP 1 Label, ShipDest FROM saoship WHERE ExtDesc2 = ? OR ExtDesc4 = ? OR LotRef = ?";
        List<Map<String, Object>> saoResults = jdbcTemplate.queryForList(saoQuery, po, po, po);
        
        if (!saoResults.isEmpty()) {
            result.put("label", saoResults.get(0).get("Label"));
            result.put("shipDest", saoResults.get(0).get("ShipDest"));
        } else {
            result.put("label", null);
            result.put("shipDest", null);
        }

        // 1.5 Fetch manual configs from SmartWHPOManualConfig
        String manualQuery = "SELECT CustomerInitial, PortOfDestination, CustomerCoNo, UltimateCustomerCoNo FROM SmartWHPOManualConfig WHERE PoNo = ?";
        List<Map<String, Object>> manualResults = jdbcTemplate.queryForList(manualQuery, po);
        if (!manualResults.isEmpty()) {
            result.put("customerInitial", manualResults.get(0).get("CustomerInitial"));
            result.put("portOfDestination", manualResults.get(0).get("PortOfDestination"));
            result.put("customerCoNo", manualResults.get(0).get("CustomerCoNo"));
            result.put("ultimateCustomerCoNo", manualResults.get(0).get("UltimateCustomerCoNo"));
        } else {
            result.put("customerInitial", "");
            result.put("portOfDestination", "");
            result.put("customerCoNo", "");
            result.put("ultimateCustomerCoNo", "");
        }
        
        // 2. Fetch dimensions from InlineFGsWHPkList
        String pkQuery = "SELECT DISTINCT CTNL, CTNW, CTNH FROM InlineFGsWHPkList WHERE PONo = ? OR (LEN(?) >= 9 AND PONo_9 = RIGHT(?, 9))";
        List<Map<String, Object>> pkResults = jdbcTemplate.queryForList(pkQuery, po, po, po);
        
        List<Map<String, Object>> dimensions = new ArrayList<>();
        for (Map<String, Object> row : pkResults) {
            Map<String, Object> dim = new HashMap<>();
            dim.put("ctnL", row.get("CTNL"));
            dim.put("ctnW", row.get("CTNW"));
            dim.put("ctnH", row.get("CTNH"));
            dimensions.add(dim);
        }
        result.put("dimensions", dimensions);
        
        return result;
    }

    @Transactional
    public void savePoManualConfig(String poNo, String customerInitial, String portOfDestination, String customerCoNo, String ultimateCustomerCoNo) {
        String updateQuery = "UPDATE SmartWHPOManualConfig SET CustomerInitial = ?, PortOfDestination = ?, CustomerCoNo = ?, UltimateCustomerCoNo = ?, SysUpdateDate = GETDATE() WHERE PoNo = ?";
        int rows = jdbcTemplate.update(updateQuery, customerInitial, portOfDestination, customerCoNo, ultimateCustomerCoNo, poNo);
        if (rows == 0) {
            String insertQuery = "INSERT INTO SmartWHPOManualConfig (PoNo, CustomerInitial, PortOfDestination, CustomerCoNo, UltimateCustomerCoNo, SysCreateDate, SysUpdateDate) VALUES (?, ?, ?, ?, ?, GETDATE(), GETDATE())";
            jdbcTemplate.update(insertQuery, poNo, customerInitial, portOfDestination, customerCoNo, ultimateCustomerCoNo);
        }
    }

    public List<Map<String, Object>> getShippingMarks() {
        String query = "SELECT ShippingMarkId as shippingMarkId, ShippingMarkPicture as shippingMarkPicture FROM dbo.SmartWHShippingMark ORDER BY ShippingMarkId ASC";
        return jdbcTemplate.queryForList(query);
    }

    @Transactional
    public Map<String, Object> createShippingMark(Integer requestedId, String shippingMarkPicture) {
        String pic = shippingMarkPicture != null ? shippingMarkPicture.trim() : "";
        if (pic.isEmpty()) {
            throw new RuntimeException("T\u00ean / K\u00fd hi\u1ec7u lo\u1ea1i nh\u00e3n kh\u00f4ng \u0111\u01b0\u1ee3c \u0111\u1ec3 tr\u1ed1ng!");
        }

        Integer isIdentity = jdbcTemplate.queryForObject(
            "SELECT ISNULL(COLUMNPROPERTY(OBJECT_ID('dbo.SmartWHShippingMark'), 'ShippingMarkId', 'IsIdentity'), 0)",
            Integer.class
        );
        boolean identityCol = isIdentity != null && isIdentity == 1;
        Integer finalId = (requestedId != null && requestedId > 0) ? requestedId : null;

        if (finalId != null) {
            Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(1) FROM dbo.SmartWHShippingMark WHERE ShippingMarkId = ?",
                Integer.class,
                finalId
            );
            if (count != null && count > 0) {
                throw new RuntimeException("M\u00e3 ShippingMark ID " + finalId + " \u0111\u00e3 t\u1ed3n t\u1ea1i!");
            }
            if (identityCol) {
                jdbcTemplate.update(
                    "SET IDENTITY_INSERT dbo.SmartWHShippingMark ON; " +
                    "INSERT INTO dbo.SmartWHShippingMark (ShippingMarkId, ShippingMarkPicture) VALUES (?, ?); " +
                    "SET IDENTITY_INSERT dbo.SmartWHShippingMark OFF;",
                    finalId, pic
                );
            } else {
                jdbcTemplate.update(
                    "INSERT INTO dbo.SmartWHShippingMark (ShippingMarkId, ShippingMarkPicture) VALUES (?, ?)",
                    finalId, pic
                );
            }
        } else {
            if (identityCol) {
                finalId = jdbcTemplate.queryForObject(
                    "INSERT INTO dbo.SmartWHShippingMark (ShippingMarkPicture) OUTPUT INSERTED.ShippingMarkId VALUES (?)",
                    Integer.class,
                    pic
                );
            } else {
                finalId = jdbcTemplate.queryForObject(
                    "SELECT ISNULL(MAX(ShippingMarkId), 0) + 1 FROM dbo.SmartWHShippingMark",
                    Integer.class
                );
                jdbcTemplate.update(
                    "INSERT INTO dbo.SmartWHShippingMark (ShippingMarkId, ShippingMarkPicture) VALUES (?, ?)",
                    finalId, pic
                );
            }
        }

        Map<String, Object> created = new HashMap<>();
        created.put("shippingMarkId", finalId);
        created.put("shippingMarkPicture", pic);
        auditTracker.log("CREATE", String.format("Thêm mới ShippingMark ID=%s (%s)", finalId, pic));
        return created;
    }

    @Transactional
    public Map<String, Object> updateShippingMark(Integer id, String shippingMarkPicture) {
        if (id == null || id <= 0) {
            throw new RuntimeException("M\u00e3 ShippingMark ID kh\u00f4ng h\u1ee3p l\u1ec7!");
        }
        String pic = shippingMarkPicture != null ? shippingMarkPicture.trim() : "";
        if (pic.isEmpty()) {
            throw new RuntimeException("T\u00ean / K\u00fd hi\u1ec7u lo\u1ea1i nh\u00e3n kh\u00f4ng \u0111\u01b0\u1ee3c \u0111\u1ec3 tr\u1ed1ng!");
        }
        int updated = jdbcTemplate.update(
            "UPDATE dbo.SmartWHShippingMark SET ShippingMarkPicture = ? WHERE ShippingMarkId = ?",
            pic, id
        );
        if (updated == 0) {
            throw new RuntimeException("Kh\u00f4ng t\u00ecm th\u1ea5y lo\u1ea1i nh\u00e3n c\u00f3 ID " + id);
        }
        Map<String, Object> res = new HashMap<>();
        res.put("shippingMarkId", id);
        res.put("shippingMarkPicture", pic);
        auditTracker.log("UPDATE", String.format("Cập nhật ShippingMark ID=%s -> %s", id, pic));
        return res;
    }

    @Transactional
    public void deleteShippingMark(Integer id) {
        if (id == null || id <= 0) {
            throw new RuntimeException("M\u00e3 ShippingMark ID kh\u00f4ng h\u1ee3p l\u1ec7!");
        }
        int deleted = jdbcTemplate.update(
            "DELETE FROM dbo.SmartWHShippingMark WHERE ShippingMarkId = ?",
            id
        );
        if (deleted == 0) {
            throw new RuntimeException("Kh\u00f4ng t\u00ecm th\u1ea5y lo\u1ea1i nh\u00e3n c\u00f3 ID " + id);
        }
        auditTracker.log("DELETE", "Xóa ShippingMark ID=" + id);
    }
}