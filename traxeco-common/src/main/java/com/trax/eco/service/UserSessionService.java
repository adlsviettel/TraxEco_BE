package com.trax.eco.service;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class UserSessionService {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @org.springframework.beans.factory.annotation.Value("${server.port:8200}")
    private int serverPort;

    @PostConstruct
    public void init() {
        if (serverPort != 8200) return;
        try {
            jdbcTemplate.execute(
                "IF NOT EXISTS (SELECT * FROM sys.objects WHERE object_id = OBJECT_ID(N'[dbo].[UserActiveSessions]') AND type in (N'U')) " +
                "BEGIN " +
                "CREATE TABLE [dbo].[UserActiveSessions] ( " +
                "  EmployeeCode VARCHAR(50) PRIMARY KEY, " +
                "  Token VARCHAR(MAX) NOT NULL, " +
                "  UpdatedAt DATETIME DEFAULT GETDATE() " +
                "); " +
                "END"
            );
        } catch (Exception e) {
            System.err.println("Failed to initialize UserActiveSessions table: " + e.getMessage());
        }
    }

    /**
     * Saves or updates the active token for a user.
     */
    public void saveSession(String username, String token) {
        if (username == null || token == null) return;
        try {
            // Check if user session already exists
            Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM [dbo].[UserActiveSessions] WHERE EmployeeCode = ?",
                Integer.class,
                username
            );

            if (count != null && count > 0) {
                jdbcTemplate.update(
                    "UPDATE [dbo].[UserActiveSessions] SET Token = ?, UpdatedAt = GETDATE() WHERE EmployeeCode = ?",
                    token,
                    username
                );
            } else {
                jdbcTemplate.update(
                    "INSERT INTO [dbo].[UserActiveSessions] (EmployeeCode, Token, UpdatedAt) VALUES (?, ?, GETDATE())",
                    username,
                    token
                );
            }
        } catch (Exception e) {
            System.err.println("Error saving user session: " + e.getMessage());
        }
    }

    /**
     * Checks if the given token is the active token for the user.
     */
    public boolean isSessionActive(String username, String token) {
        if (username == null || token == null) return false;
        try {
            List<String> tokens = jdbcTemplate.query(
                "SELECT Token FROM [dbo].[UserActiveSessions] WHERE EmployeeCode = ?",
                (rs, rowNum) -> rs.getString("Token"),
                username
            );
            if (tokens.isEmpty()) {
                // If no session exists in DB, we'll allow the first one but save it immediately
                saveSession(username, token);
                return true;
            }
            return token.equals(tokens.get(0));
        } catch (Exception e) {
            System.err.println("Error checking user session: " + e.getMessage());
            return true; // Fallback to true on database errors to prevent locking out all users
        }
    }

    /**
     * Revokes active session by setting token to REVOKED.
     */
    public void revoke(String username) {
        if (username == null || username.trim().isEmpty()) return;
        try {
            jdbcTemplate.update(
                "UPDATE [dbo].[UserActiveSessions] SET Token = 'REVOKED', UpdatedAt = GETDATE() WHERE EmployeeCode = ?",
                username.trim()
            );
        } catch (Exception e) {
            System.err.println("Error revoking session for " + username + ": " + e.getMessage());
        }
    }
}
