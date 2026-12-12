# Just Run It — Keycloak OIDC Demo Guide

**Date:** 2026-08-02  
**Audience:** Founders, AEs, anyone running a live demo  
**Product:** Just Run It (Trevent Services LLC)  
**Runbook:** `deploy/demo-oidc/README.md` · **Start:** `./scripts/demo-up.sh`

---

## Why this demo exists

Enterprise buyers (and investors) ask three questions almost every time:

1. **Does SSO work?** — Can we use our IdP (Entra, Okta, Keycloak), not only local passwords?  
2. **Do roles work?** — Admin vs operator vs viewer from **groups**, not hand-edited accounts only?  
3. **Can teams share one control plane without seeing each other’s work?** — **Workspaces**.

This lab proves all three with **zero paid IdP cost** (Keycloak in Docker). The same OIDC pattern maps to Microsoft Entra or Okta later by changing issuer/client settings.

---

## What you are proving (architecture in one picture)

```
 Humans (browser)
      │
      │  1) OIDC login (groups → ADMIN / OPERATOR / VIEWER)
      ▼
 Just Run It control plane (:8080)
      │                         ▲
      │ private DB              │ 2) Agents claim/complete via HTTPS API
      ▼                         │    (HTTP Basic — not browser OAuth)
 PostgreSQL                  Agents
```

| Path | Why it matters to the buyer |
|------|-----------------------------|
| **Browser → OIDC → control plane** | Matches how enterprises expect people to sign in |
| **Agents → API only (no database)** | Security story: workers never get DB credentials |
| **Groups → roles** | HR/IT manage access in the IdP; product maps groups to RBAC |
| **Workspaces** | Multi-team on one install without multi-tenant SaaS complexity |

---

## Quick start

```bash
cd automation-platform
./scripts/demo-up.sh      # builds stack, waits, seeds workspaces/jobs
./scripts/demo-down.sh    # stop (data volumes kept unless -v)
```

| Service | URL | Why open it |
|---------|-----|-------------|
| Just Run It | http://localhost:8080 | Product under test |
| Keycloak admin | http://localhost:8082 (`admin` / `admin`) | Show IdP users/groups if asked |

**Internet / cheap VM:**

```bash
export JRI_PUBLIC_HOST=demo.yourdomain.com   # or public IP
export JRI_APP_PORT=8080
export JRI_KEYCLOAK_PORT=8082
./scripts/demo-up.sh
# open firewall (or put TLS reverse proxy on 443)
```

`JRI_PUBLIC_HOST` must be the host people type in the browser — it becomes the OIDC issuer host Keycloak advertises.

---

## Accounts (and why each exists)

### SSO users (Keycloak) — use these for the main story

| Username | Password | IdP group | Platform role | Why this persona |
|----------|----------|-----------|---------------|------------------|
| `sso-admin` | `SSO_ADMIN_PASSWORD` | automation-admins | **ADMIN** | Platform owner: all workspaces, Users, Groups |
| `sso-ops-finance` | `SSO_OPERATOR_PASSWORD` | automation-operators | **OPERATOR** | Team A operator — only **Finance Batch** work |
| `sso-ops-platform` | `SSO_OPERATOR_PASSWORD` | automation-operators | **OPERATOR** | Team B operator — only **Platform Ops** work |
| `sso-viewer` | `SSO_VIEWER_PASSWORD` | automation-viewers | **VIEWER** | Auditor / junior — read Finance, cannot run |

**Why two operators?** Same role (OPERATOR), **different workspace membership**. That shows separation is not “everyone with OPERATOR sees everything.”

### Local users (always available)

| Username | Password | Why keep them |
|----------|----------|----------------|
| `admin` | `ADMIN_PASSWORD` | Break-glass if SSO is down; the seed script uses this |
| `operator` | `OPERATOR_PASSWORD` | **Agents** authenticate with Basic — machines do not use browser OIDC |
| `viewer` | `VIEWER_PASSWORD` | Local-only comparison if useful |

`./scripts/demo-up.sh` reads these from `.env` and writes them into a local realm import. The committed realm file has placeholders only.

**Why agents are not on OIDC:** Production agents are headless services. Enterprise pattern is service account / Basic (or mTLS later), not interactive SSO.

---

## Seeded demo data (after `demo-up.sh`)

| Workspace | Members | Sample jobs | Why |
|-----------|---------|-------------|-----|
| **Finance Batch** | sso-ops-finance (MANAGER), sso-viewer (MEMBER), sso-admin (OWNER) | finance-nightly-extract, finance-http-health | “Business team” catalog |
| **Platform Ops** | sso-ops-platform (MANAGER), sso-admin (OWNER) | platform-agent-ping, platform-echo (COMMAND) | “Infra team” catalog |
| **Platform** (system) | All authenticated can see shared platform defs | (existing / platform) | Company-wide shared definitions |

Re-seed anytime:

```bash
./scripts/demo-seed-workspaces.sh
```

---

## Full demo script — steps and **why**

Use this as a 10–15 minute walkthrough. Pause after each step for questions.

### Step 0 — Set the stage (30 seconds)

**Do:** Open http://localhost:8080/login (or your VM URL). Point at **Sign in with SSO (OIDC)** and the local form.

**Why:**  
`hybrid` mode is realistic: SSO for people, local form for break-glass and lab accounts. Enterprises almost always want both at first.

---

### Step 1 — Sign in as viewer via SSO

**Do:** Click **Sign in with SSO** → Keycloak → `sso-viewer` and `SSO_VIEWER_PASSWORD`.

**Show:**  
- You are in as a **limited** user.  
- Workspace filter / job list leans **Finance Batch**.  
- No (or limited) ability to **run** jobs; no Admin menus.

**Why:**  
Starts with least privilege. The walkthrough shows VIEWER is real, not cosmetic. Proves the **group** `automation-viewers` mapped to platform VIEWER without creating a local app password for this person.

---

### Step 2 — Logout, sign in as Finance operator

**Do:** Logout → SSO as `sso-ops-finance` and `SSO_OPERATOR_PASSWORD`.

**Show:**  
- Workspace **Finance Batch**.  
- Jobs like `finance-nightly-extract`, `finance-http-health`.  
- **Run** a job (e.g. HTTP health).  
- Open **Executions** — status, logs path for triage.

**Why:**  
OPERATOR can execute work. This is the daily production persona. Running a job proves the control plane + agents path is live, not a mock UI.

---

### Step 3 — Switch to Platform operator (same role, different world)

**Do:** Logout → SSO as `sso-ops-platform` and `SSO_OPERATOR_PASSWORD`.

**Show:**  
- **Platform Ops** jobs (e.g. `platform-echo`).  
- Finance jobs are **not** their catalog (membership boundary).  
- Same IdP group type (operators), different **workspace membership**.

**Why:**  
This is the multi-team point: one product, one IdP, **two teams isolated by workspaces**. Role alone is not enough; Just Run It adds workspace scope.

---

### Step 4 — Sign in as SSO admin

**Do:** Logout → SSO as `sso-admin` and `SSO_ADMIN_PASSWORD`.

**Show:**  
- All workspaces (sidebar filter / lists).  
- **Users** admin (local user management still exists).  
- **Groups / Workspaces** admin — where memberships were set.  
- Can open Finance and Platform jobs freely.

**Why:**  
ADMIN maps from IdP group `automation-admins`. Platform owners need global visibility and membership control. This is the “we own the control plane” persona.

---

### Step 5 — Optional: local break-glass

**Do:** Logout → local form `admin` and `ADMIN_PASSWORD`.

**Why:**  
If the IdP is down, ops still has a path. Hybrid mode is a deliberate production-friendly choice. Mention agents still use `operator` Basic — independent of SSO.

---

### Step 6 — Close with architecture (1 minute)

**Do:** Open or describe the public one-pagers:

- Security overview: https://justrunit.io/downloads/JustRunIt-Security-Overview.pdf  
- Deployment architecture: https://justrunit.io/downloads/JustRunIt-Deployment-Architecture.pdf  

**Say:**  
“People authenticate with enterprise SSO and groups. Agents never touch the database — only the control plane API. That is the trust boundary.”

**Why:**  
Security and architecture stakeholders often join late; one sentence + PDF leaves them comfortable without a deep dive.

---

## Group → role mapping (technical, short)

| Keycloak group | Token claim | Just Run It role |
|----------------|-------------|------------------|
| automation-admins | `groups` | ADMIN |
| automation-operators | `groups` | OPERATOR |
| automation-viewers | `groups` | VIEWER |

Configured via:

- `AUTOMATION_SECURITY_MODE=hybrid`  
- `AUTOMATION_SECURITY_OIDC_ROLES_CLAIM=groups`  
- `role-mapping` for the three group names  

**Why groups not only app roles:** IT already manages groups in the IdP. Mapping groups → product roles is how Entra/Okta/Keycloak are used in production.

---

## What not to promise in the demo

| Avoid | Why |
|-------|-----|
| “We replace Automic ONE / Control-M end-to-end” | Different product class; flank, don’t frontal assault |
| “Agents use the same OIDC browser login” | Wrong pattern; agents use Basic/service credentials |
| Demo passwords as production defaults | Lab only — change before any long-lived internet VM |
| Keycloak as the customer’s permanent IdP | Demo IdP; production should be **their** Entra/Okta |

---

## Troubleshooting (quick)

| Symptom | Likely cause | Fix |
|---------|--------------|-----|
| No SSO button | OIDC env not active | Use `demo-up.sh` / check `hybrid` + issuer set |
| Redirect error after Keycloak | Public host mismatch | `JRI_PUBLIC_HOST` must match browser host |
| User always VIEWER | Group missing / claim | Check Keycloak user groups; claim `groups` |
| Username looks like a UUID | old `sub` attribute | App uses `preferred_username` |
| Empty workspace for SSO user | membership not seeded | Re-run `demo-seed-workspaces.sh` |
| Agents offline | Basic auth / agent down | `OPERATOR_PASSWORD` from `.env`; check agent containers |

---

## Files reference

| Path | Purpose |
|------|---------|
| `scripts/demo-up.sh` | Start + wait + seed |
| `scripts/demo-seed-workspaces.sh` | Workspaces, members, jobs |
| `scripts/demo-down.sh` | Stop stack |
| `docker-compose.demo.yml` | Keycloak + OIDC env overlay |
| `deploy/demo-oidc/realm/justrunit-realm.json.template` | Users, groups, OIDC client. Passwords are filled at demo start. |
| `deploy/demo-oidc/README.md` | Ops runbook |

---

## One-line close for the audience

**“We signed in with enterprise SSO, roles came from IdP groups, two teams shared one control plane without seeing each other’s jobs, and agents still run work where the files live over a secured API.”**

---

*Internal / demo operations. Demo passwords are for labs only. Trevent Services LLC · Just Run It · justrunit.io*
