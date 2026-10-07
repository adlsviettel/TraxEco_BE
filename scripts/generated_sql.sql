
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
                WHEN oq.rawItemId LIKE '%-I' OR oq.rawItemId LIKE '%-L' THEN oq.rawItemId
                WHEN vm.IdentifyType = 'I' THEN oq.rawItemId + '-I'
                WHEN vm.IdentifyType = 'L' THEN oq.rawItemId + '-L'
                WHEN oq.configId LIKE 'VO%' OR oq.configId LIKE 'AP%' THEN oq.rawItemId + '-I'
                WHEN oq.configId LIKE 'VL%' OR oq.configId LIKE 'PL%' THEN oq.rawItemId + '-L'
                ELSE oq.rawItemId + '-I'
            END AS kdBarang, 
            oq.uraianBarang, 
            oq.hsCode, 
            oq.jumlah, 
            oq.kdSatuan, 
            oq.nilai, 
            oq.kho 
        FROM OPENQUERY([192.168.70.115_tsiiplan], '
            SELECT  TOP 1000 
                o.REFERENCEID                                       AS nomorDokKegiatan, 
                CONVERT(VARCHAR(19), DATEADD(hour, 7, t.MODIFIEDDATETIME), 120) AS thoiGianThucTe, 
                CONVERT(VARCHAR(10), DATEADD(hour, 2, t.MODIFIEDDATETIME), 120) AS ngayBaoCaoCutoff5AM, 
                CASE o.REFERENCECATEGORY 
                    WHEN 0 THEN ''Xuao￥t hA?ng bA!n (Sales)'' 
                    WHEN 2 THEN ''Nhao-p kho ThA?nh phaocm (Production)'' 
                    WHEN 3 THEN ''Nhao-p mua hA?ng (Purchase)'' 
                    WHEN 4 THEN ''A?ia??u cha??nh kho (Movement)'' 
                    WHEN 6 THEN ''BA!o phao? & Kia??m kAa (Scrap / LossProfit)'' 
                    WHEN 7 THEN ''Chuya??n kho (InventTransfer)'' 
                    WHEN 8 THEN ''Xuao￥t NVL Sao￡n xuao￥t (ProdLine / WIP)'' 
                    ELSE CAST(o.REFERENCECATEGORY AS VARCHAR(10)) 
                END                                                 AS loaiGiaoDichAX, 
                ISNULL(d.INVENTBATCHID, '''')                   AS batchNumber, 
                ISNULL(pj.ECCPURCHDECLARENO, '''')               AS customsDocNo, 
                ISNULL(pj.ECCCUSTOMTYPE, '''')                   AS customsDocType, 
                ISNULL(pj.PACKINGSLIPID, '''')                   AS packingSlipId, 
                t.ITEMID                                            AS rawItemId, 
                d.CONFIGID                                          AS configId, 
                COALESCE(NULLIF(tr.NAME, ''''), NULLIF(tr.DESCRIPTION, ''''), NULLIF(i.NAMEALIAS, ''''), t.ITEMID) AS uraianBarang, 
                ISNULL(i.ECCITEMCUSTOMCODE, '''')                 AS hsCode, 
                ABS(t.QTY)                                          AS jumlah, 
                COALESCE(NULLIF(m.UNITID, ''''), NULLIF(i.ECCITEMCUSTOMUNITID, ''''), ''PCS'') AS kdSatuan, 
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
 AND (d.INVENTBATCHID LIKE ''%00224%'' OR o.REFERENCEID LIKE ''%00224%'') 
              
              AND o.REFERENCECATEGORY = 3 AND t.STATUSRECEIPT IN (1, 2)
            ORDER BY t.MODIFIEDDATETIME DESC 
        ') oq
        LEFT JOIN dbo.IT_VendorMapping vm WITH (NOLOCK) 
            ON oq.configId COLLATE SQL_Latin1_General_CP1_CI_AS = vm.VendorAccount