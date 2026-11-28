"""The 90 demo products: one explicit, uniquely named row per product.

Families 1-10 keep the SKU, slug, dimensions and price they were first published
with (price = family base + style uplift). Families 11-18 give each product its
own size and price, matched to its photo in demo_catalog_images.py.
"""

# Variant colour per style index: name, hex, price uplift (x 100 000 VND) for families 1-10.
STYLES = [
    ("Gỗ tự nhiên", "#AA815C", 0),
    ("Kem sáng", "#E5D9C7", 9),
    ("Nâu mật ong", "#B9804F", 15),
    ("Nâu trầm", "#70543E", 7),
    ("Be ấm", "#C9B8A1", 12),
]
# Suffixes the first 50 products were published with; used once to rename them.
LEGACY_STYLE_NAMES = ["Mộc An", "Sương Mai", "Nắng Hạ", "Trầm Thu", "Bình Minh"]

MATERIALS = [
    ("Gỗ sồi", "go-soi"), ("Vải bọc", "vai-boc"), ("Gỗ công nghiệp MDF", "go-mdf"),
    ("Mây đan", "may-dan"), ("Thép sơn tĩnh điện", "thep"), ("Sợi len", "soi-len"), ("Sợi cói", "soi-coi"),
]
CATEGORIES = [
    ("Sofa", "sofa"), ("Bàn trà", "ban-tra"), ("Ghế thư giãn", "ghe-thu-gian"),
    ("Bàn ăn", "ban-an"), ("Ghế ăn", "ghe-an"), ("Giường ngủ", "giuong"),
    ("Tủ và kệ", "tu-ke"), ("Bàn console", "ban-console"),
    ("Tủ quần áo", "tu-quan-ao"), ("Tab đầu giường", "tab-dau-giuong"), ("Bàn trang điểm", "ban-trang-diem"),
    ("Kệ TV", "ke-tv"), ("Bàn làm việc", "ban-lam-viec"), ("Ghế văn phòng", "ghe-van-phong"),
    ("Đèn", "den"), ("Thảm", "tham"),
]
ROOMS = [("Phòng khách", "phong-khach"), ("Phòng ăn", "phong-an"), ("Phòng ngủ", "phong-ngu"), ("Phòng làm việc", "phong-lam-viec")]
# Room that owns each category in the category tree.
CATEGORY_PARENT = {
    "sofa": "phong-khach", "ban-tra": "phong-khach", "ghe-thu-gian": "phong-khach", "ban-an": "phong-an",
    "ghe-an": "phong-an", "giuong": "phong-ngu", "tu-ke": "phong-khach", "ban-console": "phong-khach",
    "tu-quan-ao": "phong-ngu", "tab-dau-giuong": "phong-ngu", "ban-trang-diem": "phong-ngu", "ke-tv": "phong-khach",
    "ban-lam-viec": "phong-lam-viec", "ghe-van-phong": "phong-lam-viec", "den": "phong-khach", "tham": "phong-khach",
}

# Families 1-10: legacy family name, category, rooms, material, photo they originally shared,
# width/depth/height (mm), base price, warranty (months), assembly, then (name, short description) x 5.
LEGACY_FAMILIES = [
    ("Sofa vải", "sofa", ["phong-khach"], "vai-boc", "sofa-modena.jpg", 2050, 880, 790, 12900000, 24, True, [
        ("Sofa đôi bọc vải màu kem", "Sofa hai chỗ dáng tròn, bọc vải sần mềm mại."),
        ("Sofa băng chần nút màu xám", "Sofa băng tựa chần nút, hợp phòng khách sáng."),
        ("Sofa ba chỗ màu hồng phấn", "Sofa dài tông nhẹ, đủ chỗ cho cả nhà."),
        ("Sofa vải dệt hạt tiêu", "Vải dệt đốm bền màu, ít lộ vết bẩn."),
        ("Bộ sofa xanh than hiện đại", "Bộ ghế tông đậm cho không gian rộng."),
    ]),
    ("Sofa thư giãn", "sofa", ["phong-khach"], "vai-boc", "gallery-soft-living.jpg", 1900, 910, 800, 11900000, 24, True, [
        ("Ghế sofa đơn bo tròn", "Ghế đơn đường cong mềm, ngồi thư thái."),
        ("Sofa dài nệm êm màu be", "Sofa nệm dày cho những buổi tối quây quần."),
        ("Sofa cong phong cách mộc", "Sofa dáng cong, phối đẹp với gỗ tự nhiên."),
        ("Sofa nỉ màu be gối xanh", "Sofa bọc nỉ kèm gối điểm màu."),
        ("Bộ đôi sofa phòng khách màu be", "Hai ghế dài đồng bộ cho phòng tiếp khách."),
    ]),
    ("Bàn trà gỗ", "ban-tra", ["phong-khach"], "go-soi", "ban-tra-oslo.jpg", 1050, 550, 420, 3190000, 12, False, [
        ("Bàn trà gỗ sồi chữ nhật", "Mặt gỗ rộng, chân khối chắc chắn."),
        ("Bàn trà mặt trắng chân kim loại", "Mặt trắng sáng trên khung kim loại gọn."),
        ("Bàn trà trắng bóng tối giản", "Mặt bóng dễ lau, hợp nội thất hiện đại."),
        ("Bàn trà gỗ mặt tròn", "Mặt tròn không góc cạnh, tiện đặt cạnh sofa."),
        ("Bàn trà gỗ nguyên tấm", "Mặt gỗ giữ mép tự nhiên, mỗi vân một vẻ."),
    ]),
    ("Ghế bành", "ghe-thu-gian", ["phong-khach"], "vai-boc", "ghe-aalto.jpg", 780, 830, 810, 4290000, 18, False, [
        ("Ghế bành khung gỗ sồi", "Khung gỗ lộ vân, nệm vải êm."),
        ("Ghế bành tay gỗ nệm kem", "Ghế nhẹ nhàng cho góc đọc sách."),
        ("Ghế bành lưng cao cổ điển", "Tựa lưng cao ôm vai kiểu cổ điển."),
        ("Ghế bành vải nâu vintage", "Tông nâu trầm gợi không gian xưa."),
        ("Ghế bành tròn màu kem", "Ghế dáng tròn ôm người khi nghỉ."),
    ]),
    ("Bàn ăn", "ban-an", ["phong-an"], "go-soi", "gallery-dining-room.jpg", 1600, 850, 750, 7490000, 24, True, [
        ("Bàn ăn gỗ tròn bốn chỗ", "Bàn tròn ấm cúng cho gia đình nhỏ."),
        ("Bàn ăn gỗ màu nâu đậm", "Mặt gỗ sẫm sang trọng, dễ phối ghế."),
        ("Bàn ăn vuông trắng hai người", "Bàn nhỏ gọn cho căn hộ."),
        ("Bàn ăn chữ nhật sáu chỗ", "Bàn dài cho bữa cơm đông người."),
        ("Bàn ăn gỗ sơn trắng", "Phong cách đồng quê nhẹ nhàng."),
    ]),
    ("Ghế ăn", "ghe-an", ["phong-an"], "go-soi", "gallery-dining-room.jpg", 480, 520, 790, 1890000, 12, False, [
        ("Ghế ăn trắng thanh lịch", "Ghế trắng gọn, làm sáng góc ăn."),
        ("Ghế ăn bọc nệm xám", "Nệm xám êm, ngồi lâu vẫn thoải mái."),
        ("Ghế ăn kiểu nhà hàng", "Dáng ghế gọn, xếp đều quanh bàn dài."),
        ("Ghế ăn phong cách công nghiệp", "Kiểu dáng mạnh mẽ cho quán và bếp mở."),
        ("Ghế ăn gỗ tựa ngang", "Ghế gỗ tựa lưng thanh ngang chắc chắn."),
    ]),
    ("Giường ngủ", "giuong", ["phong-ngu"], "go-soi", "gallery-bedroom.jpg", 1800, 2100, 900, 10900000, 24, True, [
        ("Giường gỗ thấp tông ấm", "Khung thấp, màu gỗ ấm cho phòng ngủ yên tĩnh."),
        ("Giường đôi đơn giản", "Khung giường gọn, hợp nhiều kiểu ga gối."),
        ("Giường đơn liền bàn học", "Giường kèm góc học tập tiết kiệm diện tích."),
        ("Giường gỗ sẫm đầu thấp", "Khung gỗ tối màu, đầu giường thấp."),
        ("Giường bọc nệm màu be", "Khung bọc êm, tựa lưng đọc sách thoải mái."),
    ]),
    ("Tủ lưu trữ", "tu-ke", ["phong-khach", "phong-ngu"], "go-soi", "gallery-entryway.jpg", 1200, 420, 850, 6590000, 18, True, [
        ("Tủ thấp gỗ nâu dài", "Tủ ngang nhiều cánh, mặt trên bày trang trí."),
        ("Tủ gỗ mộc vintage", "Bề mặt gỗ thô tạo điểm nhấn hoài cổ."),
        ("Tủ ngăn cửa lùa", "Cửa lùa gọn, chia ngăn treo và xếp đồ."),
        ("Tủ kệ liền bàn màu hồng", "Hệ tủ kết hợp bàn cho phòng trẻ."),
        ("Tủ cao cánh gỗ sồi", "Cánh gỗ phẳng, sức chứa lớn."),
    ]),
    ("Kệ sách", "tu-ke", ["phong-khach"], "go-soi", "gallery-reading-corner.jpg", 900, 330, 1800, 5290000, 18, True, [
        ("Kệ sách tường màu đen", "Hệ kệ phủ kín tường cho tủ sách lớn."),
        ("Kệ sách gỗ nhiều ngăn", "Nhiều ô chia đều, để được cả đồ điện tử."),
        ("Kệ sách treo tường gỗ sáng", "Thanh kệ treo gọn, không chiếm sàn."),
        ("Kệ sách thanh ngang", "Các tầng ngang đơn giản, dễ lắp."),
        ("Kệ trưng bày khung gỗ", "Khung gỗ cho sách, tranh và đồ trang trí."),
    ]),
    ("Bàn console", "ban-console", ["phong-khach"], "go-soi", "gallery-entryway.jpg", 1150, 380, 780, 3890000, 12, False, [
        ("Bàn console gỗ nan sọc", "Mặt trước nan gỗ chạy dọc nổi bật."),
        ("Bàn console chân cao retro", "Dáng retro gọn cho góc phòng khách."),
        ("Bàn console trắng ngăn kéo", "Ngăn kéo cất chìa khóa và đồ nhỏ."),
        ("Bàn console trắng chân trụ", "Chân trụ cong làm lối vào thanh lịch."),
        ("Bàn console gỗ sáng nhiều hộc", "Nhiều hộc mở tiện lấy đồ hằng ngày."),
    ]),
]

# Families 11-18: category, rooms, warranty, assembly, then rows of
# (name, short description, material, width, depth, height, price).
NEW_FAMILIES = [
    ("tu-quan-ao", ["phong-ngu"], 24, True, [
        ("Tủ áo hai cánh màu trắng", "Tủ gọn cho phòng ngủ nhỏ.", "go-mdf", 900, 550, 1950, 5490000),
        ("Tủ áo bốn cánh gỗ sáng", "Mặt cánh phẳng hiện đại, chứa được nhiều đồ.", "go-soi", 1800, 600, 2200, 13900000),
        ("Tủ áo cổ điển viền vàng", "Chân uốn và viền vàng kiểu cổ điển.", "go-soi", 1200, 600, 2000, 15900000),
        ("Tủ áo mở nhiều ngăn", "Kệ mở và ngăn kéo cho phòng thay đồ.", "go-mdf", 1600, 550, 2100, 9900000),
        ("Tủ áo cánh trắng cao sát trần", "Tận dụng chiều cao, tối ưu chỗ chứa.", "go-mdf", 2000, 600, 2400, 14500000),
    ]),
    ("tab-dau-giuong", ["phong-ngu"], 12, False, [
        ("Tab đầu giường hai ngăn chân cao", "Mặt ngăn hoa văn, chân thanh mảnh.", "go-mdf", 450, 400, 550, 1290000),
        ("Tab đầu giường gỗ tay nắm đen", "Gỗ vân rõ với tay nắm kim loại.", "go-soi", 500, 420, 600, 1890000),
        ("Tab đầu giường gỗ phối xám", "Ngăn kéo xám trẻ trung.", "go-mdf", 450, 400, 520, 1190000),
        ("Tab đầu giường trắng một ngăn", "Một ngăn kéo và kệ dưới tiện dụng.", "go-mdf", 480, 400, 620, 1090000),
        ("Tab đầu giường trắng chân gỗ", "Ngăn trắng nhẹ nhàng trên chân gỗ.", "go-mdf", 450, 380, 500, 990000),
    ]),
    ("ban-trang-diem", ["phong-ngu"], 12, True, [
        ("Bàn trang điểm gương tròn có đèn", "Gương tròn viền đèn trên bàn gỗ.", "go-soi", 1100, 450, 1450, 4690000),
        ("Bàn trang điểm cổ điển ba gương", "Ba tấm gương chạm viền kiểu cổ.", "go-soi", 1300, 500, 1600, 8900000),
        ("Bàn trang điểm trắng gương đứng", "Tông trắng dịu cho góc làm đẹp.", "go-mdf", 900, 420, 1400, 3290000),
        ("Bàn trang điểm mặt rộng gương lớn", "Mặt bàn rộng đủ chỗ mỹ phẩm.", "go-mdf", 1200, 450, 1350, 3890000),
        ("Bàn trang điểm treo tường", "Bàn treo gọn kèm gương chữ nhật.", "go-mdf", 1000, 400, 750, 2790000),
    ]),
    ("ke-tv", ["phong-khach"], 18, True, [
        ("Kệ TV gỗ đen chân cao", "Tông tối nhiều ngăn cho phòng khách hiện đại.", "go-mdf", 1800, 400, 500, 4890000),
        ("Kệ TV hai màu xám trắng", "Chân cao, ngăn kéo trắng dễ vệ sinh.", "go-mdf", 1600, 400, 480, 3990000),
        ("Kệ TV trắng sát tường", "Kệ thấp giấu dây gọn gàng.", "go-mdf", 2000, 380, 420, 5590000),
        ("Kệ TV trắng mặt gỗ", "Mặt gỗ khung trắng phong cách đồng quê.", "go-soi", 1700, 420, 520, 6290000),
        ("Hệ tủ kệ TV gỗ liền tường", "Kệ liền tủ treo cho mảng tường rộng.", "go-soi", 2400, 400, 1800, 9900000),
    ]),
    ("ban-lam-viec", ["phong-lam-viec"], 18, True, [
        ("Bàn làm việc trắng chân gỗ", "Mặt trắng sáng cho góc học tập.", "go-mdf", 1200, 600, 750, 2490000),
        ("Bàn làm việc mặt sáng tối giản", "Mặt bàn thoáng cho laptop và phụ kiện.", "go-mdf", 1400, 650, 750, 3290000),
        ("Bàn làm việc khung thép đen", "Khung thép mảnh đặt cạnh cửa sổ.", "thep", 1100, 550, 750, 2190000),
        ("Bàn làm việc mặt đen nhỏ gọn", "Cỡ gọn cho laptop và đèn.", "go-mdf", 1000, 500, 750, 1690000),
        ("Bàn làm việc viền vàng", "Viền màu nổi bật cho người làm sáng tạo.", "go-soi", 1600, 700, 750, 5290000),
    ]),
    ("ghe-van-phong", ["phong-lam-viec"], 12, True, [
        ("Ghế xoay lưng lưới đen", "Lưng lưới thoáng, đỡ thắt lưng.", "thep", 620, 620, 1100, 2390000),
        ("Ghế xoay bọc nệm màu kem", "Bánh xe êm, nệm ngồi dày.", "vai-boc", 600, 600, 1000, 2790000),
        ("Ghế làm việc gỗ nan trắng", "Ghế nan lưng cong kiểu Bắc Âu.", "go-soi", 520, 540, 950, 1490000),
        ("Ghế làm việc tựa cong màu kem", "Tựa lưng ôm nhẹ cho góc làm việc.", "vai-boc", 560, 560, 870, 1890000),
        ("Ghế làm việc bọc nỉ xám", "Ghế bọc nỉ chân thép tối giản.", "vai-boc", 580, 570, 850, 1690000),
    ]),
    ("den", ["phong-khach", "phong-ngu"], 12, False, [
        ("Đèn đứng chao xếp ly", "Chao xếp ly tỏa sáng dịu.", "thep", 400, 400, 1500, 1390000),
        ("Đèn cây thân đồng", "Thân đồng thanh mảnh cho góc sofa.", "thep", 380, 380, 1650, 1590000),
        ("Đèn vòm chao đen", "Cần vòm chiếu đúng góc đọc.", "thep", 900, 350, 1900, 2290000),
        ("Đèn sàn ba bóng", "Ba chao trụ tạo điểm nhấn ánh sáng.", "thep", 700, 400, 1600, 2690000),
        ("Đèn bàn chao vải vàng", "Ánh vàng ấm cho đầu giường.", "thep", 300, 300, 480, 590000),
    ]),
    ("tham", ["phong-khach"], 6, False, [
        ("Thảm kem hoa lá", "Nền kem viền nâu thêu lá thanh nhã.", "soi-len", 1600, 2300, 12, 1890000),
        ("Thảm thổ cẩm hình học", "Hoa văn hình học nhiều màu.", "soi-len", 1400, 2000, 10, 1590000),
        ("Thảm hoa văn Ba Tư", "Họa tiết hoa dày, tua rua hai đầu.", "soi-len", 2000, 2900, 12, 3490000),
        ("Thảm đỏ cổ điển", "Tông đỏ trầm làm ấm sàn gỗ.", "soi-len", 1600, 2300, 11, 2190000),
        ("Thảm cói lối vào", "Cói tự nhiên mát chân.", "soi-coi", 800, 1200, 8, 450000),
    ]),
]


def build_products():
    products = []
    for family_index, (legacy_name, category, rooms, material, photo, width, depth, height, base, warranty, assembly, rows) in enumerate(LEGACY_FAMILIES, start=1):
        for style_index, (name, short) in enumerate(rows, start=1):
            products.append(dict(
                family=family_index, style=style_index, category=category, rooms=rooms, material=material,
                name=name, short=short, width=width, depth=depth, height=height,
                price=base + STYLES[style_index - 1][2] * 100000, warranty=warranty, assembly=assembly,
                legacy_name=f"{legacy_name} {LEGACY_STYLE_NAMES[style_index - 1]}", legacy_photo=photo))
    for family_index, (category, rooms, warranty, assembly, rows) in enumerate(NEW_FAMILIES, start=len(LEGACY_FAMILIES) + 1):
        for style_index, (name, short, material, width, depth, height, price) in enumerate(rows, start=1):
            products.append(dict(
                family=family_index, style=style_index, category=category, rooms=rooms, material=material,
                name=name, short=short, width=width, depth=depth, height=height,
                price=price, warranty=warranty, assembly=assembly, legacy_name=None, legacy_photo=None))
    return products


PRODUCTS = build_products()

assert len(PRODUCTS) == 90, "Expected 90 demo products"
assert len({p["name"] for p in PRODUCTS}) == 90, "Demo product names must be unique"
assert {p["category"] for p in PRODUCTS} == {slug for _, slug in CATEGORIES}, "Every category needs products"
