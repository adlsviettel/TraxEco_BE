import pyodbc
conn_str = 'DRIVER={ODBC Driver 17 for SQL Server};SERVER=172.18.99.41;DATABASE=DtradeProduction;UID=user_prog1;PWD=tHBJ@eJd94mZ;Encrypt=no;TrustServerCertificate=yes;'
conn = pyodbc.connect(conn_str)
cursor = conn.cursor()

# Test auxiliary with PO 00224
cursor.execute("{call dbo.SP_INSW_GetErpData(?, ?, ?, ?, ?)}", ('auxiliary', None, None, '00224', None))
cols = [c[0] for c in cursor.description]
print('Columns returned:', cols)
rows = cursor.fetchall()
print('Fetched rows:', len(rows))
for r in rows[:5]:
    row_dict = dict(zip(cols, r))
    print(' ', row_dict.get('nomorDokKegiatan'), '| batch:', row_dict.get('batchNumber'), '| customsDocNo:', row_dict.get('customsDocNo'), '| type:', row_dict.get('customsDocType'), '| slip:', row_dict.get('packingSlipId'))
