package com.trax.eco.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;

@Service
public class AccountSyncService {

    private static final Logger logger = LoggerFactory.getLogger(AccountSyncService.class);

    @Autowired
    private DataSource dataSource;

    /**
     * Runs every day at 00:00 midnight (Server time)
     * Cron expression: second minute hour day month weekday
     */
    @Scheduled(cron = "0 0 0 * * ?")
    public void deactivateTerminatedStaffAccounts() {
        logger.info("[NIGHTLY JOB] Starting scheduled task: Deactivating terminated staff accounts...");
        
        // Find which employee codes will be deactivated
        String findDeactivatedSql = "SELECT a.EmployeeCode, a.EmployeeName " +
                "FROM dbo.Accounts a " +
                "LEFT JOIN hr.dbo.staff s ON a.EmployeeCode COLLATE DATABASE_DEFAULT = ISNULL(s.id_staff, s.code) COLLATE DATABASE_DEFAULT " +
                "WHERE a.IsActive = 1 AND a.RoleLevel > 0 AND s.id_staff IS NULL";
                
        // Do the update
        String updateSql = "UPDATE a " +
                "SET a.IsActive = 0 " +
                "FROM dbo.Accounts a " +
                "LEFT JOIN hr.dbo.staff s ON a.EmployeeCode COLLATE DATABASE_DEFAULT = ISNULL(s.id_staff, s.code) COLLATE DATABASE_DEFAULT " +
                "WHERE a.IsActive = 1 AND a.RoleLevel > 0 AND s.id_staff IS NULL";

        try (Connection conn = dataSource.getConnection()) {
            
            // 1. Log who we are about to deactivate
            List<String> deactivatedUsers = new ArrayList<>();
            try (PreparedStatement psFind = conn.prepareStatement(findDeactivatedSql);
                 ResultSet rs = psFind.executeQuery()) {
                while (rs.next()) {
                    deactivatedUsers.add(rs.getString("EmployeeCode") + " - " + rs.getString("EmployeeName"));
                }
            }
            
            // 2. Perform deactivation if there's any
            if (!deactivatedUsers.isEmpty()) {
                try (PreparedStatement psUpdate = conn.prepareStatement(updateSql)) {
                    int rowsAffected = psUpdate.executeUpdate();
                    logger.info("[NIGHTLY JOB] Successfully deactivated {} terminated accounts.", rowsAffected);
                    logger.info("[NIGHTLY JOB] Deactivated Users List: {}", deactivatedUsers);
                }
            } else {
                logger.info("[NIGHTLY JOB] No terminated accounts found. All active accounts are valid in HR.");
            }
            
        } catch (Exception e) {
            logger.error("[NIGHTLY JOB] Error occurred while deactivating terminated staff accounts: {}", e.getMessage(), e);
        }
    }
}
