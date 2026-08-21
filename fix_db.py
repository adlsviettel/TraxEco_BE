import pyodbc
conn = pyodbc.connect('DRIVER={SQL Server};SERVER=192.168.1.245;DATABASE=DtradeProduction;UID=user_prog1;PWD=tHBJ@eJd94mZ', autocommit=True)
cursor = conn.cursor()
cursor.execute("UPDATE TCC_LeadTimeConfig SET ProcessType = 'Light' WHERE ProcessType = 'Light Process'")
cursor.execute("UPDATE TCC_LeadTimeConfig SET ProcessType = 'Full' WHERE ProcessType = 'Full Process'")
print("DB updated!")
