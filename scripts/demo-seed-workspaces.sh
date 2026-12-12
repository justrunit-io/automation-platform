#!/usr/bin/env bash
# Seed group workspaces, memberships, and sample jobs for the OIDC demo.
# Uses local admin Basic auth (not SSO). Idempotent-ish: skips existing names.
set -euo pipefail

BASE="${JRI_BASE_URL:-http://127.0.0.1:${JRI_APP_PORT:-8080}}"
USER="${JRI_SEED_USER:-admin}"
PASS="${JRI_SEED_PASS:-${ADMIN_PASSWORD:-}}"
if [[ -z "$PASS" ]]; then
  echo "Set ADMIN_PASSWORD or JRI_SEED_PASS before seeding." >&2
  exit 1
fi
AUTH=(-u "${USER}:${PASS}")

echo "Seeding against $BASE as $USER"

api() {
  local method="$1" path="$2"
  shift 2
  curl -sf -X "$method" "${AUTH[@]}" \
    -H "Content-Type: application/json" \
    -H "Accept: application/json" \
    "$BASE$path" "$@"
}

# Wait for API
for i in $(seq 1 40); do
  if curl -sf "${AUTH[@]}" "$BASE/api/v1/workspaces" >/dev/null 2>&1; then
    break
  fi
  if [[ "$i" -eq 40 ]]; then
    echo "API not ready at $BASE" >&2
    exit 1
  fi
  sleep 2
done

list_workspaces() {
  api GET "/api/v1/workspaces"
}

find_ws_id() {
  local slug="$1"
  list_workspaces | python3 -c "
import json,sys
slug=sys.argv[1]
for w in json.load(sys.stdin):
    if w.get('slug')==slug:
        print(w['id']); break
" "$slug" 2>/dev/null || true
}

ensure_group() {
  local name="$1" slug="$2"
  local id
  id="$(find_ws_id "$slug")"
  if [[ -n "$id" ]]; then
    echo "  workspace exists: $slug (id=$id)" >&2
    printf '%s' "$id"
    return
  fi
  id="$(api POST "/api/v1/workspaces" -d "{\"name\":\"$name\",\"slug\":\"$slug\"}" | python3 -c "import json,sys; print(json.load(sys.stdin)['id'])")"
  echo "  created workspace: $slug (id=$id)" >&2
  printf '%s' "$id"
}

ensure_member() {
  local ws_id="$1" username="$2" role="$3"
  # Always POST — service updates role if present
  api POST "/api/v1/workspaces/${ws_id}/members" \
    -d "{\"username\":\"$username\",\"role\":\"$role\"}" >/dev/null
  echo "  member $username → $role @ workspace $ws_id" >&2
}

job_exists() {
  local name="$1" ws_id="$2"
  api GET "/api/v1/jobs?page=0&size=100&workspaceId=${ws_id}&q=$(python3 -c "import urllib.parse,sys; print(urllib.parse.quote(sys.argv[1]))" "$name")" \
    | python3 -c "
import json,sys
name=sys.argv[1]
data=json.load(sys.stdin)
content=data.get('content') or data.get('items') or []
for j in content:
    if j.get('name')==name:
        print('yes'); break
" "$name" 2>/dev/null || true
}

ensure_job() {
  local name="$1" ws_id="$2" jtype="$3" payload="$4" desc="$5"
  if [[ "$(job_exists "$name" "$ws_id")" == "yes" ]]; then
    echo "  job exists: $name" >&2
    return
  fi
  api POST "/api/v1/jobs" -d "$(python3 -c "
import json,sys
print(json.dumps({
  'name': sys.argv[1],
  'description': sys.argv[5],
  'jobType': sys.argv[3],
  'payload': sys.argv[4],
  'enabled': True,
  'maxRetries': 0,
  'timeoutSeconds': 300,
  'maxConcurrent': 1,
  'workspace': {'id': int(sys.argv[2])}
}))
" "$name" "$ws_id" "$jtype" "$payload" "$desc")" >/dev/null
  echo "  created job: $name (workspace $ws_id)" >&2
}

echo "Creating group workspaces..."
FIN_ID="$(ensure_group "Finance Batch" "finance-batch")"
OPS_ID="$(ensure_group "Platform Ops" "platform-ops")"

echo "Memberships (SSO usernames must match Keycloak preferred_username)..."
ensure_member "$FIN_ID" "sso-ops-finance" "MANAGER"
ensure_member "$FIN_ID" "sso-viewer" "MEMBER"
ensure_member "$OPS_ID" "sso-ops-platform" "MANAGER"
# Admin SSO user sees everything via ADMIN role; membership optional
ensure_member "$FIN_ID" "sso-admin" "OWNER"
ensure_member "$OPS_ID" "sso-admin" "OWNER"

echo "Sample jobs..."
ensure_job "finance-nightly-extract" "$FIN_ID" "NOOP" "extract ledger batch=demo" \
  "Demo job in Finance-Batch workspace"
ensure_job "finance-http-health" "$FIN_ID" "HTTP" "https://example.com" \
  "HTTP probe owned by Finance-Batch"
ensure_job "platform-agent-ping" "$OPS_ID" "NOOP" "platform health noop" \
  "Demo job in Platform-Ops workspace"
ensure_job "platform-echo" "$OPS_ID" "COMMAND" "echo Just-Run-It-demo && date" \
  "COMMAND demo on agent host (Platform-Ops)"

echo
echo "Seed done."
echo "  Finance-Batch id=$FIN_ID"
echo "  Platform-Ops  id=$OPS_ID"
