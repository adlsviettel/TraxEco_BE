# TraxEco Modular Backend (`TraxEco_BE_Modular`)

Kiến trúc **Maven Multi-Module + Core API Gateway (Port `8200`) + 9 Independent Domain Services (Ports `8201`–`8209`)**.

- **100% Tương thích ngược**: Toàn bộ Frontend Web, PDA Scanner, Android APK và TV Dashboard vẫn gọi vào **Port `8200`** như cũ — không cần đổi bất kỳ cấu hình IP/Port nào ở phía Client.
- **Sửa 1 App — Chỉ Restart Đúng 1 App (~3 giây)**: Khi sửa code Backend của 1 phân hệ (ví dụ `fgs` hoặc `fabric`), chỉ cần chạy `.\scripts\deploy-app.ps1 fgs`. Toàn bộ 9 phân hệ còn lại vẫn hoạt động **100% bình thường (Zero Downtime)**.

---

## 1. Sơ Đồ Phân Tách 11 Modules & Ports

| Alias (`deploy-app.ps1`) | Maven Module | Port | Windows Service Name | Các Prefix API Đảm Nhận |
| :--- | :--- | :---: | :--- | :--- |
| *(thư viện chung)* | `traxeco-common` | — | *(Library JAR)* | Security/JWT, DTOs, Payloads, Permission/Email/Telegram/Session Services |
| `gateway` | `traxeco-core-gateway` | **`8200`** | `TraxEco-Gateway` | `/api/auth`, `/api/accounts`, `/api/permissions`, `/api/factory-permissions`, `/api/apps`, `/api/app-update`, `/api/tracking`, `/api/customers`, `/api/telegram`, `/ws-qc` + **Reverse Proxy** sang `8201..8209` |
| `fgs` | `traxeco-fgs-wh` | **`8201`** | `TraxEco-FGS` | `/api/shipping`, `/api/location`, `/api/pack`, `/api/packing-plan`, `/api/pending-po`, `/api/plan-load`, `/api/inspection`, `/api/scan-history`, `/api/v2/label-config`, `/api/total-tv` |
| `fabric` | `traxeco-fabric-wh` | **`8202`** | `TraxEco-FabricWH` | `/api/fabric-wh/**` |
| `qcfb` | `traxeco-qcfb-wh` | **`8203`** | `TraxEco-QCFB` | `/api/qcfb/**`, `/api/qc/**` |
| `clinic` | `traxeco-clinic` | **`8204`** | `TraxEco-Clinic` | `/api/clinic/**` |
| `f2s` | `traxeco-f2s-delivery` | **`8205`** | `TraxEco-F2S` | `/api/f2s/**`, `/api/f2s-delivery/**` |
| `tcc` | `traxeco-tcc` | **`8206`** | `TraxEco-TCC` | `/api/tcc/**` |
| `it` | `traxeco-it-inventory` | **`8207`** | `TraxEco-ITInventory` | `/api/insw/**`, `/api/files/**`, `/api/master-data/**`, `/api/logs/**`, `/api/dashboard/**` |
| `rd` | `traxeco-rd-material` | **`8208`** | `TraxEco-RDMaterial` | `/api/rd-items/**` |
| `coo` | `traxeco-coo-accessory` | **`8209`** | `TraxEco-COOAccessory` | `/api/coo/**`, `/api/qc-accessory/**`, `/api/accessory-wh/**` |
| `factory` | `traxeco-factory-api` | **`8210`** | `TraxEco-FactoryAPI` | `/api/factory-api/**` — đồng bộ adidas Factory API (Tech Docs) hằng ngày, xem `traxeco-factory-api/README.md` |

---

## 2. Các Lệnh Vận Hành Hàng Ngày (`scripts\`)

### A. Build toàn bộ 11 modules lần đầu
```powershell
.\scripts\build-all.ps1
```
*(Tất cả 10 file `.jar` chạy độc lập sẽ được xuất ra thư mục `dist-services\`)*

### B. Khởi động / Kiểm tra trạng thái / Dừng toàn bộ hệ thống
```powershell
# Khởi động cả 10 services (8200..8209)
.\scripts\start-all-local.ps1

# Xem bảng trạng thái trực quan (Port, PID, Status) của cả 10 services
.\scripts\status.ps1

# Dừng toàn bộ 10 services (hoặc truyền tên 1 app để dừng riêng app đó)
.\scripts\stop-all-local.ps1
```

### C. Sửa 1 App -> Build & Restart Đúng 1 App (Zero Downtime cho các App khác)
```powershell
# Ví dụ vừa sửa code Backend của FGS:
.\scripts\deploy-app.ps1 fgs

# Ví dụ vừa sửa code Backend của Kho Vải (Fabric-WH):
.\scripts\deploy-app.ps1 fabric

# Ví dụ vừa sửa code Backend của Phòng Y Tế (Clinic):
.\scripts\deploy-app.ps1 clinic

# Nếu có sửa cả file trong traxeco-common:
.\scripts\deploy-app.ps1 fgs -WithCommon
```

### D. Cài đặt thành 10 Windows Services độc lập (Chạy quyền Administrator)
```powershell
.\scripts\install-windows-services.ps1
```
*(Sau khi cài Windows Services, lệnh `.\scripts\deploy-app.ps1 <app>` sẽ tự động `Stop-Service` -> cập nhật `.jar` -> `Start-Service` của riêng đúng phân hệ đó!)*
