import pyodbc
conn = pyodbc.connect('DRIVER={SQL Server};SERVER=192.168.1.245;DATABASE=DtradeProduction;UID=user_prog1;PWD=tHBJ@eJd94mZ', autocommit=True)
cursor = conn.cursor()

try:
    cursor.execute("ALTER TABLE TCC_Metadata ADD SortOrder INT NULL DEFAULT (0)")
    print("Added SortOrder to TCC_Metadata")
except Exception as e:
    print("Failed to add SortOrder:", e)

# Let's also make sure TCC_Metadata exists.
try:
    cursor.execute('''
    IF NOT EXISTS (SELECT * FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_NAME = 'TCC_Metadata')
    BEGIN
        CREATE TABLE TCC_Metadata(
            Id INT IDENTITY(1,1) PRIMARY KEY,
            Category VARCHAR(50) NOT NULL,
            Value VARCHAR(255) NOT NULL,
            SortOrder INT NULL DEFAULT (0),
            IsActive BIT NOT NULL DEFAULT (1),
            CreatedAt DATETIME NOT NULL DEFAULT (GETDATE())
        );
        INSERT INTO TCC_Metadata (Category, Value) VALUES 
        ('customer', 'Customer A'),
        ('customer', 'Customer B'),
        ('factory', 'Factory 1'),
        ('factory', 'Factory 2'),
        ('sampleStage', 'PPS'),
        ('sampleStage', 'Fit Sample');
    END
    ''')
    print("Checked/Created TCC_Metadata")
except Exception as e:
    print("Error checking/creating TCC_Metadata:", e)

try:
    cursor.execute('''
    IF NOT EXISTS (SELECT * FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_NAME = 'TCC_MachineTemplates')
    BEGIN
        CREATE TABLE TCC_MachineTemplates(
            Id INT IDENTITY(1,1) PRIMARY KEY,
            Factory VARCHAR(100) NOT NULL,
            MachineType VARCHAR(100) NOT NULL,
            MachineDimension VARCHAR(100) NOT NULL,
            IsActive BIT NOT NULL DEFAULT (1),
            CreatedAt DATETIME NOT NULL DEFAULT (GETDATE())
        );
    END
    ''')
    print("Checked/Created TCC_MachineTemplates")
except Exception as e:
    print("Error checking/creating TCC_MachineTemplates:", e)
    
print("DB fix script finished!")
