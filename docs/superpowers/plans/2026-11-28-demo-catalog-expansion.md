# Demo Catalog Expansion Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Give every demo product a unique name and add 8 new furniture categories (40 products, 120 SKUs), each with its own licensed photo.

**Architecture:** `scripts/seed_demo_catalog.py` switches from FAMILIES × STYLES name composition to an explicit per-product table. The existing 50 rows keep their SKU, slug, price and stock. The 40 new rows use families 11–18. `scripts/demo_catalog_images.py` gains 8 photo rows. The downloader stores JPEGs under `frontend/public/images/catalog`. The SQL bundle is regenerated, and the e2e tests and verifier counts follow.

**Tech Stack:** Python 3 seed scripts, MariaDB 12.2, React header (`StoreHeader.jsx`), Playwright, Vitest.

**Spec:** `docs/superpowers/specs/2026-11-28-demo-catalog-expansion-design.md`

## Global Constraints

- Old SKUs `NN-DEMO-01-01` … `NN-DEMO-10-05` (and their `-BE-L` / `-NAU-M` children) keep SKU, slug, price, compare price and stock. Only `products.name`, short and long description, SEO text and image alt text change.
- New SKUs are `NN-DEMO-11-01` … `NN-DEMO-18-05`, slug `demo-<category>-<ff>-<ss>`, plus `-BE-L` and `-NAU-M` children. Totals: 90 products, 270 SKUs.
- New categories (slug prefix `demo-`): `tu-quan-ao`, `tab-dau-giuong`, `ban-trang-diem`, `ke-tv`, `ban-lam-viec`, `ghe-van-phong`, `den`, `tham`. New room: `demo-phong-lam-viec` ("Phòng làm việc").
- Images are JPEGs from Unsplash (Unsplash License) or StockSnap (CC0) only. Each image is checked by eye, every SKU photo is distinct (SHA-256), and no logos or brands are visible.
- Seeding is idempotent and runs only against `furniture_shop`, `furniture_shop_tv3_dev` or `furniture_shop_test_ci_demo`. No migration is added.

## Review Focus

- Re-running the seed on a DB that already has the old 150 SKUs must rename products without duplicating rows or resetting stock. Test: Task 2, step 4.
- A new product's photo shows a different furniture type than its category. Test: Task 1 contact-sheet review, step 3.
- Two products end up with the same display name. Test: Task 2, step 1 (`len(set(names)) == 90`).
- A header room menu links to a category slug with no products. Test: Task 3, step 1.
- An existing order's snapshot name changes. It must not, because snapshots live in `order_items`. Test: Task 2, step 4 checks `order_items` is untouched.

---

### Task 1: Licensed photos for families 11–18

**Files:** Modify `scripts/demo_catalog_images.py`, `scripts/download_demo_catalog_images.py`, `docs/demo-catalog-image-sources.md`. Create `frontend/public/images/catalog/NN-DEMO-11-01.jpg` … `NN-DEMO-18-05.jpg`.

**Interfaces:** Produces `PHOTOS` with 18 rows of 5 entries. `filename(f, s)` is unchanged.

- [ ] Step 1: Collect 40 candidate photo IDs (5 per new category) from Unsplash or StockSnap search.
- [ ] Step 2: Download candidates to the scratchpad and build a contact sheet.
- [ ] Step 3: Review every image by eye. Replace any that show the wrong furniture type, a visible logo or a duplicate.
- [ ] Step 4: Append the 8 rows to `PHOTOS`, change the downloader's final message and count to 90, run it, and expect "Verified 90 distinct JPEGs."
- [ ] Step 5: Append 40 rows to `docs/demo-catalog-image-sources.md` and change its heading count to 90.

### Task 2: Per-product seed table

**Files:** Modify `scripts/seed_demo_catalog.py` and `scripts/verify_tv2_catalog_sql.py`. Regenerate `docs/database/demo/TV2_CATALOG_DATA.sql` and `TV2_FULL_DATABASE_DEMO.sql`.

**Interfaces:** `PRODUCTS: list[tuple]` where each row is `(family, style, name, category, room_slugs, material, w, d, h, price, compare_or_None, warranty, assembly, short_description)`. `sql_rows() -> str` is unchanged.

- [ ] Step 1: Add an assertion in `sql_rows()`: 90 rows, 90 unique names, 90 unique SKUs, and every category slug exists in `CATEGORIES`.
- [ ] Step 2: Rewrite the generator to iterate `PRODUCTS`. Old rows reproduce today's price formula values exactly. Add the 8 categories, the work room, and materials `kim-loai`, `vai-lanh`, `may-dan`. New-category parents are the room parent categories.
- [ ] Step 3: Change `verify_tv2_catalog_sql.py` counts from 150 to 270 and from 50 to 90.
- [ ] Step 4: On a fresh `furniture_shop_test_ci_demo`, run create, seed, catalog seed, and catalog seed again. Expect 90 products, 270 SKUs and old stock unchanged. Then run `python scripts/verify_tv2_catalog_sql.py` and expect it to pass.
- [ ] Step 5: Run `python scripts/build_tv2_catalog_sql.py` to regenerate the bundles.

### Task 3: Header menu and tests

**Files:** Modify `frontend/src/components/StoreHeader.jsx` (rooms list), `frontend/src/components/ui.jsx` (icons `rug`, `desk`, `office-chair`, `tv-stand`, `mirror` if missing), `frontend/e2e/catalog-sale.spec.js` (50→90), and `frontend/e2e/tv2-catalog.spec.js` (new name for `NN-DEMO-01-01`).

- [ ] Step 1: Rooms: living gets `Kệ TV`, `Đèn`, `Thảm`; bedroom gets `Tủ quần áo`, `Tab đầu giường`, `Bàn trang điểm`; new room `Phòng làm việc` (`phong-lam-viec`) gets `Bàn làm việc` and `Ghế văn phòng`. Every link slug must return ≥ 1 product. Check with `curl /api/catalog/products?category=…&room=…`.
- [ ] Step 2: Run `npx vitest run` and expect all to pass.
- [ ] Step 3: Run Playwright against a packaged JAR on the test DB, as in the earlier CI fix. Expect all specs to pass except the 2 SePay specs that are skipped locally.
- [ ] Step 4: Visually check Sale, each new category, the work room, and one detail page at desktop and 375px. Commit and open a PR.
