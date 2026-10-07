import pyodbc

conn_str = 'DRIVER={ODBC Driver 17 for SQL Server};SERVER=172.18.99.41;DATABASE=DtradeProduction;UID=user_prog1;PWD=tHBJ@eJd94mZ;Encrypt=no;TrustServerCertificate=yes;'
conn = pyodbc.connect(conn_str)
cursor = conn.cursor()

# Execute a snippet in T-SQL to print the generated @Sql
cursor.execute("""
DECLARE @Category VARCHAR(50) = 'auxiliary';
DECLARE @TargetDate VARCHAR(10) = NULL;
DECLARE @ToDate VARCHAR(10) = NULL;
DECLARE @PoNumbers NVARCHAR(MAX) = '00224';
DECLARE @ItemCodes NVARCHAR(MAX) = NULL;

-- Execute the exact logic inside SP up to PRINT
DECLARE @LinkedServer VARCHAR(100) = '[192.168.70.115]';
IF EXISTS (SELECT 1 FROM sys.servers WHERE name = '192.168.70.115_tsiiplan')
    SET @LinkedServer = '[192.168.70.115_tsiiplan]';

DECLARE @CleanPo NVARCHAR(MAX) = REPLACE(REPLACE(REPLACE(REPLACE(ISNULL(@PoNumbers, ''), CHAR(13), ','), CHAR(10), ','), CHAR(9), ','), ';', ',');
DECLARE @HasSpecificFilter BIT = 1;
DECLARE @DateFilter NVARCHAR(500) = '';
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
DECLARE @CatFilter NVARCHAR(MAX) = 'AND o.REFERENCECATEGORY = 3 AND t.STATUSRECEIPT IN (1, 2)';
DECLARE @TopClause NVARCHAR(50) = ' TOP 1000 ';

DECLARE @InnerSql NVARCHAR(MAX) = '
    SELECT ' + @TopClause + '
        o.REFERENCEID                                       AS nomorDokKegiatan, 
        CONVERT(VARCHAR(19), DATEADD(hour, 7, t.MODIFIEDDATETIME), 120) AS thoiGianThucTe, 
        CONVERT(VARCHAR(10), DATEADD(hour, 2, t.MODIFIEDDATETIME), 120) AS ngayBaoCaoCutoff5AM, 
        ''Nh?p mua hng (Purchase)''                        AS loaiGiaoDichAX, 
        ISNULL(d.INVENTBATCHID, '''''''')                   AS batchNumber, 
        ISNULL(pj.ECCPURCHDECLARENO, '''''''')               AS customsDocNo, 
        ISNULL(pj.ECCCUSTOMTYPE, '''''''')                   AS customsDocType, 
        ISNULL(pj.PACKINGSLIPID, '''''''')                   AS packingSlipId, 
        t.ITEMID                                            AS rawItemId, 
        d.CONFIGID                                          AS configId, 
        t.ITEMID                                            AS uraianBarang, 
        ISNULL(i.ECCITEMCUSTOMCODE, '''''''')                 AS hsCode, 
        ABS(t.QTY)                                          AS jumlah, 
        ''''PCS''''                                         AS kdSatuan, 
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
    ) pj ON (d.INVENTBATCHID = pj.PURCHID OR o.REFERENCEID = pj.PURCHID) AND t.DATAAREAID = pj.DATAAREAID 
    WHERE t.DATAAREAID = ''''tsi'''' 
      AND t.QTY <> 0 
      ' + @DateFilter + '
      ' + @PoFilter + '
      ' + @ItemFilter + '
      ' + @CatFilter + '
    ORDER BY t.MODIFIEDDATETIME DESC';

SELECT 'SELECT * FROM OPENQUERY(' + @LinkedServer + ', ''' + @InnerSql + ''')' AS fullSql;
""")
full_sql = cursor.fetchone()[0]
with open('d:/TSI/TestClaudeCode/TraxEco_BE/scripts/printed_sql.sql', 'w', encoding='utf-8') as f:
    f.write(full_sql)

print('Generated fullSql written to printed_sql.sql')
try:
    cursor.execute(full_sql)
    rows = cursor.fetchall()
    print('Executed successfully! Rows:', len(rows))
except Exception as e:
    print('Execution error:', e)
