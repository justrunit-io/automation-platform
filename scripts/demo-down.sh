#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
docker compose -f docker-compose.yml -f docker-compose.demo.yml down
echo "Demo stack stopped (volumes kept). To wipe DB too:"
echo "  docker compose -f docker-compose.yml -f docker-compose.demo.yml down -v"
