# Using Pactboard

A short walkthrough of the product, screen by screen, with the reasoning behind each answer it
gives. Everything below works with the seeded demo data and the demo account
`cenius@cenius.ai` / `cenius`.

## Sign in

`/login` asks for an email and password. The demo credential is printed on the card, and the
"Use demo credentials" button fills the form for you. The show/hide toggle reveals the password,
and a wrong password or unknown email both answer one generic message so the form does not leak
which accounts exist. Submitting disables the button ("Signing in…") so a double click cannot
produce two sessions.

Every other screen requires the session; a signed-out visit to any of them redirects to
`/login?next=<the page you wanted>` and returns you there after signing in.

## Dashboard (`/dashboard`)

The landing page answers "can we ship the selected service right now?".

- The **service selector** defaults to the first service by name (`analytics-pipeline`) and
  reloads the page when changed.
- The **KPI strip** shows registry totals (services, active pacts, verifications, environments) and
  how many environments currently allow the selected service.
- The **verdict cards** are ordered by environment `display_order` (`dev`, `staging`, `canary`,
  `production`). Each card shows the deployed version, when it was deployed, and either the blocking
  reasons (with the failing evidence) or the notes that justified a pass. A service that is not
  deployed in an environment says so instead of guessing.
- **Recent pacts** and **latest verifications** give the activity trail.

With the seed data, `analytics-pipeline` is blocked in `dev` (the deployed `orders-api 2.2.0` has no
verification for the consumer's pact), allowed in `staging`, and not deployed in `canary` and
`production`.

## Services (`/services`)

A dense registry table: name, role badge, counts of consumed/provided pacts and deployments, and a
repository link. Row actions are View, Edit and Delete.

- **New service** (`/services/new`) needs a name and a role. Roles are meaningful: only
  `consumer`/`both` services can publish pacts, only `provider`/`both` services can be a pact
  provider or record verifications.
- **Delete** is refused while any pact or deployment references the service — the page explains
  which records are in the way, and the API answers `409`.

## Service detail (`/services/:id`)

Everything about one service in one place:

- metadata (role, repository, counts, timestamps),
- **deployments**, newest first, with a form to record a new deployment (version + environment),
- **integrations**: "Consumes from" and "Provides to", derived from active pacts, each showing the
  latest consumer version, the number of pact versions, and the latest verification status.
  Nothing in this list is maintained by hand.

Record a deployment here and the dashboard's verdict for that environment updates immediately.

## Pacts (`/pacts`)

Every published pact version, newest first, with consumer, version, provider, content hash,
publication time, state (`Active` or `Superseded`) and a verification count. Two selects filter by
consumer and provider.

- **Publish** (`/pacts/new`) picks a consumer (consumer/both services only) and a provider
  (provider/both only), a consumer version, and the pact JSON. The document is hashed live with
  SHA-256 so you can compare it with what gets stored. Publishing the same triple again does not
  overwrite anything: a new immutable row is stored and becomes the active one, and the previous row
  stays as `Superseded`.

## Pact detail (`/pacts/:id`)

The immutable document, its full content hash, the active marker, and the verification history.
"Record verification" on this page pre-selects the pact.

## Verifications (`/verifications/new`)

Provider teams record the outcome of running a pact against a provider version:

- the pact selector only lists pacts whose provider has the provider (or both) role,
- the result is a radio choice (Passed / Failed) so a value is always submitted,
- the test-results field is an optional human summary ("3 interactions verified, 0 failed").

The newest results across the broker are listed beside the form. Recording a result immediately
feeds the matrix and every can-i-deploy verdict that depends on it.

## Matrix (`/matrix`)

Choose a provider and see compatibility at a glance: rows are consumer versions of active pacts
towards that provider, columns are the provider versions that have verification results, and each
cell is the latest verification for that cell — a green "Passed" pill, a red "Failed" pill, or "Not
verified" when nothing was recorded. The header row and the consumer column stay pinned while you
scroll a wide matrix.

## Can-I-Deploy (`/can-i-deploy`)

The release gate. Choose a service, an environment and a version (the version is prefilled from the
latest deployment of that service in that environment) and run the check.

The verdict is computed on demand:

- **Allowed** — every consumer pact for that version is verified against the provider version
  deployed in the environment, and every deployed consumer that targets this service has a passing
  verification for the requested provider version.
- **Blocked** — the page lists each blocking reason in plain language ("Latest verification of
  inventory-service 4.2.0 against orders-api 2.1.0 failed 3 days ago") plus the ids of the
  verifications that were considered, and a table of every check with its direction, counterpart,
  version and outcome.
- A counterpart that is not deployed in the environment never blocks a release; the check says so
  explicitly.

## Environments (`/environments`)

The four seeded deployment stages in `display_order`, with how many distinct services are deployed
in each and the most recent deployment. The same ordering is used by every selector and verdict
list in the product.

## API

Every screen is backed by the JSON API documented in the [README](../README.md#json-api), so the
same checks can run from CI:

```bash
curl -s -c cookies.txt -H 'Content-Type: application/json' \
  -d '{"email":"cenius@cenius.ai","password":"cenius"}' http://localhost:8080/api/auth/login

curl -s -b cookies.txt \
  "http://localhost:8080/api/can-i-deploy?serviceId=<id>&environmentId=<id>&version=2.1.0"
```

The can-i-deploy response includes `allowed`, `blockingReasons`, `passingNotes` and
`consideredVerificationIds` — a CI job can gate a deployment on `allowed`.
