import pyodbc

conn_str = 'DRIVER={ODBC Driver 17 for SQL Server};SERVER=192.168.14.12;DATABASE=TraxEco;UID=sa;PWD=sql@123'
try:
    conn = pyodbc.connect(conn_str)
    cursor = conn.cursor()
    cursor.execute("SELECT Email FROM dbo.Accounts WHERE Email LIKE '%tu.ci%' OR Email LIKE '%thanh%'")
    rows = cursor.fetchall()
    for row in rows:
        print(row[0])
    conn.close()
except Exception as e:
    print('Error:', e)
