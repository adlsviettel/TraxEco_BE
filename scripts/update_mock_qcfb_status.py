import pyodbc
import sys
import json

sys.stdout.reconfigure(encoding='utf-8')

records = [
    {
        'id': 11,
        'po': 'POPU0013392',
        'item': 'WO-413-04-00349',
        'colorCode': '005-18-00',
        'colorName': 'PUMA BLACK',
        'batch': '2',
        'invoice': 'IVB5090022',
        'supplier': 'DONG-IL',
        'dateApprove': '2026-10-02',
        'totalRolls': 7,
        'qtyReceive': 484.0,
        'qtyInspection': 280.0,
        'stdWidth': 58.0,
        'actualWidth': 58.0,
        'remark': 'GR1: 2 -- R(16) -- 78.00Yd -> JOB: A1(10Yd)\nGR2: 2 -- R(19) -- 70.00Yd -> JOB: A2(30Yd)\nGR3: 2 -- R(18,20) -- 132.00Yd -> JOB: A3(40Yd)',
        'jobs': [{'job': 'A1', 'yard': 10.0}, {'job': 'A2', 'yard': 30.0}, {'job': 'A3', 'yard': 40.0}]
    },
    {
        'id': 8,
        'po': 'POPU0022929',
        'item': 'WO-413-04-00508',
        'colorCode': '010-40-13',
        'colorName': 'RED CLAY',
        'batch': '1-17',
        'invoice': 'IV-22929',
        'supplier': 'PACIFIC',
        'dateApprove': '2026-10-01',
        'totalRolls': 6,
        'qtyReceive': 850.0,
        'qtyInspection': 510.0,
        'stdWidth': 60.0,
        'actualWidth': 60.5,
        'remark': 'GR1: 1-17 -- R(1EI, 2EI, 3EI(TAN)) -- 510.00Yd -> JOB: AA2601(510Yd)\nGR2: 1-17 -- R(4EI(TAN), 5EI(TAN)) -- 340.00Yd -> JOB: AA2602(340Yd)',
        'jobs': [{'job': 'AA2601', 'yard': 510.0}, {'job': 'AA2602', 'yard': 340.0}]
    },
    {
        'id': 4,
        'po': 'POPU0022553',
        'item': 'CK-113-04-00237',
        'colorCode': '008-33-31',
        'colorName': 'DARK CHERRY',
        'batch': '01-1',
        'invoice': 'IV-22553',
        'supplier': 'TORAY',
        'dateApprove': '2026-09-30',
        'totalRolls': 11,
        'qtyReceive': 879.0,
        'qtyInspection': 568.0,
        'stdWidth': 58.0,
        'actualWidth': 58.0,
        'remark': 'GR1: 01-1 -- R(01~04) -- 322.00Yd -> JOB: JB-01(200Yd), JB-02(122Yd)\nGR2: 01-1 -- R(05~07) -- 246.00Yd -> JOB: JB-03(246Yd)',
        'jobs': [{'job': 'JB-01', 'yard': 200.0}, {'job': 'JB-02', 'yard': 122.0}, {'job': 'JB-03', 'yard': 246.0}]
    },
    {
        'id': 5,
        'po': 'POPU0022553',
        'item': 'CK-113-04-00237',
        'colorCode': '001',
        'colorName': 'PUMA BLACK',
        'batch': '01',
        'invoice': 'IV-22553',
        'supplier': 'TORAY',
        'dateApprove': '2026-09-28',
        'totalRolls': 6,
        'qtyReceive': 430.0,
        'qtyInspection': 430.0,
        'stdWidth': 58.0,
        'actualWidth': 57.5,
        'remark': 'GR1: 01 -- R(01,02) -- 157.00Yd -> JOB: D1(100Yd), D2(57Yd)\nGR2: 01 -- R(03,04) -- 150.00Yd -> JOB: D3(150Yd)\nGR3: 01 -- R(05,06) -- 123.00Yd -> JOB: D4(123Yd)',
        'jobs': [{'job': 'D1', 'yard': 100.0}, {'job': 'D2', 'yard': 57.0}, {'job': 'D3', 'yard': 150.0}, {'job': 'D4', 'yard': 123.0}]
    },
    {
        'id': 10,
        'po': 'POPU0013234',
        'item': 'CK-101-05-00066+AW-066927-0001',
        'colorCode': 'PMC4-00826',
        'colorName': 'PMC4-00826',
        'batch': '020010',
        'invoice': 'IV-13234',
        'supplier': 'FORMOSA',
        'dateApprove': '2026-09-25',
        'totalRolls': 10,
        'qtyReceive': 720.0,
        'qtyInspection': 360.0,
        'stdWidth': 60.0,
        'actualWidth': 60.0,
        'remark': 'OK',
        'jobs': [{'job': 'Job AA', 'yard': 360.0}]
    },
    {
        'id': 9,
        'po': 'POAD000090774 AA2612/01615',
        'item': '62696410-70',
        'colorCode': 'ABZB-P4P',
        'colorName': 'ABZB-P4P',
        'batch': 'PX260915007',
        'invoice': 'IV-90774',
        'supplier': 'HYOSUNG',
        'dateApprove': '2026-09-20',
        'totalRolls': 8,
        'qtyReceive': 500.0,
        'qtyInspection': 250.0,
        'stdWidth': 58.0,
        'actualWidth': 58.5,
        'remark': 'OK',
        'jobs': [{'job': 'AA2612', 'yard': 250.0}]
    },
    {
        'id': 7,
        'po': 'POAD000070915',
        'item': '70042127-59',
        'colorCode': '001A',
        'colorName': 'WHITE',
        'batch': 'LOT-FM-157',
        'invoice': 'IV-70915',
        'supplier': 'FAR EASTERN',
        'dateApprove': '2026-09-18',
        'totalRolls': 5,
        'qtyReceive': 380.0,
        'qtyInspection': 189.0,
        'stdWidth': 62.0,
        'actualWidth': 62.0,
        'remark': 'OK',
        'jobs': [{'job': 'JOB-FTC-709', 'yard': 189.0}]
    },
    {
        'id': 6,
        'po': 'IOPO26-00157',
        'item': 'MSBD.75-1527',
        'colorCode': 'AD8T',
        'colorName': 'TEAM DARK GREEN',
        'batch': 'W.04549/2026',
        'invoice': 'IV-00157',
        'supplier': 'SHENZHOU',
        'dateApprove': '2026-09-15',
        'totalRolls': 8,
        'qtyReceive': 650.0,
        'qtyInspection': 350.0,
        'stdWidth': 56.0,
        'actualWidth': 56.0,
        'remark': 'OK',
        'jobs': [{'job': 'JOB-WSK-01', 'yard': 220.0}, {'job': 'JOB-WSK-02', 'yard': 130.0}]
    }
]

for server in ['192.168.1.245', '172.18.99.41']:
    try:
        conn = pyodbc.connect(
            f'DRIVER={{ODBC Driver 17 for SQL Server}};SERVER={server};DATABASE=DtradeProduction;UID=user_prog1;PWD=tHBJ@eJd94mZ;Encrypt=no;TrustServerCertificate=yes;',
            timeout=5
        )
        cur = conn.cursor()
        print(f'=== Đang cập nhật dữ liệu trên server: {server} ===')
        for r in records:
            jobs_str = json.dumps(r['jobs'])
            sql = '''
                UPDATE QCFB_StatusUpdate
                SET PO = ?, Item = ?, ColorCode = ?, ColorName = ?, Batch = ?,
                    Invoice = ?, Supplier = ?, DateApprove = ?, TotalRolls = ?,
                    QtyReceive = ?, QtyInspection = ?, StdWidth = ?, ActualWidth = ?,
                    Remark = ?, JobsJson = ?, UpdatedAt = GETDATE()
                WHERE Id = ?
            '''
            cur.execute(sql, (
                r['po'], r['item'], r['colorCode'], r['colorName'], r['batch'],
                r['invoice'], r['supplier'], r['dateApprove'], r['totalRolls'],
                r['qtyReceive'], r['qtyInspection'], r['stdWidth'], r['actualWidth'],
                r['remark'], jobs_str, r['id']
            ))
            if cur.rowcount == 0:
                insert_sql = '''
                    INSERT INTO QCFB_StatusUpdate (
                        Id, PO, Item, ColorCode, ColorName, Batch, Invoice, Supplier,
                        DateApprove, TotalRolls, QtyReceive, QtyInspection, StdWidth, ActualWidth,
                        Remark, JobsJson, Factory, CreatedBy, CreatedAt, UpdatedAt
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'F1', 'admin', GETDATE(), GETDATE())
                '''
                try:
                    cur.execute('SET IDENTITY_INSERT QCFB_StatusUpdate ON')
                    cur.execute(insert_sql, (
                        r['id'], r['po'], r['item'], r['colorCode'], r['colorName'], r['batch'],
                        r['invoice'], r['supplier'], r['dateApprove'], r['totalRolls'],
                        r['qtyReceive'], r['qtyInspection'], r['stdWidth'], r['actualWidth'],
                        r['remark'], jobs_str
                    ))
                    cur.execute('SET IDENTITY_INSERT QCFB_StatusUpdate OFF')
                    print(f'Đã thêm mới ID {r["id"]}')
                except Exception as insert_err:
                    print(f'Lỗi insert ID {r["id"]}: {insert_err}')
            else:
                print(f'Đã cập nhật ID {r["id"]} ({r["po"]} - {r["item"]})')

        conn.commit()
        print(f'==> Hoàn tất trên server: {server}\n')
    except Exception as e:
        print(f'Lỗi trên server {server}: {e}')
