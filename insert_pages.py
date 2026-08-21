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
    
    queries = [
        "IF NOT EXISTS (SELECT 1 FROM dbo.Pages WHERE PageCode = 'coo_dashboard') INSERT INTO dbo.Pages (PageCode, PageName, AppCode, SortOrder, IsActive) VALUES ('coo_dashboard', 'Dashboard', 'coo', 10, 1)",
        "IF NOT EXISTS (SELECT 1 FROM dbo.Pages WHERE PageCode = 'coo_import') INSERT INTO dbo.Pages (PageCode, PageName, AppCode, SortOrder, IsActive) VALUES ('coo_import', 'Data Sync', 'coo', 20, 1)",
        "IF NOT EXISTS (SELECT 1 FROM dbo.Pages WHERE PageCode = 'coo_admin') INSERT INTO dbo.Pages (PageCode, PageName, AppCode, SortOrder, IsActive) VALUES ('coo_admin', 'Admin', 'coo', 90, 1)"
    ]
    
    for q in queries:
        cursor.execute(q)
        
    conn.commit()
    print("Pages inserted successfully!")
    
except Exception as e:
    print(f"Error: {e}")
finally:
    if 'conn' in locals():
        conn.close()
