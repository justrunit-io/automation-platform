#!/usr/bin/env bash
# Create or update the agent client on a realm that was imported before this client existed.
# Run inside the Keycloak container. Reads KEYCLOAK_ADMIN_PASSWORD and AGENT_CLIENT_SECRET.
# Does not print those values.
set -euo pipefail

: "${KEYCLOAK_ADMIN_PASSWORD:?set KEYCLOAK_ADMIN_PASSWORD}"
: "${AGENT_CLIENT_SECRET:?set AGENT_CLIENT_SECRET}"

KCADM=/opt/keycloak/bin/kcadm.sh
"$KCADM" config credentials \
  --server http://127.0.0.1:8080 \
  --realm master \
  --user admin \
  --password "$KEYCLOAK_ADMIN_PASSWORD" >/dev/null

client_id() {
  "$KCADM" get clients -r justrunit -q clientId=justrunit-agent --fields id --format csv --noquotes \
    | while IFS= read -r line; do
        if [[ -n "$line" && "$line" != "id" ]]; then
          printf '%s\n' "$line"
          break
        fi
      done
}

CID="$(client_id || true)"
if [[ -z "$CID" ]]; then
  "$KCADM" create clients -r justrunit \
    -s clientId=justrunit-agent \
    -s name="Just Run It Agent" \
    -s enabled=true \
    -s publicClient=false \
    -s clientAuthenticatorType=client-secret \
    -s "secret=${AGENT_CLIENT_SECRET}" \
    -s serviceAccountsEnabled=true \
    -s standardFlowEnabled=false \
    -s implicitFlowEnabled=false \
    -s directAccessGrantsEnabled=false \
    -s protocol=openid-connect \
    -s fullScopeAllowed=true >/dev/null
  CID="$(client_id)"
else
  "$KCADM" update "clients/${CID}" -r justrunit \
    -s enabled=true \
    -s publicClient=false \
    -s serviceAccountsEnabled=true \
    -s standardFlowEnabled=false \
    -s implicitFlowEnabled=false \
    -s directAccessGrantsEnabled=false \
    -s "secret=${AGENT_CLIENT_SECRET}" >/dev/null
fi

has_groups=false
while IFS= read -r line; do
  if [[ "$line" == "groups" ]]; then
    has_groups=true
    break
  fi
done < <("$KCADM" get "clients/${CID}/protocol-mappers/models" -r justrunit --fields name --format csv --noquotes || true)
if [[ "$has_groups" == false ]]; then
  "$KCADM" create "clients/${CID}/protocol-mappers/models" -r justrunit \
    -s name=groups \
    -s protocol=openid-connect \
    -s protocolMapper=oidc-hardcoded-claim-mapper \
    -s 'config."claim.name"=groups' \
    -s 'config."claim.value"=automation-operators' \
    -s 'config."jsonType.label"=String' \
    -s 'config."id.token.claim"=false' \
    -s 'config."access.token.claim"=true' \
    -s 'config."userinfo.token.claim"=false' >/dev/null
fi

echo "agent client ready"
