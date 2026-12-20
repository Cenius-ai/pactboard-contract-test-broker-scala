# Installing and running Pactboard

Pactboard is a single Scala 3 / http4s application with an embedded H2 database. There is no
database server, container, or external service to install.

## 1. Prerequisites (system-level, provided by you)

| Requirement | Version | Why |
| --- | --- | --- |
| JDK | 21 (Temurin or OpenJDK) | Runtime and compiler target |
| sbt | 1.10.x (launcher) | Build tool; the exact version is pinned in `project/build.properties` |
| bash + coreutils | any recent | To run `install.sh` / `start.sh` |

Nothing else is needed: `sbt` downloads Scala 3.3.4 and every library from Maven Central on first
run. **No `sudo`, no system package manager, no Docker.**

## 2. Install (one command, then it exits)

```bash
sh install.sh
```

What it does, in order:

1. Resolves dependencies and compiles the application and the test suite (`sbt compile Test/compile`).
2. Creates the H2 schema and seeds the demo registry (`sbt "runMain pactboard.SeedMain"`).
3. Prints the start command and the demo login, then exits. It never starts the HTTP server.

The script is safe to re-run: the schema uses `create table if not exists`, the demo user is only
inserted when missing, and the demo registry is only seeded when the `services` table is empty.

## 3. Seed (already part of step 2, runnable on its own)

```bash
sbt "runMain pactboard.SeedMain"
```

It prints the row counts it produced, exits 0, and never binds the HTTP port. Seeding also runs on
the normal boot path when the database is empty, so a fresh clone can skip install entirely.

Seeded data: 1 demo user, 10 services (consumers, providers and both), 4 ordered environments
(`dev`, `staging`, `canary`, `production` at display order 10/20/25/30), 11 pact versions across 10
consumer/provider pairs (including one republish so you can see a superseded row), 14 verifications
with mixed pass/fail results, and 27 deployments spread over the environments.

## 4. Run (development / preview)

```bash
sh start.sh            # binds 0.0.0.0:$PORT, default 8080
# or
sbt run                # same server, foreground
```

Open <http://localhost:8080>, sign in with `cenius@cenius.ai` / `cenius`, and you land on the
dashboard with verdicts for `analytics-pipeline`:

- `dev` — blocked (the deployed `orders-api 2.2.0` has no verification yet)
- `staging` — allowed (all consumer verifications pass)
- `canary`, `production` — not deployed

`GET /health` and `GET /healthz` return `ok` for liveness checks (no session required).

## 5. Test

```bash
sbt test
```

42 tests run against a private in-memory H2 database; no network access and no external services.

## Configuration

Every setting has a boot-safe default, so no environment variable is required. Copy
`.env.example` to `.env` (or export the variables) only to override:

| Variable | Default | Notes |
| --- | --- | --- |
| `HOST` | `0.0.0.0` | Bind address; keep `0.0.0.0` for containers/preview |
| `PORT` | `8080` | HTTP port |
| `DATABASE_URL` | `jdbc:h2:./data/pactboard;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000` | Full JDBC URL; `data/` is created on boot |
| `DATABASE_USER` | `sa` | H2 user |
| `DATABASE_PASSWORD` | *(empty)* | H2 password |
| `SESSION_TTL_HOURS` | `168` | Session cookie lifetime |
| `COOKIE_SECURE` | `false` | Set `true` only behind HTTPS |
| `SEED_ON_BOOT` | `true` | Seed the demo registry when empty |

## Reset the demo data

```bash
rm -rf data        # removes the embedded H2 file
sh start.sh        # schema + seed happen automatically
```

## Troubleshooting

| Symptom | Cause / fix |
| --- | --- |
| `Address already in use` | Another process holds `$PORT` (often a previous `sbt run`). Stop it or set `PORT`. |
| `Database may be already in use ... Locked by another process` | Two JVMs opened the same H2 file. Stop the other process, or delete `data/`. |
| Login succeeds but you are bounced back to `/login` | `COOKIE_SECURE=true` while serving over plain HTTP. Set it to `false`. |
| First `sbt` command is slow | Cold coursier cache: the first run downloads Scala and the dependency tree (~2-3 min), later runs are seconds. |
| Port 8080 unreachable from another host | Keep `HOST=0.0.0.0` (the default); binding to `127.0.0.1` is not reachable from outside the container. |

## Production notes

- Serve behind HTTPS and set `COOKIE_SECURE=true`.
- Remove or replace the seeded demo user before exposing the broker.
- The database is an embedded H2 file (`data/pactboard.mv.db`); back it up by copying that file
  while the app is stopped.
- The application is single-process by design: no external session store, cache, or queue.
