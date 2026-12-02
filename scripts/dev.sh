#!/usr/bin/env bash
# One-command local development startup for Nếp Nhà (macOS / Linux).
# Usage: ./scripts/dev.sh [--reset-db] [--skip-seed]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ENV_FILE="$ROOT/.env"
EXAMPLE_FILE="$ROOT/.env.example"

RESET_DB=false
SKIP_SEED=false
for arg in "$@"; do
  case "$arg" in
    --reset-db) RESET_DB=true ;;
    --skip-seed) SKIP_SEED=true ;;
  esac
done

if [[ ! -f "$ENV_FILE" ]]; then
  cp "$EXAMPLE_FILE" "$ENV_FILE"
  echo "Đã tạo file .env từ .env.example."
  echo "Vui lòng mở .env, điền DB_PASSWORD và DEMO_PASSWORD (tối thiểu 10 ký tự), rồi chạy lại ./scripts/dev.sh"
  exit 1
fi

set -a
# shellcheck disable=SC1090
source "$ENV_FILE"
set +a

: "${DB_PASSWORD:?Thiếu DB_PASSWORD trong file .env}"
if [[ "$SKIP_SEED" == "false" && ${#DEMO_PASSWORD:-} -lt 10 ]]; then
  echo "Lỗi: Thiếu DEMO_PASSWORD (tối thiểu 10 ký tự) trong file .env." >&2
  exit 1
fi
export DB_NAME="${DB_NAME:-furniture_shop_dev}"
export DB_URL="${DB_URL:-jdbc:mariadb://127.0.0.1:3306/${DB_NAME}}"

cd "$ROOT"

if [[ "$RESET_DB" == "true" ]]; then
  echo "[1/4] Reset database volume sạch để đồng bộ lại từ đầu..."
  docker compose down -v
fi

echo "[1/4] Khởi động MariaDB & Redis trong Docker..."
docker compose up -d mariadb redis

INIT_ACTION="init"
[[ "$SKIP_SEED" == "true" ]] && INIT_ACTION="migrate"
echo "[2/4] Tự động chạy migration (V001-V020) và nạp dữ liệu đồng bộ ($INIT_ACTION)..."
docker compose run --rm db-init "$INIT_ACTION"

if [[ ! -d "$ROOT/frontend/node_modules" ]]; then
  echo "[3/4] Cài đặt dependencies frontend (lần đầu)..."
  (cd "$ROOT/frontend" && npm ci)
fi

echo "[3/4] Mở Frontend Vite tại http://127.0.0.1:5173 ..."
(cd "$ROOT/frontend" && npm run dev) &
VITE_PID=$!
trap 'kill "$VITE_PID" 2>/dev/null || true' EXIT

echo "[4/4] Khởi động Backend Spring Boot tại http://127.0.0.1:8080 ..."
echo "      Tài khoản demo: admin / staff / customer (mật khẩu là DEMO_PASSWORD trong .env)"
./mvnw spring-boot:run
