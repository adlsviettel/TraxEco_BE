import pyodbc
conn_str = 'DRIVER={ODBC Driver 17 for SQL Server};SERVER=172.18.99.41;DATABASE=DtradeProduction;UID=user_prog1;PWD=tHBJ@eJd94mZ;Encrypt=no;TrustServerCertificate=yes;'
conn = pyodbc.connect(conn_str)
cursor = conn.cursor()

# Check sample WIP records from INVENTTRANS
sql = '''
SELECT * FROM OPENQUERY([192.168.70.115], '
    SELECT TOP 10 
        o.REFERENCEID, 
        t.ITEMID, 
        d.INVENTBATCHID, 
        t.PACKINGSLIPID, 
        t.INVOICEID 
    FROM AXDB.dbo.INVENTTRANS t 
    INNER JOIN AXDB.dbo.INVENTTRANSORIGIN o ON t.INVENTTRANSORIGIN = o.RECID AND t.DATAAREAID = o.DATAAREAID 
    LEFT JOIN AXDB.dbo.INVENTDIM d ON t.INVENTDIMID = d.INVENTDIMID AND t.DATAAREAID = d.DATAAREAID 
    WHERE t.DATAAREAID = \'\'tsi\'\' 
      AND o.REFERENCECATEGORY = 8 
      AND t.STATUSISSUE IN (1, 2) 
    ORDER BY t.MODIFIEDDATETIME DESC
')
'''
cursor.execute(sql)
for r in cursor.fetchall():
    print(r)
