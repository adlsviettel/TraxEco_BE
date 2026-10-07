import pyodbc
conn_str = 'DRIVER={ODBC Driver 17 for SQL Server};SERVER=172.18.99.41;DATABASE=DtradeProduction;UID=user_prog1;PWD=tHBJ@eJd94mZ;Encrypt=no;TrustServerCertificate=yes;'
conn = pyodbc.connect(conn_str)
cursor = conn.cursor()

with open('d:/TSI/TestClaudeCode/TraxEco_BE/scripts/live_SP.sql', 'r', encoding='utf-8') as f:
    sql = f.read()

# Replace in live_SP:
# 1. Add oq.customsDocNo, oq.customsDocType, oq.packingSlipId, to outer SELECTs
old_outer = '''            oq.batchNumber, 
            CASE '''
new_outer = '''            oq.batchNumber, 
            oq.customsDocNo, 
            oq.customsDocType, 
            oq.packingSlipId, 
            CASE '''
sql = sql.replace(old_outer, new_outer)

# 2. In WIP inner query, add customs fields to SELECT
old_wip_sel = '''                ISNULL(d.INVENTBATCHID, '''''''')                   AS batchNumber, '''
new_wip_sel = '''                ISNULL(d.INVENTBATCHID, '''''''')                   AS batchNumber, 
                ISNULL(pj.ECCPURCHDECLARENO, '''''''')               AS customsDocNo, 
                ISNULL(pj.ECCCUSTOMTYPE, '''''''')                   AS customsDocType, 
                ISNULL(pj.PACKINGSLIPID, '''''''')                   AS packingSlipId, '''
sql = sql.replace(old_wip_sel, new_wip_sel)

# 3. In Machinery inner query, add customs fields to SELECT
old_mach_sel = '''                ISNULL(p.PURCHID, '''''''')                         AS batchNumber, '''
new_mach_sel = '''                ISNULL(p.PURCHID, '''''''')                         AS batchNumber, 
                ISNULL(pj.ECCPURCHDECLARENO, '''''''')               AS customsDocNo, 
                ISNULL(pj.ECCCUSTOMTYPE, '''''''')                   AS customsDocType, 
                ISNULL(pj.PACKINGSLIPID, '''''''')                   AS packingSlipId, '''
sql = sql.replace(old_mach_sel, new_mach_sel)

# 4. In Section 3 inner query, add customs fields to SELECT
# Note: old_wip_sel and section 3 have identical ISNULL(d.INVENTBATCHID, '''''''') AS batchNumber, so replace did both!

# 5. Add pj join to WIP
old_wip_join = '''            LEFT JOIN AXDB.dbo.INVENTDIM d WITH (NOLOCK)           
                ON t.INVENTDIMID = d.INVENTDIMID AND t.DATAAREAID = d.DATAAREAID '''
new_wip_join = '''            LEFT JOIN AXDB.dbo.INVENTDIM d WITH (NOLOCK)           
                ON t.INVENTDIMID = d.INVENTDIMID AND t.DATAAREAID = d.DATAAREAID 
            LEFT JOIN (
                SELECT PURCHID, DATAAREAID, 
                       MAX(NULLIF(ECCPURCHDECLARENO, '''''''')) AS ECCPURCHDECLARENO, 
                       MAX(NULLIF(ECCCUSTOMTYPE, '''''''')) AS ECCCUSTOMTYPE, 
                       MAX(NULLIF(PACKINGSLIPID, '''''''')) AS PACKINGSLIPID 
                FROM AXDB.dbo.VENDPACKINGSLIPJOUR WITH (NOLOCK) 
                WHERE DATAAREAID = ''''tsi'''' 
                GROUP BY PURCHID, DATAAREAID 
            ) pj ON (d.INVENTBATCHID = pj.PURCHID OR o.REFERENCEID = pj.PURCHID) AND t.DATAAREAID = pj.DATAAREAID '''
sql = sql.replace(old_wip_join, new_wip_join)

# 6. Add pj join to Machinery
old_mach_join = '''            LEFT JOIN (
                SELECT ITEMID, DATAAREAID, MAX(PURCHID) AS PURCHID, MAX(MODIFIEDDATETIME) AS MODIFIEDDATETIME, MAX(LINEAMOUNT) AS LINEAMOUNT, MAX(VENDACCOUNT) AS VENDACCOUNT
                FROM AXDB.dbo.PURCHLINE WITH (NOLOCK)
                WHERE DATAAREAID = ''''tsi''''
                GROUP BY ITEMID, DATAAREAID
            ) p ON p.ITEMID = i.ITEMID AND p.DATAAREAID = i.DATAAREAID '''
new_mach_join = '''            LEFT JOIN (
                SELECT ITEMID, DATAAREAID, MAX(PURCHID) AS PURCHID, MAX(MODIFIEDDATETIME) AS MODIFIEDDATETIME, MAX(LINEAMOUNT) AS LINEAMOUNT, MAX(VENDACCOUNT) AS VENDACCOUNT
                FROM AXDB.dbo.PURCHLINE WITH (NOLOCK)
                WHERE DATAAREAID = ''''tsi''''
                GROUP BY ITEMID, DATAAREAID
            ) p ON p.ITEMID = i.ITEMID AND p.DATAAREAID = i.DATAAREAID 
            LEFT JOIN (
                SELECT PURCHID, DATAAREAID, 
                       MAX(NULLIF(ECCPURCHDECLARENO, '''''''')) AS ECCPURCHDECLARENO, 
                       MAX(NULLIF(ECCCUSTOMTYPE, '''''''')) AS ECCCUSTOMTYPE, 
                       MAX(NULLIF(PACKINGSLIPID, '''''''')) AS PACKINGSLIPID 
                FROM AXDB.dbo.VENDPACKINGSLIPJOUR WITH (NOLOCK) 
                WHERE DATAAREAID = ''''tsi'''' 
                GROUP BY PURCHID, DATAAREAID 
            ) pj ON p.PURCHID = pj.PURCHID AND i.DATAAREAID = pj.DATAAREAID '''
sql = sql.replace(old_mach_join, new_mach_join)

# 7. Add pj join to Section 3 (INVENTDIM join was already replaced by step 5 for both WIP and Section 3 because they use identical string!)

# Replace CREATE with ALTER
if sql.strip().startswith('CREATE PROCEDURE'):
    sql = 'ALTER PROCEDURE' + sql.strip()[len('CREATE PROCEDURE'):]

with open('d:/TSI/TestClaudeCode/TraxEco_BE/scripts/updated_SP_with_customs.sql', 'w', encoding='utf-8') as f:
    f.write(sql)
print('Generated updated_SP_with_customs.sql, length:', len(sql))

# Execute the ALTER PROCEDURE
cursor.execute(sql)
conn.commit()
print('Successfully executed ALTER PROCEDURE dbo.SP_INSW_GetErpData!')
