# traxeco-factory-api (Port 8210)

Đồng bộ **adidas Factory API (Tech Doc API, swagger v1.1.1)** về SQL Server hằng ngày, và cung cấp API cho module frontend
`@traxeco/factory-api` (route `/factory-api`, mã app `FACTORY_API`).

```
Scheduler (FA_SyncConfig, mặc định 05:00) ──► adidas GET /tech-specs (createdAtStart = now - 48h, limit 1000, phân trang)
                                          ──► upsert dbo.FA_TechSpec theo PoNumber (SHA-256 → chỉ ghi khi đổi, bản cũ vào FA_TechSpecHistory)
Frontend ──► Gateway 8200 ──► /api/factory-api/** (8210) ──► DB
                                       └── ZIP/PDF: gọi adidas trực tiếp khi người dùng bấm (luôn bản mới nhất)
```

## Database (tự tạo khi khởi động, tương thích SQL Server 2008 R2)

| Bảng | Nội dung |
|---|---|
| `FA_TechSpec` | 1 dòng / PO: cột lọc (Article, Working No, Customer PO, OrderDate…), `NormalizedJson`, `RawJson`, `ContentHash`, `LastSyncedAt` |
| `FA_TechSpecHistory` | Bản cũ mỗi khi nội dung PO thay đổi (swagger không có `updatedAt`) |
| `FA_SyncLog` | Mỗi lần chạy: SCHEDULED / MANUAL / BACKFILL, số lấy / mới / cập nhật / không đổi / lỗi |
| `FA_SyncConfig` | Lịch chạy (nhiều giờ/ngày), bật/tắt, cửa sổ giờ, page size — **chỉnh trên trang "Đồng bộ dữ liệu"** |

Đồng thời đăng ký `dbo.Apps` = `FACTORY_API` và `dbo.Pages`: `fa_styles`, `fa_specs`, `fa_sync`, `fa_admin` (không tự cấp quyền cho ai).

## Cấu hình kết nối adidas

Mặc định trỏ **mock** `http://localhost:4010`. Khi adidas gửi thông tin thật:

1. Copy `config/factory-api.example.properties` → `config/factory-api.properties` (thư mục gốc repo, đã `.gitignore`).
2. Điền `factory-api.base-url` + `factory-api.auth.*` (NONE / API_KEY / BEARER / BASIC / OAUTH2_CLIENT_CREDENTIALS).
3. `.\scripts\deploy-app.ps1 factory`
4. Trên trang **Đồng bộ dữ liệu**: *Kiểm tra kết nối* → *Xoá dữ liệu mock* → *Backfill* (lấy dữ liệu cũ) nếu cần.

> Lỗi 401/403 từ adidas được trả về frontend dưới dạng **502** (nếu trả 401, TraxEco sẽ tưởng phiên đăng nhập hết hạn và logout người dùng).
> `dispatch=true` (adidas upload ZIP lên SFTP/S3) bị chặn trừ khi `factory-api.allow-dispatch=true` **và** người dùng có quyền quản trị đồng bộ.

## Quyền

- Xem dữ liệu: đăng nhập + quyền app `FACTORY_API` (AppGuard ở frontend).
- Quản trị đồng bộ (chạy tay, đổi lịch, backfill, xoá mock, ping): `roleLevel ≤ 2`, hoặc `CanEdit` trên `fa_sync`, hoặc `CanView` trên `fa_admin`.

## API

| Endpoint | Mô tả |
|---|---|
| `GET /api/factory-api/styles?q=&from=&to=&page=&size=` | Gom theo Article + Working No |
| `GET /api/factory-api/specs?po=&recipe=&article=&working=&q=&from=&to=&orderType=&page=&size=` | Danh sách PO |
| `GET /api/factory-api/specs/{po}` · `/history` · `/history/{id}` | Chi tiết (chuẩn hoá + JSON gốc + meta), lịch sử thay đổi |
| `POST /api/factory-api/specs/{po}/refresh` | Lấy lại 1 PO từ adidas ngay |
| `GET /api/factory-api/docs/{po}/zip?onlyP8N=&dispatch=` · `GET /api/factory-api/docs/p8n/{recipeId}` | Tải ZIP / PDF từ adidas |
| `GET /api/factory-api/sync/status` · `PUT /sync/config` · `POST /sync/run` · `POST /sync/backfill` · `GET /sync/logs` · `GET /sync/ping` · `DELETE /sync/mock-data` | Quản trị đồng bộ |

## Mock server (dev)

```powershell
cd traxeco-factory-api\mock
node server.js            # http://localhost:4010 — 36 tech spec giả, ZIP/PDF thật, không cần npm install
```

Dữ liệu mock cố tình trộn 2 dạng đang lệch nhau trong swagger (dạng *example* vs *schema*) để kiểm tra lớp chuẩn hoá.
