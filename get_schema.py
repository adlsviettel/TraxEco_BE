import pyodbc

server = '192.168.1.245'
database = 'DtradeProduction'
username = 'user_prog1'
password = 'tHBJ@eJd94mZ'
driver = '{ODBC Driver 17 for SQL Server}'

try:
    conn_str = f'DRIVER={driver};SERVER={server};DATABASE={database};UID={username};PWD={password}'
    conn = pyodbc.connect(conn_str)
    cursor = conn.cursor()
    
    cursor.execute("SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME = 'TCC_Requests'")
    for row in cursor.fetchall():
        print(row[0])
except Exception as e:
    print(f"Error: {e}")
