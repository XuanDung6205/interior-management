"""One distinct licensed illustrative photo for each NN-DEMO product SKU.

Each row is (provider, asset identifier, source page). Providers: project, StockSnap (CC0),
Unsplash (Unsplash License) and Pexels (Pexels License). The order follows
FAMILIES x STYLES in seed_demo_catalog.py. Sources are documented per SKU.
"""

PHOTOS = (
    # Sofa vải
    (("project", "sofa-modena.jpg", ""),
     ("stocksnap", "WDVIQZEXML", ""),
     ("unsplash", "photo-1754557409108-cccb4205d5dc", "https://unsplash.com/photos/a-cozy-living-room-with-a-comfortable-sofa-PT13eKtZJSg"),
     ("unsplash", "photo-1776186243368-50a3ed7cd200", "https://unsplash.com/photos/a-textured-beige-sofa-with-a-pillow-and-curtains-KbjrgKlkcBI"),
     ("stocksnap", "OZ2BTL055Z", "")),
    # Sofa thư giãn
    (("project", "gallery-soft-living.jpg", ""),
     ("project", "gallery-living-room.jpg", ""),
     ("project", "home-hero.jpg", ""),
     ("unsplash", "photo-1775029676739-86443af4010d", "https://unsplash.com/photos/a-beige-sofa-with-decorative-pillows-and-a-side-table-pYqXT6hoRbQ"),
     ("unsplash", "photo-1771577067936-680c2f795e5f", "https://unsplash.com/photos/two-beige-sofas-in-a-modern-living-room-oGJLFNnD_Ek")),
    # Bàn trà
    (("project", "ban-tra-oslo.jpg", ""),
     ("stocksnap", "8JQITZ05LX", ""),
     ("stocksnap", "L4SNGYZWL4", ""),
     ("stocksnap", "Y1OCF92P69", ""),
     ("unsplash", "photo-1789799223021-e8fb04e10b0b", "https://unsplash.com/photos/wooden-coffee-table-in-living-room-jYUjS2uM_I0")),
    # Ghế bành
    (("project", "ghe-aalto.jpg", ""),
     ("project", "gallery-reading-corner.jpg", ""),
     ("stocksnap", "SHE40GOPPL", ""),
     ("unsplash", "photo-1549436304-3bfb7b6aab87", "https://unsplash.com/photos/beige-armchair-KM4DlEItBFk"),
     ("unsplash", "photo-1789799223024-777e6d9f3423", "https://unsplash.com/photos/armchairs-and-wooden-table-in-living-room-DEt9ZUZ6E1I")),
    # Bàn ăn
    (("project", "gallery-dining-room.jpg", ""),
     ("stocksnap", "11VBKSE76A", ""),
     ("stocksnap", "LTCQNB2L7A", ""),
     ("stocksnap", "NCEEGGU7W4", ""),
     ("stocksnap", "3J13XAT5LM", "")),
    # Ghế ăn
    (("stocksnap", "VMJ6JJFFWR", ""),
     ("stocksnap", "LHKILYV8X0", ""),
     ("stocksnap", "EWWJV5R5RR", ""),
     ("stocksnap", "CCF37A44AB", ""),
     ("unsplash", "photo-1706275513127-e06fa0f0bb85", "https://unsplash.com/photos/a-row-of-wooden-chairs-sitting-next-to-a-wooden-table-IiU7i-4vvbM")),
    # Giường ngủ
    (("project", "gallery-bedroom.jpg", ""),
     ("stocksnap", "C26E1DKA02", ""),
     ("stocksnap", "EGXWIV409M", ""),
     ("stocksnap", "12B5400E80", ""),
     ("stocksnap", "XWI13131WH", "")),
    # Tủ lưu trữ
    (("project", "gallery-entryway.jpg", ""),
     ("stocksnap", "LR60D994WA", ""),
     ("stocksnap", "YISUDLOYC3", ""),
     ("stocksnap", "HGD72DTYOO", ""),
     ("unsplash", "photo-1755288556494-df59e71850b8", "https://unsplash.com/photos/modern-wooden-cabinets-with-an-open-door-and-shelves-o98pufp8Khk")),
    # Kệ sách
    (("stocksnap", "14B430281B", ""),
     ("stocksnap", "0SP70JWWOK", ""),
     ("stocksnap", "1XAJHYVE9L", ""),
     ("stocksnap", "KVIJTZ5LHP", ""),
     ("unsplash", "photo-1767020990986-e6c41985d8a9", "https://unsplash.com/photos/books-and-decor-on-wooden-shelves-with-warm-lighting-pHcUSqqCYh8")),
    # Bàn console
    (("unsplash", "photo-1767963758785-b9def36c13e3", "https://unsplash.com/photos/modern-wooden-sideboard-with-decorative-items-and-lamp-UrQeWGobTnI"),
     ("unsplash", "photo-1585128792020-803d29415281", "https://unsplash.com/photos/minimalist-living-room-with-wooden-sideboard-aX1TTOuq83M"),
     ("unsplash", "photo-1556408977-c2ca2733ab41", "https://unsplash.com/photos/white-wooden-sideboard-CZee_4W6hRI"),
     ("unsplash", "photo-1778731525521-d0e6477b1bda", "https://unsplash.com/photos/modern-entryway-with-console-table-and-mirror-O-8VMFGgG_A"),
     ("unsplash", "photo-1758974782657-e5ada4b01c3c", "https://unsplash.com/photos/modern-wooden-sideboard-with-shelves-and-decor-OufPLukHBoE")),
    # Tủ quần áo
    (("pexels", "7166634", "https://www.pexels.com/photo/white-minimalist-wardrobe-in-room-7166634/"),
     ("pexels", "38697208", "https://www.pexels.com/photo/contemporary-minimalist-wooden-wardrobe-in-bedroom-38697208/"),
     ("pexels", "8135247", "https://www.pexels.com/photo/vintage-cabinet-standing-in-room-8135247/"),
     ("pexels", "7061419", "https://www.pexels.com/photo/brown-wooden-shelves-7061419/"),
     ("pexels", "6508343", "https://www.pexels.com/photo/potted-codiaeum-variegatum-plant-placed-near-wardrobe-in-room-6508343/")),
    # Tab đầu giường
    (("pexels", "18071794", "https://www.pexels.com/photo/furniture-in-bedroom-18071794/"),
     ("pexels", "14172822", "https://www.pexels.com/photo/wooden-table-with-drawers-14172822/"),
     ("pexels", "33000100", "https://www.pexels.com/photo/modern-minimalist-wooden-side-table-furniture-33000100/"),
     ("pexels", "6127434", "https://www.pexels.com/photo/drinks-on-top-of-a-wooden-bedside-table-6127434/"),
     ("pexels", "2082092", "https://www.pexels.com/photo/white-table-lamp-on-top-of-nightstand-2082092/")),
    # Bàn trang điểm
    (("pexels", "6268370", "https://www.pexels.com/photo/mirror-decorated-with-sea-themed-figurines-6268370/"),
     ("pexels", "16476339", "https://www.pexels.com/photo/antique-dressing-table-16476339/"),
     ("pexels", "12124036", "https://www.pexels.com/photo/vanity-space-with-flowers-lipstick-and-coffee-standing-on-a-table-12124036/"),
     ("pexels", "6045340", "https://www.pexels.com/photo/set-of-beauty-supplies-on-table-with-mirror-6045340/"),
     ("pexels", "6970071", "https://www.pexels.com/photo/interior-of-modern-room-with-square-mirror-6970071/")),
    # Kệ TV
    (("pexels", "13675281", "https://www.pexels.com/photo/a-living-room-with-a-television-13675281/"),
     ("pexels", "28195650", "https://www.pexels.com/photo/a-modern-tv-stand-with-a-blue-wall-behind-it-28195650/"),
     ("pexels", "39338464", "https://www.pexels.com/photo/modern-living-room-with-wall-mounted-tv-39338464/"),
     ("pexels", "29114709", "https://www.pexels.com/photo/elegant-autumn-decor-living-room-setup-in-sao-paulo-29114709/"),
     ("pexels", "12990601", "https://www.pexels.com/photo/a-living-room-with-wooden-furniture-12990601/")),
    # Bàn làm việc
    (("pexels", "36123565", "https://www.pexels.com/photo/modern-workspace-with-laptop-and-books-on-desk-36123565/"),
     ("pexels", "27467770", "https://www.pexels.com/photo/laptop-and-camera-on-desk-27467770/"),
     ("pexels", "15062127", "https://www.pexels.com/photo/modern-home-office-design-15062127/"),
     ("pexels", "2528118", "https://www.pexels.com/photo/photo-of-a-laptop-and-a-tablet-on-the-table-2528118/"),
     ("pexels", "10132489", "https://www.pexels.com/photo/computer-laptop-on-working-table-10132489/")),
    # Ghế văn phòng
    (("pexels", "20388126", "https://www.pexels.com/photo/armchair-in-darkness-in-room-20388126/"),
     ("pexels", "5644330", "https://www.pexels.com/photo/white-and-black-rolling-chair-beside-white-wooden-desk-5644330/"),
     ("pexels", "265096", "https://www.pexels.com/photo/white-wooden-chair-beside-table-265096/"),
     ("pexels", "7045861", "https://www.pexels.com/photo/modern-chair-placed-near-table-with-round-shaped-mirror-7045861/"),
     ("pexels", "6782479", "https://www.pexels.com/photo/apartment-interior-with-bed-near-table-with-chair-6782479/")),
    # Đèn
    (("pexels", "18873546", "https://www.pexels.com/photo/floor-lamp-glowing-in-front-of-empty-shelves-18873546/"),
     ("pexels", "28319154", "https://www.pexels.com/photo/a-living-room-with-a-blue-wall-and-a-tv-28319154/"),
     ("pexels", "6999652", "https://www.pexels.com/photo/black-chairs-under-the-lamp-6999652/"),
     ("pexels", "11850174", "https://www.pexels.com/photo/lamps-in-a-room-11850174/"),
     ("pexels", "1612726", "https://www.pexels.com/photo/shallow-focus-photography-of-table-lamp-1612726/")),
    # Thảm
    (("pexels", "28379849", "https://www.pexels.com/photo/a-decorative-tile-with-a-vine-design-on-it-28379849/"),
     ("pexels", "4153159", "https://www.pexels.com/photo/white-red-and-black-textile-4153159/"),
     ("pexels", "28379962", "https://www.pexels.com/photo/a-rug-with-a-floral-design-on-it-28379962/"),
     ("pexels", "13796199", "https://www.pexels.com/photo/a-brown-carpet-on-wooden-floor-13796199/"),
     ("pexels", "14187813", "https://www.pexels.com/photo/slippers-on-the-floor-14187813/"))
)

assert len(PHOTOS) == 18 and all(len(group) == 5 for group in PHOTOS)
assert len({(provider, identifier) for group in PHOTOS for provider, identifier, _ in group}) == 90


def filename(family_index, style_index):
    return f"NN-DEMO-{family_index:02d}-{style_index:02d}.jpg"


def source_url(photo):
    provider, identifier, _ = photo
    if provider == "stocksnap":
        return f"https://cdn.stocksnap.io/img-thumbs/960w/{identifier}.jpg"
    if provider == "unsplash":
        return f"https://images.unsplash.com/{identifier}?auto=format&fit=crop&w=960&q=80&fm=jpg"
    if provider == "pexels":
        return f"https://images.pexels.com/photos/{identifier}/pexels-photo-{identifier}.jpeg?auto=compress&cs=tinysrgb&w=960&h=720&fit=crop"
    return None
