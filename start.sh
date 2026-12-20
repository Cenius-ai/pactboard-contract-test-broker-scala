#!/usr/bin/env bash
# Pactboard start: serve the HTTP app on 0.0.0.0:$PORT (default 8080).
# Reuses the classes compiled by install.sh; the boot path also re-creates the schema
# and seeds the demo registry when the database file is missing (warm-container reuse).
# Compatible with sh/dash/bash.
set -eu
cd "$(dirname "$0")"

PORT="${PORT:-8080}"
export PORT

echo "[start] Pactboard on 0.0.0.0:${PORT}"
exec sbt -batch -Dsbt.color=false -Dsbt.supershell=false -Dsbt.log.noformat=true run
