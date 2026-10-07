import pyodbc

conn_str = 'DRIVER={ODBC Driver 17 for SQL Server};SERVER=172.18.99.41;DATABASE=DtradeProduction;UID=user_prog1;PWD=tHBJ@eJd94mZ;Encrypt=no;TrustServerCertificate=yes;'
conn = pyodbc.connect(conn_str)
cursor = conn.cursor()

with open('d:/TSI/TestClaudeCode/TraxEco_BE/scripts/live_SP.sql', 'r', encoding='utf-8') as f:
    sql = f.read()

# 1. Outer SELECT
target_outer = "oq.batchNumber,"
replacement_outer = """oq.batchNumber, 
            oq.customsDocNo, 
            oq.customsDocType, 
            oq.packingSlipId,"""
sql = sql.replace(target_outer, replacement_outer)

# 2. Inner SELECT for d.INVENTBATCHID (WIP and Section 3)
target_d_batch = "ISNULL(d.INVENTBATCHID, '''''''')                   AS batchNumber,"
replacement_d_batch = """ISNULL(d.INVENTBATCHID, '''''''')                   AS batchNumber, 
                ISNULL(pj.ECCPURCHDECLARENO, '''''''')               AS customsDocNo, 
                ISNULL(pj.ECCCUSTOMTYPE, '''''''')                   AS customsDocType, 
                ISNULL(pj.PACKINGSLIPID, '''''''')                   AS packingSlipId,"""
sql = sql.replace(target_d_batch, replacement_d_batch)

# 3. Inner SELECT for p.PURCHID (Machinery)
target_p_batch = "ISNULL(p.PURCHID, '''''''')                         AS batchNumber,"
replacement_p_batch = """ISNULL(p.PURCHID, '''''''')                         AS batchNumber, 
                ISNULL(pj.ECCPURCHDECLARENO, '''''''')               AS customsDocNo, 
                ISNULL(pj.ECCCUSTOMTYPE, '''''''')                   AS customsDocType, 
                ISNULL(pj.PACKINGSLIPID, '''''''')                   AS packingSlipId,"""
sql = sql.replace(target_p_batch, replacement_p_batch)

# Subquery for pj
pj_subquery = """            LEFT JOIN (
                SELECT PURCHID, DATAAREAID, 
                       MAX(NULLIF(ECCPURCHDECLARENO, '''''''')) AS ECCPURCHDECLARENO, 
                       MAX(NULLIF(ECCCUSTOMTYPE, '''''''')) AS ECCCUSTOMTYPE, 
                       MAX(NULLIF(PACKINGSLIPID, '''''''')) AS PACKINGSLIPID 
                FROM AXDB.dbo.VENDPACKINGSLIPJOUR WITH (NOLOCK) 
                WHERE DATAAREAID = ''''tsi'''' 
                GROUP BY PURCHID, DATAAREAID 
            ) pj ON (d.INVENTBATCHID = pj.PURCHID OR o.REFERENCEID = pj.PURCHID) AND t.DATAAREAID = pj.DATAAREAID"""

# 4. Join pj for Section 1 (WIP - 2 lines)
target_dim_join1 = """            LEFT JOIN AXDB.dbo.INVENTDIM d WITH (NOLOCK)           
                ON t.INVENTDIMID = d.INVENTDIMID AND t.DATAAREAID = d.DATAAREAID"""
replacement_dim_join1 = target_dim_join1 + "\n" + pj_subquery
sql = sql.replace(target_dim_join1, replacement_dim_join1)

# 5. Join pj for Section 3 (Auxiliary/Finished/Scrap/Adjustment - 1 line)
target_dim_join3 = """            LEFT JOIN AXDB.dbo.INVENTDIM d WITH (NOLOCK)           ON t.INVENTDIMID = d.INVENTDIMID AND t.DATAAREAID = d.DATAAREAID"""
replacement_dim_join3 = target_dim_join3 + "\n" + pj_subquery
sql = sql.replace(target_dim_join3, replacement_dim_join3)

# 6. Join pj for Machinery
target_mach_join = """            LEFT JOIN (
                SELECT ITEMID, DATAAREAID, MAX(PURCHID) AS PURCHID, MAX(MODIFIEDDATETIME) AS MODIFIEDDATETIME, MAX(LINEAMOUNT) AS LINEAMOUNT, MAX(VENDACCOUNT) AS VENDACCOUNT
                FROM AXDB.dbo.PURCHLINE WITH (NOLOCK)
                WHERE DATAAREAID = ''''tsi''''
                GROUP BY ITEMID, DATAAREAID
            ) p ON p.ITEMID = i.ITEMID AND p.DATAAREAID = i.DATAAREAID"""

pj_mach_sub = """            LEFT JOIN (
                SELECT PURCHID, DATAAREAID, 
                       MAX(NULLIF(ECCPURCHDECLARENO, '''''''')) AS ECCPURCHDECLARENO, 
                       MAX(NULLIF(ECCCUSTOMTYPE, '''''''')) AS ECCCUSTOMTYPE, 
                       MAX(NULLIF(PACKINGSLIPID, '''''''')) AS PACKINGSLIPID 
                FROM AXDB.dbo.VENDPACKINGSLIPJOUR WITH (NOLOCK) 
                WHERE DATAAREAID = ''''tsi'''' 
                GROUP BY PURCHID, DATAAREAID 
            ) pj ON p.PURCHID = pj.PURCHID AND i.DATAAREAID = pj.DATAAREAID"""
replacement_mach_join = target_mach_join + "\n" + pj_mach_sub
sql = sql.replace(target_mach_join, replacement_mach_join)

if sql.strip().startswith('CREATE PROCEDURE'):
    sql = 'ALTER PROCEDURE' + sql.strip()[len('CREATE PROCEDURE'):]

with open('d:/TSI/TestClaudeCode/TraxEco_BE/scripts/final_SP.sql', 'w', encoding='utf-8') as f:
    f.write(sql)

cursor.execute(sql)
conn.commit()
print('Successfully altered dbo.SP_INSW_GetErpData with all 3 sections joined!')
