import pyodbc, time
conn_str = 'DRIVER={ODBC Driver 17 for SQL Server};SERVER=172.18.99.41;DATABASE=DtradeProduction;UID=user_prog1;PWD=tHBJ@eJd94mZ;Encrypt=no;TrustServerCertificate=yes;'
conn = pyodbc.connect(conn_str)
cursor = conn.cursor()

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
    ) pj ON (o.REFERENCEID = pj.PURCHID OR d.INVENTBATCHID = pj.PURCHID) AND t.DATAAREAID = pj.DATAAREAID 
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
print(f'Auxiliary: fetched {len(rows)} rows in {t1 - t0:.2f}s')
with_customs = [r for r in rows if r[3]]
print(f'Rows with customsDocNo: {len(with_customs)} / {len(rows)}')
for r in with_customs[:5]:
    print(' ', r)
