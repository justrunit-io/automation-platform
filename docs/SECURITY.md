# Security model

## Modes

| Mode | Config | Behavior |
|------|--------|----------|
| **local** (default) | `automation.security.mode=local` | Form login + HTTP Basic only |
| **hybrid** | `mode=hybrid` | Form login + **Sign in with SSO** + HTTP Basic |
| **oidc** | `mode=oidc` | SSO only. The local password form is not shown and is not accepted. HTTP Basic remains for agents on a private network. Remote agents use a Bearer access token |

Roles are the same in every mode.

## Roles (RBAC)

| Role | Capabilities |
|------|----------------|
| `VIEWER` | Read definitions, history, and agents in workspaces they can see. Cannot create, edit, run, schedule, register, or remove them, even as a workspace owner. Those controls are hidden. The REST API catalog is admin only. Calling `/api/v1` requires operator or admin |
| `OPERATOR` | VIEWER + run, cancel, and requeue jobs and workflows, create/edit in workspaces they **manage**, register and remove agents, agent claim/heartbeat |
| `ADMIN` | Unrestricted: all workspaces, **user management**, **group membership** |

Authorities: `ROLE_VIEWER`, `ROLE_OPERATOR`, `ROLE_ADMIN`.  
Higher roles include lower ones for authorization checks.

## Workspaces (personal + groups)

Row-level visibility on a **single shared deployment** (not multi-tenant SaaS).

| Type | Who sees | Who manages definitions |
|------|----------|-------------------------|
| **PERSONAL** | Owner only (+ ADMIN) | Owner (OPERATOR+) |
| **GROUP** | Members (+ ADMIN) | OWNER / MANAGER members (OPERATOR+) |
| **PLATFORM** | All authenticated | ADMIN only |

- Every local user gets a personal workspace on bootstrap / first login (OIDC too).
- Jobs, workflows, schedules belong to exactly one workspace; names are unique **per workspace**.
- Executions inherit `workspaceId` at enqueue.
- A workspace may assign an **agent pool**. Jobs in that workspace with no preferred agent are claimed only by online members of the pool. No pool means any online agent. **Preferred agent** is still a hard pin to one agent name. Agents are trusted compute, and they do not run job shells as root. The agent process refuses to start as Unix root, and a COMMAND job runs only after the user id is confirmed non-zero. The shipped containers run as `app`, drop every capability, set `no-new-privileges`, and use a read-only root filesystem. A job can write under `/tmp` and the artifacts volume. A host agent that must run a start or stop script should use a dedicated user with only that right, not root.
- Out-of-scope resource IDs return **404**.
- UI: sidebar **Workspace** filter. Admins see an **Administration** section with Audit, Local users, Groups, Job file, REST API, and Health. Operators and viewers still have Audit in the main list. They do not see REST API or Health. The Swagger page is admin only. `/api/v1` stays available to an operator credential because the agents sign in as operators. `/actuator/health` stays open so the container probe can read it. ADMIN **Groups** under `/admin/workspaces`. ADMIN **Job file** under `/admin/definitions` exports and imports jobs, workflows, and schedules as JSON. Import shows a plan and writes nothing until the admin applies the checked lines. A version 1 file changes jobs only. New schedules, and changes that leave a schedule enabled, start unchecked. Each apply saves a snapshot of those workspaces so the definitions can be restored. Run history is not restored. Operators and viewers do not see the page.
- A failed HTML page uses the application error page. It states the status and that a system error, access denial, or missing page occurred. Signed-in users also see the exception type and message. An administrator sees a short stack trace on a server error. Passwords, tokens, and the request query string are not shown. An API client still receives JSON and does not receive a stack trace.
- An ADMIN can delete a GROUP workspace. That removes its members, jobs, workflows, schedules, and run history. PLATFORM cannot be deleted. A personal workspace is recreated on the owner's next sign-in, so it is not deleted here.
- API: `GET /api/v1/workspaces`, admin membership under same controller.

Scheduler and agent claim paths are **not** user-scoped. Schedules still run for every workspace. Claim admits an agent when the job's preferred agent matches, or when the workspace pool lists that agent. A job with neither restriction can be claimed by any online agent.

## Local username / password

- Stored in `app_users` (BCrypt).
- Bootstrap users from config on first start.
- **Admin UI:** `/admin/users` (ADMIN only)
- **REST:** `/api/v1/admin/users` (ADMIN only)
- **API / agents:** HTTP Basic with local accounts (works in all modes)

```yaml
automation:
  security:
    mode: local
    local:
      bootstrap-admin-password: ${ADMIN_PASSWORD}
```

## OIDC (Entra ID / Okta / Keycloak)

```yaml
automation:
  security:
    mode: hybrid   # or oidc
    oidc:
      issuer-uri: https://login.microsoftonline.com/<tenant-id>/v2.0
      client-id: <client-id>
      client-secret: <secret>
      roles-claim: roles          # or groups
      default-role: VIEWER
      role-mapping:
        automation-admins: ADMIN
        automation-operators: OPERATOR
        automation-viewers: VIEWER
```

**IdP app registration**

- Redirect URI: `https://<host>/login/oauth2/code/oidc`
- Grant: authorization code
- Emit app roles or groups into the token claim configured by `roles-claim`

**Env vars**

| Variable | Purpose |
|----------|---------|
| `AUTOMATION_SECURITY_MODE` | `local` / `hybrid` / `oidc` |
| `AUTOMATION_SECURITY_OIDC_ISSUER_URI` | Issuer |
| `AUTOMATION_SECURITY_OIDC_CLIENT_ID` | Client id |
| `AUTOMATION_SECURITY_OIDC_CLIENT_SECRET` | Client secret |
| `AUTOMATION_SECURITY_OIDC_ROLES_CLAIM` | Claim name (default `roles`) |

Example profile file: `server/src/main/resources/application-oidc-example.yml`

## API vs UI

| Client | Auth |
|--------|------|
| Browser (local) | Form login session |
| Browser (SSO) | OIDC authorization code → session |
| curl / agents on a private network | HTTP Basic (local users) |
| Remote agent | OAuth client credentials. `Authorization: Bearer` access token. The token's `groups` claim must map to `OPERATOR` |

OIDC users are **not** stored in `app_users`; manage membership in the IdP. Local users remain for private-network agents and break-glass.

## Remote agents

A remote agent calls the public `https://` control plane. It does not use a person's password.

```bash
java -jar automation-agent.jar \
  --server https://demo.justrunit.io \
  --name eu-analytics-01 \
  --client-id justrunit-agent \
  --client-secret "$AGENT_CLIENT_SECRET" \
  --token-url https://auth.demo.justrunit.io/realms/justrunit/protocol/openid-connect/token
```

Env equivalents: `AUTOMATION_CLIENT_ID`, `AUTOMATION_CLIENT_SECRET`, `AUTOMATION_TOKEN_URL`. The server URL and the token URL must be `https` unless the host is localhost. `AUTOMATION_ALLOW_INSECURE=true` turns that check off for a lab.

On the demo, Keycloak client `justrunit-agent` is confidential, service-account only, and its access token carries `groups=automation-operators`. The public proxy forwards `Bearer` and still drops `Basic`. Agents on the Docker network keep calling `http://app1:8080` with the local operator password.

An Entra or Okta install uses one confidential client with the client-credentials grant. Put `automation-operators` in the same claim `roles-claim` already maps. Do not use a human password grant.

## Email notifications

```yaml
automation:
  notifications:
    email:
      enabled: true
      notify-on-failure: true   # default
      notify-on-success: false  # opt-in
      from: automation@corp.example
      to: ops@corp.example,oncall@corp.example
spring:
  mail:
    host: smtp.corp.example
    port: 587
    username: ...
    password: ...
```

Env: `AUTOMATION_NOTIFICATIONS_EMAIL_ENABLED`, `AUTOMATION_NOTIFICATIONS_EMAIL_TO`,
`AUTOMATION_NOTIFICATIONS_EMAIL_NOTIFY_ON_SUCCESS`, `SPRING_MAIL_HOST`, etc.

## Cancel / kill

- UI: Executions list or detail → **Cancel**
- API: `POST /api/v1/executions/jobs/{id}/cancel` (OPERATOR+)
- QUEUED → CANCELLED; RUNNING → kill local process if tracked + CANCELLED; agents poll and destroy

## Named resource queues

Deferred — see capability docs. Use when multiple job types share one scarce external system.
