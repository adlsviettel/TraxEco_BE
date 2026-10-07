import pyodbc
conn_str = 'DRIVER={ODBC Driver 17 for SQL Server};SERVER=172.18.99.41;DATABASE=DtradeProduction;UID=user_prog1;PWD=tHBJ@eJd94mZ;Encrypt=no;TrustServerCertificate=yes;'
conn = pyodbc.connect(conn_str)
cursor = conn.cursor()

sql = '''
SELECT * FROM OPENQUERY([192.168.70.115], '
    SELECT TOP 10 PURCHID, ORDERACCOUNT, PURCHSTATUS, CREATEDDATETIME 
    FROM AXDB.dbo.PURCHTABLE 
    WHERE DATAAREAID = \'\'tsi\'\' 
      AND PURCHID LIKE \'\'%00087%\'\'
')
'''
cursor.execute(sql)
for r in cursor.fetchall():
    print(r)
