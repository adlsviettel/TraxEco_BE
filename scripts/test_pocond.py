import pyodbc
conn_str = 'DRIVER={ODBC Driver 17 for SQL Server};SERVER=172.18.99.41;DATABASE=DtradeProduction;UID=user_prog1;PWD=tHBJ@eJd94mZ;Encrypt=no;TrustServerCertificate=yes;'
conn = pyodbc.connect(conn_str)
cursor = conn.cursor()

cursor.execute('''
    DECLARE @CleanPo NVARCHAR(MAX) = '00224';
    DECLARE @PoConditions NVARCHAR(MAX) = '';
    SELECT @PoConditions = @PoConditions + 'd.INVENTBATCHID LIKE ''''%' + token + '%'''' OR o.REFERENCEID LIKE ''''%' + token + '%'''' OR '
    FROM (
        SELECT DISTINCT LTRIM(RTRIM(T.c.value('.', 'VARCHAR(100)'))) AS token
        FROM (
            SELECT CAST('<x>' + REPLACE(@CleanPo, ',', '</x><x>') + '</x>' AS XML) AS xCol
        ) A
        CROSS APPLY xCol.nodes('/x') T(c)
        WHERE LTRIM(RTRIM(T.c.value('.', 'VARCHAR(100)'))) <> ''
    ) B;

    IF LEN(@PoConditions) > 3
        SET @PoConditions = ' AND (' + LEFT(@PoConditions, LEN(@PoConditions) - 3) + ') ';
    SELECT @PoConditions;
''')
print('PoConditions:', cursor.fetchone()[0])
