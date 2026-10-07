USE DtradeProduction;
GO

IF OBJECT_ID('dbo.SP_INSW_GetErpData', 'P') IS NOT NULL
    DROP PROCEDURE dbo.SP_INSW_GetErpData;
GO

CREATE PROCEDURE dbo.SP_INSW_GetErpData
    @Category VARCHAR(50) = 'wip',
    @TargetDate VARCHAR(10) = NULL,
    @ToDate VARCHAR(10) = NULL
AS
BEGIN
    SET NOCOUNT ON;

    IF @TargetDate IS NULL OR LTRIM(RTRIM(@TargetDate)) = ''
        SET @TargetDate = CONVERT(VARCHAR(10), GETDATE(), 120);

    IF @ToDate IS NULL OR LTRIM(RTRIM(@ToDate)) = ''
        SET @ToDate = @TargetDate;

    DECLARE @FromUtc VARCHAR(25) = CONVERT(VARCHAR(10), DATEADD(day, -1, CAST(@TargetDate AS DATE)), 120) + ' 22:00:00';
    DECLARE @ToUtc VARCHAR(25) = @ToDate + ' 22:00:00';

    DECLARE @LinkedServer VARCHAR(100) = '[192.168.70.115]';
    IF EXISTS (SELECT 1 FROM sys.servers WHERE name = '192.168.70.115_tsiiplan')
        SET @LinkedServer = '[192.168.70.115_tsiiplan]';
    ELSE IF EXISTS (SELECT 1 FROM sys.servers WHERE name = '192.168.70.115')
        SET @LinkedServer = '[192.168.70.115]';

    DECLARE @Sql NVARCHAR(MAX);

    -- 1. WIP (Work In Process)
    IF LOWER(@Category) = 'wip'
    BEGIN
        SET @Sql = N'
        SELECT 
            oq.nomorDokKegiatan, 
            oq.thoiGianThucTe, 
            oq.ngayBaoCaoCutoff5AM, 
            oq.loaiGiaoDichAX, 
            oq.batchNumber, 
            CASE 
                WHEN oq.rawItemId LIKE ''%-I'' OR oq.rawItemId LIKE ''%-L'' THEN oq.rawItemId
                WHEN vm.IdentifyType = ''I'' THEN oq.rawItemId + ''-I''
                WHEN vm.IdentifyType = ''L'' THEN oq.rawItemId + ''-L''
                WHEN oq.configId LIKE ''VO%'' OR oq.configId LIKE ''AP%'' THEN oq.rawItemId + ''-I''
                WHEN oq.configId LIKE ''VL%'' OR oq.configId LIKE ''PL%'' THEN oq.rawItemId + ''-L''
                ELSE oq.rawItemId + ''-I''
            END AS kdBarang, 
            oq.uraianBarang, 
            oq.hsCode, 
            oq.jumlah, 
            oq.kdSatuan, 
            oq.nilai, 
            oq.kho 
        FROM OPENQUERY(' + @LinkedServer + ', ''
            SELECT 
                o.REFERENCEID                                       AS nomorDokKegiatan, 
                CONVERT(VARCHAR(19), DATEADD(hour, 7, t.MODIFIEDDATETIME), 120) AS thoiGianThucTe, 
                ''''' + @TargetDate + '''''                         AS ngayBaoCaoCutoff5AM, 
                ''''Xuất NVL Sản xuất (ProdLine / WIP)''''           AS loaiGiaoDichAX, 
                ISNULL(d.INVENTBATCHID, '''''''')                   AS batchNumber, 
                t.ITEMID                                            AS rawItemId, 
                d.CONFIGID                                          AS configId, 
                COALESCE(NULLIF(tr.NAME, ''''''''), NULLIF(tr.DESCRIPTION, ''''''''), NULLIF(i.NAMEALIAS, ''''''''), t.ITEMID) AS uraianBarang, 
                ISNULL(i.ECCITEMCUSTOMCODE, '''''''')                 AS hsCode, 
                ABS(t.QTY)                                          AS jumlah, 
                COALESCE(NULLIF(m.UNITID, ''''''''), NULLIF(i.ECCITEMCUSTOMUNITID, ''''''''), ''''PCS'''') AS kdSatuan, 
                ISNULL(ISNULL(t.COSTAMOUNTPOSTED, t.COSTAMOUNTPHYSICAL), 0) AS nilai, 
                ISNULL(d.INVENTLOCATIONID, ''''WH-DEFAULT'''')        AS kho 
            FROM AXDB.dbo.INVENTTRANS t WITH (NOLOCK) 
            INNER JOIN AXDB.dbo.INVENTTRANSORIGIN o WITH (NOLOCK) 
                ON t.INVENTTRANSORIGIN = o.RECID AND t.DATAAREAID = o.DATAAREAID 
            INNER JOIN AXDB.dbo.PRODTABLE pt WITH (NOLOCK)         
                ON pt.PRODID = o.REFERENCEID AND pt.DATAAREAID = o.DATAAREAID 
            LEFT JOIN AXDB.dbo.INVENTTABLE i WITH (NOLOCK)         
                ON t.ITEMID = i.ITEMID AND t.DATAAREAID = i.DATAAREAID 
            LEFT JOIN AXDB.dbo.ECORESPRODUCTTRANSLATION tr WITH (NOLOCK) 
                ON tr.PRODUCT = i.PRODUCT AND tr.LANGUAGEID = ''''en-US'''' 
            LEFT JOIN AXDB.dbo.INVENTTABLEMODULE m WITH (NOLOCK) 
                ON m.ITEMID = i.ITEMID AND m.DATAAREAID = i.DATAAREAID AND m.MODULETYPE = 0 
            LEFT JOIN AXDB.dbo.INVENTDIM d WITH (NOLOCK)           
                ON t.INVENTDIMID = d.INVENTDIMID AND t.DATAAREAID = d.DATAAREAID 
            WHERE t.DATAAREAID = ''''tsi'''' 
              AND o.REFERENCECATEGORY = 8 
              AND t.STATUSISSUE IN (1, 2) 
              AND pt.PRODSTATUS = 4 
              AND t.QTY <> 0 
              AND t.MODIFIEDDATETIME >= ''''' + @FromUtc + ''''' 
              AND t.MODIFIEDDATETIME <  ''''' + @ToUtc + ''''' 
            ORDER BY t.MODIFIEDDATETIME DESC 
        '') oq
        LEFT JOIN dbo.IT_VendorMapping vm WITH (NOLOCK) 
            ON oq.configId COLLATE SQL_Latin1_General_CP1_CI_AS = vm.VendorAccount';
    END

    -- 2. MACHINERY & EQUIPMENT
    ELSE IF LOWER(@Category) = 'machinery'
    BEGIN
        SET @Sql = N'
        SELECT 
            oq.nomorDokKegiatan, 
            oq.thoiGianThucTe, 
            oq.ngayBaoCaoCutoff5AM, 
            oq.loaiGiaoDichAX, 
            oq.batchNumber, 
            CASE 
                WHEN oq.rawItemId LIKE ''%-I'' OR oq.rawItemId LIKE ''%-L'' THEN oq.rawItemId
                WHEN vm.IdentifyType = ''I'' THEN oq.rawItemId + ''-I''
                WHEN vm.IdentifyType = ''L'' THEN oq.rawItemId + ''-L''
                WHEN oq.vendAccount LIKE ''VO%'' OR oq.vendAccount LIKE ''AP%'' THEN oq.rawItemId + ''-I''
                WHEN oq.vendAccount LIKE ''VL%'' OR oq.vendAccount LIKE ''PL%'' THEN oq.rawItemId + ''-L''
                ELSE oq.rawItemId + ''-I''
            END AS kdBarang, 
            oq.uraianBarang, 
            oq.hsCode, 
            oq.jumlah, 
            oq.kdSatuan, 
            oq.nilai, 
            oq.kho 
        FROM OPENQUERY(' + @LinkedServer + ', ''
            SELECT 
                ISNULL(NULLIF(p.PURCHID, ''''''''), i.ITEMID)       AS nomorDokKegiatan, 
                CONVERT(VARCHAR(19), DATEADD(hour, 7, ISNULL(p.MODIFIEDDATETIME, i.MODIFIEDDATETIME)), 120) AS thoiGianThucTe, 
                ''''' + @TargetDate + '''''                         AS ngayBaoCaoCutoff5AM, 
                ''''Tài sản máy móc (Machinery & Equipment)''''     AS loaiGiaoDichAX, 
                ISNULL(p.PURCHID, '''''''')                         AS batchNumber, 
                i.ITEMID                                            AS rawItemId, 
                p.VENDACCOUNT                                       AS vendAccount, 
                COALESCE(NULLIF(tr.NAME, ''''''''), NULLIF(tr.DESCRIPTION, ''''''''), NULLIF(i.NAMEALIAS, ''''''''), i.ITEMID) AS uraianBarang, 
                ISNULL(i.ECCITEMCUSTOMCODE, '''''''')                 AS hsCode, 
                1.0                                                 AS jumlah, 
                COALESCE(NULLIF(m.UNITID, ''''''''), ''''SET'''')     AS kdSatuan, 
                ISNULL(p.LINEAMOUNT, 0)                             AS nilai, 
                ''''MC-WH''''                                       AS kho 
            FROM AXDB.dbo.INVENTTABLE i WITH (NOLOCK) 
            INNER JOIN AXDB.dbo.INVENTITEMGROUPITEM g WITH (NOLOCK) 
                ON g.ITEMID = i.ITEMID AND g.ITEMDATAAREAID = i.DATAAREAID 
            LEFT JOIN AXDB.dbo.ECORESPRODUCTTRANSLATION tr WITH (NOLOCK) 
                ON tr.PRODUCT = i.PRODUCT AND tr.LANGUAGEID = ''''en-US'''' 
            LEFT JOIN AXDB.dbo.INVENTTABLEMODULE m WITH (NOLOCK) 
                ON m.ITEMID = i.ITEMID AND m.DATAAREAID = i.DATAAREAID AND m.MODULETYPE = 0 
            LEFT JOIN (
                SELECT ITEMID, DATAAREAID, MAX(PURCHID) AS PURCHID, MAX(MODIFIEDDATETIME) AS MODIFIEDDATETIME, MAX(LINEAMOUNT) AS LINEAMOUNT, MAX(VENDACCOUNT) AS VENDACCOUNT
                FROM AXDB.dbo.PURCHLINE WITH (NOLOCK)
                WHERE DATAAREAID = ''''tsi''''
                GROUP BY ITEMID, DATAAREAID
            ) p ON p.ITEMID = i.ITEMID AND p.DATAAREAID = i.DATAAREAID
            WHERE i.DATAAREAID = ''''tsi'''' 
              AND (g.ITEMGROUPID = ''''ZFA'''' OR i.ITEMID LIKE ''''ZFA-MEC%'''') 
            ORDER BY i.ITEMID 
        '') oq
        LEFT JOIN dbo.IT_VendorMapping vm WITH (NOLOCK) 
            ON oq.vendAccount COLLATE SQL_Latin1_General_CP1_CI_AS = vm.VendorAccount';
    END

    -- 3. CÁC DANH MỤC KHÁC (Finished, Scrap, Auxiliary, Adjustment, Raw Material)
    ELSE
    BEGIN
        DECLARE @CatFilter NVARCHAR(300) = '';
        IF LOWER(@Category) = 'finished'
            SET @CatFilter = 'AND o.REFERENCECATEGORY = 2 AND t.STATUSRECEIPT IN (1, 2)';
        ELSE IF LOWER(@Category) = 'scrap'
            SET @CatFilter = 'AND (o.REFERENCECATEGORY = 6 OR d.INVENTLOCATIONID LIKE ''''%SCRAP%'''')';
        ELSE IF LOWER(@Category) = 'adjustment'
            SET @CatFilter = 'AND o.REFERENCECATEGORY = 4';
        ELSE IF LOWER(@Category) = 'auxiliary'
            SET @CatFilter = 'AND o.REFERENCECATEGORY = 3 AND t.STATUSRECEIPT IN (1, 2)';

        SET @Sql = N'
        SELECT 
            oq.nomorDokKegiatan, 
            oq.thoiGianThucTe, 
            oq.ngayBaoCaoCutoff5AM, 
            oq.loaiGiaoDichAX, 
            oq.batchNumber, 
            CASE 
                WHEN oq.rawItemId LIKE ''%-I'' OR oq.rawItemId LIKE ''%-L'' THEN oq.rawItemId
                WHEN vm.IdentifyType = ''I'' THEN oq.rawItemId + ''-I''
                WHEN vm.IdentifyType = ''L'' THEN oq.rawItemId + ''-L''
                WHEN oq.configId LIKE ''VO%'' OR oq.configId LIKE ''AP%'' THEN oq.rawItemId + ''-I''
                WHEN oq.configId LIKE ''VL%'' OR oq.configId LIKE ''PL%'' THEN oq.rawItemId + ''-L''
                ELSE oq.rawItemId + ''-I''
            END AS kdBarang, 
            oq.uraianBarang, 
            oq.hsCode, 
            oq.jumlah, 
            oq.kdSatuan, 
            oq.nilai, 
            oq.kho 
        FROM OPENQUERY(' + @LinkedServer + ', ''
            SELECT 
                o.REFERENCEID                                       AS nomorDokKegiatan, 
                CONVERT(VARCHAR(19), DATEADD(hour, 7, t.MODIFIEDDATETIME), 120) AS thoiGianThucTe, 
                CONVERT(VARCHAR(10), DATEADD(hour, 2, t.MODIFIEDDATETIME), 120) AS ngayBaoCaoCutoff5AM, 
                CASE o.REFERENCECATEGORY 
                    WHEN 0 THEN ''''Xuất hàng bán (Sales)'''' 
                    WHEN 2 THEN ''''Nhập kho Thành phẩm (Production)'''' 
                    WHEN 3 THEN ''''Nhập mua hàng (Purchase)'''' 
                    WHEN 4 THEN ''''Điều chỉnh kho (Movement)'''' 
                    WHEN 6 THEN ''''Báo phế & Kiểm kê (Scrap / LossProfit)'''' 
                    WHEN 7 THEN ''''Chuyển kho (InventTransfer)'''' 
                    WHEN 8 THEN ''''Xuất NVL Sản xuất (ProdLine / WIP)'''' 
                    ELSE CAST(o.REFERENCECATEGORY AS VARCHAR(10)) 
                END                                                 AS loaiGiaoDichAX, 
                ISNULL(d.INVENTBATCHID, '''''''')                   AS batchNumber, 
                t.ITEMID                                            AS rawItemId, 
                d.CONFIGID                                          AS configId, 
                COALESCE(NULLIF(tr.NAME, ''''''''), NULLIF(tr.DESCRIPTION, ''''''''), NULLIF(i.NAMEALIAS, ''''''''), t.ITEMID) AS uraianBarang, 
                ISNULL(i.ECCITEMCUSTOMCODE, '''''''')                 AS hsCode, 
                ABS(t.QTY)                                          AS jumlah, 
                COALESCE(NULLIF(m.UNITID, ''''''''), NULLIF(i.ECCITEMCUSTOMUNITID, ''''''''), ''''PCS'''') AS kdSatuan, 
                ISNULL(ISNULL(t.COSTAMOUNTPOSTED, t.COSTAMOUNTPHYSICAL), 0) AS nilai, 
                ISNULL(d.INVENTLOCATIONID, ''''WH-DEFAULT'''')        AS kho 
            FROM AXDB.dbo.INVENTTRANS t WITH (NOLOCK) 
            INNER JOIN AXDB.dbo.INVENTTRANSORIGIN o WITH (NOLOCK) ON t.INVENTTRANSORIGIN = o.RECID AND t.DATAAREAID = o.DATAAREAID 
            LEFT JOIN AXDB.dbo.INVENTTABLE i WITH (NOLOCK)         ON t.ITEMID = i.ITEMID AND t.DATAAREAID = i.DATAAREAID 
            LEFT JOIN AXDB.dbo.ECORESPRODUCTTRANSLATION tr WITH (NOLOCK) ON tr.PRODUCT = i.PRODUCT AND tr.LANGUAGEID = ''''en-US'''' 
            LEFT JOIN AXDB.dbo.INVENTTABLEMODULE m WITH (NOLOCK)   ON m.ITEMID = i.ITEMID AND m.DATAAREAID = i.DATAAREAID AND m.MODULETYPE = 0 
            LEFT JOIN AXDB.dbo.INVENTDIM d WITH (NOLOCK)           ON t.INVENTDIMID = d.INVENTDIMID AND t.DATAAREAID = d.DATAAREAID 
            WHERE t.DATAAREAID = ''''tsi'''' 
              AND t.MODIFIEDDATETIME >= ''''' + @FromUtc + ''''' 
              AND t.MODIFIEDDATETIME <  ''''' + @ToUtc + ''''' 
              AND t.QTY <> 0 
              ' + @CatFilter + '
            ORDER BY t.MODIFIEDDATETIME DESC 
        '') oq
        LEFT JOIN dbo.IT_VendorMapping vm WITH (NOLOCK) 
            ON oq.configId COLLATE SQL_Latin1_General_CP1_CI_AS = vm.VendorAccount';
    END

    EXEC sp_executesql @Sql;
END;
GO
