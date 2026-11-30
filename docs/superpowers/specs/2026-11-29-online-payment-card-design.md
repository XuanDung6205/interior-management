# Thanh toán online qua Cổng thanh toán SePay (Sandbox): thẻ, QR, QR NAPAS

Ngày: 29/11/2026. Người yêu cầu: TV3 (duc150905).

## Mục đích

Trang đặt hàng đang có ba lựa chọn, trong đó "Chuyển khoản ngân hàng" chỉ là bản
demo xác nhận tay. Người dùng muốn còn đúng hai cách trả tiền:

- **Thanh toán khi nhận hàng (COD)**
- **Thanh toán online** qua trang SePay, khách chọn **Thẻ**, **Quét mã QR** hoặc **QR NAPAS**

## Mục tiêu

1. Bỏ "Chuyển khoản ngân hàng": không hiện ở trang đặt hàng và trang tạo lại
   khoản thu; server từ chối tạo mới `BANK_TRANSFER`.
2. Thanh toán online đi qua trang cổng SePay Sandbox với ba phương thức: thẻ,
   QR chuyển khoản, QR NAPAS. Khách trả ở trang SePay rồi quay về trang thanh
   toán của đơn.
3. Luồng QR cũ (SePay QR + webhook HMAC) không tạo mới nữa (trừ khi bật
   `commerce.payments.sepay.accept-new`), nhưng đơn cũ vẫn xem, xác nhận qua
   webhook, đối soát và hoàn tiền được như trước.
4. Đơn chỉ được ghi "Đã thu tiền" khi server xác minh được với SePay.

## Không làm

- Không có ô nhập số thẻ trong web; số thẻ, CVV không đi qua server của mình.
- Không gọi môi trường Production, không dùng tiền thật.
- Web không tự vẽ QR cho thanh toán online; QR do trang SePay hiển thị.
- Đợt này không tự hủy đơn online quá hạn và không hoàn tiền online qua API.

## Những điều không được xảy ra

- Khách quay về từ `success_url` mà đơn tự thành đã thu khi chưa xác minh.
- Kiểm tra lặp làm ghi thu hai lần.
- Kết quả sai số tiền hoặc sai mã đơn vẫn được ghi thu.
- Khóa bí mật lọt vào Git, frontend, log.
- Đơn cũ trả bằng chuyển khoản thủ công hoặc QR webhook không xem hoặc không đối soát được nữa.

## Kết quả bước thử (29/11/2026)

- Cổng thanh toán Sandbox của tài khoản đã bật `CARD`, `BANK_TRANSFER`, `NAPAS_BANK_TRANSFER`.
- Trả thẻ thử 100.000đ **thành công** trên trang SePay.
- `GET https://pgapi-sandbox.sepay.vn/v1/order/detail/{order_invoice_number}` (Basic
  `merchant:secret`) trả `data.order_status="CAPTURED"`, `order_amount="100000.00"`,
  `order_currency="VND"` và `data.transactions[]` có `payment_method="CARD"`,
  `transaction_type="PAYMENT"`, `transaction_status="APPROVED"`, `id`.
- Trang thanh toán **bị tường lửa SePay chặn (403)** khi địa chỉ quay về là
  `http://127.0.0.1…`; bỏ địa chỉ quay về thì mở được.
- Thời gian trong phản hồi không cùng múi giờ giữa các trường; không dùng làm giờ thu.
- IPN chỉ gửi tới địa chỉ công khai, chưa cấu hình và chưa thử.
- Thử QR trên trang cổng (29/11/2026): với `payment_method=BANK_TRANSFER`, trang hiện
  QR của ngân hàng giả lập "ACMEBank" và nút **Giả lập thanh toán**; bấm nút thì
  API trả `CAPTURED`, giao dịch `BANK_TRANSFER` `APPROVED`. Không dùng app ngân hàng thật.
- Chưa thử: QR NAPAS, gửi form `POST /v1/checkout/init` do chính server ký, thẻ bị từ chối, khách hủy.

## Các cách đã cân nhắc

| Cách | Nội dung | Được / mất |
| --- | --- | --- |
| **A (đã chọn 29/11, sau khi thử QR trên cổng)** | Thẻ, QR, QR NAPAS đều qua cổng SePay | Một bộ tích hợp, một cách xác nhận; luồng QR webhook chỉ còn cho đơn cũ |
| B (chọn ban đầu) | Giữ QR webhook, thêm thẻ qua cổng | Hai bộ khóa, hai cách xác nhận |
| C | Tự làm form thẻ | Loại: không an toàn |

## Thiết kế

### Giao diện

- Bước "Phương thức thanh toán": hai lựa chọn COD và **Thanh toán online**
  (ẩn khi chưa cấu hình khóa cổng).
- Đơn online: trang thanh toán có ba nút **Thẻ**, **Quét mã QR**, **QR NAPAS**; mỗi
  nút gửi form đã ký sang `https://pay-sandbox.sepay.vn/v1/checkout/init` với
  `payment_method` tương ứng (`CARD`, `BANK_TRANSFER`, `NAPAS_BANK_TRANSFER`). Trang của đơn đọc trạng thái
  từ server, đang chờ xác minh thì hiện đúng như vậy.

### Server

- Giá trị API mới `ONLINE`; trong DB là `method='GATEWAY'`,
  `provider='SEPAY_PG_SANDBOX'` (ràng buộc hiện có đã cho phép, dự kiến không
  cần migration). Mã đơn gửi sang SePay sinh từ id khoản thu, không tái sử dụng. Một khoản thu online dùng chung cho cả ba nút; phương thức chỉ quyết định trường `payment_method` của form.
- Server tạo các trường form và chữ ký HMAC-SHA256; thứ tự trường theo SDK chính
  thức của SePay. Chỉ chủ đơn xin được form, và chỉ khi khoản thu còn chờ.
- Địa chỉ quay về chỉ gửi khi web chạy ở địa chỉ công khai; chạy `localhost` thì
  bỏ trống và trang trả thẻ mở ở **tab mới**.
- **Xác nhận đã thu bằng cách hỏi SePay**, không dựa vào IPN: trang thanh toán của
  đơn tự yêu cầu server kiểm tra định kỳ khi đang mở, có nút **Kiểm tra với SePay**
  cho khách và nhân viên, và tác vụ nền kiểm tra các khoản thẻ còn chờ.
- Chỉ ghi thu khi: đúng mã đơn, `CAPTURED`, đúng số tiền, VND, có đúng giao dịch
  `PAYMENT` `APPROVED`. Chống ghi lặp bằng `payment_events` theo id giao dịch.
  Ghi audit và thông báo như luồng QR.
- Tiền đến sau khi đơn đã hủy: ghi nhận thu và tạo yêu cầu hoàn, đơn vẫn hủy.
- Hoàn tiền online: theo luồng hoàn thủ công hiện có (nhân viên xác nhận bằng chứng
  từ, web không gọi SePay). Chốt ngày 30/11/2026: không thấy API hoàn tiền của cổng
  trong tài liệu; chỉ có void giao dịch thẻ và cancel đơn QR chưa thu, không tích hợp.
- Cấu hình: `SEPAY_PG_ENABLED` (mặc định tắt), `SEPAY_PG_MERCHANT_ID`,
  `SEPAY_PG_SECRET_KEY`; `scripts/sepay_sandbox.py` nạp thêm file `.env.sepaypg.local`.
- Không làm trong đợt này: endpoint nhận IPN.

### Kiểm thử

- Test Java với máy chủ SePay giả: chữ ký form, đơn đã thu/chưa thu, sai tiền, kiểm
  tra lặp, tiền đến sau khi hủy, API lỗi, khóa tắt.
- Test React cho COD/Thanh toán online và ba nút trên trang thanh toán.
- Test trình duyệt thủ công thu/hoàn đang dựa vào chuyển khoản; chuyển sang COD.
- Một lần chạy thật trên Sandbox từ chính web (form do server ký), ghi rõ kết quả.

## Để người thực hiện tự quyết

Tên lớp và endpoint, bố cục chi tiết của hai lựa chọn con, nội dung thông báo lỗi.
