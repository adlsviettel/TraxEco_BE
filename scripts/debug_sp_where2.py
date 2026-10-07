import pyodbc

conn_str = 'DRIVER={ODBC Driver 17 for SQL Server};SERVER=172.18.99.41;DATABASE=DtradeProduction;UID=user_prog1;PWD=tHBJ@eJd94mZ;Encrypt=no;TrustServerCertificate=yes;'
conn = pyodbc.connect(conn_str)
cursor = conn.cursor()

cursor.execute("SELECT OBJECT_DEFINITION(OBJECT_ID('dbo.SP_INSW_GetErpData'))")
sp_code = cursor.fetchone()[0]

lines = sp_code.split('\n')
for j in range(375, min(len(lines), 415)):
    # safe print without unicode error
    safe_line = lines[j].encode('ascii', 'replace').decode('ascii')
    print(f"{j+1}: {safe_line}")
