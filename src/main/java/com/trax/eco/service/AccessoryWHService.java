package com.trax.eco.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class AccessoryWHService {

    private static final Logger logger = LoggerFactory.getLogger(AccessoryWHService.class);

    @Autowired
    private DataSource dataSource;

    /**
     * Check inspection result (Pass/Fail) for a given ItemNumber/Color/BatchNumber combination.
     * TODO: Replace hardcoded "Pass" with actual SQL query later.
     *
     * @param itemNumber  the item number
     * @param color       the color code
     * @param batchNumber the batch/lot number
     * @return Map containing "result" ("Pass" or "Fail")
     */
    public Map<String, Object> checkResult(String itemNumber, String color, String batchNumber) {
        boolean hasItem = itemNumber != null && !itemNumber.trim().isEmpty();
        boolean hasColor = color != null && !color.trim().isEmpty();
        boolean hasBatch = batchNumber != null && !batchNumber.trim().isEmpty();

        if (!hasItem && !hasColor && !hasBatch) {
            throw new IllegalArgumentException("At least one of itemNumber, color, or batchNumber is required");
        }

        logger.info("AccessoryWH checkResult: itemNumber={}, color={}, batchNumber={}", itemNumber, color, batchNumber);

        // ──────────────────────────────────────────────────────
        // TODO: Plug in actual SQL query here.
        // Build WHERE clause dynamically based on which params are provided.
        // ──────────────────────────────────────────────────────

        // Hardcoded response for now
        String result = "Pass";

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("result", result);
        if (hasItem) response.put("itemNumber", itemNumber.trim());
        if (hasColor) response.put("color", color.trim());
        if (hasBatch) response.put("batchNumber", batchNumber.trim());

        return response;
    }
}
