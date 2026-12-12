# Enterprise Automation Platform — Capability Plan

Maps major **Automic / ONE Automation–class** workload automation capabilities to this platform.

## Capability matrix

| Domain | Capability | MVP (v0.1) | Next | Enterprise |
|--------|------------|------------|------|------------|
| **Job management** | Job definitions (NOOP, HTTP, **COMMAND** shell, **GIT_RELEASE**) | Done | Argv-only / allowlists | Container image jobs |
| | Pull binary from GitHub/GitLab release + cache + exec | Done | Checksum enforce UI | Multi-arch assets |
| | Enable / disable / version jobs | Done | Soft versioning | Full object versioning |
| | Export / import job definitions (JSON, plan then apply, snapshot restore) | Done | Workflows and schedules in the file | |
| | Variables & prompts | Partial (params JSON) | Prompt sets | Prompt inheritance |
| **Scheduling** | Cron / calendar schedules | Done (cron) | Business calendars | Holidays, time zones, periods |
| | Time windows / blackouts | Planned | Done | SLA calendars |
| **Workflows** | Dependency chains / DAG | Done | Conditions, branches | FOREACH, sync points |
| | Parallel / serial steps | Done | Dynamic fan-out | Nested workflows |
| | Restart from failed step | Partial | Done | Selective restart |
| **Execution** | Run now / scheduled run | Done | Queue priority | Pre/post conditions |
| | Status lifecycle | Done | — | Hold / release |
| | Cancel / kill running or queued job | Done | Agent force-kill UX | Hold / release |
| | **Orphan detection** (agent offline mid-run → `ORPHANED`; UI cancel/requeue) | Done | Process-group kill on agent stop | Lease-based progressive recovery |
| | Retry policies | Done | Exponential backoff | Step-level retry |
| | Execution history & logs | Done | Log shipping | Long-term archive |
| **Agents** | Agent registration | Done | Mutual TLS | OS types |
| | Heartbeat / health | Done | Auto-deregister | Resource reporting |
| | Job assignment | Done (any agent, preferred agent, or workspace agent pool) | Affinity rules | Load-based |
| **Resources** | Queues / max concurrent | Done (global + per job) | Named resource pools | Semaphores, sync |
| **HA / platform** | Stateless app nodes | Done | Leader election | Multi-region |
| | Shared DB | Done (Postgres) | Read replicas | DR runbooks |
| | Health / readiness | Done (Actuator) | Deep checks | Synthetic probes |
| | Container deployment | Done (Docker Compose) | K8s Helm | GitOps |
| **Security** | Local roles (admin/operator) | Basic | OIDC / LDAP | Fine RBAC, ABAC |
| | **Workspaces** (personal + groups + PLATFORM) | Done | Agent ACL per workspace | Multi-tenant SaaS |
| | Audit trail | Done (actor from principal) | Immutable store | SIEM export |
| **Ops UX** | Dashboard | Done | Live websockets | Ops wallboards |
| | Job / workflow / agent UI | Done | Visual workflow editor | Impact analysis |
| | REST API | Done | OpenAPI clients | Event webhooks |
| **Notifications** | Email on fail (+ optional success) | Done | Slack/Teams | Escalation chains |
| **Integrations** | HTTP jobs | Done | File transfer | ERP/mainframe |

## Target architecture (HA)

```text
                 ┌────────────┐     ┌────────────┐
  UI / API  ───► │  App node  │     │  App node  │   (N replicas, stateless)
                 └─────┬──────┘     └─────┬──────┘
                       │   shared DB      │
                       └────────┬─────────┘
                                ▼
                         ┌─────────────┐
                         │ PostgreSQL  │  (primary; HA via vendor/operator)
                         └─────────────┘
                                ▲
              Agents ───────────┘  (pull work / report status)
```

- **App tier:** Spring Boot, horizontally scalable; only one scheduler lease active (DB-based lock in engine).
- **Data tier:** PostgreSQL is source of truth for definitions and execution state.
- **Agents:** Out-of-process workers claim work via API and execute NOOP / COMMAND / HTTP / GIT_RELEASE on the agent host.

## Object model (aligned with portfolio thinking)

| Object | Role |
|--------|------|
| JobDefinition | Atomic unit of work |
| WorkflowDefinition | Orchestrated graph of jobs |
| Schedule | When to trigger job/workflow |
| Agent | Execution endpoint |
| JobExecution / WorkflowExecution | Runtime instances |
| AuditEvent | Who changed what |

## Prioritized roadmap (current product direction)

| Priority | Item | Status |
|----------|------|--------|
| 1 | **Security** — local user/password + RBAC; OIDC SSO; admin user UI | **Done** |
| 2 | **Workflow** — conditions/branches + restart from failed step | **Done** |
| 3 | **Real agent process** (out-of-process worker) | **Done** (`agent` module) |
| 4 | **Helm chart for AKS** | **Done** (`charts/automation-platform`) |
| — | Named resource queues | Deferred |
| — | ERP/file adapters, visual designer | **Out of scope** |

### Workflow conditions

| `stepCondition` | Meaning |
|-----------------|--------|
| `ALWAYS` | Run when dependencies completed |
| `ON_SUCCESS` | Run only if dependency steps succeeded |
| `ON_FAILURE` | Compensation path if a dependency failed |
| `conditionExpression` | Optional: `STEP:n=SUCCESS`, `STEP:n=FAILED`, `STATUS:FAILED` |

Restart: `POST /api/v1/workflows/executions/{id}/restart` with `{"fromStepOrder":2}` or UI on failed workflow detail.

**Team pattern — ensure a process is running:** see `docs/PROCESS-ENSURE-WORKFLOW.md` and `docs/process-ensure-workflow-guide.pdf` (check COMMAND + start on `ON_FAILURE`, or single ensure script + schedule).

### Named resource queues — benefit (optional later)

A **named queue/resource** is a shared concurrency token, e.g. `SAP-PRD` allows only 2 jobs system-wide, even if those jobs are different definitions.

| Already have | Named queues add |
|--------------|------------------|
| Per-job `maxConcurrent` | Cap across *many different* jobs |
| Agent capacity | Cap against an *external* system (ERP, file share, license) |

**Skip until** two or more job types compete for the same scarce backend. Agent capacity + per-job limits cover most early deployments.

## Non-goals

- Full Automic UC4 object transport / XML import
- Mainframe / SAP certified adapters
- Visual workflow designer
- Pixel-perfect Automic UI clone
