import pyodbc

try:
    conn = pyodbc.connect(
        'DRIVER={SQL Server};SERVER=192.168.1.245;DATABASE=DtradeProduction;UID=user_prog1;PWD=tHBJ@eJd94mZ', 
        autocommit=True
    )
    cursor = conn.cursor()

    # Check if garment_test column exists in rdml_item_product
    cursor.execute("""
        IF NOT EXISTS (
            SELECT * FROM sys.columns 
            WHERE object_id = OBJECT_ID(N'[dbo].[rdml_item_product]') AND name = 'garment_test'
        )
        BEGIN
            ALTER TABLE [dbo].[rdml_item_product] ADD [garment_test] BIT NULL;
            PRINT 'Column garment_test added successfully!';
        END
        ELSE
        BEGIN
            PRINT 'Column garment_test already exists!';
        END
    """)
    print("DB migration completed successfully!")

except Exception as e:
    print("Database error:", e)
