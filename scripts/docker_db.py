"""Docker and local one-command database helper. Credentials come from .env/environment.

Actions:
  migrate        Apply V001-V019 idempotently and verify 50 InnoDB tables.
  seed           Seed unified demo dataset (accounts, 90 products/270 SKUs, banners, articles, coupons).
  init           Run migrate + seed together (ideal for one-command dev & Docker startup).
  prepare-tests  Provision isolated test databases for Java integration tests.

Does not drop databases, reset stock on rerun, or seed the production furniture_shop schema.
"""
import argparse
import os
import re
from pathlib import Path
import sys
import bcrypt
import pymysql
from pymysql.constants import CLIENT
from schema_registry import (migration_paths, LATEST_TABLES, MIGRATION_RANGE,
                             verify_local_auth_migration)
from seed_demo_catalog import sql_rows
from seed_demo_data import content_and_promotions_sql, user_linked_demo_sql

ROOT = Path(__file__).resolve().parents[1]


def database_name(value):
    if not re.fullmatch(r"furniture_shop(?:_dev|_test_[a-z0-9_]+)?", value):
        raise ValueError("Unsupported database name. Use furniture_shop, furniture_shop_dev or furniture_shop_test_*.")
    return value


def run_migrate(sql, database, prepare_tests=False):
    paths = migration_paths()
    count = sql(
        "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=%s",
        (database,),
    )[0][0]
    if count == 0:
        sql(f"CREATE DATABASE IF NOT EXISTS `{database}` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci")
        bootstrap = paths[0].read_text(encoding="utf-8")
        bootstrap = bootstrap.replace(
            "CREATE DATABASE furniture_shop CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;",
            "",
        )
        bootstrap = bootstrap.replace("USE furniture_shop;", f"USE `{database}`;")
        sql(bootstrap)
    else:
        sql(f"USE `{database}`")
        if not {"products", "users", "product_variants"}.issubset({r[0] for r in sql("SHOW TABLES")}):
            raise ValueError("Existing schema is not the furniture application; no migration applied.")
    has_legacy_hash = True
    for path in paths[1:]:
        if path.name.startswith("V018__"):
            has_legacy_hash = bool(sql("SHOW COLUMNS FROM users LIKE 'password_hash'"))
            if not has_legacy_hash:
                continue
        if path.name.startswith("V019__") and has_legacy_hash:
            verified = sql(
                "SELECT (SELECT COUNT(*) FROM users)=(SELECT COUNT(*) FROM user_authentications WHERE provider='LOCAL') "
                "AND NOT EXISTS(SELECT 1 FROM users u LEFT JOIN user_authentications a "
                "ON a.user_id=u.id AND a.provider='LOCAL' WHERE a.id IS NULL "
                "OR a.provider_user_id<>CAST(u.id AS CHAR) OR BINARY a.password_hash<>BINARY u.password_hash)"
            )
            verify_local_auth_migration(str(verified[0][0]))
        sql(path.read_text(encoding="utf-8"))
    tables = {r[0] for r in sql("SHOW TABLES")}
    if tables != LATEST_TABLES:
        raise ValueError("Schema table inventory mismatch.")
    if not sql("SHOW COLUMNS FROM products LIKE 'version'"):
        raise ValueError("Catalog version column missing.")
    if prepare_tests:
        sql("CREATE DATABASE IF NOT EXISTS furniture_shop_test_legacy CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci")
    print(f"Verified {database}: {MIGRATION_RANGE}, {len(tables)} tables.")


def run_seed(connection, sql, database):
    if database != "furniture_shop_dev" and not database.startswith("furniture_shop_test_"):
        raise ValueError("Seed only accepts isolated development/test databases (furniture_shop_dev or furniture_shop_test_*).")
    password = os.environ.get("DEMO_PASSWORD", "")
    if len(password) < 10:
        raise ValueError("Set DEMO_PASSWORD with at least 10 characters in .env.")
    sql(f"USE `{database}`")
    hashed = bcrypt.hashpw(password.encode(), bcrypt.gensalt()).decode()
    connection.begin()
    demo_users = [
        ("admin", "ADMIN", "Quản trị viên Nếp Nhà"),
        ("staff", "STAFF", "Nhân viên vận hành"),
        ("customer", "CUSTOMER", "Nguyễn Minh Anh"),
    ]
    for username, role, full_name in demo_users:
        sql(
            "INSERT INTO users(username,email,full_name,status) "
            "VALUES(%s,%s,%s,'ACTIVE') "
            "ON DUPLICATE KEY UPDATE status='ACTIVE'",
            (username, f"{username}@nepnha.local", full_name),
        )
        sql(
            "INSERT INTO user_authentications(user_id,provider,provider_user_id,password_hash) "
            "SELECT id,'LOCAL',CAST(id AS CHAR),%s FROM users WHERE username=%s "
            "ON DUPLICATE KEY UPDATE password_hash=VALUES(password_hash),updated_at=CURRENT_TIMESTAMP(6)",
            (hashed, username),
        )
        sql(
            "INSERT IGNORE INTO user_roles(user_id,role_id) "
            "SELECT u.id,r.id FROM users u CROSS JOIN roles r WHERE u.username=%s AND r.code=%s",
            (username, role),
        )
    connection.commit()
    sql(sql_rows())
    sql(content_and_promotions_sql())
    sql(user_linked_demo_sql("admin", "customer"))
    print(
        f"Seeded {database}: 90 products / 270 SKUs, banners, articles, coupons, "
        "and demo accounts (admin / staff / customer using DEMO_PASSWORD from .env)."
    )


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=["migrate", "seed", "init", "prepare-tests"])
    parser.add_argument("--database", default=os.environ.get("DB_NAME", "furniture_shop_dev"), type=database_name)
    args = parser.parse_args()
    if args.action == "prepare-tests":
        args.database = "furniture_shop_test_commerce"
    connection = pymysql.connect(
        host=os.environ.get("DB_HOST", "mariadb"),
        port=int(os.environ.get("DB_PORT", "3306")),
        user=os.environ.get("DB_USERNAME", "root"),
        password=os.environ["DB_PASSWORD"],
        charset="utf8mb4",
        autocommit=True,
        client_flag=CLIENT.MULTI_STATEMENTS,
    )
    try:
        with connection.cursor() as cursor:
            def sql(statement, params=None):
                cursor.execute(statement, params)
                rows = cursor.fetchall()
                while cursor.nextset():
                    pass
                return rows

            sql("SET SESSION time_zone='+00:00'")
            if args.action in {"migrate", "prepare-tests"}:
                run_migrate(sql, args.database, prepare_tests=(args.action == "prepare-tests"))
                return
            if args.action == "init":
                run_migrate(sql, args.database)
                if args.database == "furniture_shop_dev" or args.database.startswith("furniture_shop_test_"):
                    run_seed(connection, sql, args.database)
                return
            run_seed(connection, sql, args.database)
    finally:
        connection.close()


if __name__ == "__main__":
    try:
        main()
    except Exception as error:
        print(
            "FAIL: " + (str(error) if isinstance(error, (ValueError, KeyError)) else type(error).__name__ + "; check database health/schema."),
            file=sys.stderr,
        )
        sys.exit(1)
