#!/usr/bin/env bash
# Copy Goodsail to prod-docker and (re)start it. The data folder stays as it is.
set -euo pipefail
HOST="${1:-prod-docker}"; DEST=/opt/goodsail
cd "$(dirname "$0")/.."
ssh "$HOST" "mkdir -p $DEST/data && chown 1000:1000 $DEST/data"
rsync -az --delete --exclude __pycache__ --chmod=F644,D755 server docker-compose.yml "$HOST:$DEST/"
ssh "$HOST" "cd $DEST && docker compose up -d --build --remove-orphans 2>&1 | tail -4; for i in 1 2 3 4 5 6 7 8 9 10; do curl -fsS localhost:8111/api/health && exit 0; sleep 1; done; exit 1"
