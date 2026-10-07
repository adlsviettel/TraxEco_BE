SELECT * FROM OPENQUERY([192.168.70.115_tsiiplan], '
    SELECT  TOP 1000 
        o.REFERENCEID                                       AS nomorDokKegiatan, 
        CONVERT(VARCHAR(19), DATEADD(hour, 7, t.MODIFIEDDATETIME), 120) AS thoiGianThucTe, 
        CONVERT(VARCHAR(10), DATEADD(hour, 2, t.MODIFIEDDATETIME), 120) AS ngayBaoCaoCutoff5AM, 
        'Nh?p mua hng (Purchase)'                        AS loaiGiaoDichAX, 
        ISNULL(d.INVENTBATCHID, '''')                   AS batchNumber, 
        ISNULL(pj.ECCPURCHDECLARENO, '''')               AS customsDocNo, 
        ISNULL(pj.ECCCUSTOMTYPE, '''')                   AS customsDocType, 
        ISNULL(pj.PACKINGSLIPID, '''')                   AS packingSlipId, 
        t.ITEMID                                            AS rawItemId, 
        d.CONFIGID                                          AS configId, 
        t.ITEMID                                            AS uraianBarang, 
        ISNULL(i.ECCITEMCUSTOMCODE, '''')                 AS hsCode, 
        ABS(t.QTY)                                          AS jumlah, 
        ''PCS''                                         AS kdSatuan, 
        ISNULL(ISNULL(t.COSTAMOUNTPOSTED, t.COSTAMOUNTPHYSICAL), 0) AS nilai, 
        ISNULL(d.INVENTLOCATIONID, ''WH-DEFAULT'')        AS kho 
    FROM AXDB.dbo.INVENTTRANS t WITH (NOLOCK) 
    INNER JOIN AXDB.dbo.INVENTTRANSORIGIN o WITH (NOLOCK) ON t.INVENTTRANSORIGIN = o.RECID AND t.DATAAREAID = o.DATAAREAID 
    LEFT JOIN AXDB.dbo.INVENTTABLE i WITH (NOLOCK)         ON t.ITEMID = i.ITEMID AND t.DATAAREAID = i.DATAAREAID 
    LEFT JOIN AXDB.dbo.ECORESPRODUCTTRANSLATION tr WITH (NOLOCK) ON tr.PRODUCT = i.PRODUCT AND tr.LANGUAGEID = ''en-US'' 
    LEFT JOIN AXDB.dbo.INVENTTABLEMODULE m WITH (NOLOCK)   ON m.ITEMID = i.ITEMID AND m.DATAAREAID = i.DATAAREAID AND m.MODULETYPE = 0 
    LEFT JOIN AXDB.dbo.INVENTDIM d WITH (NOLOCK)           ON t.INVENTDIMID = d.INVENTDIMID AND t.DATAAREAID = d.DATAAREAID
    LEFT JOIN (
        SELECT PURCHID, DATAAREAID, 
               MAX(NULLIF(ECCPURCHDECLARENO, '''')) AS ECCPURCHDECLARENO, 
               MAX(NULLIF(ECCCUSTOMTYPE, '''')) AS ECCCUSTOMTYPE, 
               MAX(NULLIF(PACKINGSLIPID, '''')) AS PACKINGSLIPID 
        FROM AXDB.dbo.VENDPACKINGSLIPJOUR WITH (NOLOCK) 
        WHERE DATAAREAID = ''tsi'' 
        GROUP BY PURCHID, DATAAREAID 
    ) pj ON (d.INVENTBATCHID = pj.PURCHID OR o.REFERENCEID = pj.PURCHID) AND t.DATAAREAID = pj.DATAAREAID 
    WHERE t.DATAAREAID = ''tsi'' 
      AND t.QTY <> 0 
      
       AND (d.INVENTBATCHID LIKE ''%00224%'' OR o.REFERENCEID LIKE ''%00224%'') 
      
      AND o.REFERENCECATEGORY = 3 AND t.STATUSRECEIPT IN (1, 2)
    ORDER BY t.MODIFIEDDATETIME DESC')