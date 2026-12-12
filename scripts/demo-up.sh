#!/usr/bin/env bash
# Start Just Run It + Keycloak OIDC demo stack.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

if [[ -f .env ]]; then
  set -a
  # shellcheck disable=SC1091
  source .env
  set +a
fi

require_var() {
  if [[ -z "${!1:-}" ]]; then
    echo "Set $1 in .env before starting the demo." >&2
    exit 1
  fi
}
for name in \
  POSTGRES_PASSWORD ADMIN_PASSWORD OPERATOR_PASSWORD VIEWER_PASSWORD \
  JRI_OIDC_CLIENT_SECRET SSO_ADMIN_PASSWORD SSO_OPERATOR_PASSWORD SSO_VIEWER_PASSWORD \
  KEYCLOAK_ADMIN_PASSWORD
do
  require_var "$name"
done

export JRI_PUBLIC_HOST="${JRI_PUBLIC_HOST:-localhost}"
export JRI_KEYCLOAK_PORT="${JRI_KEYCLOAK_PORT:-8082}"
export JRI_APP_PORT="${JRI_APP_PORT:-8080}"
export JRI_APP2_PORT="${JRI_APP2_PORT:-8081}"

mkdir -p deploy/demo-oidc/realm-runtime
python3 - <<'PY'
import json, os
from pathlib import Path
src = Path("deploy/demo-oidc/realm/justrunit-realm.json.template").read_text()
repls = {
    "__JRI_OIDC_CLIENT_SECRET__": os.environ["JRI_OIDC_CLIENT_SECRET"],
    "__SSO_ADMIN_PASSWORD__": os.environ["SSO_ADMIN_PASSWORD"],
    "__SSO_OPERATOR_PASSWORD__": os.environ["SSO_OPERATOR_PASSWORD"],
    "__SSO_VIEWER_PASSWORD__": os.environ["SSO_VIEWER_PASSWORD"],
}
for key, value in repls.items():
    if key not in src:
        raise SystemExit(f"realm template is missing {key}")
    src = src.replace(key, json.dumps(value)[1:-1])
Path("deploy/demo-oidc/realm-runtime/justrunit-realm.json").write_text(src)
PY

if ! docker info >/dev/null 2>&1; then
  echo "Cannot talk to Docker daemon. Start Docker and re-run."
  exit 1
fi

echo "Starting demo stack (platform + Keycloak)..."
echo "  JRI_PUBLIC_HOST=$JRI_PUBLIC_HOST"
echo "  UI=http://${JRI_PUBLIC_HOST}:${JRI_APP_PORT}"
echo "  Keycloak=http://${JRI_PUBLIC_HOST}:${JRI_KEYCLOAK_PORT}"
echo

docker compose -f docker-compose.yml -f docker-compose.demo.yml up --build -d

echo
echo "Waiting for Keycloak realm..."
for i in $(seq 1 60); do
  if curl -sf "http://127.0.0.1:${JRI_KEYCLOAK_PORT}/realms/justrunit/.well-known/openid-configuration" >/dev/null 2>&1; then
    echo "Keycloak realm is up."
    break
  fi
  if [[ "$i" -eq 60 ]]; then
    echo "Timed out waiting for Keycloak. Check: docker compose -f docker-compose.yml -f docker-compose.demo.yml logs keycloak"
    exit 1
  fi
  sleep 3
done

# App may have started before Keycloak; ensure app containers are (re)started healthy
docker compose -f docker-compose.yml -f docker-compose.demo.yml up -d app1 app2
sleep 2
docker compose -f docker-compose.yml -f docker-compose.demo.yml restart app1 app2 >/dev/null 2>&1 || true

echo
docker compose -f docker-compose.yml -f docker-compose.demo.yml ps
echo
echo "Waiting for app1 health..."
for i in $(seq 1 60); do
  if curl -sf "http://127.0.0.1:${JRI_APP_PORT}/actuator/health/liveness" >/dev/null 2>&1; then
    echo "app1 is up."
    break
  fi
  if [[ "$i" -eq 60 ]]; then
    echo "Timed out waiting for app1. Check: docker compose -f docker-compose.yml -f docker-compose.demo.yml logs app1 keycloak"
    exit 1
  fi
  sleep 3
done

echo
echo "Seeding demo workspaces / jobs (idempotent)..."
if "$ROOT/scripts/demo-seed-workspaces.sh"; then
  echo "Seed complete."
else
  echo "Seed skipped or partial — you can re-run: ./scripts/demo-seed-workspaces.sh"
fi

echo
echo "=============================================="
echo "  Just Run It OIDC demo is ready"
echo "=============================================="
echo "UI:           http://${JRI_PUBLIC_HOST}:${JRI_APP_PORT}"
echo "Keycloak:     http://${JRI_PUBLIC_HOST}:${JRI_KEYCLOAK_PORT}  (user admin, password from KEYCLOAK_ADMIN_PASSWORD)"
echo
echo "Local accounts use ADMIN_PASSWORD, OPERATOR_PASSWORD, and VIEWER_PASSWORD from .env."
echo "SSO accounts use SSO_ADMIN_PASSWORD, SSO_OPERATOR_PASSWORD, and SSO_VIEWER_PASSWORD from .env."
echo "Usernames: admin, operator, viewer, sso-admin, sso-ops-finance, sso-ops-platform, sso-viewer."
echo
echo "Demo guide: docs/demo/OIDC-KEYCLOAK-DEMO.md"
echo "Logs: docker compose -f docker-compose.yml -f docker-compose.demo.yml logs -f app1 keycloak"
echo "Stop:  ./scripts/demo-down.sh"
