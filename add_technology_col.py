import pyodbc

try:
    conn = pyodbc.connect(
        'DRIVER={SQL Server};SERVER=192.168.1.245;DATABASE=DtradeProduction;UID=user_prog1;PWD=tHBJ@eJd94mZ', 
        autocommit=True
    )
    cursor = conn.cursor()

    # Check if technology column exists in rdml_item_fabric
    cursor.execute("""
        IF NOT EXISTS (
            SELECT * FROM sys.columns 
            WHERE object_id = OBJECT_ID(N'[dbo].[rdml_item_fabric]') AND name = 'technology'
        )
        BEGIN
            ALTER TABLE [dbo].[rdml_item_fabric] ADD [technology] NVARCHAR(255) NULL;
            PRINT 'Column technology added successfully!';
        END
        ELSE
        BEGIN
            PRINT 'Column technology already exists!';
        END
    """)
    print("DB migration completed successfully!")

except Exception as e:
    print("Database error:", e)
