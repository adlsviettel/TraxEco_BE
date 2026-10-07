import pyodbc
conn_str = 'DRIVER={ODBC Driver 17 for SQL Server};SERVER=172.18.99.41;DATABASE=DtradeProduction;UID=user_prog1;PWD=tHBJ@eJd94mZ;Encrypt=no;TrustServerCertificate=yes;'
conn = pyodbc.connect(conn_str)
cursor = conn.cursor()
cursor.execute("SELECT OBJECT_DEFINITION(OBJECT_ID('dbo.SP_INSW_GetErpData'))")
row = cursor.fetchone()
if row and row[0]:
    with open('d:/TSI/TestClaudeCode/TraxEco_BE/scripts/live_SP.sql', 'w', encoding='utf-8') as f:
        f.write(row[0])
    print('Exported live_SP.sql successfully, length:', len(row[0]))
