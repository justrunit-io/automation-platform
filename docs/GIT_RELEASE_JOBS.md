# Git release jobs (`GIT_RELEASE`)

## Purpose

Pull a **binary (or script) asset from a GitHub/GitLab release**, cache it on the
execution host (control plane in `local` mode, or **agent** in `agent` mode), and
**execute** it — including on a **schedule**.

This is the platform’s way to make release artifacts available without baking every
tool into the agent image and without UI binary upload.

## Flow

```text
Create job (UI/API)  →  payload JSON describes release + asset
        ↓
Schedule / Run now
        ↓
Queue → server (local) or agent (agent mode)
        ↓
Resolve release via API → download asset (HTTPS)
        ↓
Cache: ./data/artifacts/<key>/<assetName>
        ↓
chmod +x (POSIX) → exec binary + args → capture logs/exit code
```

## Payload (JSON)

| Field | Required | Description |
|-------|----------|-------------|
| `provider` | no | `GITHUB` (default) or `GITLAB` |
| `owner` | yes* | Org/user |
| `repo` | yes* | Repository name |
| `tag` | yes* | Release tag (e.g. `v1.2.3`) unless `latest` |
| `latest` | no | `true` to use latest release |
| `assetName` | one of name/pattern | Exact release asset file name |
| `assetPattern` | one of name/pattern | Regex matched against asset names |
| `tokenEnv` | no | Env var holding token (default `GITHUB_TOKEN`) |
| `sha256` | no | Optional checksum of the asset |
| `args` | no | Array of CLI args |
| `executable` | no | Default `true` |
| `directAssetUrl` | alt* | HTTPS URL to asset (skips release API) |

\* Or use `directAssetUrl` alone.

### Example

```json
{
  "provider": "GITHUB",
  "owner": "my-org",
  "repo": "nightly-batch",
  "tag": "v1.4.0",
  "assetName": "nightly-batch-linux-amd64",
  "tokenEnv": "GITHUB_TOKEN",
  "args": ["--mode", "prod"],
  "executable": true
}
```

## UI

**Jobs → Create job → Type = GIT_RELEASE** fills structured fields and stores JSON payload.

Then **Schedules → Create** targeting that job (cron).

## Private releases

```bash
export GITHUB_TOKEN=ghp_...   # or fine-grained PAT with Contents/Release read
# GitLab: set tokenEnv to a var holding PRIVATE-TOKEN value
```

## Config

| Property / env | Default | Meaning |
|----------------|---------|---------|
| `automation.artifacts.cache-dir` / `AUTOMATION_ARTIFACTS_CACHE_DIR` | `./data/artifacts` | Cache root on each executor host |
| `automation.artifacts.allow-http` | `false` | Allow http:// downloads (not recommended) |

## Security notes

- Prefer **HTTPS** only.
- Prefer **pinned tag + sha256** for production schedules.
- Tokens come from **environment**, not from the job payload.
- Each agent/server has its **own cache** (not shared unless you mount shared storage).
- Only release **assets** are supported (not arbitrary git clone of source).

## Ops checklist

1. Publish a GitHub/GitLab **Release** with a binary asset.
2. Create `GIT_RELEASE` job pointing at owner/repo/tag/asset.
3. Ensure `GITHUB_TOKEN` on server (local mode) or agents (agent mode) if private.
4. Run once manually; confirm SUCCESS and logs show `binary=...`.
5. Attach a **cron schedule**.
6. For HA agents: same job works on any agent that can reach GitHub and has token + disk.
