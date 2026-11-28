"""Seed 90 original demo products into a selected furniture database.

Each of the 90 products has three SKUs and one distinct illustrative JPEG.
Variant colors and additional room photos are explicitly demo illustrations.
Run with DB_PASSWORD in the environment. The primary DB requires an explicit flag.
Re-running does not reset stock or orders.
"""

import argparse
import os
from pathlib import Path
import shutil
import subprocess
import sys
import hashlib

from demo_catalog_images import PHOTOS, filename
from demo_catalog_products import CATEGORIES, CATEGORY_PARENT, MATERIALS, PRODUCTS, ROOMS, STYLES

ROOT = Path(__file__).resolve().parents[1]
MATERIAL_NAMES = {slug: name for name, slug in MATERIALS}


def quote(value):
    return "CONVERT(X'" + str(value).encode("utf-8").hex() + "' USING utf8mb4)"


def keys(item):
    code = f"{item['family']:02d}-{item['style']:02d}"
    return f"demo-{item['category']}-{code}", f"NN-DEMO-{code}"


def long_description(item):
    color = STYLES[item["style"] - 1][0]
    return f"{item['short']} Màu {color.lower()}. Thông số và giá chỉ dùng để minh họa trong project nhóm."


def rename_legacy(item):
    """Give the first 50 products their own names once; rows an admin already renamed are left alone."""
    if not item["legacy_name"]:
        return []
    slug, sku = keys(item)
    old, name = item["legacy_name"], item["name"]
    legacy_style = " ".join(old.split(" ")[-2:])
    product = f"(SELECT id FROM products WHERE slug={quote(slug)})"
    return [
        f"UPDATE products SET name={quote(name)},short_description={quote(item['short'])},description={quote(long_description(item))},"
        f"seo_title={quote(name + ' | Nếp Nhà')},seo_description={quote(item['short'])} WHERE slug={quote(slug)} AND name={quote(old)};",
        f"UPDATE product_variants SET name={quote(STYLES[item['style'] - 1][0])} WHERE sku={quote(sku)} AND name={quote(legacy_style)};",
        f"UPDATE product_images SET alt_text={quote('Ảnh minh họa cho ' + name)} WHERE product_id={product} AND alt_text={quote('Ảnh minh họa cho ' + old)};",
    ]


def sql_rows():
    statements = ["START TRANSACTION;"]
    statements.append("INSERT INTO brands(name,slug,description,country_code) VALUES('Nếp Nhà Studio','nep-nha-studio','Thương hiệu demo của project nội thất','VN') ON DUPLICATE KEY UPDATE name=VALUES(name);")
    for name, slug in CATEGORIES:
        statements.append(f"INSERT INTO categories(name,slug) VALUES({quote(name)},{quote('demo-' + slug)}) ON DUPLICATE KEY UPDATE name=VALUES(name);")
    for name, slug in ROOMS:
        statements.append(f"INSERT INTO rooms(name,slug) VALUES({quote(name)},{quote('demo-' + slug)}) ON DUPLICATE KEY UPDATE name=VALUES(name);")
    for name, slug in MATERIALS:
        statements.append(f"INSERT INTO materials(name,slug) VALUES({quote(name)},{quote('demo-' + slug)}) ON DUPLICATE KEY UPDATE id=LAST_INSERT_ID(id);")
    for item in PRODUCTS:
        slug, sku = keys(item)
        name, short = item["name"], item["short"]
        color, hex_color, _ = STYLES[item["style"] - 1]
        width, depth, height, price = item["width"], item["depth"], item["height"], item["price"]
        compare = ((price * 115 // 100 + 99999) // 100000) * 100000 if item["style"] in (2, 4) else None
        product = f"(SELECT id FROM products WHERE slug={quote(slug)})"
        variant = f"(SELECT id FROM product_variants WHERE sku={quote(sku)})"
        image_url = "/images/catalog/" + filename(item["family"], item["style"])
        alt_text = "Ảnh minh họa cho " + name
        statements.append(
            "INSERT INTO products(category_id,brand_id,name,slug,short_description,description,care_instructions,warranty_months,assembly_required,status,seo_title,seo_description) "
            f"SELECT c.id,b.id,{quote(name)},{quote(slug)},{quote(short)},{quote(long_description(item))},"
            f"{quote('Lau nhẹ bằng khăn mềm; tránh ngâm nước và để sát nguồn nhiệt.')},{item['warranty']},{int(item['assembly'])},'ACTIVE',{quote(name + ' | Nếp Nhà')},{quote(short)} "
            f"FROM categories c CROSS JOIN brands b WHERE c.slug={quote('demo-' + item['category'])} AND b.slug='nep-nha-studio' "
            "ON DUPLICATE KEY UPDATE id=LAST_INSERT_ID(products.id);"
        )
        statements.append(
            "INSERT INTO product_variants(product_id,sku,variant_key,name,color_name,color_hex,size_label,width_mm,depth_mm,height_mm,price,compare_at_price,lead_time_days,status) "
            f"SELECT p.id,{quote(sku)},'default',{quote(color)},{quote(color)},{quote(hex_color)},"
            f"{quote(f'{width} × {depth} × {height} mm')},{width},{depth},{height},{price},"
            f"{compare if compare else 'NULL'},3,'ACTIVE' FROM products p WHERE p.slug={quote(slug)} "
            "ON DUPLICATE KEY UPDATE id=LAST_INSERT_ID(product_variants.id);"
        )
        for room in item["rooms"]:
            statements.append(f"INSERT IGNORE INTO product_rooms(product_id,room_id) SELECT {product},id FROM rooms WHERE slug={quote('demo-' + room)};")
        statements.append(f"INSERT IGNORE INTO variant_materials(variant_id,material_id) SELECT {variant},id FROM materials WHERE slug={quote('demo-' + item['material'])};")
        if item["legacy_photo"]:
            old_urls = [f"/images/{item['legacy_photo']}"] + (["/images/gallery-living-room.jpg"] if item["family"] == 10 else [])
            statements.append(
                f"UPDATE product_images SET url={quote(image_url)},alt_text={quote(alt_text)} "
                f"WHERE product_id={product} AND url IN ({','.join(quote(url) for url in old_urls)});"
            )
        statements.append(
            "INSERT INTO product_images(product_id,url,alt_text,sort_order) "
            f"SELECT {product},{quote(image_url)},{quote(alt_text)},0 "
            f"WHERE NOT EXISTS(SELECT 1 FROM product_images WHERE product_id={product} AND url={quote(image_url)});"
        )
        for order, spec_name, spec_value, unit in [
            (1, "Chiều rộng", width, "mm"), (2, "Chiều sâu", depth, "mm"),
            (3, "Chiều cao", height, "mm"), (4, "Chất liệu chính", MATERIAL_NAMES[item["material"]], None),
        ]:
            statements.append(
                "INSERT INTO product_specifications(product_id,name,value,unit,sort_order) "
                f"VALUES({product},{quote(spec_name)},{quote(spec_value)},{quote(unit) if unit else 'NULL'},{order}) "
                "ON DUPLICATE KEY UPDATE id=LAST_INSERT_ID(id);"
            )
        statements.append(
            "INSERT IGNORE INTO inventory_balances(warehouse_id,variant_id,on_hand_quantity) "
            f"SELECT w.id,{variant},12 FROM warehouses w WHERE w.code='MAIN';"
        )
        statements.extend(rename_legacy(item))
    statements.extend(catalog_extensions())
    statements.append("COMMIT;")
    return "\n".join(statements)


def target_database(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--database")
    parser.add_argument("--allow-main-db", action="store_true",
                        help="Explicitly permit seeding the primary furniture_shop database after backing it up.")
    args = parser.parse_args(argv)
    database = args.database or os.environ.get("DB_NAME", "furniture_shop_tv3_dev")
    if database == "furniture_shop":
        if args.database != "furniture_shop" or not args.allow_main_db:
            raise RuntimeError("furniture_shop requires --database furniture_shop --allow-main-db and a verified backup.")
    elif database in ("furniture_shop_tv3_dev", "furniture_shop_test_ci_demo"):
        if args.allow_main_db:
            raise RuntimeError("--allow-main-db may only be used with furniture_shop.")
    else:
        raise RuntimeError("Only furniture_shop, furniture_shop_tv3_dev or furniture_shop_test_ci_demo can be seeded.")
    return database


def catalog_extensions():
    """Cover TV2 workflows while preserving existing SKU IDs and real stock changes."""
    statements=[]
    for name,slug in ROOMS:
        statements.append(f"INSERT INTO categories(name,slug,sort_order) VALUES({quote('Nội thất ' + name.lower())},{quote('demo-noi-that-' + slug)},0) ON DUPLICATE KEY UPDATE id=LAST_INSERT_ID(id);")
    for child,parent in CATEGORY_PARENT.items():
        statements.append(f"UPDATE categories c JOIN categories p ON p.slug={quote('demo-noi-that-'+parent)} SET c.parent_id=p.id WHERE c.slug={quote('demo-'+child)} AND c.parent_id IS NULL;")
    collections=[('Nhà ấm mỗi ngày','demo-nha-am','Nội thất dịu nhẹ cho những khoảnh khắc cả nhà bên nhau.'),('Mộc & tối giản','demo-moc-toi-gian','Thiết kế gỗ mộc, đường nét gọn và công năng cho không gian vừa đủ.'),('Góc nghỉ an yên','demo-an-yen','Một góc nhỏ để đọc, nghỉ và tận hưởng nhịp sống chậm.')]
    for order,(name,slug,description) in enumerate(collections):
        statements.append(f"INSERT INTO collections(name,slug,description,sort_order) VALUES({quote(name)},{quote(slug)},{quote(description)},{order}) ON DUPLICATE KEY UPDATE id=LAST_INSERT_ID(id);")
    for item in PRODUCTS:
        slug,base_sku=keys(item)
        product=f"(SELECT id FROM products WHERE slug={quote(slug)})"
        collection='demo-moc-toi-gian' if item['material']=='go-soi' else 'demo-nha-am'
        statements.append(f"INSERT IGNORE INTO collection_products(collection_id,product_id) SELECT c.id,p.id FROM collections c CROSS JOIN products p WHERE c.slug={quote(collection)} AND p.slug={quote(slug)};")
        if item['family'] in (1,4,7,9,17,18):
            statements.append(f"INSERT IGNORE INTO collection_products(collection_id,product_id) SELECT c.id,p.id FROM collections c CROSS JOIN products p WHERE c.slug='demo-an-yen' AND p.slug={quote(slug)};")
        for suffix,color,hex_value,width_delta,price_delta in [('BE-L','Be ấm','#C9B8A1',200,500000),('NAU-M','Nâu trầm','#70543E',100,200000)]:
            sku=base_sku+'-'+suffix
            width=item['width']+width_delta
            size=f"{width} × {item['depth']} × {item['height']} mm"
            # Preserve the size label of the twelve previously published extra SKUs.
            if item['style']==1 and item['family'] in (1,3,4,5,7,8):
                size=str(width)+' mm'
            statements.append(f"INSERT INTO product_variants(product_id,sku,variant_key,name,color_name,color_hex,size_label,width_mm,depth_mm,height_mm,price,lead_time_days,status) VALUES({product},{quote(sku)},{quote(suffix.lower())},{quote(color+' / '+str(width)+' mm')},{quote(color)},{quote(hex_value)},{quote(size)},{width},{item['depth']},{item['height']},{item['price']+price_delta},5,'ACTIVE') ON DUPLICATE KEY UPDATE id=LAST_INSERT_ID(id);")
            variant=f"(SELECT id FROM product_variants WHERE sku={quote(sku)})"
            statements.append(f"INSERT IGNORE INTO variant_materials(variant_id,material_id) SELECT {variant},id FROM materials WHERE slug={quote('demo-'+item['material'])};")
            statements.append(f"INSERT IGNORE INTO inventory_balances(warehouse_id,variant_id,on_hand_quantity) SELECT w.id,{variant},8 FROM warehouses w WHERE w.code='MAIN';")
        if item['style']==1 and item['family'] in (1,3,4,5,7,8):
            # Room photos are explicitly labelled inspiration, never another view of the SKU.
            room_photo={'phong-khach':'gallery-living-room.jpg','phong-an':'gallery-dining-room.jpg','phong-ngu':'gallery-bedroom.jpg'}[item['rooms'][0]]
            for order,photo in [(1,room_photo),(2,'gallery-reading-corner.jpg')]:
                url='/images/'+photo
                alt='Ảnh tham khảo bố trí không gian, không phải ảnh SKU đang chọn'
                statements.append(f"INSERT INTO product_images(product_id,url,alt_text,sort_order) SELECT {product},{quote(url)},{quote(alt)},{order} WHERE NOT EXISTS(SELECT 1 FROM product_images WHERE product_id={product} AND url={quote(url)});")
    # External SQL changes must conflict with an already-open admin editor.
    demo_slugs=','.join(quote(keys(item)[0]) for item in PRODUCTS)
    statements.append(f"UPDATE products SET version=version+1 WHERE slug IN ({demo_slugs});")
    # Reuse TV5's durable worker; no credentials or embedding call in seed SQL.
    statements.append(f"INSERT INTO commerce_vector_reindex_outbox(product_id,action,state,next_attempt_at) SELECT p.id,'UPSERT','PENDING',UTC_TIMESTAMP(6) FROM products p WHERE p.slug IN ({demo_slugs}) AND NOT EXISTS(SELECT 1 FROM commerce_vector_reindex_outbox o WHERE o.product_id=p.id AND o.state IN ('PENDING','RETRY'));")
    return statements


def main():
    database = target_database()
    password = os.environ.get("DB_PASSWORD")
    if not password:
        raise RuntimeError("Supply DB_PASSWORD in the environment.")
    hashes = set()
    for family in range(1, len(PHOTOS) + 1):
        for style in range(1, len(PHOTOS[family - 1]) + 1):
            image = ROOT / "frontend/public/images/catalog" / filename(family, style)
            if not image.is_file():
                raise RuntimeError(f"Missing catalog image: {image.name}")
            digest = hashlib.sha256(image.read_bytes()).digest()
            if digest in hashes:
                raise RuntimeError(f"Duplicate catalog image: {image.name}")
            hashes.add(digest)
    client = [os.environ.get("MARIADB_CLIENT") or shutil.which("mariadb") or r"C:\Program Files\MariaDB 12.2\bin\mariadb.exe",
              "--no-defaults", "--protocol=tcp", "--host=" + os.environ.get("DB_HOST", "127.0.0.1"),
              "--port=" + os.environ.get("DB_PORT", "3306"),
              "--user=" + os.environ.get("DB_USERNAME", "root"), "--database=" + database,
              "--default-character-set=utf8mb4", "--batch", "--skip-column-names"]
    result = subprocess.run(client, input=sql_rows(), text=True, encoding="utf-8", capture_output=True,
                            env=dict(os.environ, MYSQL_PWD=password))
    if result.returncode:
        raise RuntimeError("MariaDB seed failed; check connection and V001-V015 schema.")
    print(f"Seeded 90 demo products and 270 SKUs into {database}, with categories, details, illustrations and initial MAIN stock.")


if __name__ == "__main__":
    try:
        main()
    except (RuntimeError, FileNotFoundError) as error:
        print(f"FAIL: {error}", file=sys.stderr)
        sys.exit(1)
