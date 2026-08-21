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
    
    openQuery = """
    SELECT TOP 10
        st.CUSTOMERREF AS [Customer reference],
        MAX(ISNULL(vj.ECCPURCHDECLARENO, '')) AS [Declaration number],
        id_rm.INVENTSERIALID AS [Serial number],
        id_rm.INVENTBATCHID AS [Batch number],
        (SELECT TOP 1 vj2.ECCPURCHDECLARENO 
         FROM AXDB.dbo.VENDPACKINGSLIPJOUR vj2
         JOIN AXDB.dbo.VENDPACKINGSLIPTRANS vt2 ON vt2.PACKINGSLIPID = vj2.PACKINGSLIPID AND vt2.ORIGPURCHID = vj2.PURCHID AND vt2.DATAAREAID = vj2.DATAAREAID
         JOIN AXDB.dbo.INVENTDIM id2 ON id2.INVENTDIMID = vt2.INVENTDIMID AND id2.DATAAREAID = vt2.DATAAREAID
         WHERE (id2.INVENTSERIALID = id_rm.INVENTSERIALID OR id2.INVENTBATCHID = id_rm.INVENTBATCHID)
           AND vj2.ECCPURCHDECLARENO IS NOT NULL AND vj2.ECCPURCHDECLARENO <> ''
        ) AS [Fallback Declaration number ERP]
    FROM AXDB.dbo.SALESTABLE st
    JOIN AXDB.dbo.SALESLINE sl ON st.SALESID = sl.SALESID AND st.DATAAREAID = sl.DATAAREAID
    LEFT JOIN AXDB.dbo.INVENTDIM id_fg ON sl.INVENTDIMID = id_fg.INVENTDIMID AND sl.DATAAREAID = id_fg.DATAAREAID
    JOIN AXDB.dbo.PRODTABLE pt ON pt.INVENTREFTRANSID = sl.INVENTTRANSID AND pt.DATAAREAID = sl.DATAAREAID
    JOIN AXDB.dbo.PRODBOM pb ON pt.PRODID = pb.PRODID AND pt.DATAAREAID = pb.DATAAREAID
    JOIN AXDB.dbo.INVENTTABLE it_rm ON pb.ITEMID = it_rm.ITEMID AND pb.DATAAREAID = it_rm.DATAAREAID
    JOIN AXDB.dbo.INVENTTRANSORIGIN ito ON ito.INVENTTRANSID = pb.INVENTTRANSID AND ito.DATAAREAID = pb.DATAAREAID
    JOIN AXDB.dbo.INVENTTRANS inv ON inv.INVENTTRANSORIGIN = ito.RECID AND inv.DATAAREAID = ito.DATAAREAID
    LEFT JOIN AXDB.dbo.INVENTDIM id_rm ON inv.INVENTDIMID = id_rm.INVENTDIMID AND inv.DATAAREAID = id_rm.DATAAREAID
    LEFT JOIN AXDB.dbo.VENDPACKINGSLIPTRANS vt ON vt.ORIGPURCHID = id_rm.INVENTBATCHID AND vt.ITEMID = pb.ITEMID AND vt.DATAAREAID = st.DATAAREAID AND EXISTS (SELECT 1 FROM AXDB.dbo.INVENTDIM id_vt WHERE id_vt.INVENTDIMID = vt.INVENTDIMID AND id_vt.DATAAREAID = vt.DATAAREAID AND id_vt.INVENTCOLORID = id_rm.INVENTCOLORID AND id_vt.CONFIGID = id_rm.CONFIGID AND id_vt.INVENTSIZEID = id_rm.INVENTSIZEID AND id_vt.INVENTSTYLEID = id_rm.INVENTSTYLEID)
    LEFT JOIN AXDB.dbo.VENDPACKINGSLIPJOUR vj ON vj.PACKINGSLIPID = vt.PACKINGSLIPID AND vj.PURCHID = vt.ORIGPURCHID AND vj.DATAAREAID = vt.DATAAREAID
    WHERE st.DATAAREAID = 'a1a'
    GROUP BY st.CUSTOMERREF, id_rm.INVENTSERIALID, id_rm.INVENTBATCHID
    """
    
    sql = f"SELECT * FROM OPENQUERY([192.168.70.115], '{openQuery.replace(chr(39), chr(39)+chr(39))}')"
    
    cursor.execute(sql)
    print("Column Names:", [column[0] for column in cursor.description])
    for row in cursor.fetchall():
        print(row)
        
    print("Done")
except Exception as e:
    print(f"Error: {e}")
