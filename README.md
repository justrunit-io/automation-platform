# Just Run It

Just Run It is a control plane that stores jobs, ordered workflows, and cron schedules, then has agents pull that work and run it on the hosts where the files already live, so you are not left with scattered crontab entries or a heavyweight enterprise scheduler.

![Just Run It console](docs/images/console.png)

## 60-second start

Docker and Compose v2 are enough. No host Maven install. You choose the passwords.

```bash
git clone https://github.com/justrunit-io/automation-platform.git
cd automation-platform
cp .env.example .env
# Set POSTGRES_PASSWORD, ADMIN_PASSWORD, OPERATOR_PASSWORD, and VIEWER_PASSWORD in .env
docker compose up
```

Open http://localhost:8080 and sign in with the admin account from `.env`. A second control-plane node is on http://localhost:8081. Postgres stays on the Compose network and is not published on the host.

The first `docker compose up` compiles the control-plane image and the agent image inside Docker. That takes longer than a minute. The next start reuses the images. Stop with `docker compose down`. `docker compose down -v` also deletes the database volume and artifact caches.

## Architecture and requirements

```text
browser and REST
        |
        v
control plane (server/) ---- PostgreSQL 16
        ^
        |  claim / complete
agents (agent/) run the job on their own host
```

| Piece | What it is |
|-------|------------|
| `server/` | Java 21, Spring Boot 3.5.16, Thymeleaf UI, REST, scheduler, security. Dev default database is in-memory H2. Compose sets the `postgres` profile. |
| `agent/` | Separate process. Registers, heartbeats, claims one job at a time, runs it, and reports the result. |
| `Dockerfile` | Control-plane image. `server/Dockerfile` is the same image for `docker build -f server/Dockerfile .`. |
| `agent/Dockerfile` | Agent image. Compose runs it as user `app`, with a read-only root, every capability dropped, and `no-new-privileges`. |
| `charts/automation-platform` | Helm chart for the server, agents, and optional Postgres. |
| `deploy/synology/` | Compose package for Synology Container Manager. |
| `deploy/demo-oidc/` | Optional Keycloak lab. Not required for `docker compose up`. |

Requirements for the Compose path: Docker Engine, Compose v2, and free host ports 8080 and 8081. Requirements for tests or a single process without Docker: Java 21 and Maven 3.9.

```bash
mvn test
mvn -pl server spring-boot:run
```

That server uses the embedded H2 database and runs jobs in-process (`local` mode) unless you set `AUTOMATION_EXECUTION_MODE=agent`. An agent process is:

```bash
mvn -pl agent -DskipTests package
java -jar agent/target/automation-agent-0.1.0-SNAPSHOT.jar \
  --server http://localhost:8080 \
  --name agent-1 \
  --user operator --password operator
```

On Linux the agent refuses to start as root. `COMMAND` jobs use `/bin/sh -c` on Unix and `cmd.exe /c` on Windows, on the executor host (the server in local mode, the agent host in agent mode).

## Features in this tree

- Job types: `NOOP`, `COMMAND`, `HTTP` (GET of one absolute URL), and `GIT_RELEASE` (download a GitHub or GitLab release asset, cache it, then execute it).
- Workflows are ordered steps with `ON_SUCCESS`, `ON_FAILURE`, or `ALWAYS`. A run can restart from a step. The UI defaults later steps to fail-fast (`ON_SUCCESS`).
- Cron schedules target a job or a workflow by numeric id. The scheduler uses the JVM default time zone.
- Agents pull work. Server-side capacity limits how many claims an agent may hold. The stock agent runs one job at a time, so parallel work means more agent processes.
- Execution history with search, status filters, cancel, log output, and a failure message. A run whose agent disappears can be recovered from the execution screen.
- Local accounts and roles `ADMIN`, `OPERATOR`, and `VIEWER`. A viewer can read definitions, history, and agents, and cannot create, edit, run, schedule, register, or remove them.
- Workspaces are `PERSONAL`, `GROUP`, or one shared `PLATFORM` workspace. A job belongs to one workspace.
- Optional OIDC in `local`, `hybrid`, or `oidc` mode. Remote agents can use a bearer token from an identity provider. Agents on a private network use HTTP Basic.
- Administrators can export jobs, workflows, and schedules, review the diff, and apply the lines they confirm. The file format is `justrunit-jobs` version 2.
- Definition create and update events record who changed a field and the before/after values.
- Optional email when a run fails. Mail is off unless configured, and an empty SMTP host does not mark health down.
- Swagger UI at `/swagger-ui.html` is limited to administrators. `/actuator/health` stays public for the container probe.
- UI themes: dark (default), medium, and light.
- The Compose file starts two control-plane nodes and two agents on one Postgres 16 database.

Further notes that already live in the repo: [docs/CAPABILITIES.md](docs/CAPABILITIES.md), [docs/SECURITY.md](docs/SECURITY.md), [docs/AGENTS.md](docs/AGENTS.md), [docs/GIT_RELEASE_JOBS.md](docs/GIT_RELEASE_JOBS.md).

## License

Just Run It is free to self-host under the GNU Affero General Public License version 3 only (AGPL-3.0-only). Copyright Trevent Services LLC. See [LICENSE](LICENSE).

If you modify Just Run It and users interact with that modified version over a network, AGPL section 13 requires you to offer those users the corresponding source.

Report vulnerabilities in private using [SECURITY.md](SECURITY.md). The project site is [https://justrunit.io](https://justrunit.io).
