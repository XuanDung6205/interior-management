# Hướng dẫn cài đặt và chạy dự án — Nếp Nhà

Tài liệu này dành cho **tất cả thành viên trong nhóm** (máy mới lẫn máy đã từng chạy bản cũ). Làm đúng theo các bước bên dưới, mọi máy sẽ có **cùng một cấu trúc 55 bảng (`V001`–`V020`)** và **cùng bộ dữ liệu mẫu giống hệt nhau**.

---

## 1. Yêu cầu cài đặt

- **Docker Desktop** (đang mở sẵn để chạy MariaDB 12.2 và Redis 7)
- **Git**
- **JDK 17 trở lên** *(nếu chạy Backend ngoài Docker / bằng IntelliJ)*
- **Node.js 22.12+ hoặc 24+** *(nếu chạy Frontend ngoài Docker)*

> Nếu bạn chỉ muốn mở web lên xem/demo mà không code, chỉ cần **Docker Desktop** và xem thẳng **Mục 5 — Cách 3**.

---

## 2. Lấy code mới nhất từ GitHub

- **Nếu máy chưa có dự án:**
  ```powershell
  git clone https://github.com/XuanDung6205/interior-management.git
  cd interior-management
  ```
- **Nếu máy đã có dự án từ trước:**
  ```powershell
  git checkout main
  git pull origin main
  ```
  *(Nếu bạn đang có code chưa push ở nhánh riêng, hãy chạy `git pull --rebase origin main` trước khi làm tiếp để tránh conflict.)*

---

## 3. Tạo hoặc cập nhật file `.env` (chỉ làm 1 lần trên mỗi máy)

File `.env` chứa mật khẩu cục bộ nên **không được commit lên Git**.

### Trường hợp A — Chưa có file `.env`
```powershell
Copy-Item .env.example .env
```
Mở file `.env` vừa tạo và điền **2 dòng bắt buộc**:
```env
DB_PASSWORD=MatKhauDatabaseCuaBan
DEMO_PASSWORD=MatKhauDemoToiThieu10KyTu
```

### Trường hợp B — Đã có file `.env` từ bản cũ
Mở file `.env` và kiểm tra/chỉnh lại các dòng sau cho đúng chuẩn mới:
```env
DB_NAME=furniture_shop_dev
DB_URL=jdbc:mariadb://127.0.0.1:3306/furniture_shop_dev
DB_USERNAME=root
DB_PASSWORD=<giữ nguyên mật khẩu MariaDB cũ của máy bạn>
DEMO_PASSWORD=<mật khẩu cho 3 tài khoản demo, tối thiểu 10 ký tự>
PAYMENT_BANK_MODE=DEMO
REDIS_HOST=localhost
REDIS_PORT=6379
CATALOG_CACHE_ENABLED=true
COMMERCE_CACHE_ENABLED=true
COMMERCE_REDIS_CACHE_ENABLED=true
```
- Nếu trước đây có `TV3_DEMO_PASSWORD`, đổi tên thành `DEMO_PASSWORD`.
- Nếu trước đây có `TV5_CACHE_ENABLED` / `TV5_REDIS_CACHE_ENABLED`, đổi thành `COMMERCE_CACHE_ENABLED` / `COMMERCE_REDIS_CACHE_ENABLED`.

### Các khóa tùy chọn (không bắt buộc — để trống web vẫn chạy bình thường)
- **AI Chat tư vấn nội thất:** điền `GEMINI_API_KEY=...`
- **Gửi email đặt lại mật khẩu (Resend):** điền `RESEND_API_KEY=...`, `RESEND_FROM_EMAIL=onboarding@resend.dev`, `APP_BASE_URL=http://127.0.0.1:5173`
- **Thanh toán online (thẻ / QR / NAPAS QR qua cổng SePay Sandbox):** xem [Mục 6c](#6c-bật-thanh-toán-online-sepay-sandbox-tùy-chọn). Không điền thì khách chỉ chọn được thanh toán khi nhận hàng (COD).

---

## 4. Khởi tạo Database & dữ liệu đồng bộ (làm 1 lần đầu tiên)

Mở **Docker Desktop**, sau đó chạy 2 lệnh sau tại thư mục gốc dự án:

```powershell
docker compose up -d mariadb redis
docker compose run --rm --build db-init init
```

Khi thấy dòng:
- `Verified furniture_shop_dev: V001-V020, 55 tables.`
- `Seeded furniture_shop_dev: ...`

là đã hoàn tất! Lệnh này **an toàn khi chạy lại** (chỉ bổ sung bảng/dữ liệu còn thiếu, không xóa đơn hàng hay tồn kho đang test).

> **Lưu ý:** Mỗi khi nhóm có cập nhật migration mới hoặc thêm dữ liệu mẫu mới trên `main`, bạn chỉ cần `git pull origin main` rồi chạy lại `docker compose run --rm --build db-init init`.

---

## 5. Chạy Backend và Frontend (chọn 1 trong 3 cách)

### Cách 1 — Chạy nhanh bằng 1 lệnh *(khuyên dùng)*
- **Windows (PowerShell):**
  ```powershell
  .\scripts\dev.ps1
  ```
- **macOS / Linux:**
  ```bash
  ./scripts/dev.sh
  ```
Trên Windows, `dev.ps1` tự động bật MariaDB + Redis, chạy `db-init`, build React vào JAR Spring Boot rồi phục vụ cả Frontend và Backend tại **`http://127.0.0.1:8086`**. Cần Python 3.11+, Node theo `frontend/package.json` và JDK17+; không cần mở Vite riêng. Trên macOS/Linux, `dev.sh` hiện vẫn chạy Frontend Vite tại `http://127.0.0.1:5173` và Backend tại `http://127.0.0.1:8080`.

### Cách 2 — Chạy bằng IntelliJ IDEA + Vite *(tiện khi code & debug)*
1. Đảm bảo `mariadb` và `redis` đang chạy trong Docker (`docker compose up -d mariadb redis`).
2. Trong **IntelliJ IDEA**, mở class `org.example.eshop.commerce.CommerceApplication` và bấm **Run**.
   - **Kiểm tra quan trọng:** Nếu Run Configuration trong IntelliJ trước đây có đặt biến `DB_URL` cũ (trỏ `furniture_shop_tv3_dev` hoặc `furniture_shop`), hãy **xóa dòng `DB_URL` đó** (hoặc đổi sang `jdbc:mariadb://127.0.0.1:3306/furniture_shop_dev`) để Spring Boot tự đọc từ `.env`.
3. Mở terminal khác chạy Frontend:
   ```powershell
   cd frontend
   npm ci          # chỉ cần chạy lần đầu hoặc khi package.json thay đổi
   npm run dev
   ```
4. Truy cập web tại **`http://127.0.0.1:5173`** (cách chạy Vite riêng trong IntelliJ).

### Cách 3 — Chạy 100% trong Docker *(không cần cài Java/Node)*
```powershell
docker compose up -d --build
```
Đợi ~1 phút để build xong rồi truy cập **`http://127.0.0.1:8080`** (Frontend và Backend chạy chung 1 cổng).

---

## 6. Tài khoản đăng nhập & dữ liệu có sẵn

Sau bước 4, mọi máy đều có sẵn **55 bảng (`V001`–`V020`)** cùng bộ dữ liệu giống hệt nhau:
- **Catalog:** 90 sản phẩm / 270 SKU (3 phiên bản mỗi sản phẩm), ảnh nội thất, thông số và tồn ban đầu tại kho `MAIN`.
- **Nội dung:** Banner trang chủ (`HOME_HERO` + 6 ảnh `HOME_GALLERY`) và 3 bài viết đã xuất bản tại `/articles`.
- **Mã giảm giá đang hoạt động:**
  - `NEPNHA10`: giảm 10% (tối đa 1.000.000đ) cho đơn từ 2.000.000đ
  - `CHAOBAN500K`: giảm 500.000đ cho đơn từ 5.000.000đ
  - `NOITHAT15`: giảm 15% (tối đa 3.000.000đ) cho đơn từ 10.000.000đ
  - `GIAM200K`: giảm 200.000đ cho đơn từ 1.000.000đ
  - `MOTLAN50K`: giảm 50.000đ, mỗi khách chỉ dùng **1 lần** (dùng lần 2 sẽ bị từ chối)
- **Mã để demo trường hợp bị từ chối:** `HETHAN2025` (đã hết hạn), `TET2027` (chưa tới ngày 20/01/2027), `TAMNGUNG` (đang tắt). Mua dưới mức tối thiểu với `CHAOBAN500K` để thấy lỗi chưa đủ giá trị đơn.
- **3 tài khoản dùng chung** (mật khẩu là giá trị `DEMO_PASSWORD` trong file `.env` của bạn):

| Tên đăng nhập | Vai trò | Phạm vi sử dụng |
| --- | --- | --- |
| `admin` | `ADMIN` | Toàn bộ khu vực quản trị (`/admin`, `/admin/users`, `/admin/dashboard`, `/admin/catalog`, `/admin/orders`, `/admin/inventory/...`, `/admin/content`, `/admin/coupons`, ...) |
| `staff` | `STAFF` | Vận hành đơn hàng, kho, thanh toán, hoàn tiền, nội dung |
| `customer` | `CUSTOMER` | Mua sắm, giỏ hàng, thanh toán, đổi trả, đánh giá (có sẵn 1 địa chỉ nhận hàng mặc định) |

### Xem Database bằng HeidiSQL (tùy chọn)
- **Host:** `127.0.0.1` · **Port:** `3306` · **User:** `root` · **Password:** `DB_PASSWORD` trong `.env`
- Chọn database **`furniture_shop_dev`**.

---

## 6b. Đơn hàng mẫu cho cả nhóm (tùy chọn)

Đơn bạn tự bấm khi test chỉ nằm trên máy bạn. Để máy nào cũng có cùng bộ đơn mẫu, làm sau bước 4:

1. Trong `.env` có `DEMO_PASSWORD` đúng với mật khẩu của tài khoản demo (đã chạy `db-init init` hoặc `db-init seed` với giá trị đó).
2. Chạy web (bước 5), rồi mở terminal khác tại thư mục dự án:

   ```powershell
   python scripts/seed_demo_orders.py --base-url http://127.0.0.1:8080
   ```

Script đăng nhập `customer` và `admin`, tạo qua chính web (nên tồn kho và tiền luôn khớp) **7 đơn COD**: chờ xác nhận,
đã xác nhận, đang giao, hoàn thành kèm đánh giá đã duyệt, trả một phần đã hoàn 100.000đ, đã thu rồi hủy (chờ hoàn),
khách tự hủy; thêm 3 sản phẩm yêu thích. Mọi chứng từ đều là giả.

- Chạy lại an toàn: mỗi đơn có dấu `[DEMO:…]` trong ghi chú, đã có thì bỏ qua. Nếu script dừng giữa chừng, đơn đang làm dở
  được giữ nguyên và không được làm tiếp.
- Đơn "chờ xác nhận" tự hết hạn sau 24 giờ như mọi đơn COD.
- Chưa có đơn thanh toán online mẫu (cần khóa cổng SePay riêng, xem Mục 6c).
- Script chỉ gửi tới `localhost`/`127.0.0.1` và chỉ chạy với database demo hoặc test.

## 6c. Bật thanh toán online SePay Sandbox (tùy chọn)

Mặc định **tắt**: ai không làm mục này thì web vẫn chạy bình thường, khách chỉ thấy thanh toán khi nhận hàng. Khi bật,
khách chọn **Thanh toán online** lúc đặt hàng và có 3 nút trên trang thanh toán: **Thẻ**, **Quét mã QR**, **QR NAPAS**
(mỗi nút mở trang thanh toán thử nghiệm của SePay ở thẻ mới).

**Cần 2 khóa Sandbox** (mã đơn vị bắt đầu bằng `SP-TEST-`, khóa bí mật bắt đầu bằng `spsk_test_`). Xin từ người giữ tài
khoản SePay của nhóm (qua tin nhắn riêng, **không** đăng lên nhóm công khai, không commit, không chụp ảnh màn hình). Khóa
thật (live) bị app từ chối.

1. Mở file `.env` của bạn và thêm 3 dòng:
   ```env
   SEPAY_PG_ENABLED=true
   SEPAY_PG_MERCHANT_ID=SP-TEST-...
   SEPAY_PG_SECRET_KEY=spsk_test_...
   ```
2. Khởi động lại backend để nhận khóa mới:
   - Chạy `.\scripts\dev.ps1` hoặc IntelliJ: tắt rồi chạy lại.
   - Chạy Docker: `docker compose up -d --build app` (file `.env` được truyền vào container).
3. Kiểm tra: mở `http://127.0.0.1:8080/api/payments/sepay-gateway/config`. Thấy `"enabled":true` và 3 kênh `CARD`,
   `BANK_TRANSFER`, `NAPAS_BANK_TRANSFER` là xong. Thấy `"enabled":false` nghĩa là `.env` chưa có đủ 3 dòng hoặc chưa khởi
   động lại. Nếu app báo lỗi `SePay gateway needs a sandbox merchant ID...` ngay khi khởi động thì một trong hai khóa bị dán
   sai (thừa khoảng trắng, thiếu ký tự, hoặc là khóa live).
4. Thử: đăng nhập `customer`, thêm hàng vào giỏ, đặt hàng, chọn **Thanh toán online**. Trên trang SePay: với QR bấm
   **Giả lập thanh toán** (ngân hàng giả lập), với thẻ dùng thẻ thử nghiệm của SePay. **Không** quét bằng app ngân hàng
   thật, không nhập thẻ thật. Quay lại thẻ web: trang tự kiểm tra mỗi 10 giây và hiện "Đã thu tiền".

Lưu ý:
- Cổng chạy ở `localhost` nên SePay không tự báo về web được. Web tự hỏi SePay (mỗi 10 giây khi đang mở trang thanh toán, và
  một tác vụ nền mỗi phút). Đơn online chưa trả sau **30 phút** (`ONLINE_PAYMENT_TTL_SECONDS`) sẽ tự hủy.
- Hoàn tiền đơn online làm **thủ công** (nhập chứng từ giả ở **Quản trị → Hoàn tiền**), SePay Sandbox không trả tiền lại.
- Chạy bằng `python scripts/sepay_sandbox.py run` (gói JAR) cũng được: script tự lấy `DB_PASSWORD` trong `.env`, và có thể
  đọc 2 khóa từ file `.env.sepaypg.local` thay vì `.env`. Chi tiết: [SEPAY_SANDBOX.md](SEPAY_SANDBOX.md).
- Máy Windows báo lỗi `PKIX path building failed` khi gọi SePay: thêm `--windows-trust` vào lệnh `sepay_sandbox.py run`.

## 7. Reset toàn bộ dữ liệu về sạch ban đầu (trước buổi demo/bảo vệ)

Nếu muốn xóa sạch đơn hàng/dữ liệu thử nghiệm để 5 máy trở về trạng thái ban đầu giống nhau 100%:

```powershell
# Windows
.\scripts\dev.ps1 -ResetDb

# macOS / Linux
./scripts/dev.sh --reset-db
```
*(Hoặc thủ công: `docker compose down -v` rồi chạy lại bước 4.)*

---

## 8. Xử lý các lỗi thường gặp

### Lỗi 1: Docker MariaDB không khởi động được — `ports are not available: 127.0.0.1:3306 ... forbidden by its access permissions`
- **Nguyên nhân:** Cổng `3306` đang bị MariaDB/MySQL (hoặc XAMPP) cài trực tiếp trên Windows chiếm trước.
- **Cách sửa:**
  1. Nhấn `Win + R` → gõ `services.msc` → **Enter**.
  2. Tìm dịch vụ **MariaDB** (hoặc **MySQL**) → chuột phải chọn **Stop** *(nên vào Properties → đổi Startup type thành **Manual** để lần sau bật máy không tự chiếm lại cổng `3306`)*.
  3. Chạy lại `docker compose up -d mariadb redis`.

### Lỗi 2: `Access denied for user 'root'` khi chạy `db-init` hoặc Backend
- **Nguyên nhân:** `DB_PASSWORD` trong `.env` khác với mật khẩu lúc Docker MariaDB khởi tạo volume lần đầu.
- **Cách sửa:** Đặt lại `DB_PASSWORD` đúng với mật khẩu cũ đã tạo trước đó; hoặc nếu không cần giữ dữ liệu cũ trong Docker thì chạy `docker compose down -v` rồi chạy lại bước 4.

### Lỗi 3: Backend IntelliJ báo sai schema / thiếu bảng hoặc không thấy dữ liệu 90 sản phẩm
- **Nguyên nhân:** Run Configuration của IntelliJ vẫn đang lưu `DB_URL` trỏ về database cũ (`furniture_shop` hoặc `furniture_shop_tv3_dev`).
- **Cách sửa:** Vào *Run → Edit Configurations → CommerceApplication → Environment variables*, xóa biến `DB_URL` cũ (để Spring Boot tự đọc từ `.env`) rồi chạy lại.

### Lỗi 4: Đổi `DEMO_PASSWORD` trong `.env` nhưng đăng nhập báo sai mật khẩu
- **Cách sửa:** Chạy lại `docker compose run --rm db-init seed` để cập nhật mật khẩu mới cho `admin` / `staff` / `customer` (không làm mất đơn hàng đang có).

---

## 9. Chạy kiểm thử nhanh (tùy chọn)

```powershell
# Kiểm thử Python (schema, backup, release, demo SQL)
python -m unittest discover -s tests/operations -p "test_*.py" -v
python scripts/build_demo_sql.py --check

# Kiểm thử Frontend (Vitest + Build)
cd frontend
npm test
npm run build

# Kiểm thử Backend (Maven unit tests)
.\mvnw.cmd test
```
