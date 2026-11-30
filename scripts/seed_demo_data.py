"""Unified idempotent demo seed for banners, articles, coupons and customer address.

Used by docker_db.py (one-command local/Docker init) and build_demo_sql.py.
Never resets existing stock, orders or user-modified records.
"""
from pathlib import Path
from seed_demo_catalog import quote

ROOT = Path(__file__).resolve().parents[1]

GALLERY_SLIDES = (
    ("gallery-living-room.jpg", "Góc phòng khách", "Sofa kem và bàn trà gỗ trong phòng khách đón nắng"),
    ("gallery-dining-room.jpg", "Bữa cơm nhà", "Bàn ăn gỗ sồi và ghế mây cạnh cửa sổ"),
    ("gallery-bedroom.jpg", "Nơi nghỉ ngơi", "Giường gỗ thấp với chăn ga màu kem trong phòng ngủ"),
    ("gallery-reading-corner.jpg", "Góc đọc sách", "Ghế thư giãn bên tủ sách gỗ và cửa sổ"),
    ("gallery-entryway.jpg", "Lối vào ấm áp", "Tủ console gỗ và gương tròn ở lối vào"),
    ("gallery-soft-living.jpg", "Một chiều chậm", "Ghế bành màu kem cạnh tủ gỗ và rèm cửa"),
)

DEMO_ARTICLES = (
    (
        "chon-sofa-cho-phong-khach-nho",
        "Cách chọn sofa vừa vặn cho phòng khách căn hộ nhỏ",
        "Gợi ý kích thước, tỷ lệ lối đi và tông màu trung tính giúp phòng khách 15–20m² luôn thoáng đãng.",
        "Khi chọn sofa cho phòng khách căn hộ, hãy đo chiều rộng tường trống và chừa tối thiểu 600mm cho lối đi chính.\n\n"
        "Các mẫu sofa dáng thấp, chân gỗ thanh thoát và vải bọc tông kem hoặc be ấm giúp không gian nhẹ mắt hơn, dễ phối cùng bàn trà gỗ sồi tự nhiên.\n\n"
        "Đừng quên kiểm tra kích thước thang máy và cửa ra vào trước khi đặt hàng để việc giao nhận, lắp đặt diễn ra thuận lợi.",
        "/images/gallery-living-room.jpg",
    ),
    (
        "cham-soc-do-go-soi-tu-nhien",
        "Hướng dẫn bảo quản đồ gỗ sồi bền đẹp theo năm tháng",
        "Những thói quen đơn giản hằng ngày giúp bề mặt gỗ sồi giữ màu ấm và hạn chế cong vênh theo thời tiết.",
        "Gỗ sồi tự nhiên mang lại cảm giác ấm cúng nhưng nhạy cảm với độ ẩm cao và ánh nắng gắt chiếu trực tiếp.\n\n"
        "Hãy lau bụi định kỳ bằng khăn mềm hơi ẩm theo chiều vân gỗ, sau đó lau khô ngay. Tránh đặt đồ nóng trực tiếp lên mặt bàn mà không có miếng lót.\n\n"
        "Mỗi 6–12 tháng, bạn có thể dưỡng bề mặt bằng dầu lau gỗ chuyên dụng để giữ độ mịn và màu sắc nguyên bản.",
        "/images/gallery-dining-room.jpg",
    ),
    (
        "toi-gian-phong-ngu-am-ap",
        "Thiết kế phòng ngủ tối giản với bảng màu ấm",
        "Kết hợp giường gỗ thấp, ánh sáng dịu và tủ lưu trữ gọn gàng để tạo không gian nghỉ ngơi thư thái.",
        "Một phòng ngủ dễ chịu bắt đầu từ việc giảm bớt chi tiết thừa quanh khu vực giường nằm.\n\n"
        "Ưu tiên giường khung gỗ thấp, bộ chăn ga màu kem hoặc xám ấm và một chiếc tủ lưu trữ cửa kín để giữ mọi vật dụng ngăn nắp.\n\n"
        "Ánh sáng vàng dịu từ đèn đầu giường kết hợp rèm vải dày sẽ giúp chất lượng giấc ngủ được cải thiện rõ rệt.",
        "/images/gallery-bedroom.jpg",
    ),
)

# (code, name, type, value, max discount, minimum order, total limit, per-user limit, starts, ends, active).
# The last four demonstrate each rule: one use per customer, expired, not started yet, switched off.
LONG_RUN = ("2026-01-01 00:00:00", "2029-12-31 23:59:59")
DEMO_COUPONS = (
    ("NEPNHA10", "Ưu đãi 10% cho đơn từ 2 triệu", "PERCENT", "10.00", "1000000.00", "2000000.00", 500, 5, *LONG_RUN, True),
    ("CHAOBAN500K", "Giảm ngay 500.000đ cho đơn từ 5 triệu", "FIXED", "500000.00", None, "5000000.00", 300, 3, *LONG_RUN, True),
    ("NOITHAT15", "Giảm 15% (tối đa 3 triệu) cho đơn từ 10 triệu", "PERCENT", "15.00", "3000000.00", "10000000.00", 200, 2, *LONG_RUN, True),
    ("GIAM200K", "Giảm 200.000đ cho đơn từ 1 triệu", "FIXED", "200000.00", None, "1000000.00", 1000, 10, *LONG_RUN, True),
    ("MOTLAN50K", "Giảm 50.000đ, mỗi khách chỉ dùng một lần", "FIXED", "50000.00", None, "0.00", None, 1, *LONG_RUN, True),
    ("HETHAN2025", "Mã đã hết hạn (demo)", "PERCENT", "20.00", "2000000.00", "0.00", None, None,
     "2025-01-01 00:00:00", "2025-12-31 23:59:59", True),
    ("TET2027", "Ưu đãi Tết 2027, chưa tới ngày áp dụng (demo)", "PERCENT", "12.00", "1500000.00", "3000000.00", 500, 2,
     "2027-01-20 00:00:00", "2027-02-28 23:59:59", True),
    ("TAMNGUNG", "Mã đang tạm ngừng (demo)", "FIXED", "300000.00", None, "2000000.00", None, None, *LONG_RUN, False),
)


def content_and_promotions_sql():
    """Idempotent SQL for public banners and coupons (no user records required)."""
    statements = ["START TRANSACTION;"]
    # Hero banner on Home page
    hero_url = "/images/gallery-living-room.jpg"
    statements.append(
        "INSERT INTO banners(title,subtitle,image_url,alt_text,target_url,placement,sort_order,is_active) "
        f"SELECT {quote('Không gian sống tinh giản')},"
        f"{quote('Bộ sưu tập nội thất gỗ sồi và vải bọc tông ấm cho căn nhà Việt.')},"
        f"{quote(hero_url)},{quote('Phòng khách Nếp Nhà với sofa kem và bàn trà gỗ')},"
        f"{quote('/sale')},'HOME_HERO',10,TRUE "
        "WHERE NOT EXISTS (SELECT 1 FROM banners WHERE placement='HOME_HERO' "
        f"AND image_url={quote(hero_url)});"
    )
    # 6 gallery banners for the Home carousel
    for index, (filename, title, alt) in enumerate(GALLERY_SLIDES, start=1):
        url = "/images/" + filename
        statements.append(
            "INSERT INTO banners(title,image_url,alt_text,placement,sort_order,is_active) "
            f"SELECT {quote(title)},{quote(url)},{quote(alt)},'HOME_GALLERY',{index * 10},TRUE "
            "WHERE NOT EXISTS (SELECT 1 FROM banners WHERE placement='HOME_GALLERY' "
            f"AND image_url={quote(url)});"
        )
    # Demo coupons are only inserted when missing, so codes edited in the admin page are kept.
    def nullable(value):
        return "NULL" if value is None else str(value)
    for code, name, kind, value, max_discount, min_order, total_limit, per_user, starts, ends, active in DEMO_COUPONS:
        statements.append(
            "INSERT INTO coupons(code,name,discount_type,discount_value,max_discount_amount,"
            "minimum_order_amount,total_usage_limit,per_user_limit,starts_at,ends_at,is_active) "
            f"VALUES({quote(code)},{quote(name)},{quote(kind)},{value},{nullable(max_discount)},{min_order},"
            f"{nullable(total_limit)},{nullable(per_user)},{quote(starts)},{quote(ends)},{'TRUE' if active else 'FALSE'}) "
            "ON DUPLICATE KEY UPDATE id=LAST_INSERT_ID(id);"
        )
    statements.append("COMMIT;")
    return "\n".join(statements)


def user_linked_demo_sql(admin_username="admin", customer_username="customer"):
    """Idempotent SQL for sample articles and default customer address."""
    statements = ["START TRANSACTION;"]
    for idx, (slug, title, summary, content, cover) in enumerate(DEMO_ARTICLES, start=1):
        statements.append(
            "INSERT INTO articles(author_id,title,slug,summary,content,cover_image_url,"
            "status,seo_title,seo_description,published_at) "
            f"SELECT u.id,{quote(title)},{quote(slug)},{quote(summary)},{quote(content)},{quote(cover)},"
            f"'PUBLISHED',{quote(title + ' | Nếp Nhà')},{quote(summary)},"
            f"DATE_SUB(UTC_TIMESTAMP(6), INTERVAL {idx} DAY) "
            f"FROM users u WHERE u.username={quote(admin_username)} "
            f"AND NOT EXISTS (SELECT 1 FROM articles a WHERE a.slug={quote(slug)});"
        )
    statements.append(
        "INSERT INTO user_addresses(user_id,label,recipient_name,phone,address_line1,"
        "ward_name,district_name,province_name,postal_code,country_code,is_default) "
        f"SELECT u.id,{quote('Nhà riêng')},{quote('Nguyễn Minh Anh')},'0901234567',"
        f"{quote('128 Nguyễn Đình Chiểu')},{quote('Phường Võ Thị Sáu')},"
        f"{quote('Quận 3')},{quote('TP. Hồ Chí Minh')},'700000','VN',TRUE "
        f"FROM users u WHERE u.username={quote(customer_username)} "
        "AND NOT EXISTS (SELECT 1 FROM user_addresses a WHERE a.user_id=u.id);"
    )
    statements.append("COMMIT;")
    return "\n".join(statements)
