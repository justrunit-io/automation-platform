# Deploy on Synology Container Manager

This folder is a **Container Manager project** for the Enterprise Automation Platform.

Stack (default):

| Service | Role |
|---------|------|
| `db` | PostgreSQL 16 |
| `app` | Control plane UI + API + scheduler (port **8080**) |
| `agent1` | Worker (`agent-synology-1`) |
| `agent2` | Worker (`agent-synology-2`) |

Execution mode is **agent** (jobs run in agent containers, not inside the web app).

---

## What you need on the NAS

1. **Synology DSM** with **Container Manager** installed  
2. Enough free space and RAM (first **image build** is heavy: Maven + JDK inside Docker)  
   - Practical minimum: **~4 GB RAM** free for build; **~2 GB** to run db+app+1 agent afterward  
3. The **full git repository** on a shared folder (not only this `deploy/synology` directory)

Recommended path:

```text
/volume1/docker/automation-platform/     ← full repo clone
  pom.xml
  server/
  agent/
  deploy/synology/                       ← Container Manager project path
    docker-compose.yml
    .env
    README.md
```

---

## Step-by-step (Container Manager UI)

### 1. Copy the project to the NAS

On a PC with the repo:

```bash
# Example: clone or copy to the NAS share
scp -r automation-platform admin@NAS_IP:/volume1/docker/
```

Or use **File Station** / **rsync** / Git Server clone into `/volume1/docker/automation-platform`.

### 2. Create `.env`

In File Station (or SSH):

```bash
cd /volume1/docker/automation-platform/deploy/synology
cp .env.example .env
# Edit .env — set strong passwords
```

At minimum change:

- `POSTGRES_PASSWORD`
- `ADMIN_PASSWORD`
- `OPERATOR_PASSWORD` / `AGENT_PASSWORD` (keep operator password and agent password in sync)

### 3. (Optional) Drop the second agent to save RAM

Edit `docker-compose.yml` and remove the entire `agent2:` service block (and `agent2-artifacts` volume) if the NAS is tight on memory.

### 4. Create the project in Container Manager

1. Open **Container Manager**  
2. **Project** → **Create**  
3. **Project name:** `automation-platform` (or any name)  
4. **Path:** select  
   `/volume1/docker/automation-platform/deploy/synology`  
5. Source: **Create docker-compose.yml** will detect the existing file (or upload/link it)  
6. Ensure **`.env`** is in that same folder (Container Manager loads it for variable substitution)  
7. **Build and start** / **Next** → create  

First run **builds** `server` and `agent` images from the repo root (`context: ../..`). This can take **10–30+ minutes** depending on NAS CPU and downloads.

### 5. Open the UI

```text
http://<NAS-IP>:8080
```

| User | Password (from `.env`) |
|------|-------------------------|
| `admin` | `ADMIN_PASSWORD` |
| `operator` | `OPERATOR_PASSWORD` |
| `viewer` | `VIEWER_PASSWORD` |

Agents should appear under **Agents** as `agent-synology-1` (and `agent-synology-2` if enabled).

### 6. (Optional) Reverse proxy

**Control Panel → Login Portal → Advanced → Reverse Proxy** (or Web Station):

- Source: `https://automation.yourdomain.com`  
- Destination: `http://localhost:8080`  

Prefer HTTPS on the reverse proxy; keep app port firewalled if exposed only via proxy.

---

## SSH / CLI alternative

```bash
cd /volume1/docker/automation-platform/deploy/synology
cp -n .env.example .env
# edit .env

docker compose pull db
docker compose build
docker compose up -d

docker compose ps
docker compose logs -f app
```

---

## COMMAND jobs and NAS files

Agents only see files **inside their container** unless you mount shares.

Edit `docker-compose.yml` under `agent1` → `volumes`:

```yaml
    volumes:
      - agent1-artifacts:/app/data/artifacts
      - /volume1/scripts:/scripts:ro
```

Then create COMMAND jobs with payloads like:

```text
/scripts/backup.sh
```

Rebuild/recreate the agent container after changing mounts.

---

## Updates

```bash
cd /volume1/docker/automation-platform
git pull   # or re-copy sources
cd deploy/synology
docker compose build --no-cache
docker compose up -d
```

Database data lives in the Docker volume `pgdata` and survives container recreate.

---

## Resource notes for Synology

| Concern | Guidance |
|---------|----------|
| First build OOM | Close other apps; build one image at a time if needed; or build on a PC and transfer images |
| Only need one agent | Remove `agent2` service from compose |
| DB port | Do **not** set `POSTGRES_PORT` unless you need external DB tools |
| HA second app node | Lab uses 2 apps; this package uses **1 app** to save RAM (enough for home/SMB NAS) |

### Build images on a PC, run on Synology (optional)

On a PC with Docker:

```bash
cd automation-platform
docker build -f server/Dockerfile -t automation-server:0.1.0 .
docker build -f agent/Dockerfile -t automation-agent:0.1.0 .
docker save automation-server:0.1.0 automation-agent:0.1.0 | gzip > automation-images.tar.gz
```

On the NAS:

```bash
gunzip -c automation-images.tar.gz | docker load
cd /volume1/docker/automation-platform/deploy/synology
# compose will use image: tags without rebuilding if present
docker compose up -d
```

You may temporarily remove `build:` sections if images are already loaded (or keep them; Compose uses existing tags when present).

---

## Default ports

| Port | Service |
|------|---------|
| **8080** | Web UI + REST API |
| 5432 | Postgres only if `POSTGRES_PORT` is set in `.env` |

---

## Troubleshooting

| Symptom | Check |
|---------|--------|
| Project path invalid | Project folder must contain `docker-compose.yml`; repo root must be two levels up for build context |
| Build fails / killed | RAM; build on PC and `docker load` |
| App unhealthy | `docker compose logs app`; wait for first boot + Flyway/schema |
| Agents offline | Password must match operator bootstrap; `AUTOMATION_SERVER=http://app:8080` |
| UI not reachable | Firewall / `APP_PORT` / use NAS IP not `localhost` from another machine |
| Permission on mounts | Shared folder permissions for the Docker user / container |
| `listen tcp4 0.0.0.0:5432: bind: address already in use` | Something else already uses host port 5432. **Do not map** Postgres to the host (default in `deploy/synology`). If you mapped it, remove `ports:` on `db` or use `"5433:5432"`. Find the conflict: `sudo lsof -i :5432` or `netstat -ltnp \| grep 5432` |

Health (inside NAS or mapped port):

```bash
curl -s http://127.0.0.1:8080/actuator/health/liveness
```

---

## Security checklist (before any real use)

- [ ] Change all passwords in `.env`  
- [ ] Do not publish Postgres to the LAN  
- [ ] Restrict port 8080 or put it behind reverse proxy + HTTPS  
- [ ] Do not commit `.env` to git  

---

## Related docs (in repo)

- User guide: `docs/user-guide/user-guide.html`  
- Capabilities: `docs/CAPABILITIES.md`  
- Orphan agent simulation: `docs/orphan-detection-simulation-guide.pdf`  
