package com.trax.eco.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Scheduled sync job (every 5 minutes):
 * Đồng bộ CTNBarCode và Ext1 từ InlineFGsWHCTNMaster sang EnlineAgvDataCapture
 * cho các thùng đã vào kho (đóng thủ công hoặc máy tự động bị rớt update).
 */
@Component
public class F2SAgvSyncScheduler {

    private static final Logger log = LoggerFactory.getLogger(F2SAgvSyncScheduler.class);

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Scheduled(initialDelay = 30_000L, fixedDelay = 300_000L)
    public void syncAgvDataCaptureFromCtnMaster() {
        try {
            long start = System.currentTimeMillis();
            jdbcTemplate.execute("EXEC dbo.usp_Sync_EnlineAgvDataCapture_FromCTNMaster @LookbackDays = 7");
            long elapsed = System.currentTimeMillis() - start;
            log.debug("[F2SAgvSyncScheduler] Synced EnlineAgvDataCapture from InlineFGsWHCTNMaster in {} ms", elapsed);
        } catch (Exception e) {
            log.warn("[F2SAgvSyncScheduler] Failed to sync EnlineAgvDataCapture: {}", e.getMessage());
        }
    }
}
