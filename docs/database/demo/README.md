# SQL Demo đồng bộ dữ liệu — Nếp Nhà

> **Khuyên dùng:** Thay vì import SQL thủ công bằng HeidiSQL, cả nhóm chỉ cần chạy `.\scripts\dev.ps1` (Windows) hoặc `./scripts/dev.sh` (macOS/Linux) hoặc `docker compose up -d`. Hệ thống sẽ tự động chạy `V001`–`V020` và nạp đầy đủ dữ liệu mẫu giống hệt nhau trên mọi máy.

Thư mục này cung cấp **1 file SQL duy nhất** [furniture_shop_demo.sql](furniture_shop_demo.sql) dùng cho trường hợp cần import nhanh vào một database MariaDB 12.2 trống (hoặc nộp kèm báo cáo):

- Tạo database `furniture_shop_dev` và đầy đủ **55 bảng** từ `V001`–`V020`.
- Nạp sẵn **90 sản phẩm / 270 SKU**, 20 danh mục cha/con, 4 không gian phòng, 7 chất liệu, 3 bộ sưu tập, ảnh/thông số, tồn ban đầu tại kho `MAIN`, banner trang chủ và 8 mã giảm giá (5 mã dùng được, 3 mã minh họa hết hạn / chưa tới ngày / đang tắt).
- Không chứa tài khoản cá nhân hay mật khẩu (tài khoản demo `admin` / `staff` / `customer` được tạo tự động từ `DEMO_PASSWORD` trong `.env` khi chạy `docker compose run --rm db-init seed`).

## Import thủ công bằng HeidiSQL (tùy chọn)

1. Khởi động MariaDB (`docker compose up -d mariadb redis`), kết nối tới `127.0.0.1:3306`, user `root`, mật khẩu `DB_PASSWORD` trong `.env`.
2. Chọn **File → Load SQL file** → chọn [furniture_shop_demo.sql](furniture_shop_demo.sql) (encoding UTF-8) → chạy toàn bộ file trên máy chưa có database `furniture_shop_dev`.
3. Chạy `docker compose run --rm db-init seed` để tạo 3 tài khoản demo (`admin`, `staff`, `customer`), 3 bài viết mẫu và địa chỉ mặc định.

## Tái tạo & kiểm chứng file SQL

File SQL được sinh tự động từ `V001`–`V020` và `scripts/seed_demo_catalog.py` + `scripts/seed_demo_data.py`:

```bash
python scripts/build_demo_sql.py
python scripts/build_demo_sql.py --check
```
