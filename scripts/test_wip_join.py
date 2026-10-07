import pyodbc
conn_str = 'DRIVER={ODBC Driver 17 for SQL Server};SERVER=172.18.99.41;DATABASE=DtradeProduction;UID=user_prog1;PWD=tHBJ@eJd94mZ;Encrypt=no;TrustServerCertificate=yes;'
conn = pyodbc.connect(conn_str)
cursor = conn.cursor()

q2 = "''"
q4 = "''''"
sql = f'''
SELECT * FROM OPENQUERY([192.168.70.115], '
    SELECT TOP 10 
        o.REFERENCEID AS nomorDokKegiatan, 
        d.INVENTBATCHID AS poBatch, 
        t.ITEMID, 
        pj.ECCPURCHDECLARENO AS customsDocNo, 
        pj.ECCCUSTOMTYPE AS customsDocType, 
        pj.PACKINGSLIPID 
    FROM AXDB.dbo.INVENTTRANS t 
    INNER JOIN AXDB.dbo.INVENTTRANSORIGIN o ON t.INVENTTRANSORIGIN = o.RECID AND t.DATAAREAID = o.DATAAREAID 
    LEFT JOIN AXDB.dbo.INVENTDIM d ON t.INVENTDIMID = d.INVENTDIMID AND t.DATAAREAID = d.DATAAREAID 
    LEFT JOIN (
        SELECT PURCHID, DATAAREAID, 
               MAX(NULLIF(ECCPURCHDECLARENO, {q4})) AS ECCPURCHDECLARENO, 
               MAX(NULLIF(ECCCUSTOMTYPE, {q4})) AS ECCCUSTOMTYPE, 
               MAX(NULLIF(PACKINGSLIPID, {q4})) AS PACKINGSLIPID 
        FROM AXDB.dbo.VENDPACKINGSLIPJOUR 
        WHERE DATAAREAID = {q2}tsi{q2} 
        GROUP BY PURCHID, DATAAREAID 
    ) pj ON (d.INVENTBATCHID = pj.PURCHID OR o.REFERENCEID = pj.PURCHID) AND t.DATAAREAID = pj.DATAAREAID 
    WHERE t.DATAAREAID = {q2}tsi{q2} 
      AND o.REFERENCECATEGORY = 8 
      AND t.STATUSISSUE IN (1, 2) 
    ORDER BY t.MODIFIEDDATETIME DESC
')
'''
cursor.execute(sql)
for r in cursor.fetchall():
    print(r)
