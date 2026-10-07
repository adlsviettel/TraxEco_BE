import pyodbc
conn_str = 'DRIVER={ODBC Driver 17 for SQL Server};SERVER=172.18.99.41;DATABASE=DtradeProduction;UID=user_prog1;PWD=tHBJ@eJd94mZ;Encrypt=no;TrustServerCertificate=yes;'
conn = pyodbc.connect(conn_str)
cursor = conn.cursor()
try:
    cursor.execute("{call dbo.SP_INSW_GetErpData(?, ?, ?, ?, ?)}", ('machinery', '2026-10-03', '2026-10-03', None, None))
    rows = cursor.fetchall()
    print('SP returned rows:', len(rows))
except Exception as e:
    print('SP error:', e)
