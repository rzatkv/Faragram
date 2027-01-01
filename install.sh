#!/usr/bin/env bash
# Faragram installer / repair (FlowDS pattern): idempotent, secrets never printed,
# --repair keeps DB+env, --backup/--rollback, health checks, fa/en output.
# Usage: ./install.sh [--repair] [--domain host] [--backup] [--rollback file] [--lang fa|en]
set -euo pipefail
cd "$(dirname "$0")"
MODE=install; DOMAIN=localhost; LANG_OUT=fa; ROLLBACK=""
while [ $# -gt 0 ]; do case "$1" in
  --repair) MODE=repair; shift;; --backup) MODE=backup; shift;;
  --rollback) MODE=rollback; ROLLBACK="${2:-}"; shift 2;;
  --domain) DOMAIN="${2:-localhost}"; shift 2;;
  --lang) LANG_OUT="${2:-fa}"; shift 2;;
  --help|-h) echo "Usage: ./install.sh [--repair|--backup|--rollback FILE] [--domain HOST] [--lang fa|en]"; exit 0;;
  *) DOMAIN="$1"; shift;; esac; done
say(){ if [ "$LANG_OUT" = fa ]; then echo "فراگرام: $1"; else echo "Faragram: $1"; fi; }
command -v docker >/dev/null || { say "Docker لازم است / Docker is required"; exit 1; }
docker compose version >/dev/null 2>&1 || { say "Docker Compose لازم است"; exit 1; }
mkdir -p backups
backup(){
  ts=$(date +%Y%m%d-%H%M%S); out="backups/faragram-$ts.sql"
  if docker compose ps db --status running >/dev/null 2>&1; then
    docker compose exec -T db sh -c 'mysqldump -uroot -p"$MYSQL_ROOT_PASSWORD" "$MYSQL_DATABASE"' > "$out" 2>/dev/null || true
  fi
  [ -s "$out" ] && say "بکاپ گرفته شد: $out" || say "بکاپی گرفته نشد (دیتابیس روشن نیست)"
}
if [ "$MODE" = backup ]; then backup; exit 0; fi
if [ "$MODE" = rollback ]; then
  [ -f "$ROLLBACK" ] || { say "فایل رول‌بک پیدا نشد"; exit 1; }
  backup
  docker compose up -d db
  docker compose exec -T db sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" "$MYSQL_DATABASE"' < "$ROLLBACK"
  docker compose up -d --build; say "رول‌بک انجام شد"; exit 0
fi
# Idempotent env: create once, repair never rotates secrets
if [ ! -f .env ]; then
  cp .env.example .env
  gen(){ head -c 24 /dev/urandom | od -An -tx1 | tr -d ' \n'; }
  sed -i "s/change-me-db/$(gen)/; s/change-me-root/$(gen)/; s/change-me-jwt-secret/$(gen)/; s/change-me-admin/$(gen)/; s/change-me-admin-token/$(gen)/" .env
  sed -i "s/^DEV_MODE=.*/DEV_MODE=false/" .env
  chmod 600 .env
  say ".env با سکرت‌های تصادفی ساخته شد (چاپ نمی‌شوند)"
else
  say ".env موجود حفظ شد (repair سکرت‌ها را عوض نمی‌کند)"; chmod 600 .env || true
fi
[ "$MODE" = repair ] && backup
# Tehran timezone when permitted (FlowDS pattern, never fatal)
timedatectl set-timezone Asia/Tehran 2>/dev/null || true
docker compose up -d --build
say "در انتظار سلامت API..."
ok=0
for i in $(seq 1 45); do
  if curl -fs "http://127.0.0.1:${API_PORT:-8000}/health" >/dev/null 2>&1; then ok=1; break; fi
  sleep 2
done
[ "$ok" = 1 ] || { say "API سالم نشد: docker compose logs api"; docker compose ps; exit 1; }
docker compose ps
say "فراگرام بالا آمد / Faragram is up"
say "پنل مدیریت: http://$DOMAIN:${API_PORT:-8000}/admin (رمز در .env)"
say "آپگرید: git pull && ./install.sh --repair | بکاپ: ./install.sh --backup | رول‌بک: ./install.sh --rollback backups/FILE.sql"
say "HTTPS را با Caddy/Nginx جلو بگذارید و APK را با FARAGRAM_SERVER_URL=https://$DOMAIN بسازید"
