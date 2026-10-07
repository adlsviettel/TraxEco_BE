import pyodbc

conn_str = 'DRIVER={ODBC Driver 17 for SQL Server};SERVER=172.18.99.41;DATABASE=DtradeProduction;UID=user_prog1;PWD=tHBJ@eJd94mZ;Encrypt=no;TrustServerCertificate=yes;'
conn = pyodbc.connect(conn_str)
cursor = conn.cursor()

cursor.execute("SELECT OBJECT_DEFINITION(OBJECT_ID('dbo.SP_INSW_GetErpData'))")
sp_code = cursor.fetchone()[0]

# Let's find lines around Section 3 WHERE clause
lines = sp_code.split('\n')
for i, line in enumerate(lines):
    if 'WHERE t.DATAAREAID' in line or 'CatFilter' in line:
        start = max(0, i - 10)
        end = min(len(lines), i + 15)
        print(f"=== Around line {i+1} ===")
        for j in range(start, end):
            print(f"{j+1}: {lines[j]}")
        break
