# Kịch bản thuyết trình đồ án Nếp Nhà

> Kịch bản tham khảo cho buổi trình bày khoảng 12–15 phút. Thay phần trong `[ngoặc vuông]` bằng thông tin thật của nhóm. Khi bảo vệ, mở đúng file và giải thích một luồng mà giảng viên chọn; không chỉ đọc nội dung.

## 1. Mở đầu và tóm tắt dự án (1–2 phút)

**Người trình bày:**

> “Em/chúng em xin trình bày đồ án Nếp Nhà, một hệ thống thương mại điện tử chuyên bán nội thất. Người dùng có thể xem và lọc sản phẩm, quản lý giỏ hàng, tạo đơn, thanh toán và theo dõi đơn. Nhân viên và quản trị viên có các chức năng quản lý phù hợp với vai trò.
>
> Frontend được xây dựng bằng React và Vite; backend là Spring Boot cung cấp REST API; dữ liệu chính lưu ở MariaDB, Redis được dùng cho một số chức năng cache. Đây là một ứng dụng monolith ở backend, không phải microservices. Mã nguồn Java chủ yếu được tổ chức theo nghiệp vụ như `catalog`, `cart`, `order`, `payment`, `security`, rồi chia controller/service/repository ở trong các feature.
>
> Cấu hình và hướng dẫn chạy nằm trong README. Có thể chạy stack local bằng script phát triển hoặc chạy các service qua Docker Compose.”

Mở [README.md](README.md), [CommerceApplication.java](src/main/java/org/example/eshop/commerce/CommerceApplication.java) và [docker-compose.yml](docker-compose.yml) khi cần chỉ ra công nghệ, entry point và cách chạy.

## 2. Kiến trúc và cách dữ liệu đi qua hệ thống (1 phút)

> “Một request thường đi từ trang React, qua API client, đến REST Controller. Controller nhận và kiểm tra đầu vào cơ bản, gọi Service để xử lý nghiệp vụ; Service phối hợp Repository hoặc adapter để đọc/ghi dữ liệu. Response thường được trả bằng DTO/view thay vì đưa nguyên entity ra API.
>
> Đây là tổ chức theo nghiệp vụ có phân tầng, nhưng chưa phải Clean Architecture thuần. Một số phần dùng repository/port và adapter; một số phần dùng JDBC trực tiếp để kiểm soát truy vấn và transaction.”

Ví dụ:

- Catalog: [PublicCatalogController.java](src/main/java/org/example/eshop/commerce/catalog/PublicCatalogController.java) → [PublicCatalogService.java](src/main/java/org/example/eshop/commerce/catalog/PublicCatalogService.java) → `PublicCatalogRepository`.
- Checkout: [CheckoutApiController.java](src/main/java/org/example/eshop/commerce/order/CheckoutApiController.java) → [CheckoutService.java](src/main/java/org/example/eshop/commerce/order/CheckoutService.java) → `OrderRepository` và các port/adapters.

## 3. Các luồng hoạt động chính

### Luồng A — Xem, tìm và lọc sản phẩm (1 phút)

1. Người dùng mở trang danh mục hoặc tìm kiếm. [SalePage.jsx](frontend/src/features/catalog/SalePage.jsx) gọi các API `/catalog/facets`, `/catalog/categories` và `/catalog/products`.
2. [PublicCatalogController.java](src/main/java/org/example/eshop/commerce/catalog/PublicCatalogController.java):
   - `facets()` lấy các bộ lọc có thể dùng.
   - `categories()` lấy danh mục.
   - `products(filters)` nhận từ khóa, bộ lọc, sắp xếp và phân trang.
   - `product(slug)` lấy chi tiết một sản phẩm.
3. [PublicCatalogService.java](src/main/java/org/example/eshop/commerce/catalog/PublicCatalogService.java):
   - `facets()` và `categories()` lấy dữ liệu danh mục/bộ lọc.
   - `products(filters)` chuẩn hóa và kiểm tra bộ lọc, gọi repository lấy trang sản phẩm, sau đó đọc tồn khả dụng.
   - `product(slug)` lấy chi tiết, biến thể và tồn kho; sản phẩm không tồn tại thì trả lỗi 404.

**Câu chuyển:** “Trang sản phẩm hiển thị giá và tồn kho để khách tham khảo; giỏ hàng vẫn kiểm tra lại tình trạng SKU và số lượng khi thêm.”

### Luồng B — Thêm và quản lý giỏ hàng (1 phút)

1. [CartPage.jsx](frontend/src/features/cart/CartPage.jsx) dùng [cartApi.js](frontend/src/features/cart/cartApi.js): `get()`, `add(variantId, quantity)`, `update(id, quantity)`, `remove(id)` hoặc `clear()`.
2. [CartApiController.java](src/main/java/org/example/eshop/commerce/cart/CartApiController.java) nhận các endpoint tương ứng; ví dụ `add()` gọi service với `variantId` và `quantity`.
3. [DbCartService.java](src/main/java/org/example/eshop/commerce/cart/DbCartService.java):
   - `get()` đọc giỏ hiện hành.
   - `add()`, `update()`, `remove()` và `clear()` thay đổi giỏ trong transaction.
   - `checkIncrease()` kiểm tra SKU còn hoạt động và số lượng tăng không vượt tồn khả dụng.
   - `merge()` gộp giỏ khách vào giỏ tài khoản sau khi đăng nhập.

Giỏ khách được nhận diện bằng guest identity; việc gộp giỏ được gọi từ [LoginPage.jsx](frontend/src/features/auth/LoginPage.jsx) qua `merge()` → `api.mergeCart()` → `CartApiController.merge()` → `DbCartService.merge()`. Controller xóa guest identity sau khi gộp thành công.

### Luồng C — Đăng ký và đăng nhập local (1 phút)

**Đăng ký:**

1. [RegisterPage.jsx](frontend/src/features/auth/RegisterPage.jsx), hàm `submit()`, thu thập và kiểm tra dữ liệu ở giao diện.
2. [apiClient.js](frontend/src/lib/apiClient.js), `register(details)`, gửi `POST /api/session/register`.
3. [RegistrationController.java](src/main/java/org/example/eshop/commerce/security/RegistrationController.java), `register()`, gọi [RegistrationService.java](src/main/java/org/example/eshop/commerce/security/RegistrationService.java), `register()`.
4. Service kiểm tra username/email/mật khẩu, báo lỗi nếu dữ liệu sai hoặc trùng; nếu hợp lệ thì tạo user, gán role CUSTOMER, mã hóa mật khẩu bằng `PasswordEncoder`, lưu thông tin xác thực và audit log. Người dùng được đưa về trang đăng nhập; đăng ký không tự động đăng nhập.

**Đăng nhập local:**

1. [LoginPage.jsx](frontend/src/features/auth/LoginPage.jsx), `submit()`, gọi `api.login(username, password)`.
2. [apiClient.js](frontend/src/lib/apiClient.js), `login()` gửi request đến `/api/session/login` và gửi kèm CSRF token khi cần.
3. [CommerceSecurityConfiguration.java](src/main/java/org/example/eshop/commerce/security/CommerceSecurityConfiguration.java) cấu hình `formLogin` tại `/api/session/login`. Spring Security nạp user qua `commerceUserDetailsService`, xác minh mật khẩu bằng password encoder; thành công trả `SessionController.sessionView(...)`, sai thông tin xác thực trả 401.
4. Frontend cập nhật session, xác định trang đích theo role, rồi gộp giỏ khách nếu cần.

### Luồng D — Đăng nhập Google (45 giây)

1. Nút Google trong [LoginPage.jsx](frontend/src/features/auth/LoginPage.jsx) chuyển trình duyệt đến `/oauth2/authorization/google`.
2. [GoogleOAuthConfiguration.java](src/main/java/org/example/eshop/commerce/security/GoogleOAuthConfiguration.java) đăng ký Google OIDC; cấu hình OAuth được bật khi có client credentials và cờ cấu hình phù hợp.
3. Spring Security xác thực với Google rồi gọi [GoogleLoginSuccessHandler.java](src/main/java/org/example/eshop/commerce/security/GoogleLoginSuccessHandler.java), `onAuthenticationSuccess()`.
4. Handler gọi [GoogleAccountService.java](src/main/java/org/example/eshop/commerce/security/GoogleAccountService.java), `authenticate(identity)`. Service kiểm tra danh tính/email đã xác minh, tìm liên kết Google có sẵn hoặc tạo tài khoản CUSTOMER; nếu email đã thuộc tài khoản khác thì báo xung đột.
5. Handler lưu authentication vào HTTP session và chuyển về frontend. [App.jsx](frontend/src/App.jsx) tải `/api/session`, sau đó xử lý kết quả OAuth và gộp giỏ.

### Luồng E — Xem trước và đặt hàng (2 phút)

1. [CheckoutPage.jsx](frontend/src/features/checkout/CheckoutPage.jsx) nạp giỏ và địa chỉ; người dùng chọn địa chỉ, phương thức thanh toán, mã giảm giá và dịch vụ lắp đặt.
2. Khi bấm **Xem trước đơn hàng**, `preview()` tạo request rồi gọi [checkoutApi.js](frontend/src/features/checkout/checkoutApi.js), `quote(body)`.
3. [CheckoutApiController.java](src/main/java/org/example/eshop/commerce/order/CheckoutApiController.java), `quote()`, gọi [CheckoutQuoteService.java](src/main/java/org/example/eshop/commerce/order/CheckoutQuoteService.java), `quote()` → `calculate()`.
4. `calculate()` kiểm tra địa chỉ thuộc user, giỏ còn hoạt động và không rỗng, SKU còn bán và đủ tồn kho, coupon còn lượt; server tự tính giá, giảm giá, phí giao/lắp đặt và tổng tiền. Server tạo `quoteFingerprint` để phát hiện dữ liệu thay đổi. Xem trước chưa tạo đơn và chưa giữ tồn kho.
5. Khi bấm **Đặt hàng**, [CheckoutPage.jsx](frontend/src/features/checkout/CheckoutPage.jsx), `place()`, tạo và lưu idempotency key cùng nội dung request, rồi gọi `checkoutApi.place(attempt)`.
6. [CheckoutApiController.java](src/main/java/org/example/eshop/commerce/order/CheckoutApiController.java), `order()`, gọi [CheckoutService.java](src/main/java/org/example/eshop/commerce/order/CheckoutService.java), `place()`.
7. `place()` chạy trong transaction `READ_COMMITTED`; kiểm tra người dùng, key và fingerprint; khóa các dữ liệu liên quan; tạo order và snapshot, giữ tồn kho, tạo khoản thanh toán, ghi lịch sử/thông báo và chuyển giỏ sang trạng thái đã đặt. Nếu báo giá đã đổi, server trả `QUOTE_CHANGED` để khách xem lại và xác nhận lại.
8. Nếu frontend mất phản hồi, nó giữ nguyên key và request để retry an toàn. Cùng key/cùng request trả lại cùng đơn; dùng lại key với nội dung khác trả 409.

### Luồng F — Thanh toán và xác nhận SePay (1 phút)

1. Sau khi có đơn, [PaymentPage.jsx](frontend/src/features/payments/PaymentPage.jsx) gọi [paymentApi.js](frontend/src/features/payments/paymentApi.js), `summary(orderId)` để tải tình trạng thanh toán.
2. Khi tạo yêu cầu mới, `PaymentPage.create()` → `paymentApi.create()` → [PaymentApiController.java](src/main/java/org/example/eshop/commerce/payment/PaymentApiController.java), `create()` → [PaymentService.java](src/main/java/org/example/eshop/commerce/payment/PaymentService.java), `create()`. Service kiểm tra quyền sở hữu, trạng thái order, phương thức và idempotency key trước khi tạo khoản thanh toán.
3. Với SePay Sandbox, webhook vào [SePayWebhookController.java](src/main/java/org/example/eshop/commerce/payment/SePayWebhookController.java), `receive()`: giới hạn kích thước payload, xác minh chữ ký, parse giao dịch rồi gọi [SePayEventService.java](src/main/java/org/example/eshop/commerce/payment/SePayEventService.java), `process()`.
4. `process()` kiểm tra giao dịch có khớp mã, số tiền, tài khoản và trạng thái không; event được lưu để chống xử lý lặp. Giao dịch hợp lệ mới cập nhật payment thành công. Đây là môi trường Sandbox, không phải tích hợp nhận tiền production.
5. Với xác nhận chuyển khoản thủ công, nhân viên dùng endpoint admin; [PaymentService.java](src/main/java/org/example/eshop/commerce/payment/PaymentService.java), `confirm()`, kiểm tra bằng chứng và quyền nhân viên trước khi cập nhật.

### Luồng G — Xem và hủy đơn hàng (45 giây)

1. [CustomerOrderApiController.java](src/main/java/org/example/eshop/commerce/order/CustomerOrderApiController.java), `list()`/`detail()`, gọi [OrderQueryService.java](src/main/java/org/example/eshop/commerce/order/OrderQueryService.java), `list()`/`detail()`. Service chỉ truy vấn đơn của người dùng hiện tại; dữ liệu đơn của người khác không được trả ra.
2. Khi khách hủy, controller gọi [OrderCancellationService.java](src/main/java/org/example/eshop/commerce/order/OrderCancellationService.java), `cancel()`. Service kiểm tra lý do/trạng thái, giải phóng tồn kho, xử lý khoản thu/hoàn tiền, đóng shipment/coupon nếu phù hợp, đổi trạng thái và ghi lịch sử/audit.
3. Nếu đơn đã xuất giao hoặc trạng thái không cho hủy, backend trả conflict thay vì thực hiện thay đổi trái nghiệp vụ.

## 4. Kiểm thử, tài liệu và triển khai (1 phút)

> “Nhóm có Java unit/integration tests và frontend tests. Ví dụ `CheckoutTransactionTest` kiểm tra request lặp, báo giá cũ, cạnh tranh tồn kho/coupon, quyền truy cập và rollback khi một bước ghi thất bại. API có OpenAPI và Postman Collection; README có hướng dẫn chạy bằng script và Docker Compose.”

Khi demo, mở:

- [CheckoutTransactionTest.java](src/test/java/org/example/eshop/commerce/CheckoutTransactionTest.java), đặc biệt các test `placeSnapshotsReservesAndReplaysWithoutConvertingNewCart`, `competingOrdersCannotOversellOrOverspendCoupon` và `failedSnapshotInsertRollsBackOrderCouponPaymentAndInventory`.
- [OpenAPI](docs/api/commerce-openapi.yaml) và [Postman Collection](docs/api/nep-nha.postman_collection.json).
- [Hướng dẫn chạy](docs/HUONG_DAN_CHAY_DU_AN.md). Dùng `.env.example` làm mẫu, không trình chiếu hoặc chia sẻ mật khẩu thật trong `.env`.

## 5. Câu hỏi có thể gặp và câu trả lời mẫu

### Vì sao project không phải microservices?

> “Các nghiệp vụ chạy trong một ứng dụng Spring Boot và được đóng gói/chạy cùng backend, nên đây là monolith được chia package theo nghiệp vụ. Tách package hoặc dùng nhiều container hạ tầng không tự biến ứng dụng thành microservices.”

### Project có bao nhiêu entity? Quan hệ JPA được ánh xạ thế nào?

> “Trong source hiện tại có ba lớp `@Entity`: `CartEntity`, `CartItemEntity` và `CouponEntity`. Nhiều bảng khác được truy cập bằng JDBC/SQL. Các entity hiện có chưa khai báo `@OneToMany`/`@ManyToOne`; vì vậy nhóm phân biệt quan hệ khóa ngoại trong schema với quan hệ object đã ánh xạ bằng JPA. Đây là điểm nhóm cần cải thiện nếu tiêu chí yêu cầu thể hiện quan hệ JPA rõ hơn.”

Ví dụ: [CartEntity.java](src/main/java/org/example/eshop/commerce/cart/CartEntity.java), [CartItemEntity.java](src/main/java/org/example/eshop/commerce/cart/CartItemEntity.java), [CouponEntity.java](src/main/java/org/example/eshop/commerce/promotion/CouponEntity.java). Không nói rằng mọi bảng `users`, `products`, `orders` đều là JPA entity nếu đang được đọc/ghi qua JDBC.

### Vì sao dùng DTO thay vì trả trực tiếp entity?

> “DTO giới hạn dữ liệu đưa ra API, tránh lộ trường nội bộ và giảm phụ thuộc giữa response với schema. Ví dụ cart trả `CartView`; danh sách/chi tiết sản phẩm trả các record response do service/repository tổng hợp.”

### `READ_COMMITTED` có nghĩa gì? Vì sao cần thêm lock?

> “Trong `READ_COMMITTED`, một câu SQL không đọc dữ liệu mà transaction khác chưa commit, nên tránh dirty read. Nhưng hai lần đọc trong cùng transaction vẫn có thể thấy giá trị khác nhau. Mức isolation này không tự ngăn mọi trường hợp đặt trùng hoặc oversell, nên checkout còn dùng idempotency key và khóa các hàng liên quan như user/cart/coupon/tồn kho.”

### Bỏ `@Transactional` khỏi checkout thì sao?

> “Đặt hàng gồm nhiều lần ghi liên quan. Nếu một thao tác sau thất bại mà các thao tác trước đã commit riêng, có thể còn order nhưng thiếu địa chỉ, payment hoặc reservation. Transaction cho phép rollback nhóm thay đổi database khi lỗi phù hợp xảy ra. Test rollback trong `CheckoutTransactionTest` kiểm chứng đúng trường hợp này.”

### Khi nào trả 400, 401, 403, 404, 409?

> “400 là request sai hoặc validation thất bại; 401 là chưa đăng nhập hoặc sai thông tin đăng nhập; 403 là không đủ quyền hoặc CSRF sai; 404 là tài nguyên không tồn tại/không thuộc quyền truy cập; 409 là xung đột trạng thái như hết hàng, quote thay đổi hoặc idempotency key dùng với dữ liệu khác.”

Xem [CommerceException.java](src/main/java/org/example/eshop/commerce/common/CommerceException.java), [CommerceExceptionHandler.java](src/main/java/org/example/eshop/commerce/common/CommerceExceptionHandler.java) và [CommerceSecurityConfiguration.java](src/main/java/org/example/eshop/commerce/security/CommerceSecurityConfiguration.java).

### JWT khác session thế nào? Nhóm chọn cách nào?

> “JWT thường được client gửi trong header Authorization và server xác thực token mỗi request. Session giữ trạng thái đăng nhập ở server, trình duyệt gửi cookie session. Project dùng session cookie `JSESSIONID`, không dùng JWT cho đăng nhập người dùng; các request thay đổi dữ liệu còn cần CSRF token. Cách này phù hợp với ứng dụng web hiện tại và server có thể hủy session khi logout.”

### Nếu hỏi về `LAZY`, `EAGER` hoặc lỗi N+1?

> “LAZY tải quan hệ khi cần; EAGER tải sớm hơn. N+1 là truy vấn ban đầu lấy danh sách nhưng sau đó phát sinh thêm một truy vấn cho từng dòng. Các entity hiện tại chưa khai báo quan hệ JPA nên nhóm không khẳng định đã cấu hình fetch strategy. Ở các luồng JDBC, nhóm kiểm soát truy vấn bằng SQL; muốn kết luận N+1 cần kiểm tra truy vấn thực tế.”

### AI đã giúp gì, có sai ở đâu và nhóm sửa thế nào?

> “Nhóm phải trình bày một ví dụ có thật theo cấu trúc: AI được dùng để hỗ trợ việc gì; đề xuất nào chưa đúng; nhóm phát hiện bằng cách đọc code/test ra sao; sửa thế nào và kiểm chứng bằng test nào.”

**Không bịa ví dụ AI hoặc lịch sử Git.** Điền nội dung này từ nhật ký thực tế của nhóm:

- Công cụ và mục đích: `[điền sự thật]`
- Gợi ý sai/thiếu: `[điền ví dụ đã kiểm chứng]`
- Cách nhóm phát hiện và sửa: `[điền commit/test liên quan]`

### Nếu được yêu cầu sửa code trực tiếp?

> “Em sẽ hỏi rõ yêu cầu và dữ liệu đầu vào/đầu ra trước, tìm controller/service/repository liên quan, sửa ở tầng phù hợp, thêm test cho trường hợp thành công và lỗi, rồi chạy test nhỏ nhất bao phủ thay đổi.”

Các bài nên tự luyện **không dùng AI**: thêm validation và kiểm tra lỗi 400; thêm tìm kiếm có phân trang/sắp xếp; đổi quyền endpoint; viết truy vấn repository; thêm handler cho exception trong `@RestControllerAdvice`.

## 6. Kết thúc (20 giây)

> “Tóm lại, điểm chính của hệ thống là các luồng mua hàng được kiểm tra ở backend, đặc biệt là báo giá, tồn kho, idempotency và transaction của checkout. Nhóm cũng ghi nhận phần JPA relationship còn hạn chế vì nhiều nghiệp vụ truy cập dữ liệu bằng JDBC. Em/chúng em sẵn sàng mở một luồng cụ thể để giải thích sâu hơn.”

## Ghi chú chuẩn bị nội bộ — không đọc nguyên văn khi thuyết trình

- Mỗi thành viên cần tự chạy project, đăng nhập bằng từng role demo, thử luồng mua hàng và biết mở các file nêu trên.
- Chạy thử Postman Collection và test trước buổi bảo vệ; chuẩn bị dữ liệu demo ổn định.
- Kiểm tra nhật ký AI, báo cáo tự đánh giá và lịch sử commit có thật; rubric chấm minh bạch và mức độ hiểu của từng thành viên.
- Tập trình bày ngắn gọn; nếu không chắc một chi tiết, nói rõ phần mình biết và mở code để kiểm tra, không đoán.
