#!/usr/bin/env bash
# Seed demo workspaces for the public OIDC host. Run on the Docker network
# after app1 is healthy. Uses the local break-glass admin over HTTP Basic,
# which is not accepted on the public Caddy route.
set -euo pipefail

BASE="${JRI_BASE_URL:-http://app1:8080}"
USER="${JRI_SEED_USER:-admin}"
PASS="${JRI_SEED_PASS:?set JRI_SEED_PASS}"
AUTH=(-u "${USER}:${PASS}")

api() {
  local method="$1" path="$2"
  shift 2
  curl -sf -X "$method" "${AUTH[@]}" \
    -H "Content-Type: application/json" \
    -H "Accept: application/json" \
    "$BASE$path" "$@"
}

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

find_ws_id() {
  local slug="$1"
  api GET "/api/v1/workspaces" | python3 -c "
import json,sys
slug=sys.argv[1]
for w in json.load(sys.stdin):
    if w.get('slug')==slug:
        print(w['id']); break
" "$slug"
}

ensure_group() {
  local name="$1" slug="$2" id
  id="$(find_ws_id "$slug" || true)"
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
  api POST "/api/v1/workspaces/${ws_id}/members" \
    -d "{\"username\":\"$username\",\"role\":\"$role\"}" >/dev/null
  echo "  member $username → $role @ $ws_id" >&2
}

job_exists() {
  local name="$1" ws_id="$2"
  api GET "/api/v1/jobs?page=0&size=100&workspaceId=${ws_id}" | python3 -c "
import json,sys
name=sys.argv[1]
data=json.load(sys.stdin)
content=data.get('content') or data.get('items') or []
for j in content:
    if j.get('name')==name:
        print('yes'); break
" "$name"
}

ensure_job() {
  local name="$1" ws_id="$2" jtype="$3" payload="$4" desc="$5"
  if [[ "$(job_exists "$name" "$ws_id" || true)" == "yes" ]]; then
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
  echo "  created job: $name" >&2
}

echo "Creating group workspaces..."
FIN_ID="$(ensure_group "Finance Batch" "finance-batch")"
OPS_ID="$(ensure_group "Platform Ops" "platform-ops")"

echo "Memberships..."
# Jim-Owner is OWNER of Finance Batch. Platform role is OPERATOR, which is what
# the product requires before an owner can edit or run jobs in that workspace.
# Keycloak stores usernames in lowercase. Membership must match preferred_username.
ensure_member "$FIN_ID" "jim-owner" "OWNER"
ensure_member "$FIN_ID" "jim-viewer" "MEMBER"
ensure_member "$FIN_ID" "jim-stout" "OWNER"
ensure_member "$OPS_ID" "jim-stout" "OWNER"

echo "Sample jobs..."
ensure_job "finance-nightly-extract" "$FIN_ID" "NOOP" "extract ledger batch=demo" \
  "Demo job in Finance Batch"
ensure_job "finance-http-health" "$FIN_ID" "HTTP" "https://example.com" \
  "HTTP probe owned by Finance Batch"
ensure_job "platform-agent-ping" "$OPS_ID" "NOOP" "platform health noop" \
  "Demo job in Platform Ops"
ensure_job "platform-echo" "$OPS_ID" "COMMAND" "echo Just-Run-It-demo && date" \
  "COMMAND demo on the agent host"

echo "Seed done. Finance=$FIN_ID Platform=$OPS_ID"
