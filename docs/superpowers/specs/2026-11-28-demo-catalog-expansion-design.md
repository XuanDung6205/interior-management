# Mở rộng bộ dữ liệu catalog demo: tên riêng và loại đồ mới

Ngày: 28/11/2026. Người yêu cầu: TV3 (duc150905). Phần chạm tới: dữ liệu demo của TV2.

## Mục đích

Bộ demo hiện có 50 sản phẩm, sinh bằng cách ghép 10 loại đồ với 5 hậu tố cố định
(Mộc An, Sương Mai, Nắng Hạ, Trầm Thu, Bình Minh). Kết quả là tên lặp lại, ví dụ
"Bàn console Nắng Hạ", "Giường ngủ Nắng Hạ", và catalog chỉ có 8 danh mục.
Mục tiêu là để trang web trông như một cửa hàng nội thất thật khi demo:

- mỗi sản phẩm có một tên riêng, dễ nhớ;
- có thêm những loại đồ mà cửa hàng nội thất thường bán;
- số lượng hàng đủ nhiều để các trang danh mục và phòng không bị trống.

## Mục tiêu

1. **Đổi tên 50 sản phẩm hiện có.** Mỗi sản phẩm có tên riêng theo mẫu
   `<loại đồ> <tên riêng>`, ví dụ "Sofa băng Hội An" hay "Bàn trà tròn Đà Lạt".
   Tên riêng lấy cảm hứng từ địa danh hoặc thiên nhiên Việt Nam và không lặp
   lại giữa các sản phẩm.
2. **Thêm 8 danh mục mới**, mỗi danh mục 5 sản phẩm, mỗi sản phẩm 3 SKU như
   cách TV2 đang làm. Tổng cộng thêm 40 sản phẩm và 120 SKU, nâng catalog lên
   90 sản phẩm và 270 SKU.

   | Danh mục | Slug | Phòng |
   | --- | --- | --- |
   | Tủ quần áo | `tu-quan-ao` | Phòng ngủ |
   | Tab đầu giường | `tab-dau-giuong` | Phòng ngủ |
   | Bàn trang điểm | `ban-trang-diem` | Phòng ngủ |
   | Kệ TV | `ke-tv` | Phòng khách |
   | Bàn làm việc | `ban-lam-viec` | Phòng làm việc (mới) |
   | Ghế văn phòng | `ghe-van-phong` | Phòng làm việc (mới) |
   | Đèn | `den` | Phòng khách, phòng ngủ |
   | Thảm | `tham` | Phòng khách |

3. **Mỗi sản phẩm mới có một ảnh chụp thật riêng**, giấy phép miễn phí
   (Pexels License, Unsplash License hoặc StockSnap CC0). Ảnh được lưu sẵn trong
   `frontend/public/images/catalog` và ghi nguồn trong `demo_catalog_images.py`
   cùng `docs/demo-catalog-image-sources.md`, giống 50 ảnh hiện có.
4. **Cập nhật menu.** Header có thêm phòng "Phòng làm việc", và các danh mục mới
   xuất hiện trong menu của phòng tương ứng.

## Không làm

- Không đổi mã SKU hay slug của 50 sản phẩm cũ (`NN-DEMO-xx-yy`,
  `demo-<danh mục>-xx-yy`). Đơn hàng cũ, giỏ hàng và đường dẫn vẫn đúng.
- Không đổi giá hay tồn kho của SKU cũ. Seed chạy lại vẫn giữ nguyên tồn kho và
  đơn hàng, như quy ước hiện tại.
- Không đổi schema và không thêm migration. Danh mục, phòng và chất liệu là dữ
  liệu, không phải bảng mới.
- Không dùng ảnh tạo bằng AI hay ảnh vẽ. Không dùng một ảnh cho nhiều sản phẩm.

## Những điều không được xảy ra

- Ảnh không khớp loại đồ, ví dụ ảnh sofa gắn cho sản phẩm đèn.
- Ảnh không rõ giấy phép, hoặc ảnh có logo hay thương hiệu thật.
- Tên trùng hoặc gần trùng giữa hai sản phẩm.
- Chạy lại seed làm hỏng dữ liệu đang có trên DB demo của nhóm.

## Ràng buộc

- Seed chỉ cho phép ghi vào `furniture_shop`, `furniture_shop_tv3_dev` hoặc
  `furniture_shop_test_ci_demo`.
- Gói SQL `docs/database/demo/TV2_*.sql` phải sinh lại bằng
  `scripts/build_tv2_catalog_sql.py`.
- `scripts/verify_tv2_catalog_sql.py` hiện kiểm tra đúng 150 SKU, phải sửa
  thành 270.
- Một số test e2e phụ thuộc dữ liệu demo:
  - `catalog-sale.spec.js` mong 50 sản phẩm và 50 ảnh khác nhau;
  - `tv2-catalog.spec.js` bấm nút "Sửa Sofa vải Mộc An".

  Các test này phải cập nhật theo số lượng và tên mới. Test React dùng dữ liệu
  giả nên không bị ảnh hưởng.
- Đây là phần việc của TV2 (Nhơn). Cần báo Nhơn trước khi merge.

## Cách làm đã chọn

**A. Ảnh chụp thật có giấy phép miễn phí.** Cách này đã được chọn thay cho cách
B (ảnh minh họa SVG tự vẽ), vì ảnh vẽ đặt cạnh 50 ảnh chụp thật sẽ lệch tông và
làm lộ đây là dữ liệu demo. Cách dùng lại ảnh cũ cho sản phẩm mới đã bị loại
ngay từ đầu, vì ảnh sẽ không khớp với món đồ.

## Cách làm

- Viết lại `seed_demo_catalog.py` theo dạng bảng: mỗi sản phẩm có tên, mô tả
  ngắn, kích thước, giá, chất liệu và phòng riêng. Bỏ kiểu ghép hậu tố.
- Giữ nguyên thứ tự và mã của 50 sản phẩm cũ. 40 sản phẩm mới dùng mã
  `NN-DEMO-11-01` đến `NN-DEMO-18-05`, mỗi sản phẩm có thêm 2 SKU phụ
  `-BE-L` và `-NAU-M` như TV2 đang làm.
- Thêm chất liệu khi cần (kim loại, vải lanh, mây) và thêm phòng "Phòng làm
  việc" (`demo-phong-lam-viec`).
- Với ảnh: chọn ứng viên trên Pexels (bổ sung khi thực hiện: Unsplash chặn bằng kiểm tra
  chống bot và StockSnap thiếu ảnh đúng loại đồ; Pexels đã nằm trong phương án A được chọn), tải về, **xem tận mắt
  từng ảnh** để chắc đúng loại đồ, rồi ghi ID ảnh vào `PHOTOS`. Script tải ảnh
  hiện có đã kiểm tra JPEG hợp lệ và không trùng ảnh; mở rộng thêm để kiểm tra
  đủ 90 ảnh.
- Kiểm tra: chạy seed hai lần trên một DB test mới để chắc chạy lại không lỗi,
  chạy `verify_tv2_catalog_sql.py`, toàn bộ Vitest và Playwright, và xem trực
  tiếp các trang Sale, danh mục, phòng và chi tiết sản phẩm.

## Để người thực hiện tự quyết

- Tên riêng cụ thể và mô tả ngắn của từng sản phẩm, miễn là đúng loại đồ, không
  trùng nhau và nghe tự nhiên.
- Giá và kích thước hợp lý theo thị trường nội thất Việt Nam tầm trung.
- Thứ tự các danh mục mới trong menu.

## Thay đổi khi thực hiện

- Tên phiên bản mặc định đổi từ hậu tố cũ (Mộc An, Sương Mai…) sang tên màu, vì hậu tố
  cũ vẫn hiện ở trang chi tiết và giỏ hàng. Seed chỉ đổi những dòng còn mang tên cũ.
- Header thu gọn trên màn hình 1101–1599px để đủ chỗ cho menu "Phòng làm việc".
- Đổi cách đặt tên theo yêu cầu của người dùng: bỏ tên địa danh/thiên nhiên (nghe gượng, ví dụ
  "Kệ TV Sông Hàn"), dùng tên mô tả đúng món trong ảnh, ví dụ "Kệ TV hai màu xám trắng".
