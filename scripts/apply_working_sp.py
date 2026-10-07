import pyodbc

conn_str = 'DRIVER={ODBC Driver 17 for SQL Server};SERVER=172.18.99.41;DATABASE=DtradeProduction;UID=user_prog1;PWD=tHBJ@eJd94mZ;Encrypt=no;TrustServerCertificate=yes;'
conn = pyodbc.connect(conn_str)
cursor = conn.cursor()

with open('d:/TSI/TestClaudeCode/TraxEco_BE/scripts/final_clean_SP.sql', 'r', encoding='utf-8') as f:
    sql = f.read()

# Replace SET @Sql = N' with CAST(N'' AS NVARCHAR(MAX)) + N'
sql = sql.replace("SET @Sql = N'", "SET @Sql = CAST(N'' AS NVARCHAR(MAX)) + N'")

# Ensure EXEC sp_executesql @Sql; is present
if "SELECT @Sql AS debugSql; RETURN;" in sql:
    sql = sql.replace("SELECT @Sql AS debugSql; RETURN;", "EXEC sp_executesql @Sql;")

with open('d:/TSI/TestClaudeCode/TraxEco_BE/scripts/final_working_SP.sql', 'w', encoding='utf-8') as f:
    f.write(sql)

cursor.execute(sql)
conn.commit()
print('Successfully applied final_working_SP with CAST(N\'\' AS NVARCHAR(MAX))!')
