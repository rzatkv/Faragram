#!/usr/bin/env bash
# Faragram one-command installer for own VPS / Docker panel host.
# Usage: ./install.sh [domain-or-ip]   e.g. ./install.sh chat.example.com
set -euo pipefail
cd "$(dirname "$0")"
HOST="${1:-localhost}"
command -v docker >/dev/null || { echo "Docker is required: https://docs.docker.com/engine/install/"; exit 1; }
if [ ! -f .env ]; then
  cp .env.example .env
  gen() { head -c 24 /dev/urandom | od -An -tx1 | tr -d ' \n'; }
  sed -i "s/change-me-db/$(gen)/; s/change-me-root/$(gen)/; s/change-me-jwt-secret/$(gen)/; s/change-me-admin/$(gen)/; s/change-me-admin-token/$(gen)/" .env
  sed -i "s/^DEV_MODE=.*/DEV_MODE=false/" .env
  echo "Created .env with generated secrets (keep it private)."
fi
docker compose up -d --build
echo "Waiting for API..."
for i in $(seq 1 30); do
  if curl -fs "http://127.0.0.1:${API_PORT:-8000}/health" >/dev/null 2>&1; then break; fi
  sleep 2
done
curl -fs "http://127.0.0.1:${API_PORT:-8000}/health" || { echo "API not healthy, check: docker compose logs api"; exit 1; }
echo
echo "Faragram is up."
echo "Admin panel (create invite codes): http://$HOST:${API_PORT:-8000}/admin"
echo "Admin password is ADMIN_PASSWORD in .env"
echo "Build Android with your server baked in (never shown to users):"
echo "  FARAGRAM_SERVER_URL=https://$HOST ./gradlew assembleRelease   # behind HTTPS reverse proxy"
echo "Put HTTPS (Caddy/Nginx) in front for production. SMS provider must be wired in backend for real OTP delivery."
