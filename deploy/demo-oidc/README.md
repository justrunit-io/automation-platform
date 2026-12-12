# Just Run It — Keycloak OIDC demo

Enterprise-style SSO demo: **hybrid** local login + **Sign in with SSO**, Keycloak **groups → RBAC**, and **group workspaces**.

## Quick start (local)

```bash
cd /path/to/automation-platform
./scripts/demo-up.sh
```

| Service | URL |
|---------|-----|
| Just Run It UI | http://localhost:8080 |
| Keycloak admin | http://localhost:8082 (user `admin`, password `KEYCLOAK_ADMIN_PASSWORD`) |
| App HA node 2 | http://localhost:8081 |

Stop:

```bash
./scripts/demo-down.sh
```

## SSO demo users (Keycloak)

| Username | Password in `.env` | IdP group | Platform role | Workspace story |
|----------|--------------------|-----------|---------------|-----------------|
| `sso-admin` | `SSO_ADMIN_PASSWORD` | automation-admins | **ADMIN** | All workspaces + Users + Groups |
| `sso-ops-finance` | `SSO_OPERATOR_PASSWORD` | automation-operators | **OPERATOR** | **Finance Batch** manager |
| `sso-ops-platform` | `SSO_OPERATOR_PASSWORD` | automation-operators | **OPERATOR** | **Platform Ops** manager |
| `sso-viewer` | `SSO_VIEWER_PASSWORD` | automation-viewers | **VIEWER** | **Finance Batch** member (read) |

## Local accounts (always available)

| Username | Password in `.env` | Use |
|----------|--------------------|-----|
| `admin` | `ADMIN_PASSWORD` | Break-glass ADMIN, seed script |
| `operator` | `OPERATOR_PASSWORD` | Agents (HTTP Basic) |
| `viewer` | `VIEWER_PASSWORD` | Local VIEWER |

Agents **do not** use browser SSO. They use HTTP Basic as `operator` with `OPERATOR_PASSWORD`.

## 12-minute demo script

1. Open UI → show **Sign in with SSO (OIDC)** and local form (`hybrid`).
2. SSO as **sso-viewer** → jobs mostly Finance; no admin; run may be blocked for pure VIEWER.
3. Logout → SSO as **sso-ops-finance** → workspace filter **Finance Batch** → run `finance-http-health` or NOOP.
4. SSO as **sso-ops-platform** → sees **Platform Ops** jobs; Finance catalog not theirs.
5. SSO as **sso-admin** → all workspaces, **Users**, **Groups / Workspaces**.
6. Optional: local `admin` with `ADMIN_PASSWORD` still works for break-glass.
7. Point at architecture: agents claim via API; IdP only for human SSO.

## Expose on a cheap VM (internet demo)

On the VM (Ubuntu 22.04+ with Docker):

```bash
git clone <your-private-repo> automation-platform
cd automation-platform

# Public DNS or IP people will type in the browser (must match OIDC issuer host)
export JRI_PUBLIC_HOST=demo.yourdomain.com   # or the VM public IP
export JRI_APP_PORT=8080
export JRI_KEYCLOAK_PORT=8082

# Open firewall: 8080 (UI), 8082 (Keycloak) — prefer HTTPS reverse proxy in real use
./scripts/demo-up.sh
```

**Important:** `JRI_PUBLIC_HOST` is used in the OIDC **issuer URL**. Browsers and the app must reach Keycloak at  
`http://$JRI_PUBLIC_HOST:$JRI_KEYCLOAK_PORT`.

### TLS (recommended for real prospects)

Put Caddy/nginx/Traefik in front:

- `https://demo.yourdomain.com` → app:8080  
- `https://auth.yourdomain.com` → keycloak:8082  

Then set issuer to `https://auth.yourdomain.com/realms/justrunit` and update Keycloak client redirect URIs / hostname. Realm file currently allows `redirectUris: ["*"]` for easy demos — **tighten before any serious external use**.

### Security notes for internet demos

- Set `KEYCLOAK_ADMIN_PASSWORD` and the demo user passwords in `.env` before `./scripts/demo-up.sh`.
- The script refuses to start until those values are set.
- Do not use this demo Keycloak as a production corporate IdP.
- Prefer VPN or IP allowlist if the demo is long-lived.

## How mapping works

| Keycloak group | `groups` claim | Just Run It `role-mapping` |
|----------------|----------------|----------------------------|
| automation-admins | `automation-admins` | ADMIN |
| automation-operators | `automation-operators` | OPERATOR |
| automation-viewers | `automation-viewers` | VIEWER |

Configured on app via:

- `AUTOMATION_SECURITY_MODE=hybrid`
- `AUTOMATION_SECURITY_OIDC_ROLES_CLAIM=groups`
- issuer / client id / secret in `docker-compose.demo.yml`

## Files

| Path | Purpose |
|------|---------|
| `docker-compose.demo.yml` | Keycloak + OIDC env overlay |
| `deploy/demo-oidc/realm/justrunit-realm.json.template` | Users, groups, client. Rendered locally at demo start. |
| `scripts/demo-up.sh` | Start + wait + seed |
| `scripts/demo-seed-workspaces.sh` | Finance / Platform workspaces + jobs |
| `scripts/demo-down.sh` | Stop stack |

## Troubleshooting

| Symptom | Fix |
|---------|-----|
| SSO redirect error | Confirm `JRI_PUBLIC_HOST` matches browser URL host; Keycloak healthy on 8082 |
| App fails OIDC discovery | `extra_hosts` host-gateway; Keycloak up before app |
| User is VIEWER only | Check Keycloak group membership; claim `groups` in token |
| Username is a UUID | App uses `preferred_username` (fixed in OIDC client registration) |
| Workspace empty for SSO user | Re-run seed; memberships use Keycloak usernames (`sso-ops-finance`, …) |
| Agents offline | Local Basic `operator`/`operator`; agent containers depend on app1 |

## Re-seed only

```bash
export JRI_BASE_URL=http://127.0.0.1:8080
./scripts/demo-seed-workspaces.sh
```
