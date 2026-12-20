# Pactboard Contract Test Broker — Scala monitoring dashboard reference implementation

**Pactboard Contract Test Broker** is a free, open-source monitoring dashboard written in Scala. Pactboard is a self-hosted contract-test broker for microservice teams: consumers publish versioned pacts, providers record verification results, and anyone can ask can-i-deploy before shipping. Every Pactboard Contract Test Broker file — code, design, seeded demo data — ships in this repository under the Apache-2.0 license. Self-host it, or [remix Pactboard Contract Test Broker on cenius.ai](https://cenius.ai/marketplace/p/pactboard-contract-test-broker?ref=gh&utm_campaign=pactboard-contract-test-broker-scala) to get a custom build with full rebrand rights.


[![License: Apache 2.0](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](LICENSE) ![Stack](https://img.shields.io/badge/Stack-Scala-3b82f6) [![Built with cenius.ai](https://img.shields.io/badge/Built%20with-cenius.ai-8b5cf6)](https://cenius.ai)

[![Open in cenius.ai](https://img.shields.io/badge/▶%20Open%20%26%20edit%20in-cenius.ai-8b5cf6?style=for-the-badge)](https://cenius.ai/marketplace/p/pactboard-contract-test-broker?ref=gh&utm_campaign=pactboard-contract-test-broker-scala)

> **▶ [Open & edit in cenius.ai](https://cenius.ai/marketplace/p/pactboard-contract-test-broker?ref=gh&utm_campaign=pactboard-contract-test-broker-scala)** — one click to an editable workspace: describe changes in plain English, get an instant preview, one-click deploy and host. Modifications made on the platform come with full rebrand & relicense rights.

_Local clone? See [Quick start](#quick-start) below. cenius.ai is the zero-setup path._

## Demo

![Pactboard Contract Test Broker — monitoring dashboard](.github/media/poster.png)

![Pactboard Contract Test Broker demo — monitoring dashboard built with Scala](.github/media/hero_flagship.gif)

▶ **[Video walkthrough](https://cenius.ai/marketplace/p/pactboard-contract-test-broker?ref=gh&utm_campaign=pactboard-contract-test-broker-scala)** — see the app in action on the cenius.ai project page · [MP4 file](.github/media/demo.mp4)

## Screenshots

<img src=".github/media/shot-1.png" width="32%" alt="Pactboard Contract Test Broker monitoring dashboard screenshot 1"/> <img src=".github/media/shot-2.png" width="32%" alt="Pactboard Contract Test Broker monitoring dashboard screenshot 2"/> <img src=".github/media/shot-3.png" width="32%" alt="Pactboard Contract Test Broker monitoring dashboard screenshot 3"/>

## Quick start

```bash
./install.sh   # installs dependencies + seeds demo data
```

See [`INSTALL.md`](INSTALL.md) for full setup and usage instructions.

## Architecture

Scala project, delivered as a complete runnable codebase (69 files). Top-level layout: `project/`, `src/`. One command (`./install.sh`) covers dependency setup and demo-data seeding. Full setup details: [`INSTALL.md`](INSTALL.md).

## Features

- Authentication (register, sign in, sign out, session)
- Service registry (pacticipants)
- Pacts with versions
- Verification results per pact
- Verification results matrix
- Environments and deployments
- Can-I-Deploy check per environment
- Dashboard
- Integration list per service

## Usage guide

A short walkthrough of the product, screen by screen, with the reasoning behind each answer it
gives. Everything below works with the seeded demo data and the demo account
`cenius@cenius.ai` / `cenius`.

### Sign in

`/login` asks for an email and password. The demo credential is printed on the card, and the
"Use demo credentials" button fills the form for you. The show/hide toggle reveals the password,
and a wrong password or unknown email both answer one generic message so the form does not leak
which accounts exist. Submitting disables the button ("Signing in…") so a double click cannot
produce two sessions.

Every other screen requires the session; a signed-out visit to any of them redirects to
`/login?next=<the page you wanted>` and returns you there after signing in.

### Dashboard (`/dashboard`)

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

_Full guide: [`USAGE.md`](USAGE.md)_

## FAQ

### How do I run Pactboard Contract Test Broker on my own server?

Pull the repo, run `./install.sh`, and you are up — the script installs packages and pre-seeds the database. [`INSTALL.md`](INSTALL.md) covers any platform-specific tweaks.

### Is Pactboard Contract Test Broker editable without a developer?

Non-developers can use [cenius.ai](https://cenius.ai/marketplace/p/pactboard-contract-test-broker?ref=gh&utm_campaign=pactboard-contract-test-broker-scala) to make changes. Describe your goal in everyday language and the platform delivers an updated, ready-to-run project — zero coding on your part.

### Can I remove the Pactboard Contract Test Broker name and use my own?

Yes — and the easiest way is [remixing it on cenius.ai](https://cenius.ai/marketplace/p/pactboard-contract-test-broker?ref=gh&utm_campaign=pactboard-contract-test-broker-scala): modifications made on the platform come with full rebrand and relicense rights over your derivative.

### What is Pactboard Contract Test Broker built with?

The app is built with Scala. What you see in this repo is the full production source, demo data included. Highlights include environments and deployments.

### Does the Pactboard Contract Test Broker license allow commercial use?

It is. Apache-2.0 licensing means you can build a product on it, sell it, or use it inside a company with no fees. Details: [LICENSE](LICENSE).

## License & rebranding

Released under the [Apache License 2.0](LICENSE) (© 2026 Cenius AI) — free for personal and commercial use. The Cenius name/logo are trademarks (see NOTICE).

**Need a customized version?** [Remix this app on cenius.ai](https://cenius.ai/marketplace/p/pactboard-contract-test-broker?ref=gh&utm_campaign=pactboard-contract-test-broker-scala) — modifications made on the platform come with **full rebrand & relicense rights** over your derivative.

## Built with cenius.ai

This entire application — code, design, seeded demo data — was generated on **[cenius.ai](https://cenius.ai)** from a plain-English description.

- 🚀 [Build your own app on cenius.ai](https://cenius.ai)
- 🎛️ [Remix Pactboard Contract Test Broker on the marketplace](https://cenius.ai/marketplace/p/pactboard-contract-test-broker?ref=gh&utm_campaign=pactboard-contract-test-broker-scala) — open it in a workspace, prompt for changes, and ship your own version.

More open-source apps: [the Cenius-ai catalog](https://github.com/Cenius-ai) · [showcase index](https://github.com/Cenius-ai/showcase)
