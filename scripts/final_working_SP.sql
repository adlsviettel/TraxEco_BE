ALTER PROCEDURE dbo.SP_INSW_GetErpData
    @Category VARCHAR(50) = 'wip',
    @TargetDate VARCHAR(10) = NULL,
    @ToDate VARCHAR(10) = NULL,
    @PoNumbers NVARCHAR(MAX) = NULL,
    @ItemCodes NVARCHAR(MAX) = NULL
AS
BEGIN
    SET NOCOUNT ON;
    SET QUOTED_IDENTIFIER ON;

    DECLARE @LinkedServer VARCHAR(100) = '[192.168.70.115]';
    IF EXISTS (SELECT 1 FROM sys.servers WHERE name = '192.168.70.115_tsiiplan')
        SET @LinkedServer = '[192.168.70.115_tsiiplan]';
    ELSE IF EXISTS (SELECT 1 FROM sys.servers WHERE name = '192.168.70.115')
        SET @LinkedServer = '[192.168.70.115]';

    -- 1. Parse and normalize PO numbers list
    DECLARE @CleanPo NVARCHAR(MAX) = REPLACE(REPLACE(REPLACE(REPLACE(ISNULL(@PoNumbers, ''), CHAR(13), ','), CHAR(10), ','), CHAR(9), ','), ';', ',');
    DECLARE @InPoList NVARCHAR(MAX) = '';
    IF LEN(LTRIM(RTRIM(@CleanPo))) > 0
    BEGIN
        SELECT @InPoList = @InPoList + '''''' + LTRIM(RTRIM(T.c.value('.', 'VARCHAR(100)'))) + ''''','
        FROM (
            SELECT CAST('<x>' + REPLACE(@CleanPo, ',', '</x><x>') + '</x>' AS XML) AS xCol
        ) A
        CROSS APPLY xCol.nodes('/x') T(c)
        WHERE LTRIM(RTRIM(T.c.value('.', 'VARCHAR(100)'))) <> '';

        IF LEN(@InPoList) > 0
            SET @InPoList = LEFT(@InPoList, LEN(@InPoList) - 1);
    END;

    -- 2. Parse and normalize Item codes list (strip -I/-L suffixes)
    DECLARE @CleanItem NVARCHAR(MAX) = REPLACE(REPLACE(REPLACE(REPLACE(ISNULL(@ItemCodes, ''), CHAR(13), ','), CHAR(10), ','), CHAR(9), ','), ';', ',');
    DECLARE @InItemList NVARCHAR(MAX) = '';
    IF LEN(LTRIM(RTRIM(@CleanItem))) > 0
    BEGIN
        SELECT @InItemList = @InItemList + '''''' + val + ''''','
        FROM (
            SELECT DISTINCT 
                   CASE 
                       WHEN LTRIM(RTRIM(T.c.value('.', 'VARCHAR(100)'))) LIKE '%-I' THEN LEFT(LTRIM(RTRIM(T.c.value('.', 'VARCHAR(100)'))), LEN(LTRIM(RTRIM(T.c.value('.', 'VARCHAR(100)')))) - 2)
                       WHEN LTRIM(RTRIM(T.c.value('.', 'VARCHAR(100)'))) LIKE '%-L' THEN LEFT(LTRIM(RTRIM(T.c.value('.', 'VARCHAR(100)'))), LEN(LTRIM(RTRIM(T.c.value('.', 'VARCHAR(100)')))) - 2)
                       ELSE LTRIM(RTRIM(T.c.value('.', 'VARCHAR(100)')))
                   END AS val
            FROM (
                SELECT CAST('<x>' + REPLACE(@CleanItem, ',', '</x><x>') + '</x>' AS XML) AS xCol
            ) A
            CROSS APPLY xCol.nodes('/x') T(c)
            WHERE LTRIM(RTRIM(T.c.value('.', 'VARCHAR(100)'))) <> ''
        ) B;

        IF LEN(@InItemList) > 0
            SET @InItemList = LEFT(@InItemList, LEN(@InItemList) - 1);
    END;

    DECLARE @HasSpecificFilter BIT = 0;
    IF LEN(@InPoList) > 0 OR LEN(@InItemList) > 0
        SET @HasSpecificFilter = 1;

    -- 3. Build Date Filter
    DECLARE @DateFilter NVARCHAR(500) = '';
    DECLARE @ReportDate VARCHAR(10) = @TargetDate;

    IF @HasSpecificFilter = 0
    BEGIN
        IF @TargetDate IS NULL OR LTRIM(RTRIM(@TargetDate)) = ''
            SET @TargetDate = CONVERT(VARCHAR(10), GETDATE(), 120);

        IF @ToDate IS NULL OR LTRIM(RTRIM(@ToDate)) = ''
            SET @ToDate = @TargetDate;

        SET @ReportDate = @TargetDate;
        DECLARE @FromUtc VARCHAR(25) = CONVERT(VARCHAR(10), DATEADD(day, -1, CAST(@TargetDate AS DATE)), 120) + ' 22:00:00';
        DECLARE @ToUtc VARCHAR(25) = @ToDate + ' 22:00:00';

        SET @DateFilter = ' AND t.MODIFIEDDATETIME >= ''''' + @FromUtc + ''''' AND t.MODIFIEDDATETIME < ''''' + @ToUtc + ''''' ';
    END
    ELSE
    BEGIN
        IF @TargetDate IS NOT NULL AND LTRIM(RTRIM(@TargetDate)) <> '' AND @ToDate IS NOT NULL AND LTRIM(RTRIM(@ToDate)) <> ''
        BEGIN
            DECLARE @FromUtc2 VARCHAR(25) = CONVERT(VARCHAR(10), DATEADD(day, -1, CAST(@TargetDate AS DATE)), 120) + ' 22:00:00';
            DECLARE @ToUtc2 VARCHAR(25) = @ToDate + ' 22:00:00';
            SET @DateFilter = ' AND t.MODIFIEDDATETIME >= ''''' + @FromUtc2 + ''''' AND t.MODIFIEDDATETIME < ''''' + @ToUtc2 + ''''' ';
        END
        ELSE
        BEGIN
            SET @ReportDate = CONVERT(VARCHAR(10), GETDATE(), 120);
        END
    END

    -- 4. Build Specific Criteria Filters (Using LIKE for partial or full match)
    DECLARE @PoFilter NVARCHAR(MAX) = '';
    IF LEN(LTRIM(RTRIM(@CleanPo))) > 0
    BEGIN
        DECLARE @PoConditions NVARCHAR(MAX) = '';
        SELECT @PoConditions = @PoConditions + 'd.INVENTBATCHID LIKE ''''%' + token + '%'''' OR o.REFERENCEID LIKE ''''%' + token + '%'''' OR '
        FROM (
            SELECT DISTINCT LTRIM(RTRIM(T.c.value('.', 'VARCHAR(100)'))) AS token
            FROM (
                SELECT CAST('<x>' + REPLACE(@CleanPo, ',', '</x><x>') + '</x>' AS XML) AS xCol
            ) A
            CROSS APPLY xCol.nodes('/x') T(c)
            WHERE LTRIM(RTRIM(T.c.value('.', 'VARCHAR(100)'))) <> ''
        ) B;

        IF LEN(@PoConditions) > 3
            SET @PoFilter = ' AND (' + LEFT(@PoConditions, LEN(@PoConditions) - 3) + ') ';
    END;

    DECLARE @ItemFilter NVARCHAR(MAX) = '';
    IF LEN(LTRIM(RTRIM(@CleanItem))) > 0
    BEGIN
        DECLARE @ItemConditions NVARCHAR(MAX) = '';
        SELECT @ItemConditions = @ItemConditions + 't.ITEMID LIKE ''''%' + val + '%'''' OR '
        FROM (
            SELECT DISTINCT 
                   CASE 
                       WHEN LTRIM(RTRIM(T.c.value('.', 'VARCHAR(100)'))) LIKE '%-I' THEN LEFT(LTRIM(RTRIM(T.c.value('.', 'VARCHAR(100)'))), LEN(LTRIM(RTRIM(T.c.value('.', 'VARCHAR(100)')))) - 2)
                       WHEN LTRIM(RTRIM(T.c.value('.', 'VARCHAR(100)'))) LIKE '%-L' THEN LEFT(LTRIM(RTRIM(T.c.value('.', 'VARCHAR(100)'))), LEN(LTRIM(RTRIM(T.c.value('.', 'VARCHAR(100)')))) - 2)
                       ELSE LTRIM(RTRIM(T.c.value('.', 'VARCHAR(100)')))
                   END AS val
            FROM (
                SELECT CAST('<x>' + REPLACE(@CleanItem, ',', '</x><x>') + '</x>' AS XML) AS xCol
            ) A
            CROSS APPLY xCol.nodes('/x') T(c)
            WHERE LTRIM(RTRIM(T.c.value('.', 'VARCHAR(100)'))) <> ''
        ) B;

        IF LEN(@ItemConditions) > 3
            SET @ItemFilter = ' AND (' + LEFT(@ItemConditions, LEN(@ItemConditions) - 3) + ') ';
    END;

    DECLARE @TopClause NVARCHAR(50) = '';
    IF @HasSpecificFilter = 1 AND (@DateFilter IS NULL OR @DateFilter = '')
        SET @TopClause = ' TOP 1000 ';

    DECLARE @Sql NVARCHAR(MAX);

    -- â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•
    -- 1. WIP (Work In Process)
    -- â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•
    IF LOWER(@Category) = 'wip'
    BEGIN
        SET @Sql = CAST(N'' AS NVARCHAR(MAX)) + N'
        SELECT 
            oq.nomorDokKegiatan, 
            oq.thoiGianThucTe, 
            oq.ngayBaoCaoCutoff5AM, 
            oq.loaiGiaoDichAX, 
            oq.batchNumber, 
            oq.customsDocNo, 
            oq.customsDocType, 
            oq.packingSlipId, 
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
            SELECT ' + @TopClause + '
                o.REFERENCEID                                       AS nomorDokKegiatan, 
                CONVERT(VARCHAR(19), DATEADD(hour, 7, t.MODIFIEDDATETIME), 120) AS thoiGianThucTe, 
                CONVERT(VARCHAR(10), DATEADD(hour, 2, t.MODIFIEDDATETIME), 120) AS ngayBaoCaoCutoff5AM, 
                ''''Xuáº¥t NVL Sáº£n xuáº¥t (ProdLine / WIP)''''           AS loaiGiaoDichAX, 
                ISNULL(d.INVENTBATCHID, '''''''')                   AS batchNumber, 
                ISNULL(pj.ECCPURCHDECLARENO, '''''''')               AS customsDocNo, 
                ISNULL(pj.ECCCUSTOMTYPE, '''''''')                   AS customsDocType, 
                ISNULL(pj.PACKINGSLIPID, '''''''')                   AS packingSlipId, 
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
            LEFT JOIN (
                SELECT PURCHID, DATAAREAID, 
                       MAX(NULLIF(ECCPURCHDECLARENO, '''''''')) AS ECCPURCHDECLARENO, 
                       MAX(NULLIF(ECCCUSTOMTYPE, '''''''')) AS ECCCUSTOMTYPE, 
                       MAX(NULLIF(PACKINGSLIPID, '''''''')) AS PACKINGSLIPID 
                FROM AXDB.dbo.VENDPACKINGSLIPJOUR WITH (NOLOCK) 
                WHERE DATAAREAID = ''''tsi'''' 
                GROUP BY PURCHID, DATAAREAID 
            ) pj ON d.INVENTBATCHID = pj.PURCHID AND t.DATAAREAID = pj.DATAAREAID 
            WHERE t.DATAAREAID = ''''tsi'''' 
              AND o.REFERENCECATEGORY = 8 
              AND t.STATUSISSUE IN (1, 2) 
              AND pt.PRODSTATUS = 4 
              AND t.QTY <> 0 
              ' + @DateFilter + '
              ' + @PoFilter + '
              ' + @ItemFilter + '
            ORDER BY t.MODIFIEDDATETIME DESC 
        '') oq
        LEFT JOIN dbo.IT_VendorMapping vm WITH (NOLOCK) 
            ON oq.configId COLLATE SQL_Latin1_General_CP1_CI_AS = vm.VendorAccount';
    END

    -- â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•
    -- 2. MACHINERY & EQUIPMENT
    -- â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•
    ELSE IF LOWER(@Category) = 'machinery'
    BEGIN
        DECLARE @MachineryPoFilter NVARCHAR(MAX) = '';
        IF LEN(@InPoList) > 0
            SET @MachineryPoFilter = ' AND (p.PURCHID IN (' + @InPoList + ') OR i.ITEMID IN (' + @InPoList + ')) ';

        DECLARE @MachineryItemFilter NVARCHAR(MAX) = '';
        IF LEN(@InItemList) > 0
            SET @MachineryItemFilter = ' AND i.ITEMID IN (' + @InItemList + ') ';

        SET @Sql = CAST(N'' AS NVARCHAR(MAX)) + N'
        SELECT 
            oq.nomorDokKegiatan, 
            oq.thoiGianThucTe, 
            oq.ngayBaoCaoCutoff5AM, 
            oq.loaiGiaoDichAX, 
            oq.batchNumber, 
            oq.customsDocNo, 
            oq.customsDocType, 
            oq.packingSlipId, 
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
            SELECT ' + @TopClause + '
                ISNULL(NULLIF(p.PURCHID, ''''''''), i.ITEMID)       AS nomorDokKegiatan, 
                CONVERT(VARCHAR(19), DATEADD(hour, 7, ISNULL(p.MODIFIEDDATETIME, i.MODIFIEDDATETIME)), 120) AS thoiGianThucTe, 
                ''''' + @ReportDate + '''''                         AS ngayBaoCaoCutoff5AM, 
                ''''TÃ i sáº£n mÃ¡y mÃ³c (Machinery & Equipment)''''     AS loaiGiaoDichAX, 
                ISNULL(p.PURCHID, '''''''')                         AS batchNumber, 
                ISNULL(pj.ECCPURCHDECLARENO, '''''''')               AS customsDocNo, 
                ISNULL(pj.ECCCUSTOMTYPE, '''''''')                   AS customsDocType, 
                ISNULL(pj.PACKINGSLIPID, '''''''')                   AS packingSlipId, 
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
            LEFT JOIN (
                SELECT PURCHID, DATAAREAID, 
                       MAX(NULLIF(ECCPURCHDECLARENO, '''''''')) AS ECCPURCHDECLARENO, 
                       MAX(NULLIF(ECCCUSTOMTYPE, '''''''')) AS ECCCUSTOMTYPE, 
                       MAX(NULLIF(PACKINGSLIPID, '''''''')) AS PACKINGSLIPID 
                FROM AXDB.dbo.VENDPACKINGSLIPJOUR WITH (NOLOCK) 
                WHERE DATAAREAID = ''''tsi'''' 
                GROUP BY PURCHID, DATAAREAID 
            ) pj ON p.PURCHID = pj.PURCHID AND i.DATAAREAID = pj.DATAAREAID
            WHERE i.DATAAREAID = ''''tsi'''' 
              AND (g.ITEMGROUPID = ''''ZFA'''' OR i.ITEMID LIKE ''''ZFA-MEC%'''') 
              ' + @MachineryPoFilter + '
              ' + @MachineryItemFilter + '
            ORDER BY i.ITEMID 
        '') oq
        LEFT JOIN dbo.IT_VendorMapping vm WITH (NOLOCK) 
            ON oq.vendAccount COLLATE SQL_Latin1_General_CP1_CI_AS = vm.VendorAccount';
    END

    -- â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•
    -- 3. CÃC DANH Má»¤C KHÃC (Finished, Scrap, Auxiliary, Adjustment)
    -- â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•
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

        SET @Sql = CAST(N'' AS NVARCHAR(MAX)) + N'
        SELECT 
            oq.nomorDokKegiatan, 
            oq.thoiGianThucTe, 
            oq.ngayBaoCaoCutoff5AM, 
            oq.loaiGiaoDichAX, 
            oq.batchNumber, 
            oq.customsDocNo, 
            oq.customsDocType, 
            oq.packingSlipId, 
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
            SELECT ' + @TopClause + '
                o.REFERENCEID                                       AS nomorDokKegiatan, 
                CONVERT(VARCHAR(19), DATEADD(hour, 7, t.MODIFIEDDATETIME), 120) AS thoiGianThucTe, 
                CONVERT(VARCHAR(10), DATEADD(hour, 2, t.MODIFIEDDATETIME), 120) AS ngayBaoCaoCutoff5AM, 
                CASE o.REFERENCECATEGORY 
                    WHEN 0 THEN ''''Xuáº¥t hÃ ng bÃ¡n (Sales)'''' 
                    WHEN 2 THEN ''''Nháº­p kho ThÃ nh pháº©m (Production)'''' 
                    WHEN 3 THEN ''''Nháº­p mua hÃ ng (Purchase)'''' 
                    WHEN 4 THEN ''''Äiá»u chá»‰nh kho (Movement)'''' 
                    WHEN 6 THEN ''''BÃ¡o pháº¿ & Kiá»ƒm kÃª (Scrap / LossProfit)'''' 
                    WHEN 7 THEN ''''Chuyá»ƒn kho (InventTransfer)'''' 
                    WHEN 8 THEN ''''Xuáº¥t NVL Sáº£n xuáº¥t (ProdLine / WIP)'''' 
                    ELSE CAST(o.REFERENCECATEGORY AS VARCHAR(10)) 
                END                                                 AS loaiGiaoDichAX, 
                ISNULL(d.INVENTBATCHID, '''''''')                   AS batchNumber, 
                ISNULL(pj.ECCPURCHDECLARENO, '''''''')               AS customsDocNo, 
                ISNULL(pj.ECCCUSTOMTYPE, '''''''')                   AS customsDocType, 
                ISNULL(pj.PACKINGSLIPID, '''''''')                   AS packingSlipId, 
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
            LEFT JOIN (
                SELECT PURCHID, DATAAREAID, 
                       MAX(NULLIF(ECCPURCHDECLARENO, '''''''')) AS ECCPURCHDECLARENO, 
                       MAX(NULLIF(ECCCUSTOMTYPE, '''''''')) AS ECCCUSTOMTYPE, 
                       MAX(NULLIF(PACKINGSLIPID, '''''''')) AS PACKINGSLIPID 
                FROM AXDB.dbo.VENDPACKINGSLIPJOUR WITH (NOLOCK) 
                WHERE DATAAREAID = ''''tsi'''' 
                GROUP BY PURCHID, DATAAREAID 
            ) pj ON o.REFERENCEID = pj.PURCHID AND t.DATAAREAID = pj.DATAAREAID 
            WHERE t.DATAAREAID = ''''tsi'''' 
              AND t.QTY <> 0 
              ' + @DateFilter + '
              ' + @PoFilter + '
              ' + @ItemFilter + '
              ' + @CatFilter + '
            ORDER BY t.MODIFIEDDATETIME DESC 
        '') oq
        LEFT JOIN dbo.IT_VendorMapping vm WITH (NOLOCK) 
            ON oq.configId COLLATE SQL_Latin1_General_CP1_CI_AS = vm.VendorAccount';
    END

    EXEC sp_executesql @Sql;
END;