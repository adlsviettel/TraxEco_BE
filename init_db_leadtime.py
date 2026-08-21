import pyodbc

conn = pyodbc.connect('DRIVER={SQL Server};SERVER=192.168.1.245;DATABASE=DtradeProduction;UID=user_prog1;PWD=tHBJ@eJd94mZ', autocommit=True)
cursor = conn.cursor()

# Create table TCC_LeadTimeConfig
cursor.execute('''
IF NOT EXISTS (SELECT * FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_NAME = 'TCC_LeadTimeConfig')
BEGIN
    CREATE TABLE TCC_LeadTimeConfig (
        Id INT IDENTITY(1,1) PRIMARY KEY,
        FactoryCategory VARCHAR(50),
        FactoryName VARCHAR(100),
        ProcessType VARCHAR(50),
        LeadTimeDays INT NULL
    );
END
''')

# Clear existing data just in case
cursor.execute("DELETE FROM TCC_LeadTimeConfig")

# Insert initial data
data = [
    # SR
    ('SR', 'SR Puma', 'Light Process', 2),
    ('SR', 'SR Puma', 'Full Process', 5),
    ('SR', 'SR Adidas', 'Light Process', 2),
    ('SR', 'SR Adidas', 'Full Process', 5),
    ('SR', 'SR NB', 'Light Process', 2),
    ('SR', 'SR NB', 'Full Process', 5),
    # Prod
    ('Prod', 'A1A - F1', 'Light Process', 14),
    ('Prod', 'A1A - F1', 'Full Process', 14),
    ('Prod', 'A1A - F2', 'Light Process', 14),
    ('Prod', 'A1A - F2', 'Full Process', 14),
    ('Prod', 'A1A - F3', 'Light Process', 14),
    ('Prod', 'A1A - F3', 'Full Process', 14),
    # TCC
    ('TCC', 'TCC', 'Light Process', None),
    ('TCC', 'TCC', 'Full Process', None),
]

for row in data:
    cursor.execute("INSERT INTO TCC_LeadTimeConfig (FactoryCategory, FactoryName, ProcessType, LeadTimeDays) VALUES (?, ?, ?, ?)", row)

print("DB Initialization successful!")
