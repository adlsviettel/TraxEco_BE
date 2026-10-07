import pyodbc
conn_str = 'DRIVER={ODBC Driver 17 for SQL Server};SERVER=172.18.99.41;DATABASE=DtradeProduction;UID=user_prog1;PWD=tHBJ@eJd94mZ;Encrypt=no;TrustServerCertificate=yes;'
conn = pyodbc.connect(conn_str)
cursor = conn.cursor()

categoryFilter = "AND (i.ITEMID LIKE ''ZFA%'')"
fromStr = '2026-10-02 22:00:00'
toStr = '2026-10-03 22:00:00'
linkedServer = '[192.168.70.115]'

sql = f'''
SELECT 
    oq.nomorDokKegiatan, 
    oq.thoiGianThucTe, 
    oq.ngayBaoCaoCutoff5AM, 
    oq.loaiGiaoDichAX, 
    oq.batchNumber, 
    dbo.fn_IT_GetItemCodeWithSuffix(oq.rawItemId, oq.configId, 'I') AS kdBarang, 
    oq.namaBarang, 
    oq.uraianBarang, 
    oq.hsCode, 
    oq.jumlah, 
    oq.kdSatuan, 
    oq.nilai, 
    oq.kho 
FROM OPENQUERY({linkedServer}, '
    SELECT 
        o.REFERENCEID                                       AS nomorDokKegiatan, 
        CONVERT(VARCHAR(19), DATEADD(hour, 7, t.MODIFIEDDATETIME), 120) AS thoiGianThucTe, 
        CONVERT(VARCHAR(10), DATEADD(hour, 2, t.MODIFIEDDATETIME), 120) AS ngayBaoCaoCutoff5AM, 
        CASE o.REFERENCECATEGORY 
            WHEN 0 THEN ''Sales Issue (Sales Order)'' 
            WHEN 2 THEN ''Production Receipt (Finished Goods)'' 
            WHEN 3 THEN ''Purchase Receipt (Purchase Order)'' 
            WHEN 4 THEN ''Inventory Adjustment (Movement)'' 
            WHEN 6 THEN ''Scrap / Count (Loss & Profit)'' 
            WHEN 7 THEN ''Transfer Order (Transit)'' 
            WHEN 8 THEN ''Production Material Issue (WIP)'' 
            ELSE CAST(o.REFERENCECATEGORY AS VARCHAR(10)) 
        END                                                 AS loaiGiaoDichAX, 
        ISNULL(d.INVENTBATCHID, '''''')                     AS batchNumber, 
        t.ITEMID                                            AS rawItemId, 
        d.CONFIGID                                          AS configId, 
        COALESCE(NULLIF(i.NAMEALIAS, ''''''), NULLIF(tr.NAME, ''''''), t.ITEMID) AS namaBarang, 
        COALESCE(NULLIF(tr.NAME, ''''''), NULLIF(tr.DESCRIPTION, ''''''), NULLIF(i.NAMEALIAS, ''''''), t.ITEMID) AS uraianBarang, 
        i.ECCITEMCUSTOMCODE                                 AS hsCode, 
        ABS(t.QTY)                                          AS jumlah, 
        COALESCE(NULLIF(m.UNITID, ''''''), NULLIF(i.ECCITEMCUSTOMUNITID, ''''''), ''PCS'') AS kdSatuan, 
        ISNULL(t.COSTAMOUNTPOSTED, t.COSTAMOUNTPHYSICAL)    AS nilai, 
        d.INVENTLOCATIONID                                  AS kho 
    FROM AXDB.dbo.INVENTTRANS t WITH (NOLOCK) 
    INNER JOIN AXDB.dbo.INVENTTRANSORIGIN o WITH (NOLOCK) ON t.INVENTTRANSORIGIN = o.RECID AND t.DATAAREAID = o.DATAAREAID 
    LEFT JOIN AXDB.dbo.PRODTABLE pt WITH (NOLOCK)         ON pt.PRODID = o.REFERENCEID AND pt.DATAAREAID = o.DATAAREAID 
    LEFT JOIN AXDB.dbo.INVENTTABLE i WITH (NOLOCK)         ON t.ITEMID = i.ITEMID AND t.DATAAREAID = i.DATAAREAID 
    LEFT JOIN AXDB.dbo.ECORESPRODUCTTRANSLATION tr WITH (NOLOCK) ON tr.PRODUCT = i.PRODUCT AND tr.LANGUAGEID = ''en-US'' 
    LEFT JOIN AXDB.dbo.INVENTTABLEMODULE m WITH (NOLOCK)   ON m.ITEMID = i.ITEMID AND m.DATAAREAID = i.DATAAREAID AND m.MODULETYPE = 0 
    LEFT JOIN AXDB.dbo.INVENTDIM d WITH (NOLOCK)           ON t.INVENTDIMID = d.INVENTDIMID AND t.DATAAREAID = d.DATAAREAID 
    WHERE t.DATAAREAID = ''tsi'' 
      AND t.MODIFIEDDATETIME >= ''{fromStr}'' 
      AND t.MODIFIEDDATETIME <  ''{toStr}'' 
      {categoryFilter} 
    ORDER BY t.MODIFIEDDATETIME DESC 
') oq
'''

try:
    cursor.execute(sql)
    rows = cursor.fetchall()
    print('OpenQuery returned:', len(rows))
except Exception as e:
    print('OpenQuery error:', e)
