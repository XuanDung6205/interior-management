# Nếp Nhà — Frontend (React + Vite)

Giao diện khách hàng và quản trị của hệ thống bán lẻ nội thất **Nếp Nhà**, kết nối trực tiếp với Spring Boot REST API qua Vite proxy (`/api` → `http://127.0.0.1:8080`).

## Khởi chạy nhanh

Khuyên dùng script 1 lệnh từ thư mục gốc (tự bật MariaDB/Redis, chạy migration, nạp dữ liệu mẫu và mở cả Backend + Frontend):

```powershell
# Windows (PowerShell)
.\scripts\dev.ps1
```

```bash
# macOS / Linux
./scripts/dev.sh
```

Hoặc chạy riêng Frontend khi Backend đã chạy ở cổng `8080`:

```bash
cd frontend
npm ci
npm run dev
```

## Kiểm thử & Build

```bash
npm test            # Chạy toàn bộ unit/integration test (Vitest)
npm run build       # Build production vào frontend/dist/
npm run test:e2e    # Chạy Playwright E2E (cần app đang chạy + DEMO_PASSWORD trong env)
```
