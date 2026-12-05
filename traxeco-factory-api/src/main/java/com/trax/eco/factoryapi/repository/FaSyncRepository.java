package com.trax.eco.factoryapi.repository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** dbo.FA_SyncConfig (1 dòng, Id = 1) và dbo.FA_SyncLog. */
@Repository
public class FaSyncRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public FaSyncRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ----------------------------------------------------------------- config

    public record SyncConfig(boolean enabled, String scheduleTimes, int intervalMinutes, int windowHours, int pageSize,
            String updatedBy, String updatedAt) {
    }

    public SyncConfig getConfig() {
        return jdbc.queryForObject(
                "SELECT Enabled, ScheduleTimes, ISNULL(IntervalMinutes, 60) AS IntervalMinutes, WindowHours, PageSize, UpdatedBy, UpdatedAt FROM dbo.FA_SyncConfig WHERE Id = 1",
                new MapSqlParameterSource(), (rs, i) -> new SyncConfig(
                        rs.getBoolean("Enabled"),
                        rs.getString("ScheduleTimes"),
                        rs.getInt("IntervalMinutes"),
                        rs.getInt("WindowHours"),
                        rs.getInt("PageSize"),
                        rs.getString("UpdatedBy"),
                        FaTechSpecRepository.ts(rs, "UpdatedAt")));
    }

    public void saveConfig(boolean enabled, String times, int intervalMinutes, int windowHours, int pageSize, String by) {
        jdbc.update("UPDATE dbo.FA_SyncConfig SET Enabled = :en, ScheduleTimes = :times, IntervalMinutes = :iv, WindowHours = :wh, PageSize = :ps, "
                + "UpdatedBy = :by, UpdatedAt = GETDATE() WHERE Id = 1",
                new MapSqlParameterSource("en", enabled).addValue("times", times).addValue("iv", intervalMinutes)
                        .addValue("wh", windowHours).addValue("ps", pageSize).addValue("by", FaTechSpecRepository.cut(by, 50)));
    }

    // -------------------------------------------------------------------- log

    public long startLog(String triggerType, String triggeredBy, String windowStart, String windowEnd, String sourceBaseUrl) {
        Long id = jdbc.queryForObject("INSERT INTO dbo.FA_SyncLog (TriggerType, TriggeredBy, StartedAt, WindowStart, WindowEnd, Status, SourceBaseUrl) "
                + "OUTPUT INSERTED.Id VALUES (:t, :by, GETDATE(), :ws, :we, 'RUNNING', :src)",
                new MapSqlParameterSource("t", triggerType).addValue("by", FaTechSpecRepository.cut(triggeredBy, 50))
                        .addValue("ws", windowStart).addValue("we", windowEnd)
                        .addValue("src", FaTechSpecRepository.cut(sourceBaseUrl, 300)),
                Long.class);
        return id == null ? -1 : id;
    }

    public void progress(long id, int fetched, int inserted, int updated, int unchanged, int failed) {
        jdbc.update("UPDATE dbo.FA_SyncLog SET Fetched=:f, Inserted=:i, Updated=:u, Unchanged=:n, Failed=:x WHERE Id=:id",
                new MapSqlParameterSource("id", id).addValue("f", fetched).addValue("i", inserted)
                        .addValue("u", updated).addValue("n", unchanged).addValue("x", failed));
    }

    public void finishLog(long id, String status, int fetched, int inserted, int updated, int unchanged, int failed, String message) {
        finishLog(id, status, fetched, inserted, updated, unchanged, failed, message, null, null);
    }

    public void finishLog(long id, String status, int fetched, int inserted, int updated, int unchanged, int failed,
            String message, String requestTrace, String responseTrace) {
        jdbc.update("UPDATE dbo.FA_SyncLog SET Status=:s, FinishedAt=GETDATE(), Fetched=:f, Inserted=:i, Updated=:u, "
                + "Unchanged=:n, Failed=:x, Message=:m, RequestTrace=:req, ResponseTrace=:res WHERE Id=:id",
                new MapSqlParameterSource("id", id).addValue("s", status).addValue("f", fetched).addValue("i", inserted)
                        .addValue("u", updated).addValue("n", unchanged).addValue("x", failed)
                        .addValue("m", FaTechSpecRepository.cut(message, 2000))
                        .addValue("req", requestTrace)
                        .addValue("res", responseTrace));
    }

    public void deleteLog(long id) {
        jdbc.update("DELETE FROM dbo.FA_SyncLog WHERE Id = :id", new MapSqlParameterSource("id", id));
    }

    public FaTechSpecRepository.PageResult listLogs(int page, int size) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        long total = jdbc.queryForObject("SELECT COUNT(*) FROM dbo.FA_SyncLog", p, Long.class);
        p.addValue("rnFrom", (long) page * size + 1).addValue("rnTo", (long) (page + 1) * size);
        List<Map<String, Object>> items = jdbc.query(
                "WITH q AS (SELECT Id, TriggerType, TriggeredBy, StartedAt, FinishedAt, WindowStart, WindowEnd, Status, "
                        + "Fetched, Inserted, Updated, Unchanged, Failed, Message, SourceBaseUrl, "
                        + "CASE WHEN RequestTrace IS NOT NULL OR ResponseTrace IS NOT NULL THEN 1 ELSE 0 END AS HasTrace, "
                        + "ROW_NUMBER() OVER (ORDER BY Id DESC) AS rn FROM dbo.FA_SyncLog) "
                        + "SELECT * FROM q WHERE rn BETWEEN :rnFrom AND :rnTo ORDER BY rn",
                p, (rs, i) -> mapLog(rs, false));
        return new FaTechSpecRepository.PageResult(total, items);
    }

    public Map<String, Object> findLogById(long id) {
        List<Map<String, Object>> l = jdbc.query(
                "SELECT Id, TriggerType, TriggeredBy, StartedAt, FinishedAt, WindowStart, WindowEnd, Status, "
                        + "Fetched, Inserted, Updated, Unchanged, Failed, Message, SourceBaseUrl, "
                        + "CASE WHEN RequestTrace IS NOT NULL OR ResponseTrace IS NOT NULL THEN 1 ELSE 0 END AS HasTrace, "
                        + "RequestTrace, ResponseTrace FROM dbo.FA_SyncLog WHERE Id = :id",
                new MapSqlParameterSource("id", id), (rs, i) -> mapLog(rs, true));
        return l.isEmpty() ? null : l.get(0);
    }

    public Map<String, Object> lastLog() {
        List<Map<String, Object>> l = jdbc.query(
                "SELECT TOP 1 Id, TriggerType, TriggeredBy, StartedAt, FinishedAt, WindowStart, WindowEnd, Status, "
                        + "Fetched, Inserted, Updated, Unchanged, Failed, Message, SourceBaseUrl, "
                        + "CASE WHEN RequestTrace IS NOT NULL OR ResponseTrace IS NOT NULL THEN 1 ELSE 0 END AS HasTrace "
                        + "FROM dbo.FA_SyncLog ORDER BY Id DESC",
                new MapSqlParameterSource(), (rs, i) -> mapLog(rs, false));
        return l.isEmpty() ? null : l.get(0);
    }

    public Map<String, Object> lastSuccess() {
        List<Map<String, Object>> l = jdbc.query(
                "SELECT TOP 1 Id, TriggerType, TriggeredBy, StartedAt, FinishedAt, WindowStart, WindowEnd, Status, "
                        + "Fetched, Inserted, Updated, Unchanged, Failed, Message, SourceBaseUrl, "
                        + "CASE WHEN RequestTrace IS NOT NULL OR ResponseTrace IS NOT NULL THEN 1 ELSE 0 END AS HasTrace "
                        + "FROM dbo.FA_SyncLog WHERE Status IN ('SUCCESS','PARTIAL') ORDER BY Id DESC",
                new MapSqlParameterSource(), (rs, i) -> mapLog(rs, false));
        return l.isEmpty() ? null : l.get(0);
    }

    private static Map<String, Object> mapLog(java.sql.ResultSet rs, boolean includeTrace) throws java.sql.SQLException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", rs.getLong("Id"));
        m.put("triggerType", rs.getString("TriggerType"));
        m.put("triggeredBy", rs.getString("TriggeredBy"));
        m.put("startedAt", FaTechSpecRepository.ts(rs, "StartedAt"));
        m.put("finishedAt", FaTechSpecRepository.ts(rs, "FinishedAt"));
        m.put("windowStart", rs.getString("WindowStart"));
        m.put("windowEnd", rs.getString("WindowEnd"));
        m.put("status", rs.getString("Status"));
        m.put("fetched", rs.getInt("Fetched"));
        m.put("inserted", rs.getInt("Inserted"));
        m.put("updated", rs.getInt("Updated"));
        m.put("unchanged", rs.getInt("Unchanged"));
        m.put("failed", rs.getInt("Failed"));
        m.put("message", rs.getString("Message"));
        m.put("sourceBaseUrl", rs.getString("SourceBaseUrl"));
        m.put("hasTrace", rs.getInt("HasTrace") == 1);
        if (includeTrace) {
            m.put("requestTrace", rs.getString("RequestTrace"));
            m.put("responseTrace", rs.getString("ResponseTrace"));
        }
        return m;
    }
}
