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
        return repository.save(config);
    }

    @Transactional
    public void deleteConfig(Integer id) {
        repository.deleteById(id);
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
}
