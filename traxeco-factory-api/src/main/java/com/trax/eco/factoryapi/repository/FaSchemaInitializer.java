package com.trax.eco.factoryapi.repository;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;

/**
 * Tạo bảng FA_* (nếu chưa có) + đăng ký app FACTORY_API / pages vào dbo.Apps, dbo.Pages.
 * Idempotent — chạy mỗi lần module khởi động. Tương thích SQL Server 2008 R2.
 */
@Component
public class FaSchemaInitializer {

    private static final Logger log = LoggerFactory.getLogger(FaSchemaInitializer.class);

    public static final String APP_CODE = "FACTORY_API";

    private final JdbcTemplate jdbc;
    private final String defaultTimes;
    private final int defaultWindowHours;
    private final int defaultPageSize;
    private volatile boolean ready;

    public FaSchemaInitializer(JdbcTemplate jdbc,
            @Value("${factory-api.sync.default-times:05:00}") String defaultTimes,
            @Value("${factory-api.sync.default-window-hours:48}") int defaultWindowHours,
            @Value("${factory-api.sync.default-page-size:1000}") int defaultPageSize) {
        this.jdbc = jdbc;
        this.defaultTimes = defaultTimes;
        this.defaultWindowHours = defaultWindowHours;
        this.defaultPageSize = defaultPageSize;
    }

    public boolean isReady() {
        return ready;
    }

    @PostConstruct
    public void init() {
        try {
            createTables();
            registerAppAndPages();
            ready = true;
            log.info("[FactoryAPI] Schema FA_* ready, app {} registered", APP_CODE);
        } catch (Exception e) {
            log.error("[FactoryAPI] Schema init failed: {}", e.getMessage(), e);
        }
    }

    private void createTables() {
        List<String> ddl = List.of(
                """
                IF OBJECT_ID('dbo.FA_TechSpec','U') IS NULL
                CREATE TABLE dbo.FA_TechSpec (
                    PoNumber            NVARCHAR(35)   NOT NULL CONSTRAINT PK_FA_TechSpec PRIMARY KEY,
                    RecipeId            NVARCHAR(20)   NULL,
                    TechDocNumber       NVARCHAR(80)   NULL,
                    CustomerOrderNumber NVARCHAR(80)   NULL,
                    ReferencePONumber   NVARCHAR(35)   NULL,
                    ArticleNumber       NVARCHAR(20)   NULL,
                    WorkingNumber       NVARCHAR(40)   NULL,
                    CustomerPO          NVARCHAR(80)   NULL,
                    CustomerName        NVARCHAR(150)  NULL,
                    RetailerName        NVARCHAR(150)  NULL,
                    Destination         NVARCHAR(20)   NULL,
                    OrderType           NVARCHAR(20)   NULL,
                    PriorityType        NVARCHAR(30)   NULL,
                    LeagueRule          NVARCHAR(50)   NULL,
                    FactoryCode         NVARCHAR(10)   NULL,
                    OrderDate           DATE           NULL,
                    TechDocCreatedAt    NVARCHAR(40)   NULL,
                    TotalQuantity       INT            NULL,
                    ThumbnailUrl        NVARCHAR(1000) NULL,
                    SpecWarningCount    INT            NOT NULL CONSTRAINT DF_FA_TechSpec_Warn DEFAULT 0,
                    NormalizedJson      NVARCHAR(MAX)  NULL,
                    RawJson             NVARCHAR(MAX)  NULL,
                    ContentHash         CHAR(64)       NULL,
                    SourceBaseUrl       NVARCHAR(300)  NULL,
                    FirstSeenAt         DATETIME       NOT NULL CONSTRAINT DF_FA_TechSpec_First DEFAULT GETDATE(),
                    LastSyncedAt        DATETIME       NOT NULL CONSTRAINT DF_FA_TechSpec_Last DEFAULT GETDATE(),
                    LastChangedAt       DATETIME       NULL,
                    LastSyncLogId       BIGINT         NULL
                )
                """,
                "IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name='IX_FA_TechSpec_Style' AND object_id=OBJECT_ID('dbo.FA_TechSpec')) "
                        + "CREATE INDEX IX_FA_TechSpec_Style ON dbo.FA_TechSpec (ArticleNumber, WorkingNumber)",
                "IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name='IX_FA_TechSpec_OrderDate' AND object_id=OBJECT_ID('dbo.FA_TechSpec')) "
                        + "CREATE INDEX IX_FA_TechSpec_OrderDate ON dbo.FA_TechSpec (OrderDate)",
                "IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name='IX_FA_TechSpec_Recipe' AND object_id=OBJECT_ID('dbo.FA_TechSpec')) "
                        + "CREATE INDEX IX_FA_TechSpec_Recipe ON dbo.FA_TechSpec (RecipeId)",
                """
                IF OBJECT_ID('dbo.FA_TechSpecHistory','U') IS NULL
                CREATE TABLE dbo.FA_TechSpecHistory (
                    Id          BIGINT IDENTITY(1,1) NOT NULL CONSTRAINT PK_FA_TechSpecHistory PRIMARY KEY,
                    PoNumber    NVARCHAR(35)  NOT NULL,
                    ContentHash CHAR(64)      NULL,
                    RawJson     NVARCHAR(MAX) NULL,
                    ReplacedAt  DATETIME      NOT NULL CONSTRAINT DF_FA_TechSpecHistory_At DEFAULT GETDATE(),
                    SyncLogId   BIGINT        NULL
                )
                """,
                "IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name='IX_FA_TechSpecHistory_Po' AND object_id=OBJECT_ID('dbo.FA_TechSpecHistory')) "
                        + "CREATE INDEX IX_FA_TechSpecHistory_Po ON dbo.FA_TechSpecHistory (PoNumber, ReplacedAt)",
                """
                IF OBJECT_ID('dbo.FA_SyncLog','U') IS NULL
                CREATE TABLE dbo.FA_SyncLog (
                    Id            BIGINT IDENTITY(1,1) NOT NULL CONSTRAINT PK_FA_SyncLog PRIMARY KEY,
                    TriggerType   NVARCHAR(20)   NOT NULL,
                    TriggeredBy   NVARCHAR(50)   NULL,
                    StartedAt     DATETIME       NOT NULL CONSTRAINT DF_FA_SyncLog_Start DEFAULT GETDATE(),
                    FinishedAt    DATETIME       NULL,
                    WindowStart   NVARCHAR(40)   NULL,
                    WindowEnd     NVARCHAR(40)   NULL,
                    Status        NVARCHAR(20)   NOT NULL,
                    Fetched       INT            NOT NULL CONSTRAINT DF_FA_SyncLog_F DEFAULT 0,
                    Inserted      INT            NOT NULL CONSTRAINT DF_FA_SyncLog_I DEFAULT 0,
                    Updated       INT            NOT NULL CONSTRAINT DF_FA_SyncLog_U DEFAULT 0,
                    Unchanged     INT            NOT NULL CONSTRAINT DF_FA_SyncLog_N DEFAULT 0,
                    Failed        INT            NOT NULL CONSTRAINT DF_FA_SyncLog_X DEFAULT 0,
                    Message       NVARCHAR(2000) NULL,
                    SourceBaseUrl NVARCHAR(300)  NULL,
                    RequestTrace  NVARCHAR(MAX)  NULL,
                    ResponseTrace NVARCHAR(MAX)  NULL
                )
                """,
                "IF COL_LENGTH('dbo.FA_SyncLog', 'RequestTrace') IS NULL ALTER TABLE dbo.FA_SyncLog ADD RequestTrace NVARCHAR(MAX) NULL",
                "IF COL_LENGTH('dbo.FA_SyncLog', 'ResponseTrace') IS NULL ALTER TABLE dbo.FA_SyncLog ADD ResponseTrace NVARCHAR(MAX) NULL",
                """
                IF OBJECT_ID('dbo.FA_SyncConfig','U') IS NULL
                CREATE TABLE dbo.FA_SyncConfig (
                    Id              INT           NOT NULL CONSTRAINT PK_FA_SyncConfig PRIMARY KEY,
                    Enabled         BIT           NOT NULL,
                    ScheduleTimes   NVARCHAR(100) NOT NULL,
                    IntervalMinutes INT           NOT NULL CONSTRAINT DF_FA_SyncConfig_Interval DEFAULT 60,
                    WindowHours     INT           NOT NULL,
                    PageSize        INT           NOT NULL,
                    UpdatedBy       NVARCHAR(50)  NULL,
                    UpdatedAt       DATETIME      NULL
                )
                """,
                "IF COL_LENGTH('dbo.FA_SyncConfig', 'IntervalMinutes') IS NULL ALTER TABLE dbo.FA_SyncConfig ADD IntervalMinutes INT NOT NULL CONSTRAINT DF_FA_SyncConfig_Interval DEFAULT 60");
        for (String sql : ddl) {
            jdbc.execute(sql);
        }
        jdbc.update("IF NOT EXISTS (SELECT 1 FROM dbo.FA_SyncConfig WHERE Id = 1) "
                + "INSERT INTO dbo.FA_SyncConfig (Id, Enabled, ScheduleTimes, WindowHours, PageSize, UpdatedBy, UpdatedAt) "
                + "VALUES (1, 1, ?, ?, ?, 'system', GETDATE()) "
                + "ELSE UPDATE dbo.FA_SyncConfig SET PageSize = 100 WHERE Id = 1 AND PageSize > 100",
                defaultTimes, defaultWindowHours, Math.min(100, defaultPageSize));
        // Lần chạy dở dang do restart service
        jdbc.update("UPDATE dbo.FA_SyncLog SET Status = 'FAILED', FinishedAt = GETDATE(), "
                + "Message = ISNULL(Message + ' | ', '') + N'Bị ngắt do service khởi động lại' WHERE Status = 'RUNNING'");
    }

    private void registerAppAndPages() {
        jdbc.update("IF NOT EXISTS (SELECT 1 FROM dbo.Apps WHERE AppCode = ?) "
                + "INSERT INTO dbo.Apps (AppCode, AppName, IsActive) VALUES (?, ?, 1) "
                + "ELSE UPDATE dbo.Apps SET AppName = ? WHERE AppCode = ? AND AppName <> ?",
                APP_CODE, APP_CODE, "TechPack", "TechPack", APP_CODE, "TechPack");
        Object[][] pages = {
                { "fa_styles", "Style khách hàng", 10 },
                { "fa_specs", "PO / Tech Spec", 20 },
                { "fa_sync", "Đồng bộ dữ liệu", 30 },
                { "fa_admin", "Quản trị", 90 },
        };
        for (Object[] p : pages) {
            jdbc.update("IF NOT EXISTS (SELECT 1 FROM dbo.Pages WHERE PageCode = ?) "
                    + "INSERT INTO dbo.Pages (PageCode, PageName, AppCode, SortOrder, IsActive) VALUES (?, ?, ?, ?, 1)",
                    p[0], p[0], p[1], APP_CODE, p[2]);
        }
    }
}
