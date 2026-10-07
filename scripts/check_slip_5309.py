import pyodbc
conn_str = 'DRIVER={ODBC Driver 17 for SQL Server};SERVER=172.18.99.41;DATABASE=DtradeProduction;UID=user_prog1;PWD=tHBJ@eJd94mZ;Encrypt=no;TrustServerCertificate=yes;'
conn = pyodbc.connect(conn_str)
cursor = conn.cursor()

sql = '''
SELECT * FROM OPENQUERY([192.168.70.115], '
    SELECT 
        PURCHID, 
        PACKINGSLIPID, 
        DELIVERYDATE, 
        ECCPURCHDECLARENO, 
        ECCCUSTOMTYPE, 
        INVOICEACCOUNT 
    FROM AXDB.dbo.VENDPACKINGSLIPJOUR 
    WHERE DATAAREAID = \'\'tsi\'\' 
      AND PACKINGSLIPID = \'\'5309D212133\'\'
')
'''
cursor.execute(sql)
rows = cursor.fetchall()
for r in rows:
    print(r)
