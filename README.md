# Nếp Nhà — Hệ thống bán lẻ nội thất

Ứng dụng thương mại điện tử nội thất xây dựng bằng **Spring Boot REST API + React (Vite) + MariaDB 12.2 + Redis 7**, main class `org.example.eshop.commerce.CommerceApplication`. Schema runtime gồm **55 bảng InnoDB** (migration `V001`–`V020`, đăng ký tại [schema_registry.py](scripts/schema_registry.py)).

## Khởi chạy nhanh (1 lệnh, dữ liệu giống nhau giữa mọi thành viên)

> Xem hướng dẫn từng bước chi tiết (gồm IntelliJ, HeidiSQL và cách xử lý lỗi thường gặp như trùng cổng `3306`): **[docs/HUONG_DAN_CHAY_DU_AN.md](docs/HUONG_DAN_CHAY_DU_AN.md)**.

Yêu cầu: **Docker Desktop** (để chạy MariaDB 12.2 & Redis 7), **JDK 17+**, **Node 22+/24+**; Windows `dev.ps1` cần thêm **Python 3.11+** để đóng gói frontend/backend chung.

docker compose down
docker compose up -d --build

1. Tạo file `.env` từ mẫu (chỉ cần làm 1 lần trên mỗi máy):
   ```powershell
   Copy-Item .env.example .env
   ```
   Mở `.env` và điền `DB_PASSWORD` cùng `DEMO_PASSWORD` (tối thiểu 10 ký tự). Không commit file `.env`.

2. Chạy toàn bộ **Database + Redis + Migration + Seed dữ liệu chuẩn + Frontend + Backend** bằng 1 lệnh:
   - **Windows (PowerShell):**
     ```powershell
     .\scripts\dev.ps1
     ```
   - **macOS / Linux:**
     ```bash
     ./scripts/dev.sh
     ```

Sau khi khởi chạy:
- **Windows (`dev.ps1`):** Frontend + Backend cùng origin tại `http://127.0.0.1:8086`
- **macOS / Linux (`dev.sh`):** Frontend Vite tại `http://127.0.0.1:5173`, Backend API tại `http://127.0.0.1:8080`
- **Swagger UI (OpenAPI 3):** Windows `http://127.0.0.1:8086/swagger-ui.html`; macOS / Linux `http://127.0.0.1:8080/swagger-ui.html` *(JSON spec tại `/v3/api-docs`)*
- **Postman Collection:** [docs/api/nep-nha.postman_collection.json](docs/api/nep-nha.postman_collection.json) *(tự động lấy CSRF token, có sẵn test case thành công và lỗi 400/401/403/404/409)*
- **Dữ liệu sẵn có (đồng nhất giữa mọi máy):** 90 sản phẩm / 270 SKU, ảnh nội thất, tồn kho ban đầu tại kho `MAIN`, banner trang chủ & gallery, 3 bài viết mẫu, 2 mã giảm giá (`NEPNHA10`, `CHAOBAN500K`), địa chỉ mẫu và 3 tài khoản dùng mật khẩu `DEMO_PASSWORD`:
  - `admin` (`ADMIN`)
  - `staff` (`STAFF`)
  - `customer` (`CUSTOMER`)

Muốn đưa dữ liệu về trạng thái ban đầu sạch giống nhau trên tất cả máy (ví dụ trước khi demo):
```powershell
.\scripts\dev.ps1 -ResetDb
```

### Chạy 100% trong Docker (không cần cài Java/Node)

```bash
docker compose up -d --build
```
Mở `http://127.0.0.1:8080` (hoặc Swagger UI tại `http://127.0.0.1:8080/swagger-ui.html`). Container `db-init` tự động áp dụng `V001`–`V020` và nạp bộ dữ liệu mẫu trước khi khởi động `app`.

### Thanh toán online (tùy chọn)

Mặc định chỉ có thanh toán khi nhận hàng (COD). Muốn thử thanh toán online qua cổng SePay Sandbox (thẻ, QR, NAPAS QR), thêm
`SEPAY_PG_ENABLED=true`, `SEPAY_PG_MERCHANT_ID` và `SEPAY_PG_SECRET_KEY` (khóa Sandbox xin từ nhóm, không commit) vào `.env`
rồi khởi động lại. Xem [mục 6c](docs/HUONG_DAN_CHAY_DU_AN.md#6c-bật-thanh-toán-online-sepay-sandbox-tùy-chọn).

## Gói chạy độc lập (1 file JAR)

```powershell
python scripts/release.py build
python scripts/release.py run --database furniture_shop_dev --port 8080
```

## Tài liệu kỹ thuật

- **Phân công nhóm:** [PHAN_CONG_NHOM_5_THANH_VIEN.md](docs/PHAN_CONG_NHOM_5_THANH_VIEN.md)
- **Schema & Database:** [docs/database/README.md](docs/database/README.md) · [SQL demo gộp 1 file](docs/database/demo/README.md)
- **Catalog & API:** [CATALOG_GUIDE.md](docs/CATALOG_GUIDE.md) · [CATALOG_API.md](docs/api/CATALOG_API.md) · [OpenAPI](docs/api/commerce-openapi.yaml) · [Postman Collection](docs/api/nep-nha.postman_collection.json)
- **Đơn hàng, Thanh toán & Vận hành:** [OPERATIONS_AND_DEMO.md](docs/OPERATIONS_AND_DEMO.md) · [SEPAY_SANDBOX.md](docs/SEPAY_SANDBOX.md) · [ORDER_PRINT_AND_CSV.md](docs/ORDER_PRINT_AND_CSV.md)
- **Cache, AI & Hiệu năng:** [CACHE_AND_PERFORMANCE.md](docs/CACHE_AND_PERFORMANCE.md) · [VECTOR_SETUP.md](docs/VECTOR_SETUP.md)
- **Backup, Release & CI:** [BACKUP_RESTORE.md](docs/BACKUP_RESTORE.md) · [RELEASE_GUIDE.md](docs/RELEASE_GUIDE.md) · [CI_PIPELINE.md](docs/CI_PIPELINE.md)
