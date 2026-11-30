# Bàn giao và demo Đơn hàng – Kho vận — vận hành commerce

Tài liệu vận hành cho runtime `org.example.eshop.commerce.CommerceApplication`, React/Vite và MariaDB. Phạm vi gồm giỏ/coupon/checkout/đơn, thu/hoàn thủ công và SePay Test mode, kho/giao hàng, hết hạn COD24giờ/SePay30phút có điều kiện, thông báo web bền vững, lắp đặt và trả hàng. Contract chính: [operations/aftercare](api/OPERATIONS_CONTRACT.md), [OpenAPI](api/commerce-openapi.yaml). Những kết quả kiểm thử/đo tải ở cuối tài liệu phải đọc cùng điều kiện môi trường của chúng.

Cập nhật20/11: [gói React+Spring Boot một JAR](RELEASE_GUIDE.md), [backup/restore có đối chiếu dữ liệu](BACKUP_RESTORE.md), [workflow CI](CI_PIPELINE.md). Các công cụ này hỗ trợ nhóm chạy và nghiệm thu bản demo mà không cần VNPAY. Snapshot/backups là dữ liệu riêng tư, không đưa lên GitHub hoặc artifact CI.

## 1. Chủ sở hữu tích hợp của nhóm 5 thành viên

Tên cá nhân chưa được cung cấp; dùng đúng mã thành viên trong [phân công nhóm](PHAN_CONG_NHOM_5_THANH_VIEN.md).

- **Tài khoản & Bảo mật — kiến trúc, tài khoản, bảo mật, triển khai:** users/roles/địa chỉ/audit; session và CSRF; cấu hình/secret, backup và quan sát hạ tầng. Tài khoản, vai trò và trạng thái nạp từ DB; ID nhân viên lấy từ session. Mọi thay đổi migration cần phối hợp Tài khoản & Bảo mật, không tự tạo lại schema đang dùng.
- **Catalog — catalog:** sản phẩm/SKU/giá/ảnh/thuộc tính. Đơn hàng & Thanh toán đọc SKU và giá DB hiện hành khi quote/checkout, lưu snapshot bất biến; thay đổi catalog không sửa lịch sử đơn. API kho Kho vận là nguồn tồn khả dụng.
- **Đơn hàng & Thanh toán — giỏ, coupon, checkout, đơn, tiền và điều phối vận hành:** reservation/coupon cùng transaction; xác minh thu/hoàn thủ công hoặc SePay Sandbox; đối soát/hết hạn SePay, job COD và outbox/inbox. Không xác nhận đã thu/hoàn từ browser, cache hay lời gọi provider chưa được đối soát.
- **Kho vận — kho, giao/lắp, trả hàng:** nhập/điều chỉnh/chuyển/xuất kho, vận đơn, bằng chứng giao và lắp, duyệt/nhận/nhập lại hàng trả. Đơn hàng & Thanh toán chỉ cho hoàn đơn còn hoạt động khi phiếu trả cùng đơn đã duyệt và thực nhận đủ bằng chứng. Package bridge aftercare dùng chung order-root lock và completion policy, không thay thế toàn bộ module bảo hành/đặt lịch của Kho vận.
- **Nội dung & Phân tích — nội dung, tương tác, AI và phân tích/đo tải:** nội dung/tracking/AI; số doanh thu lấy khoản thu thành công trừ hoàn thành công. Đo tải dùng dataset/điều kiện/số liệu thực; cache catalog/nội dung thuộc chủ module. Không cache quyết định tiền, quyền, coupon, tồn hoặc trạng thái đơn.

Thứ tự khóa dùng chung: user theo ID tăng → order root → các dòng nghiệp vụ theo thứ tự cố định → kho/số dư theo contract Kho vận. API tiền, expiry và fulfillment cùng khóa order root; không gọi mạng ngoài khi đang giữ khóa DB. Audit/outbox thất bại làm rollback nghiệp vụ.

## 2. Môi trường và migration

Yêu cầu: JDK 17 trở lên; Node `^22.12.0 || >=24.0.0`; MariaDB tương thích schema (phiên đo dùng 12.2.2); Chrome cài sẵn cho Playwright. Python 3 dùng cho helper/smoke/load. Maven wrapper ở root. Không cần JWT/Gemini/Redis/SMTP để chạy commerce hiện tại.

V001–V007 giữ nguyên. Áp dụng tuần tự:

1. `V001__create_furniture_shop.sql`: bootstrap **45 bảng**, seed 3 vai trò và kho MAIN; chỉ chạy khi DB chưa tồn tại.
2. V002 request fingerprint; V003 idempotency vận đơn; V004 index audit vận đơn; V005 lựa chọn lắp đặt; V006 ghi chú xác minh khoản thu; V007 ghi chú xác minh/hủy hoàn tiền. Đây là migration cộng thêm, vẫn 45 bảng.
3. `V008__commerce_operations.sql`: deadline/retry COD và hai bảng `commerce_notification_outbox`, `commerce_notifications`; tổng **47 bảng**. Index phục vụ expiry/inbox/outbox; đọc báo cáo hiệu năng để biết index truy vấn danh sách thực tế đã được đánh giá.
4. `V009__commerce_read_indexes.sql`: ba index đọc `orders(placed_at,id)`, `payments(created_at,id)`, `payments(status,created_at,id)` có bằng chứng EXPLAIN, không thêm bảng; V009 giữ **47 bảng**. Không sửa lại V008 đã áp dụng. HTTP p95 sau trial tăng 40,150 → 43,508 ms; đây không phải bằng chứng tăng tốc HTTP.

5. V010 thêm snapshot người nhận/mã thanh toán SePay; V011 thêm metadata đối soát, lease/retry và ghi chú duyệt sự kiện; V012 thêm ý định/thực thi hoàn SePay. Chỉ cộng cột/index, không lưu API token/HMAC và không thêm bảng. Các lần SePay cũ có `expires_at=NULL` không bị backfill.
6. V013 thêm `vector_store` với native `VECTOR(768)`/cosine và `commerce_vector_reindex_outbox`; V014 thêm metadata catalog cùng lease/retry; V015 thêm bảng token đặt lại mật khẩu, chỉ lưu hash token. Runtime hiện dùng **V001–V015, đúng50bảng**. Thứ tự và tên bảng nằm trong registry chung `scripts/schema_registry.py`; V001/V013 giữ nguyên.

DB mới cho demo riêng:

```powershell
$env:DB_USERNAME = 'root'
$env:DB_PASSWORD = Read-Host 'Mật khẩu MariaDB cho terminal này'
python scripts/db_manage.py create --database furniture_shop_dev
$env:DEMO_PASSWORD = Read-Host 'Đặt mật khẩu demo riêng, tối thiểu 10 ký tự'
python scripts/db_manage.py seed --database furniture_shop_dev
Remove-Item Env:DEMO_PASSWORD
```

`create` từ chối ghi đè DB có sẵn. Với DB demo đã tồn tại, [backup và xác minh](BACKUP_RESTORE.md) trước, rồi dùng `python scripts/db_manage.py migrate --database furniture_shop_dev`, không chạy lại V001. Helper áp dụng toàn bộ migration V002–V015 theo registry và kiểm tra đúng50bảng InnoDB. Có thể chạy riêng `python scripts/db_manage.py verify --database furniture_shop_dev`. DB chính chỉ áp dụng SQL cộng thêm sau backup/kiểm tra đúng DB; helper fixture/load không được trỏ vào DB chính. Không có Flyway tự động baseline hay Hibernate tự sửa schema trong commerce.

Seed riêng tạo `admin` (ADMIN), `customer` (CUSTOMER), ba SKU nội thất và tồn MAIN; **Sofa Modena** có `assembly_required=true` để tái lập demo lắp đặt, **Bàn trà Oslo** giữ false để bảo toàn ca đã chọn dịch vụ nhưng sản phẩm không bắt buộc lắp. DB demo cũ chỉ cần cập nhật cờ catalog có chủ đích bởi owner; không seed/reset số dư hay lịch sử để bổ sung cờ này. Mật khẩu do người chạy cấp qua environment và được BCrypt; không có mật khẩu đăng nhập mặc định. Không chia sẻ secret thật qua tài liệu/Git. Dataset lớn cho đo tải chỉ nằm ở DB `furniture_shop_test_perf_ops_20261119`; không import nó vào DB demo lâu dài.

Trang chủ React tại `/` dùng ảnh gốc Nếp Nhà trong `frontend/public/images` và lấy tên, giá, ảnh sản phẩm nổi bật từ catalog API. Sau khi seed ba SKU demo, chạy `python scripts/seed_home_images.py` với `DB_PASSWORD` trong environment để thêm đường dẫn ảnh `/images/...` vào `product_images` của `furniture_shop_dev`. Script chỉ nhận DB demo này, có thể chạy lại mà không tạo ảnh trùng; file ảnh nằm trên web server, MariaDB chỉ lưu đường dẫn. Các ảnh demo này được tạo mới cho project, không lấy từ Exclusivia.

Carousel xoay 3D trên Home lấy các banner đang hoạt động từ `GET /api/commerce/home/gallery` (`placement='HOME_GALLERY'`, đúng lịch hiển thị, tối đa 12 ảnh). Đưa chuột vào carousel để bắt đầu xoay, rời chuột để dừng; trên màn hình cảm ứng có thể vuốt, bàn phím dùng phím mũi tên. Chạy `python scripts/seed_home_gallery.py` với `DB_PASSWORD` trong environment để thêm sáu ảnh không gian riêng vào bảng `banners` của `furniture_shop_dev`; có thể chạy lại mà không tạo dòng trùng. Ảnh được tạo mới để minh họa phong cách Nếp Nhà, không phải ảnh chụp nhà khách hàng hay ảnh/sản phẩm của Exclusivia. Khi chưa có banner hợp lệ, trang Home ẩn carousel.

Các biến môi trường cần biết:

- `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`: datasource; DB_URL phải chọn rõ demo/test trong môi trường thử nghiệm.
- `PAYMENT_BANK_MODE`: `UNCONFIGURED` mặc định, chặn tạo lần BANK_TRANSFER mới; `DEMO` chỉ dùng DB cô lập và hiển thị tài khoản cố ý không hợp lệ; `MANUAL` cần `PAYMENT_BANK_NAME`, `PAYMENT_BANK_ACCOUNT_NUMBER`, `PAYMENT_BANK_ACCOUNT_HOLDER`. MANUAL cung cấp hướng dẫn, không kết nối ngân hàng.
- `ORDER_CONFIRMATION_TTL_SECONDS`: mặc định 86400 (24 giờ), phạm vi 60..604800. Đổi biến này không được backfill deadline đơn cũ.
- `COMMERCE_JOBS_ENABLED`: mặc định bật; đặt `false` cho integration test hoặc runtime đo tải cố định. Xem `/admin/operations` để biết trạng thái thực của từng job, không suy từ file env cũ.
- `ORDER_EXPIRY_ENABLED`, `ORDER_NOTIFICATIONS_ENABLED`: bật/tắt riêng từng worker, mặc định true; `COMMERCE_JOB_DELAY_MS` mặc định 10000. Khi cờ chung false thì scheduler không chạy cả hai; nút staff explicit vẫn thực thi đầy đủ chính sách.
- `CHECKOUT_SHIPPING_FEE=50000.00`, `CHECKOUT_FREE_SHIPPING_THRESHOLD=10000000.00`, `CHECKOUT_ASSEMBLY_UNIT_FEE=100000.00`: chính sách demo phía server, không phải báo giá hãng vận chuyển; giá đã gồm thuế.
- `COMMERCE_TEST_DB_URL`: DB integration test dùng riêng. `DEMO_PASSWORD`: smoke/Chrome chạy demo, không phải biến cấu hình tài khoản app. Tên biến performance đọc trong [harness README](../tests/performance/orders/README.md).
- `VECTOR_ENABLED=false`: mặc định không gọi provider. Khi bật cần `GEMINI_API_KEY`; model cố định `gemini-embedding-001`,768chiều. `VECTOR_BATCH_SIZE=5`, `VECTOR_INTERVAL_SECONDS=60`, `VECTOR_MAX_ATTEMPTS=8`. Cờ chung `COMMERCE_JOBS_ENABLED=false` tắt worker tự động. Index bền vững chỉ chứa catalog công khai; truy vấn ngữ nghĩa gửi câu hỏi hiện tại đến Gemini để lấy query embedding tạm thời, không lưu embedding câu hỏi và không tự kèm hồ sơ/địa chỉ/đơn/tiền. `/admin/operations` hiển thị trạng thái cấu hình, hàng đợi, chạy batch có giới hạn và retry DEAD; lỗi/offline vẫn giữ SQL fallback. Xem [setup vector](VECTOR_SETUP.md) và [API contract](api/VECTOR_RUNTIME_CONTRACT.md): helper, live packaged indexing/recommendations/chat, Chrome12/12 và OpsUI+GeminiChat desktop/mobile đều đã xác minh.

Spring không tự nạp `.env`; đặt environment trong đúng terminal/IDE. Không đặt secret trong `VITE_*`, query string, lệnh có mật khẩu literal hoặc file commit.

## 3. Khởi động và xác minh

Terminal backend tại root:

```powershell
$env:DB_URL = 'jdbc:mariadb://localhost:3306/furniture_shop_dev'
$env:DB_USERNAME = 'root'
$env:DB_PASSWORD = Read-Host 'Mật khẩu MariaDB'
$env:PAYMENT_BANK_MODE = 'DEMO'
$env:COMMERCE_JOBS_ENABLED = 'true'
.\mvnw.cmd spring-boot:run
```

Terminal frontend:

```powershell
cd frontend
npm ci
npm run dev
```

Backend mặc định `http://127.0.0.1:8080`; frontend `http://127.0.0.1:5173`. Vite proxy `/api` về backend; production cần reverse proxy cùng origin, fallback SPA, HTTPS/cookie phù hợp. Commerce scan package riêng, không khởi động legacy `EshopApplication` để kiểm thử schema mới.

Kiểm tra `GET /api/commerce/runtime` có `application=nep-nha-commerce`; chỉ demo/test có `isolatedData:true`. Đăng nhập thật, `GET /api/session` có vai trò đúng; `GET /api/csrf` cung cấp token cho mutation. Guest phải nhận JSON 401; customer gọi API admin nhận 403; tài nguyên người khác không đọc được. `/admin/operations` chỉ STAFF/ADMIN, hiển thị snapshot Hikari thật, trạng thái jobs, số outbox và hàng expiry cần xử lý. Không có actuator công khai chứa URL/secret.

Chạy kiểm thử khi không đang đo tải:

```powershell
python scripts/db_manage.py create --database furniture_shop_test_tv3_handoff_20261119
$env:COMMERCE_TEST_DB_URL = 'jdbc:mariadb://localhost:3306/furniture_shop_test_tv3_handoff_20261119'
$env:COMMERCE_JOBS_ENABLED = 'false'
.\mvnw.cmd '-Dtest=org.example.eshop.commerce.**.*Test' test
Remove-Item Env:COMMERCE_TEST_DB_URL
python -m unittest discover -s tests/performance/orders -p 'test_*.py'
```

Giữ jobs tắt trong toàn bộ JVM kiểm thử, kể cả các Spring context được cache; không để scheduler nền giao thông báo khi suite khác đang dọn fixture. Trong terminal frontend: `npm test`, `npm run build`; khi cả server chạy DB demo riêng, đặt `DEMO_PASSWORD` rồi `npm run test:e2e`. `python scripts/commerce_http_smoke.py` là smoke mutation bổ sung có guard cô lập. Playwright dùng Chrome headless, một worker, không retry, không điều khiển tab người dùng. Tests integration có thể dọn fixture trong DB test: không dùng DB chứa lịch sử cần giữ. Bộ legacy/AI cần môi trường riêng; không tính một ca AI live skip thành pass tích hợp.

## 4. Demo COD → giao → thu → lắp → trả → hoàn

Chỉ demo chứng từ minh họa trong DB cô lập, không chuyển tiền thật. Hai browser context hoặc đăng xuất/đăng nhập lần lượt để thấy đúng ranh giới quyền.

1. **Khách:** `/cart` thêm SKU có tồn và cần lắp (seed mới dùng Sofa Modena); `/checkout` nhập địa chỉ, chọn COD và lắp đặt, xem quote rồi xác nhận tổng. Ghi lại mã đơn. Đơn lưu snapshot, giữ tồn/coupon và có deadline COD 24 giờ. Nếu phản hồi chưa rõ, retry đúng key/body đang lưu theo tài khoản; không tạo đơn mới.
2. **Nhân viên:** `/admin/orders` tìm mã, đọc đơn/ghi chú nội bộ; xác nhận rồi chuyển PROCESSING. Xác nhận hợp lệ xóa deadline. Khách không đọc được ghi chú nội bộ. Thiếu bằng chứng giao/thu/lắp thì server từ chối COMPLETED.
3. **Kho vận:** `/admin/inventory/dispatch` xuất từ kho/dòng reservation thật. `/admin/inventory/shipments` đánh dấu DELIVERED sau khi có xác nhận giao thực tế (demo minh họa). Xuất giảm on-hand và reserved, tăng fulfilled và ghi movement. Giao đủ COD chưa thu vẫn PROCESSING.
4. **Nhân viên thu:** `/admin/payments` đối chiếu khoản COD PENDING; xác nhận hai bước với mã chứng từ minh họa. Server giữ số tiền, nhân viên và UTC. Gửi lại đúng bằng chứng không thu lần hai. Không có nút khách tự đánh dấu đã thanh toán.
5. **Nhân viên lắp:** từ đơn mở `/admin/orders/{id}/aftercare`; chỉ shipment DELIVERED có chọn dịch vụ mới hoàn tất lắp. Nhập reference và xác nhận đã lắp; note/proof riêng không lộ khách. Khi đủ tiền/giao/xuất/lắp, completion policy chuyển COMPLETED cùng transaction. Retry đúng proof giữ người và thời điểm đầu.
6. **Khách trả hàng:** `/orders/{id}/returns` chọn lượng đã giao còn được trả, nhập lý do. REQUESTED chỉ giữ lượng yêu cầu, chưa cộng tồn hay hoàn tiền. Retry giữ key/body. Không thể trả vượt lượng, lặp claim hoặc đọc đơn khác.
7. **Nhân viên duyệt/nhận:** trên aftercare chọn APPROVE (hoặc REJECT với lý do riêng). Sau khi thực nhận, chọn kho đang hoạt động từ API thật, nhập từng dòng received và phần đạt điều kiện restock, xác nhận. Chỉ restock làm tăng on-hand và ghi RETURN movement; reserved không tăng. Retry đúng receipt không nhập lại lần hai. Không dùng chuyển DELIVERED → RETURNED của vận đơn để giả phiếu trả.
8. **Nhân viên hoàn từng phần:** mở liên kết hoàn tiền `/admin/orders/{id}/refunds`; chọn payment và phiếu đã RECEIVED, nhập số tiền trong ngân sách hàng thực nhận sau giảm. Phí giao/lắp không tự cộng. PENDING là yêu cầu, chưa trả tiền. Sau khi thực sự hoàn/đối chiếu (demo chứng từ minh họa), xác nhận reference hai bước. Payment gốc vẫn SUCCEEDED; không đổi đơn thành CANCELLED hay hồi sinh reservation.
9. **Khách thông báo/lịch sử:** `/notifications` đọc thông báo web đã deliver; mark-read chỉ tài khoản sở hữu, lặp giữ thời điểm đầu. Chi tiết đơn hiển thị trạng thái/tiền/phiếu trả công khai, không thấy proof, staff note, condition note hay người đối soát riêng.

Demo mất phản hồi: chặn/mất response ở trình duyệt sau request, tải lại, đăng nhập đúng actor rồi gửi lại exact attempt được lưu. Không tự đổi key/reference để thử lần nữa. Chỉ lỗi nghiệp vụ chắc chắn mới sửa bản nháp; 401/403/429/5xx/network/JSON không rõ phải giữ attempt để đối soát.

## 5. Demo expiry và vận hành thông báo

COD mới tổng >0, chưa xác nhận và chưa có bằng chứng giao/thu/hoàn mới đủ điều kiện hết hạn. Đơn cũ deadline NULL, đơn 0đ, BANK_TRANSFER và mixed payment không bị job COD tự hủy. Đơn thanh toán online (cổng SePay) có hạn riêng, do tác vụ cổng hủy sau khi hỏi SePay; xem [SEPAY_SANDBOX.md](SEPAY_SANDBOX.md#thanh-toán-online-qua-cổng-sepay-sandbox). Chuyển BANK_TRANSFER retry xóa deadline COD cũ. Browser chỉ hiển thị deadline, không quyết định giải phóng hàng.

Trong demo thường ngày dùng TTL 24 giờ đã chọn. Không sửa timestamp bằng SQL hoặc cung cấp endpoint force/backdate. Để minh họa trực tiếp trên **DB demo mới** có thể khởi động runtime riêng với TTL hợp lệ tối thiểu 60 giây trước khi tạo đơn COD mới; công bố rõ đây là cấu hình demo khác 24 giờ, sau đó khôi phục 86400. Đợi deadline rồi bấm chạy expiry trong `/admin/operations`; job vẫn recheck đủ chính sách. Integration dùng Clock injection cho expiry/race/rollback, không dùng sleep 24 giờ hay seed để giả E2E.

Hết hạn hợp lệ cùng transaction: order CANCELLED + lịch sử lý do công khai, payment PENDING → EXPIRED, trả reservation chưa xuất/lượt mã, audit hệ thống không giả user ID 0 và enqueue thông báo bền. Đơn poison dùng attempts/retry-after, không chặn toàn batch. Confirmation/dispatch/payment tranh chấp cùng order root; khoản thu thực sự đến muộn sau hủy giữ đơn CANCELLED và tạo yêu cầu hoàn đúng một lần.

Outbox là chuyển giao **nội bộ MariaDB → hộp thư web**, không gửi email/SMS. Một row lock/transaction insert inbox và đánh dấu SENT; unique outbox ID chống deliver trùng. Lỗi retry có backoff/attempts lưu DB, DEAD sau 5 lần. Nhân viên xem lỗi có kiểm soát rồi requeue DEAD với lý do; requeue có audit, không tạo thông báo đệ quy. Nút chạy thủ công trả scanned/delivered/expired/skipped/failed và không bypass guard/CSRF/quyền. Khi jobs tắt, nút explicit vẫn là thao tác staff được kiểm tra an toàn.

Không phá bảng, tắt DB hay sửa dữ liệu demo để biểu diễn lỗi. Dùng integration test failure injection cho insert inbox/audit rollback, nhiều worker, retry/restart và poison event. Redis không nằm trên đường commerce này: cache outage/hit-rate là **N/A**, không ghi “đã kiểm thử Redis fallback”.

## Demo SePay Test mode

Theo [hướng dẫn SePay](SEPAY_SANDBOX.md), chỉ dùng mô phỏng Test mode và DB cô lập:

1. Khách đặt đơn bằng SePay, kiểm tra QR/số tiền/nội dung do server tạo; không có nút tự khai đã trả.
2. SePay mô phỏng đúng giao dịch, CLI chuyển tiếp; UI tự đọc lại trạng thái, duplicate không tăng tiền. Tắt CLI rồi dùng tìm theo mã hoặc job để minh họa khôi phục callback thiếu.
3. Gửi sai tiền/mã rồi xem sự kiện cần kiểm tra; staff ghi note duyệt bất biến, original event và tiền giữ nguyên.
4. Đơn mới chưa xác nhận chỉ tự hết hạn sau30phút khi lookup API hiện tại đầy đủ và không có tiền, không có bằng chứng thu/hoàn/xuất/giao, chỉ có đúng một lần thanh toán SePay mới. Đơn nhiều lần thanh toán hoặc có sự kiện FAILED/PROCESSED đã liên kết cần nhân viên xử lý; duyệt note không bỏ guard này. API lỗi hoặc kết quả chưa đầy đủ thì hoãn. Tiền đến sau hủy tạo một yêu cầu hoàn, không giữ hàng lại.
5. Staff mở refund PENDING đủ ngân sách, gửi hoàn Sandbox có xác nhận; timeout/UNKNOWN giữ ngân sách và khóa thao tác thủ công. Đồng bộ/retry cùng intent cho tới kết quả đã xác minh. Không gửi hai đường hoàn cho một nghĩa vụ.

Để gửi hoàn cần bật `SEPAY_REFUNDS_ENABLED=true` (mặc định false) và token Test có quyền ghi.

Thiết lập worker mặc định: `SEPAY_AUTOMATION_ENABLED=true`, `SEPAY_PAYMENT_TTL_SECONDS=1800`, `SEPAY_RECONCILIATION_INTERVAL_SECONDS=60`, `SEPAY_BATCH_SIZE=5`, `SEPAY_LATE_RECONCILIATION_HOURS=72`. Cờ scheduler chung vẫn có hiệu lực; thiếu API token không được coi là không có giao dịch. Sandbox hoàn hoạt động không chứng minh tài khoản thật đã được mở quyền hoàn.

## Nghiệm thu bổ sung ngày25/11/2026

Tại mốc25/11, bản commerce/SePay đã chạy Java 252 ca (251 đạt, 1 ca AI live tùy chọn bỏ qua), đủ 18 lớp integration MariaDB; React 186/186 trong 17 file; công cụ vận hành 42/42. Gói React+Spring Boot JAR khi đó build thành công. Đây là bằng chứng cục bộ, chưa phải GitHub Actions.

Luồng SePay Sandbox thật đã khôi phục một lệnh hoàn bằng đúng intent/khóa đã lưu, nhận SUCCEEDED và cập nhật refund nội bộ SUCCEEDED. Tra cứu provider độc lập xác minh đúng mã hoàn, UUID giao dịch, số tiền/VND; không có tiền thật. `original_reference` null được xử lý bằng UUID khớp chính xác, còn tham chiếu có giá trị sai bị từ chối. Timeout/UNKNOWN giữ ngân sách và khóa gửi ban đầu, không mở lại đường thủ công.

Chrome trên JAR cuối, sau hai sửa lỗi khôi phục UI, đã đạt 10/10 (exit 0, khoảng 1,1 phút). Xem [hướng dẫn SePay](SEPAY_SANDBOX.md). Kết quả19/11 bên dưới là lịch sử, không dùng thay số liệu25/11; không công khai token, khóa gửi hoàn hoặc định danh giao dịch cụ thể.

## Nghiệm thu tích hợp Đơn hàng – Nội dung & AI ngày26/11/2026

Java290ca:289đạt và1ca AI legacy live tùy chọn bỏ qua; đủ20lớp integration MariaDB đã chạy. React194/194, công cụ vận hành60/60. JAR React+Spring Boot đã build với metadata schemaV001–V014/49bảng. OpenAPI1.9.0 gồm71operations, chỉ thêm4đường vector vào contract hiện có. Đây là kiểm chứng cục bộ, không phải một hosted GitHub Actions run.

Trên JAR mới với DB demo49bảng riêng, Gemini đã index3sản phẩm công khai, recommendations dùng semantic retrieval và chat trả lời bằng model thật. Giá/tồn của mọi nguồn trả về được đối chiếu đúng catalog hiện hành; không đưa khóa, định danh sản phẩm hoặc raw body vào tài liệu. Key check riêng đã nhận HTTP200 và đúng768giá trị. Các bằng chứng này khác với HTTP fixture hoặc vector giả dùng để kiểm tra backup.

Recovery thực giữ nguyên cả hai thế hệ schema: fixture nativevector49bảng khớp schema/count/rowdigest sau restore; một backup tin cậy version1 cũ khôi phục đúng47bảng/4dòng vào DB test mới, không tự migrate. Xem [backup/restore](BACKUP_RESTORE.md).

Bộ Chrome12/12 đã đạt trên JAR đóng gói trong khoảng1,3phút, gồm10ca cũ và2ca COD/SePay thu–hoàn một phần–dashboard–review. Kiểm tra live vector OpsUI+GeminiChat riêng trên desktop/mobile cũng đạt, không pageerror hoặc overflow; model chat `gemini-3.5-flash-lite` trả về3nguồn sản phẩm với giá/tồn hiện hành đã đối chiếu. Kết quả Chrome10/10 ngày25/11 phía trên là bằng chứng lịch sử riêng.

## 6. Đo hiệu năng và bằng chứng bàn giao ngày19/11 (lịch sử)

[Harness](../tests/performance/orders/README.md) chỉ loopback, session/CSRF thật, không lưu raw body/cookie/token/password. Dataset SQL lớn chỉ cho DB được tạo mới có tên chính xác đã cho phép; có kiểm tra `DATABASE()`, schema và lịch sử rỗng. Dữ liệu này phục vụ tải GET, không được gọi là bằng chứng đặt/thu/giao/hoàn E2E.

Đã đo trong quiet window root xác nhận sau khi mọi build/E2E dừng; [báo cáo 19/11](performance/ORDERS_READ_PERFORMANCE_2026-11-19.md) giữ dataset/hardware/worker/think-time/jobs/pool thực. Hai lượt cùng 1.000 đơn/3.000 dòng/1.003 SKU, mỗi lượt 4 workers × 50 rounds × 8 GET = 1.600 requests, 0 lỗi. P95 tổng **40,150 → 43,508 ms**, RPS **83,915 → 80,923** sau ba index; **không cải thiện HTTP latency**. EXPLAIN bỏ filesort ở các trang đầu được chỉ rõ, trang sâu OFFSET 900 vẫn full scan/filesort. Hikari 202 mẫu/lượt: max cấu hình 10, observed active cao nhất 3/awaiting 0, không suy max liên tục hay năng lực production. Kết quả 17/11 trên 23 đơn có thể trùng Vitest, không dùng làm phép so index/cache với dataset/profile hôm nay.

Kết quả đã xác nhận trong phiên bàn giao:

- **Java:** 180 tests, **179 pass / 1 skip** (live Gemini chưa cấu hình), không lỗi; [log cuối](../target/tv3-ops-full-final.log) báo BUILD SUCCESS lúc 10:48:46 ngày 19/11/2026. Surefire tắt workers tập trung; các Spring Boot context cũ có TestPropertySource tắt jobs để không tranh chấp fixture. Ca guard mặc định đã thấy RED trước khi sửa và GREEN sau sửa. Integration commerce dùng MariaDB test thật; tổng regression có môi trường legacy riêng, không nạp legacy lên schema commerce.
- **React:** **142/142 tests** trong **13 files**; build production **63 modules** thành công.
- **Schema:** **47 bảng**, **22 kiểm tra hành vi** với V008 đã pass, các fixture đều rollback; V009 chỉ thêm index, không thêm bảng. EXPLAIN trước/sau ghi metadata ba index đọc thực tế trên DB performance.
- **Performance harness:** **15/15 tests**, gồm loopback session/CSRF/redirect và guard/redaction/statistics; Python syntax và scoped whitespace checks pass. Hai lượt HTTP load **3.200/3.200 thành công**, 0 lỗi, báo cáo giữ cả p95 xấu hơn sau index như trên.
- **Chrome:** **7/7 pass trong 53,5 giây**, gồm 6 kịch bản cũ + kịch bản mới COD → xác nhận/xuất/giao/thu → lắp → khách trả một phần → duyệt/nhận/restock → hoàn thủ công → thông báo khách; [log cuối](../target/tv3-ops-e2e-final.log). Kịch bản mới chạy 10,3 giây, gọi API nghiệp vụ thật và UI trên Java/MariaDB demo, có mất phản hồi/reload/replay và kiểm tra privacy; không SQL để giả bằng chứng thu/giao/trả. Rerun dùng Modena cần lắp, Oslo không bắt buộc lắp, không reset tồn. Smoke HTTP riêng không cộng vào số test đã xác nhận này.

Các log trong `target/` là artifact cục bộ được Git bỏ qua; khi tái lập trên máy mới phải tạo log mới. Báo cáo performance JSON được giữ trong repository. Một ca live Gemini skip được ghi tách biệt, không tính là pass tích hợp AI/provider.

## 7. Xử lý sự cố và ranh giới còn lại

- **Schema validation/unknown column/table:** kiểm tra đúng DB_URL và V002–V012. Không chạy `ddl-auto=update`, V001 hoặc seed reset để chữa DB có lịch sử. Startup không tự migrate.
- **401/403/CSRF:** lấy session/CSRF mới cùng cookie jar; kiểm tra actor/role trong DB. Không tắt CSRF hay cho customer vào admin. Giữ nguyên thao tác chưa rõ kết quả qua đăng nhập lại.
- **409 checkout/state/stock:** tải state/quote server và đối chiếu trước khi đổi nội dung. Dòng đã xuất/giao không được hủy như chưa xuất. Không cập nhật trực tiếp orders/payments/inventory để qua điều kiện.
- **Không COMPLETED:** xem thiếu khoản thu ròng, giao từng dòng, movement xuất kho, reservation còn lại hoặc lắp đặt. DELIVERED không chứng minh đã thu COD; phí lắp bằng 0 không chứng minh không chọn dịch vụ.
- **Không có thông báo:** xem jobs enabled và outbox pending/retry/dead ở operations; chạy explicit nếu jobs tắt, kiểm tra lỗi/next attempt rồi retry DEAD có lý do. Không lộ body lỗi DB/ghi chú nội bộ cho khách.
- **Expiry không hủy:** kiểm tra deadline UTC, trạng thái, method/provider và bằng chứng giao/thu/hoàn; NULL không tự backfill. Không ép hủy khi có tiền/stock evidence; xử lý qua quy trình nhân viên.
- **Pool awaiting tăng:** giữ report và EXPLAIN đúng dataset/route/filter; kiểm tra transaction khóa dài và background load. Snapshot là mẫu thời điểm, không phải max liên tục; không tăng pool/index tùy tiện.
- **Chứng chỉ doanh nghiệp:** có thể dùng `NODE_OPTIONS=--use-system-ca` hoặc truststore Windows cho Maven trong terminal phù hợp. Không tắt TLS verification.
- **Legacy/AI:** chạy context/schema riêng; commerce không yêu cầu JWT/Gemini. Full Java regression dùng `LEGACY_TEST_DB_URL` riêng cho test legacy có guard và tạo/xóa entity schema; không đặt create-drop toàn cục. Module Tài khoản & Bảo mật/Catalog/Nội dung & Phân tích đầy đủ, đặt lịch/bảo hành Kho vận và triển khai production vẫn cần nghiệm thu riêng; adapter/bridge không chứng minh các module đó đã hoàn thành. Workflow CI và công cụ recovery/demo nằm ở các tài liệu20/11 phía trên; không coi kiểm tra workflow cục bộ là một hosted run đã đạt.

**Đã hỗ trợ trong phạm vi không cần sandbox:** nghiệp vụ DB thật và UI quyền thật; chứng từ thu/hoàn do staff đối chiếu; COD expiry; web notifications; giao/lắp/nhận trả/restock; retry/idempotency và ngân sách hoàn. Demo trên DB cô lập có thể dùng chứng từ minh họa, phải nói rõ không có tiền thật.

**Ranh giới tích hợp:** dùng [SePay Test mode](SEPAY_SANDBOX.md) cho HMAC Webhook, API đối soát, job có điều kiện và thực thi hoàn Sandbox; không dùng VNPAY. Production và SMTP/email thật chưa triển khai. Không có khóa ngân hàng/SMTP thì không tuyên bố gửi email, chuyển khoản hay hoàn online thành công. Không có Redis dependency trong commerce hiện tại; không cần cài Redis để demo phần này.

Cập nhật21/11: [hướng dẫn in đơn/lưu PDF và xuất CSV](ORDER_PRINT_AND_CSV.md), [contract tính năng](api/ORDER_DOCUMENTS_CONTRACT.md), [OpenAPI](api/commerce-openapi.yaml). Bản in dùng hộp thoại trình duyệt; CSV lấy toàn bộ bộ lọc staff đã áp dụng, giới hạn 5.000 đơn, ngày đặt tính theo UTC+07. Đợt này không thêm bảng/migration; kết quả kiểm thử mới chờ tích hợp xác nhận, không dùng số liệu19/11 ở trên thay thế.
