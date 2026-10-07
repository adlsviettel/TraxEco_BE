import pyodbc, time

conn_str = 'DRIVER={ODBC Driver 17 for SQL Server};SERVER=172.18.99.41;DATABASE=DtradeProduction;UID=user_prog1;PWD=tHBJ@eJd94mZ;Encrypt=no;TrustServerCertificate=yes;'
conn = pyodbc.connect(conn_str)
cursor = conn.cursor()

# Test Auxiliary with direct join o.REFERENCEID = pj.PURCHID (NO OR)
q2 = "''"
q4 = "''''"
sql = f'''
SELECT * FROM OPENQUERY([192.168.70.115], '
    SELECT TOP 50 
        o.REFERENCEID AS nomorDokKegiatan, 
        d.INVENTBATCHID AS poBatch, 
        t.ITEMID, 
        ISNULL(pj.ECCPURCHDECLARENO, {q4}) AS customsDocNo, 
        ISNULL(pj.ECCCUSTOMTYPE, {q4}) AS customsDocType, 
        ISNULL(pj.PACKINGSLIPID, {q4}) AS packingSlipId 
    FROM AXDB.dbo.INVENTTRANS t WITH (NOLOCK)
    INNER JOIN AXDB.dbo.INVENTTRANSORIGIN o WITH (NOLOCK) ON t.INVENTTRANSORIGIN = o.RECID AND t.DATAAREAID = o.DATAAREAID 
    LEFT JOIN AXDB.dbo.INVENTDIM d WITH (NOLOCK) ON t.INVENTDIMID = d.INVENTDIMID AND t.DATAAREAID = d.DATAAREAID 
    LEFT JOIN (
        SELECT PURCHID, DATAAREAID, 
               MAX(NULLIF(ECCPURCHDECLARENO, {q4})) AS ECCPURCHDECLARENO, 
               MAX(NULLIF(ECCCUSTOMTYPE, {q4})) AS ECCCUSTOMTYPE, 
               MAX(NULLIF(PACKINGSLIPID, {q4})) AS PACKINGSLIPID 
        FROM AXDB.dbo.VENDPACKINGSLIPJOUR WITH (NOLOCK) 
        WHERE DATAAREAID = {q2}tsi{q2} 
        GROUP BY PURCHID, DATAAREAID 
    ) pj ON o.REFERENCEID = pj.PURCHID AND t.DATAAREAID = pj.DATAAREAID 
    WHERE t.DATAAREAID = {q2}tsi{q2} 
      AND o.REFERENCECATEGORY = 3 
      AND t.STATUSRECEIPT IN (1, 2) 
    ORDER BY t.MODIFIEDDATETIME DESC
')
'''
t0 = time.time()
cursor.execute(sql)
rows = cursor.fetchall()
t1 = time.time()
print(f'Auxiliary without OR fetched {len(rows)} rows in {t1 - t0:.2f}s!')
for r in rows[:3]:
    print(' ', r)
