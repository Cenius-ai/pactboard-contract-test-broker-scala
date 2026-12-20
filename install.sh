#!/usr/bin/env bash
# Pactboard install: compile the Scala 3 / http4s application and seed the demo registry.
# Runs as an unprivileged user, installs only project-level dependencies via sbt (no
# system packages), is idempotent, and EXITS without starting the HTTP server.
# Compatible with sh/dash/bash: no bash-only syntax is used.
set -eu
cd "$(dirname "$0")"

CI=true
SBT_FLAGS="-batch -Dsbt.color=false -Dsbt.supershell=false -Dsbt.log.noformat=true"

if [ ! -f .env ]; then
  echo "[install] No .env present - every setting has a boot-safe default, so none is required."
fi

echo "[install] Resolving dependencies, compiling the app and the test suite, then seeding..."
sbt $SBT_FLAGS compile Test/compile "runMain pactboard.SeedMain"

cat <<'DONE'
[install] Ready.
[install] Start the server with:  sh start.sh    (or: sbt run)
[install] Demo login:            cenius@cenius.ai / cenius
DONE
