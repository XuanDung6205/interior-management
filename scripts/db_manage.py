"""Create/seed only disposable Commerce databases, never the real furniture_shop.

Requires DB_PASSWORD (and DEMO_PASSWORD for seed). Uses installed CLI/JDK;
passwords travel in child process environments, never command arguments/files.
"""
import argparse
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
from schema_registry import (LATEST_TABLES, MIGRATION_RANGE, migration_paths,
                             verify_local_auth_migration, verify_runtime_columns)

ROOT=Path(__file__).resolve().parents[1]

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action",choices=["create","seed","migrate","verify"])
    parser.add_argument("--database",required=True)
    parser.add_argument("--client",default=r"C:\Program Files\MariaDB 12.2\bin\mariadb.exe")
    args=parser.parse_args()
    if not re.fullmatch(r"furniture_shop_(?:dev|test_[a-z0-9_]+)",args.database):
        parser.error("Only furniture_shop_dev or furniture_shop_test_* is allowed; production is refused.")
    if not os.environ.get("DB_PASSWORD"):
        parser.error("Supply DB_PASSWORD in the process environment.")
    env=dict(os.environ,MYSQL_PWD=os.environ["DB_PASSWORD"])
    env.pop("DB_PASSWORD",None)
    client=[args.client,"--no-defaults","--protocol=tcp","--host="+env.get("DB_HOST","127.0.0.1"),"--port="+env.get("DB_PORT","3306"),"--user="+env.get("DB_USERNAME","root"),"--default-character-set=utf8mb4","--batch","--skip-column-names"]
    def sql(statement,database=None):
        command=client+(["--database="+database] if database else [])
        result=subprocess.run(command,input=statement,text=True,encoding="utf-8",capture_output=True,env=env)
        if result.returncode:
            # Avoid printing statements/hashed credentials included by CLI error output.
            codes=re.findall(r"ERROR \d+(?: \([A-Z0-9]{5}\))?",result.stderr)
            raise RuntimeError("; ".join(codes) or "MariaDB command failed; check connectivity and schema.")
        return result.stdout.strip()
    if args.action in {"create","migrate","verify"}:
        if args.action != "verify":
            migrations=migration_paths()
            if args.action=="migrate":
                embedding_type=sql("SELECT COLUMN_TYPE FROM information_schema.COLUMNS "
                                   f"WHERE TABLE_SCHEMA='{args.database}' AND TABLE_NAME='vector_store' AND COLUMN_NAME='embedding';")
                if embedding_type and embedding_type.lower()!="vector(768)":
                    raise RuntimeError("Existing vector_store.embedding is incompatible with VECTOR(768); migration stopped before changes and existing vector data was retained.")
            if args.action=="create":
                bootstrap=migrations[0].read_text(encoding="utf-8")
                assert bootstrap.count("CREATE DATABASE furniture_shop ")==1 and bootstrap.count("USE furniture_shop;")==1
                bootstrap=bootstrap.replace("CREATE DATABASE furniture_shop ",f"CREATE DATABASE {args.database} ").replace("USE furniture_shop;",f"USE {args.database};")
                sql(bootstrap)
            has_legacy_hash = True
            for migration in migrations[1:]:
                if migration.name.startswith("V018__"):
                    has_legacy_hash = sql("SELECT COUNT(*) FROM information_schema.COLUMNS "
                                          f"WHERE TABLE_SCHEMA='{args.database}' AND TABLE_NAME='users' AND COLUMN_NAME='password_hash'") == "1"
                    if not has_legacy_hash:
                        continue
                if migration.name.startswith("V019__") and has_legacy_hash:
                    verified = sql("SELECT (SELECT COUNT(*) FROM users)=(SELECT COUNT(*) FROM user_authentications WHERE provider='LOCAL') "
                        "AND NOT EXISTS(SELECT 1 FROM users u LEFT JOIN user_authentications a "
                        "ON a.user_id=u.id AND a.provider='LOCAL' WHERE a.id IS NULL "
                        "OR a.provider_user_id<>CAST(u.id AS CHAR) OR BINARY a.password_hash<>BINARY u.password_hash)")
                    verify_local_auth_migration(verified)
                sql(migration.read_text(encoding="utf-8"),args.database)
        inventory=sql("SELECT TABLE_NAME,TABLE_TYPE,COALESCE(ENGINE,'') FROM information_schema.TABLES "
                      f"WHERE TABLE_SCHEMA='{args.database}' ORDER BY TABLE_NAME;")
        entries=[line.split("\t") for line in inventory.splitlines()]
        if any(len(row)!=3 or row[1:]!=["BASE TABLE","InnoDB"] for row in entries) or {row[0] for row in entries}!=LATEST_TABLES:
            raise RuntimeError(f"Expected the exact {len(LATEST_TABLES)}-table InnoDB commerce inventory after "+MIGRATION_RANGE+".")
        columns=sql("SELECT TABLE_NAME,COLUMN_NAME,COLUMN_TYPE FROM information_schema.COLUMNS "
                    f"WHERE TABLE_SCHEMA='{args.database}' AND TABLE_NAME IN ('vector_store','commerce_vector_reindex_outbox','products');")
        verify_runtime_columns(columns)
        print(f"Verified {args.database}: exact {len(LATEST_TABLES)} InnoDB tables, VECTOR(768), V014 vector, V015 catalog, V016 password-reset, V017 cleanup and V018-V019 authentication schema "+MIGRATION_RANGE+".")
        return
    if len(os.environ.get("DEMO_PASSWORD",""))<10:
        parser.error("Supply DEMO_PASSWORD with at least 10 characters; it is not printed.")
    candidates=[]
    if os.environ.get("JAVA_HOME"):candidates.append(Path(os.environ["JAVA_HOME"])/"bin/java.exe")
    for directory in [Path(r"C:\Program Files\Amazon Corretto"),Path(r"C:\Program Files\Java")]:
        if directory.exists():candidates.extend(sorted(directory.glob("*/bin/java.exe"),reverse=True))
    java=next((str(p) for p in candidates if p.exists()),None) or shutil.which("java")
    jars=Path.home()/".m2/repository"
    crypto=sorted((jars/"org/springframework/security/spring-security-crypto").glob("*/*.jar"))
    logging=sorted((jars/"commons-logging/commons-logging").glob("*/*.jar"))
    if not java or not crypto or not logging:
        parser.error("Run the Maven build first so JDK and spring-security-crypto/commons-logging are available.")
    hashed=subprocess.run([java,"-cp",os.pathsep.join(map(str,[crypto[-1],logging[-1]])),str(ROOT/"scripts/HashDemoPassword.java")],capture_output=True,text=True,env=env,timeout=30)
    if hashed.returncode or not re.fullmatch(r"\$2[aby]\$\d\d\$[./A-Za-z0-9]{53}",hashed.stdout):
        raise RuntimeError("Could not hash the demo password; no seed data was written.")
    password_hash=hashed.stdout
    seed="START TRANSACTION;\n"
    for username,role,name in [("admin","ADMIN","Quản trị Commerce"),("customer","CUSTOMER","Khách hàng Commerce")]:
        seed+=f"INSERT INTO users(username,email,full_name,status) VALUES('{username}','{username}@example.invalid','{name}','ACTIVE') ON DUPLICATE KEY UPDATE status='ACTIVE';\n"
        seed+=f"INSERT INTO user_authentications(user_id,provider,provider_user_id,password_hash) SELECT id,'LOCAL',CAST(id AS CHAR),'{password_hash}' FROM users WHERE username='{username}' ON DUPLICATE KEY UPDATE password_hash=VALUES(password_hash),updated_at=CURRENT_TIMESTAMP(6);\n"
        seed+=f"INSERT IGNORE INTO user_roles(user_id,role_id) SELECT u.id,r.id FROM users u CROSS JOIN roles r WHERE u.username='{username}' AND r.code='{role}';\n"
    seed+="INSERT INTO categories(name,slug) VALUES('Nội thất phòng khách','demo-phong-khach') ON DUPLICATE KEY UPDATE name=VALUES(name);\n"
    fixtures=[("Sofa Modena","demo-modena","MODENA-KEM","Kem / 2 mét","12900000.00","photo-1555041469-a586c61ea9bc"),("Bàn trà Oslo","demo-oslo","OSLO-SOI","Gỗ sồi tự nhiên","2490000.00","photo-1533090161767-e6ffed986c88"),("Ghế thư giãn Aalto","demo-aalto","AALTO-BE","Vải beige","3890000.00","photo-1567538096630-e0c55bd6374c")]
    for name,slug,sku,variant,price,photo in fixtures:
        seed+=f"INSERT INTO products(category_id,name,slug,short_description,status,warranty_months,assembly_required) SELECT id,'{name}','{slug}','Dữ liệu nội thất demo riêng cho Commerce','ACTIVE',24,{1 if slug=='demo-modena' else 0} FROM categories WHERE slug='demo-phong-khach' ON DUPLICATE KEY UPDATE name=VALUES(name),assembly_required=VALUES(assembly_required);\n"
        seed+=f"INSERT INTO product_variants(product_id,sku,variant_key,name,price,color_name) SELECT id,'{sku}','default','{variant}',{price},'Tự nhiên' FROM products WHERE slug='{slug}' ON DUPLICATE KEY UPDATE price=VALUES(price);\n"
        seed+=f"INSERT IGNORE INTO inventory_balances(warehouse_id,variant_id,on_hand_quantity) SELECT w.id,v.id,50 FROM warehouses w CROSS JOIN product_variants v WHERE w.code='MAIN' AND v.sku='{sku}';\n"
        seed+=f"INSERT INTO product_images(product_id,url,alt_text) SELECT p.id,'https://images.unsplash.com/{photo}?auto=format&fit=crop&w=640&q=80','{name}' FROM products p WHERE p.slug='{slug}' AND NOT EXISTS(SELECT 1 FROM product_images i WHERE i.product_id=p.id);\n"
    seed+="COMMIT;"
    sql(seed,args.database)
    print("Seeded isolated DB "+args.database+": admin / customer, three furniture SKUs, MAIN inventory. Use the password you supplied; it was not saved or printed.")

if __name__=="__main__":
    try:main()
    except (RuntimeError,subprocess.TimeoutExpired) as error:
        print("FAIL: "+str(error),file=sys.stderr);sys.exit(1)
