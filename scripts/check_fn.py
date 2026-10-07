import pyodbc
conn_str = 'DRIVER={ODBC Driver 17 for SQL Server};SERVER=172.18.99.41;DATABASE=DtradeProduction;UID=user_prog1;PWD=tHBJ@eJd94mZ;Encrypt=no;TrustServerCertificate=yes;'
conn = pyodbc.connect(conn_str)
cursor = conn.cursor()
cursor.execute("SELECT OBJECT_ID('dbo.fn_IT_GetItemCodeWithSuffix')")
print('fn_IT_GetItemCodeWithSuffix:', cursor.fetchone()[0])
