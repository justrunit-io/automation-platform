#!/usr/bin/env bash
# Start the automation platform via Docker Compose (Postgres + HA + agents).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

if ! docker info >/dev/null 2>&1; then
  echo "Cannot talk to Docker daemon."
  echo "  1) sudo usermod -aG docker \"\$USER\""
  echo "  2) log out/in or: newgrp docker"
  echo "  3) re-run: $0"
  exit 1
fi

echo "Building and starting stack..."
docker compose up --build -d
echo
docker compose ps
echo
echo "UI:  http://localhost:8080"
echo "Sign in with the admin password you set in .env."
echo "HA2: http://localhost:8081"
echo "Logs: docker compose logs -f app1 agent1"
