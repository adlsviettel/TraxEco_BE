import pyodbc
conn_str = 'DRIVER={ODBC Driver 17 for SQL Server};SERVER=172.18.99.41;DATABASE=DtradeProduction;UID=user_prog1;PWD=tHBJ@eJd94mZ;Encrypt=no;TrustServerCertificate=yes;'
conn = pyodbc.connect(conn_str)
cursor = conn.cursor()

sql = '''
SELECT * FROM OPENQUERY([192.168.70.115], '
    SELECT TABLE_NAME, COLUMN_NAME 
    FROM INFORMATION_SCHEMA.COLUMNS 
    WHERE TABLE_NAME IN (\'\'PURCHTABLE\'\', \'\'VENDPACKINGSLIPJOUR\'\', \'\'INVENTTRANS\'\')
      AND (
           COLUMN_NAME LIKE \'\'%CUSTOM%\'\' 
        OR COLUMN_NAME LIKE \'\'%PACKING%\'\' 
        OR COLUMN_NAME LIKE \'\'%INVOICE%\'\' 
        OR COLUMN_NAME LIKE \'\'%DECLAR%\'\'
        OR COLUMN_NAME LIKE \'\'%BC%\'\'
        OR COLUMN_NAME LIKE \'\'%ECC%\'\'
        OR COLUMN_NAME LIKE \'\'%TSI%\'\'
      )
')
'''
cursor.execute(sql)
for r in cursor.fetchall():
    print(r[0], r[1])
