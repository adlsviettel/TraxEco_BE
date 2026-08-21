import pyodbc

conn = pyodbc.connect('DRIVER={SQL Server};SERVER=192.168.1.245;DATABASE=DtradeProduction;UID=user_prog1;PWD=tHBJ@eJd94mZ', autocommit=True)
cursor = conn.cursor()

try:
    cursor.execute("ALTER TABLE TCC_Requests ADD CustomerId INT NULL")
    print("Added CustomerId")
except Exception as e: print(e)

try:
    cursor.execute("ALTER TABLE TCC_Requests ADD FactoryId INT NULL")
    print("Added FactoryId")
except Exception as e: print(e)

try:
    cursor.execute("ALTER TABLE TCC_Requests ADD SampleStageId INT NULL")
    print("Added SampleStageId")
except Exception as e: print(e)

try:
    cursor.execute("ALTER TABLE TCC_Requests ADD MachineTemplateId INT NULL")
    print("Added MachineTemplateId")
except Exception as e: print(e)

try:
    cursor.execute("ALTER TABLE TCC_Requests DROP COLUMN Customer")
    print("Dropped Customer")
except Exception as e: print(e)

try:
    cursor.execute("ALTER TABLE TCC_Requests DROP COLUMN Factory")
    print("Dropped Factory")
except Exception as e: print(e)

try:
    cursor.execute("ALTER TABLE TCC_Requests DROP COLUMN SampleStage")
    print("Dropped SampleStage")
except Exception as e: print(e)

try:
    cursor.execute("ALTER TABLE TCC_Requests DROP COLUMN MachineType")
    print("Dropped MachineType")
except Exception as e: print(e)

try:
    cursor.execute("ALTER TABLE TCC_Requests DROP COLUMN MachineDimension")
    print("Dropped MachineDimension")
except Exception as e: print(e)

print("DB Schema update finished!")
