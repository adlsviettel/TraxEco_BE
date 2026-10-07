import pyodbc

conn_str = 'DRIVER={ODBC Driver 17 for SQL Server};SERVER=172.18.99.41;DATABASE=DtradeProduction;UID=user_prog1;PWD=tHBJ@eJd94mZ;Encrypt=no;TrustServerCertificate=yes;'
conn = pyodbc.connect(conn_str)
cursor = conn.cursor()

cursor.execute("SELECT OBJECT_DEFINITION(OBJECT_ID('dbo.SP_INSW_GetErpData'))")
sp = cursor.fetchone()[0]

debug_sp = sp.replace("EXEC sp_executesql @Sql;", "SELECT @Sql AS debugSql; RETURN;")
if debug_sp.strip().startswith("CREATE PROCEDURE"):
    debug_sp = "ALTER PROCEDURE" + debug_sp.strip()[len("CREATE PROCEDURE"):]

cursor.execute(debug_sp)
conn.commit()

cursor.execute("{call dbo.SP_INSW_GetErpData(?, ?, ?, ?, ?)}", ('auxiliary', None, None, '00224', None))
generated_sql = cursor.fetchone()[0]

with open('d:/TSI/TestClaudeCode/TraxEco_BE/scripts/generated_sql.sql', 'w', encoding='utf-8') as f:
    f.write(generated_sql)

print('Generated SQL length:', len(generated_sql))
print('Written to d:/TSI/TestClaudeCode/TraxEco_BE/scripts/generated_sql.sql')
