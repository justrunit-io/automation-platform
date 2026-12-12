# Ensure-a-Process Patterns — Team Guide

**Product:** Just Run It (Enterprise Automation Platform)  
**Audience:** Operators, application teams, automation owners  
**Scope:** How to check whether a process is running and start it only when needed — **using capabilities that exist today**  
**Related:** `docs/CAPABILITIES.md`, COMMAND jobs, workflows with step conditions, schedules  

---

## 1. Goal

Teams often need:

> If process **P** is **not** running → **start** it; if it is already running → do nothing (or report healthy).

This document describes how to implement that with the current control plane: **COMMAND** jobs, **workflow** step conditions, and optional **cron schedules**. There is no separate “process monitor” job type; the agent host runs your scripts, and exit codes drive SUCCESS / FAILED.

---

## 2. Platform building blocks

| Building block | Role in “ensure process” |
|----------------|---------------------------|
| **COMMAND** job | Runs `/bin/sh -c …` (or Windows `cmd.exe /c`) on the **executor host** (agent or local server). |
| **Exit code** | **0** → step **SUCCESS**; **non-zero** → step **FAILED**. |
| **Workflow steps** | Ordered jobs with dependencies. |
| **Step condition `ALWAYS`** | Run when dependencies have finished (success or failure). |
| **Step condition `ON_SUCCESS`** | Run only if dependency steps succeeded. |
| **Step condition `ON_FAILURE`** | Run only if a dependency **failed** (compensation / alternate path). |
| **`conditionExpression`** | Optional fine-grained rules such as `STEP:n=SUCCESS`, `STEP:n=FAILED`. |
| **Schedule** | Cron → job or workflow (use **numeric database IDs**). |
| **Agent** | Runs COMMAND where the process actually lives (preferred for host-local processes). |

**Just Run It principle:** Prefer small, clear shell scripts on the agent host over new platform features or adapters.

---

## 3. Pattern A — Check then start (two jobs + workflow)

Use when you want **separate execution history** for “probe” vs “start”.

### Job 1 — Check (COMMAND)

Exit **0** if the process **is running**, non-zero if **not**:

```bash
# Example: process pattern match
pgrep -f '/opt/myapp/bin/myapp' >/dev/null

# Example: systemd
# systemctl is-active --quiet myapp

# Example: local health URL
# curl -sf http://127.0.0.1:9090/health >/dev/null
```

### Job 2 — Start (COMMAND)

```bash
/opt/myapp/bin/start.sh
# or: systemctl start myapp
```

### Workflow — Ensure

| Step | Job | Condition | Depends on | Meaning |
|------|-----|-----------|------------|---------|
| 1 | Check | `ALWAYS` | — | Probe process / health |
| 2 | Start | **`ON_FAILURE`** | Step 1 | Start **only if** check failed |

```text
[1 Check] ── SUCCESS ──► step 2 skipped ──► already up
     │
     └── FAILED ──► [2 Start ON_FAILURE] ──► bring process up
```

### Optional schedule

Cron the workflow (e.g. every 5 minutes) so the platform repeatedly enforces “should be up”.

### Workflow status caveat (important)

If the **check fails** (process down) and **start succeeds**, the **workflow execution may still end FAILED**, because a dependency step failed—even when compensation recovered the process.

| Scenario | Typical workflow outcome |
|----------|---------------------------|
| Already running (check SUCCESS, start skipped) | **SUCCESS** |
| Was down, start succeeded | Often **FAILED** (check failed; start ran as compensation) |
| Was down, start failed | **FAILED** |

For green “already up **or** recovered” reporting in dashboards and alerts, prefer **Pattern B**.

---

## 4. Pattern B — Single “ensure” COMMAND (recommended for ops)

Use when you want a **clean SUCCESS / FAILED** signal for schedules and notifications.

One job, one script: exit **0** only when the **desired end state** is true (process running).

```bash
#!/bin/sh
set -eu
PATTERN='/opt/myapp/bin/myapp'

if pgrep -f "$PATTERN" >/dev/null; then
  echo "already running"
  exit 0
fi

echo "not running — starting"
/opt/myapp/bin/start.sh

# Re-check desired state
if pgrep -f "$PATTERN" >/dev/null; then
  echo "started successfully"
  exit 0
fi

echo "start attempted but process still not detected" >&2
exit 1
```

Schedule this job (or a one-step workflow) on a short cron.  
**Preferred production shape** for watchman / keep-alive style work.

---

## 5. Pattern C — Inverted check (usually avoid for supervision)

- Check exits **0 when down** (needs start), non-zero when up.  
- Step 2 uses **`ON_SUCCESS`** to start.

| Scenario | Outcome |
|----------|---------|
| Down → start | Can end **SUCCESS** if both steps succeed |
| Already up | Check fails → workflow often **FAILED** (noisy for a watchman) |

Use only if you intentionally want “already healthy” to look like a failed run. For periodic ensure, prefer **Pattern A** or **B**.

---

## 6. Host placement

| Mode | Where scripts run |
|------|-------------------|
| **Agent mode** (recommended for app processes) | On the **agent host** that can see the process (usually co-located with the app). |
| **Local mode** | On the **control-plane server** host. |

The platform does **not** ship your application binaries or start/stop scripts (except specialized job types such as GIT_RELEASE). You install status/start/ensure scripts on the executor host and point COMMAND payloads at them.

---

## 7. Minimal recipe (copy for runbooks)

```text
Jobs:
  check-myapp   COMMAND   pgrep -f '/opt/myapp/bin/myapp'
  start-myapp   COMMAND   /opt/myapp/bin/start.sh
  # OR single job:
  ensure-myapp  COMMAND   /opt/myapp/bin/ensure.sh

Workflow ensure-myapp (two-step variant):
  step 1 → check-myapp   condition ALWAYS
  step 2 → start-myapp   condition ON_FAILURE   depends on step 1

Schedule:
  */5 * * * *  →  workflow ID (or ensure job ID)   # numeric DB id
```

**UI tips**

- After creating a job or workflow, note the **ID** column on the list.  
- Use **Schedule** from the job/workflow page so the form is prefilled with that ID.  
- On failure, open the execution detail for **error message** and **log output** (`exitCode=…`).

---

## 8. What not to expect (current product)

| Desire | Today |
|--------|--------|
| Native “process running?” job type | No — use COMMAND + `pgrep` / `systemctl` / health URL |
| Branch on arbitrary stdout (not exit code) | No — only SUCCESS / FAILED from exit code |
| Workflow always SUCCESS after failed check + successful start | Not reliable — use Pattern B for that signal |
| Continuous in-process daemon watch inside the control plane | No — use **schedule** + ensure job |
| Platform ships company start/stop scripts | No — scripts live on the agent (or server) host |

Optional `conditionExpression` values (`STEP:n=SUCCESS`, `STEP:n=FAILED`, `STATUS:FAILED`) use the same success/fail model; they are not a free-form process API.

---

## 9. Design choices at a glance

| Pattern | Steps | Best for | Caveat |
|---------|-------|----------|--------|
| **A** Check + start `ON_FAILURE` | 2 | Clear audit of probe vs start | Recovered-from-down runs may show workflow **FAILED** |
| **B** Single ensure script | 1 | Schedules, alerts, simple ops | Less step-level history |
| **C** Inverted check + `ON_SUCCESS` | 2 | Rare special cases | “Already up” looks failed |

**Default recommendation for teams:** implement **Pattern B** on the agent host; add **Pattern A** only when separate check/start audit trails are required.

---

## 10. Security and production notes

- Prefer a dedicated OS user and least-privilege for start scripts.  
- Avoid overly broad `pgrep` patterns that match the wrong process.  
- Harden COMMAND over time with path allowlists where your security policy requires it.  
- For multi-host fleets, run the ensure job on **each** host that should have an instance (one agent per host, or host-specific scripts).  
- Use workspace/RBAC so only authorized operators can edit start commands.

---

## 11. Related documentation

- `docs/CAPABILITIES.md` — workflow conditions matrix  
- `docs/SECURITY.md` — authn/authz model  
- Product philosophy: lean control plane — define work, run where files live, schedule, observe failures  

---

*Just Run It — define the check and start once; let schedules and agents keep the process honest.*
