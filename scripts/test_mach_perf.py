import pyodbc, time
conn_str = 'DRIVER={ODBC Driver 17 for SQL Server};SERVER=172.18.99.41;DATABASE=DtradeProduction;UID=user_prog1;PWD=tHBJ@eJd94mZ;Encrypt=no;TrustServerCertificate=yes;'
conn = pyodbc.connect(conn_str)
cursor = conn.cursor()

q2 = "''"
q4 = "''''"
sql = f'''
SELECT * FROM OPENQUERY([192.168.70.115], '
    SELECT TOP 50 
        ISNULL(NULLIF(p.PURCHID, {q4}), i.ITEMID) AS nomorDokKegiatan, 
        ISNULL(p.PURCHID, {q4}) AS poNumber, 
        i.ITEMID, 
        ISNULL(pj.ECCPURCHDECLARENO, {q4}) AS customsDocNo, 
        ISNULL(pj.ECCCUSTOMTYPE, {q4}) AS customsDocType, 
        ISNULL(pj.PACKINGSLIPID, {q4}) AS packingSlipId 
    FROM AXDB.dbo.INVENTTABLE i WITH (NOLOCK) 
    LEFT JOIN AXDB.dbo.PURCHTABLE p WITH (NOLOCK) ON i.ITEMID = p.ITEMID AND i.DATAAREAID = p.DATAAREAID 
    LEFT JOIN (
        SELECT PURCHID, DATAAREAID, 
               MAX(NULLIF(ECCPURCHDECLARENO, {q4})) AS ECCPURCHDECLARENO, 
               MAX(NULLIF(ECCCUSTOMTYPE, {q4})) AS ECCCUSTOMTYPE, 
               MAX(NULLIF(PACKINGSLIPID, {q4})) AS PACKINGSLIPID 
        FROM AXDB.dbo.VENDPACKINGSLIPJOUR 
        WHERE DATAAREAID = {q2}tsi{q2} 
        GROUP BY PURCHID, DATAAREAID 
    ) pj ON p.PURCHID = pj.PURCHID AND p.DATAAREAID = pj.DATAAREAID 
    WHERE i.DATAAREAID = {q2}tsi{q2} 
      AND (i.ITEMID LIKE {q2}ZFA%{q2}) 
    ORDER BY i.ITEMID 
')
'''
t0 = time.time()
cursor.execute(sql)
rows = cursor.fetchall()
t1 = time.time()
print(f'Machinery: fetched {len(rows)} rows in {t1 - t0:.2f}s')
with_customs = [r for r in rows if r[3]]
print(f'Rows with customsDocNo: {len(with_customs)} / {len(rows)}')
for r in with_customs[:5]:
    print(' ', r)
