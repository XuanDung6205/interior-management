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
        ("Sofa vải Hội An", "Sofa dáng thấp, nệm sâu cho phòng khách ấm cúng."),
        ("Sofa vải Đà Lạt", "Sofa bọc vải mềm, tựa lưng êm cho những tối se lạnh."),
        ("Sofa vải Sa Pa", "Sofa rộng rãi với đường nét mộc, hợp góc tiếp khách."),
        ("Sofa vải Tam Đảo", "Sofa bọc vải dệt dày, giữ dáng tốt khi dùng mỗi ngày."),
        ("Sofa vải Mộc Châu", "Sofa gọn gàng với gối tựa rời, dễ phối nhiều phong cách."),
    ]),
    ("Sofa thư giãn", "sofa", ["phong-khach"], "vai-boc", "gallery-soft-living.jpg", 1900, 910, 800, 11900000, 24, True, [
        ("Sofa thư giãn Phú Quốc", "Sofa lưng cao cho buổi chiều đọc sách và nghỉ ngơi."),
        ("Sofa thư giãn Mũi Né", "Sofa mềm, tông sáng làm phòng khách thoáng hơn."),
        ("Sofa thư giãn Lăng Cô", "Sofa nệm dày, ngồi lâu vẫn thoải mái."),
        ("Sofa thư giãn Cát Bà", "Sofa dáng bo tròn, an toàn cho nhà có trẻ nhỏ."),
        ("Sofa thư giãn Côn Đảo", "Sofa thư thái cho góc nghỉ riêng trong nhà."),
    ]),
    ("Bàn trà gỗ", "ban-tra", ["phong-khach"], "go-soi", "ban-tra-oslo.jpg", 1050, 550, 420, 3190000, 12, False, [
        ("Bàn trà Tràng An", "Bàn trà mặt gỗ rộng, đường nét gọn."),
        ("Bàn trà Hạ Long", "Bàn trà vân gỗ rõ, điểm nhấn tự nhiên cho phòng khách."),
        ("Bàn trà Tam Cốc", "Bàn trà thấp, vừa tầm sofa, dễ lau chùi."),
        ("Bàn trà Ba Bể", "Bàn trà chân chắc, mặt bàn đủ cho cả khay trà."),
        ("Bàn trà Phong Nha", "Bàn trà tối giản, hợp căn hộ vừa và nhỏ."),
    ]),
    ("Ghế bành", "ghe-thu-gian", ["phong-khach"], "vai-boc", "ghe-aalto.jpg", 780, 830, 810, 4290000, 18, False, [
        ("Ghế bành Hương Giang", "Ghế bành tựa êm cho một góc thư giãn riêng."),
        ("Ghế bành Thu Bồn", "Ghế bành tay vịn gỗ, ngồi vững và thoáng."),
        ("Ghế bành Đồng Nai", "Ghế bành đệm dày, hợp đọc sách cuối ngày."),
        ("Ghế bành Cửu Long", "Ghế bành dáng rộng, tạo điểm nhấn cho phòng khách."),
        ("Ghế bành Lô Giang", "Ghế bành gọn, đặt vừa góc cửa sổ."),
    ]),
    ("Bàn ăn", "ban-an", ["phong-an"], "go-soi", "gallery-dining-room.jpg", 1600, 850, 750, 7490000, 24, True, [
        ("Bàn ăn Bát Tràng", "Bàn ăn gỗ đủ chỗ cho cả nhà quây quần."),
        ("Bàn ăn Đường Lâm", "Bàn ăn mộc mạc gợi bữa cơm làng quê."),
        ("Bàn ăn Phước Tích", "Bàn ăn mặt dày, bền với việc dùng hằng ngày."),
        ("Bàn ăn Cự Đà", "Bàn ăn chân vát, tiết kiệm chỗ để chân."),
        ("Bàn ăn Làng Nôm", "Bàn ăn rộng cho những bữa tiệc gia đình."),
    ]),
    ("Ghế ăn", "ghe-an", ["phong-an"], "go-soi", "gallery-dining-room.jpg", 480, 520, 790, 1890000, 12, False, [
        ("Ghế ăn Trúc Bạch", "Ghế ăn gọn nhẹ, tựa lưng thoải mái."),
        ("Ghế ăn Hồ Gươm", "Ghế ăn gỗ chắc, dễ xếp quanh bàn."),
        ("Ghế ăn Xuân Hương", "Ghế ăn lưng cong ôm nhẹ, ngồi lâu đỡ mỏi."),
        ("Ghế ăn Tuyền Lâm", "Ghế ăn dáng mảnh, hợp bàn ăn nhỏ."),
        ("Ghế ăn Than Thở", "Ghế ăn mặt ngồi rộng cho bữa cơm dài."),
    ]),
    ("Giường ngủ", "giuong", ["phong-ngu"], "go-soi", "gallery-bedroom.jpg", 1800, 2100, 900, 10900000, 24, True, [
        ("Giường Yên Tử", "Giường khung gỗ thấp cho phòng ngủ yên tĩnh."),
        ("Giường Bà Nà", "Giường đầu bọc êm, tựa lưng đọc sách thoải mái."),
        ("Giường Langbiang", "Giường gỗ vững chãi, hạn chế tiếng kêu."),
        ("Giường Fansipan", "Giường dáng cao thoáng gầm, dễ vệ sinh."),
        ("Giường Ngọc Linh", "Giường tối giản, hợp nhiều kiểu ga gối."),
    ]),
    ("Tủ lưu trữ", "tu-ke", ["phong-khach", "phong-ngu"], "go-soi", "gallery-entryway.jpg", 1200, 420, 850, 6590000, 18, True, [
        ("Tủ lưu trữ Phố Hiến", "Tủ cửa kín cất gọn vật dụng trong nhà."),
        ("Tủ lưu trữ Gia Định", "Tủ thấp nhiều ngăn, mặt trên bày đồ trang trí."),
        ("Tủ lưu trữ Thăng Long", "Tủ gỗ đường nét cổ, hợp phòng khách trầm ấm."),
        ("Tủ lưu trữ Phú Xuân", "Tủ ngăn rộng cho chăn màn và đồ gia dụng."),
        ("Tủ lưu trữ Hoa Lư", "Tủ gọn cho lối vào hoặc cạnh bàn ăn."),
    ]),
    ("Kệ sách", "tu-ke", ["phong-khach"], "go-soi", "gallery-reading-corner.jpg", 900, 330, 1800, 5290000, 18, True, [
        ("Kệ sách Văn Miếu", "Kệ nhiều tầng cho tủ sách gia đình."),
        ("Kệ sách Quốc Học", "Kệ cao tận dụng tường, sức chứa lớn."),
        ("Kệ sách Trường Sơn", "Kệ khung chắc cho sách dày và đồ nặng."),
        ("Kệ sách Vọng Cảnh", "Kệ thoáng vừa để sách vừa bày cây nhỏ."),
        ("Kệ sách Ngự Bình", "Kệ mảnh, hợp góc đọc nhỏ."),
    ]),
    ("Bàn console", "ban-console", ["phong-khach"], "go-soi", "gallery-entryway.jpg", 1150, 380, 780, 3890000, 12, False, [
        ("Bàn console Lý Sơn", "Bàn mảnh gọn đặt ở lối vào."),
        ("Bàn console Bình Ba", "Bàn sau sofa để đèn và khung ảnh."),
        ("Bàn console Nam Du", "Bàn có ngăn kéo cất chìa khóa, đồ nhỏ."),
        ("Bàn console Hòn Mun", "Bàn chân thanh, làm hành lang nhẹ nhàng."),
        ("Bàn console Xuân Đài", "Bàn gỗ ấm cho góc đón khách."),
    ]),
]

# Families 11-18: category, rooms, warranty, assembly, then rows of
# (name, short description, material, width, depth, height, price).
NEW_FAMILIES = [
    ("tu-quan-ao", ["phong-ngu"], 24, True, [
        ("Tủ áo hai cánh Bạch Mã", "Tủ áo trắng hai cánh gọn cho phòng ngủ nhỏ.", "go-mdf", 900, 550, 1950, 5490000),
        ("Tủ áo cánh phẳng Pù Luông", "Tủ bốn cánh gỗ sáng, mặt phẳng hiện đại.", "go-soi", 1800, 600, 2200, 13900000),
        ("Tủ áo cổ điển Y Tý", "Tủ chân uốn viền vàng cho phong cách cổ điển.", "go-soi", 1200, 600, 2000, 15900000),
        ("Tủ áo mở Tà Xùa", "Hệ kệ mở và ngăn kéo cho phòng thay đồ.", "go-mdf", 1600, 550, 2100, 9900000),
        ("Tủ áo âm tường Hà Giang", "Tủ cánh trắng cao sát trần, tối ưu chỗ chứa.", "go-mdf", 2000, 600, 2400, 14500000),
    ]),
    ("tab-dau-giuong", ["phong-ngu"], 12, False, [
        ("Tab đầu giường Lan Hạ", "Tab hai ngăn mặt hoa văn, chân thanh mảnh.", "go-mdf", 450, 400, 550, 1290000),
        ("Tab gỗ An Bàng", "Tab gỗ ba ngăn tay nắm kim loại.", "go-soi", 500, 420, 600, 1890000),
        ("Tab phối màu Đại Lãnh", "Tab gỗ phối ngăn kéo xám trẻ trung.", "go-mdf", 450, 400, 520, 1190000),
        ("Tab một ngăn Dốc Lết", "Tab trắng một ngăn kèm kệ dưới.", "go-mdf", 480, 400, 620, 1090000),
        ("Tab trắng Ninh Chữ", "Tab ngăn kéo trắng nhẹ nhàng cạnh giường.", "go-mdf", 450, 380, 500, 990000),
    ]),
    ("ban-trang-diem", ["phong-ngu"], 12, True, [
        ("Bàn trang điểm Hoa Sữa", "Bàn gỗ gương tròn viền đèn ấm.", "go-soi", 1100, 450, 1450, 4690000),
        ("Bàn trang điểm Hoa Lan", "Bàn gương ba cánh phong cách cổ điển.", "go-soi", 1300, 500, 1600, 8900000),
        ("Bàn trang điểm Hoa Nhài", "Bàn trắng gương lớn cho góc làm đẹp dịu dàng.", "go-mdf", 900, 420, 1400, 3290000),
        ("Bàn trang điểm Hoa Ban", "Bàn mặt rộng, gương đứng đủ chỗ mỹ phẩm.", "go-mdf", 1200, 450, 1350, 3890000),
        ("Bàn trang điểm Hoa Sen", "Bàn treo tường gọn, gương chữ nhật.", "go-mdf", 1000, 400, 750, 2790000),
    ]),
    ("ke-tv", ["phong-khach"], 18, True, [
        ("Kệ TV Sông Đà", "Kệ tông tối nhiều ngăn cho phòng khách hiện đại.", "go-mdf", 1800, 400, 500, 4890000),
        ("Kệ TV Sông Hàn", "Kệ chân cao với ngăn kéo trắng.", "go-mdf", 1600, 400, 480, 3990000),
        ("Kệ TV Sông Lam", "Kệ treo trắng giấu dây gọn gàng.", "go-mdf", 2000, 380, 420, 5590000),
        ("Kệ TV Sông Hậu", "Kệ mặt gỗ khung trắng phong cách đồng quê.", "go-soi", 1700, 420, 520, 6290000),
        ("Kệ TV Sông Mã", "Hệ kệ gỗ liền tủ treo cho tường rộng.", "go-soi", 2400, 400, 1800, 9900000),
    ]),
    ("ban-lam-viec", ["phong-lam-viec"], 18, True, [
        ("Bàn làm việc Núi Dinh", "Bàn mặt trắng chân gỗ, sáng cho góc học tập.", "go-mdf", 1200, 600, 750, 2490000),
        ("Bàn làm việc Chứa Chan", "Bàn sẫm màu mặt rộng cho làm việc tại nhà.", "go-mdf", 1400, 650, 750, 3290000),
        ("Bàn làm việc Bà Đen", "Bàn khung thép mảnh đặt cạnh cửa sổ.", "thep", 1100, 550, 750, 2190000),
        ("Bàn làm việc Hàm Rồng", "Bàn mặt đen gọn cho laptop và đèn.", "go-mdf", 1000, 500, 750, 1690000),
        ("Bàn làm việc Ngự Lâm", "Bàn gỗ mặt dài cho người làm sáng tạo.", "go-soi", 1600, 700, 750, 5290000),
    ]),
    ("ghe-van-phong", ["phong-lam-viec"], 12, True, [
        ("Ghế lưới Gió Nồm", "Ghế xoay lưng lưới thoáng, đỡ thắt lưng.", "thep", 620, 620, 1100, 2390000),
        ("Ghế xoay Mây Trắng", "Ghế xoay bọc đệm màu kem, bánh xe êm.", "vai-boc", 600, 600, 1000, 2790000),
        ("Ghế làm việc gỗ Cò Trắng", "Ghế gỗ nan lưng cong kiểu Bắc Âu.", "go-soi", 520, 540, 950, 1490000),
        ("Ghế bọc nệm Mây Hồng", "Ghế lưng ôm nhẹ cho góc làm việc nữ tính.", "vai-boc", 560, 560, 870, 1890000),
        ("Ghế làm việc Đá Xám", "Ghế bọc vải xám chân thép tối giản.", "vai-boc", 580, 570, 850, 1690000),
    ]),
    ("den", ["phong-khach", "phong-ngu"], 12, False, [
        ("Đèn đứng Trăng Non", "Đèn đứng chao xếp ly tỏa sáng dịu.", "thep", 400, 400, 1500, 1390000),
        ("Đèn cây Sao Hôm", "Đèn cây thân đồng cho góc sofa.", "thep", 380, 380, 1650, 1590000),
        ("Đèn vòm Cầu Vồng", "Đèn cần vòm chiếu đúng góc đọc.", "thep", 900, 350, 1900, 2290000),
        ("Đèn bộ ba Đom Đóm", "Ba bóng chao trụ tạo điểm nhấn ánh sáng.", "thep", 700, 400, 1600, 2690000),
        ("Đèn bàn Hổ Phách", "Đèn bàn chao vải ấm cho đầu giường.", "thep", 300, 300, 480, 590000),
    ]),
    ("tham", ["phong-khach"], 6, False, [
        ("Thảm hoa lá Thu Vàng", "Thảm kem viền nâu thêu lá thanh nhã.", "soi-len", 1600, 2300, 12, 1890000),
        ("Thảm thổ cẩm Tây Nguyên", "Thảm dệt hoa văn hình học rực rỡ.", "soi-len", 1400, 2000, 10, 1590000),
        ("Thảm cổ điển Cung Đình", "Thảm họa tiết hoa dày đặc, tua rua hai đầu.", "soi-len", 2000, 2900, 12, 3490000),
        ("Thảm đỏ Gạch Nung", "Thảm đỏ trầm làm ấm sàn gỗ.", "soi-len", 1600, 2300, 11, 2190000),
        ("Thảm cói Kim Sơn", "Thảm cói tự nhiên mát chân cho lối vào.", "soi-coi", 800, 1200, 8, 450000),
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
