import pyodbc
conn_str = 'DRIVER={ODBC Driver 17 for SQL Server};SERVER=172.18.99.41;DATABASE=DtradeProduction;UID=user_prog1;PWD=tHBJ@eJd94mZ;Encrypt=no;TrustServerCertificate=yes;'
conn = pyodbc.connect(conn_str)
cursor = conn.cursor()

# Check what SQL is generated inside SP
sql_debug = '''
DECLARE @Sql NVARCHAR(MAX);
-- Let's extract the dynamic SQL assignment for auxiliary
'''
# Or let's inspect final_SP.sql around FROM AXDB.dbo.INVENTTRANS
with open('d:/TSI/TestClaudeCode/TraxEco_BE/scripts/final_SP.sql', 'r', encoding='utf-8') as f:
    text = f.read()

# Let's check all occurrences of pj
idx = 0
while True:
    idx = text.find('pj', idx)
    if idx == -1: break
    start = max(0, idx - 100)
    end = min(len(text), idx + 200)
    print(f'=== pj at {idx} ===')
    print(text[start:end])
    idx += 2
