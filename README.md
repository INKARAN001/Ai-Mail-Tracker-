<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="logo/logo-horizontal-dark.svg">
    <img src="logo/logo-horizontal.svg" alt="Ai Mail Tracker" width="480">
  </picture>
</p>

# Ai Mail Tracker

Your inbox turned into a job-search tracker. Ai Mail Tracker connects to Gmail, classifies
and prioritizes every new email, and builds an application board (Applied, Assessment,
Interview, Offer, Rejected, Not delivered) with reminders for deadlines, bounces and silence.

Design decisions are recorded in [`docs/decisions/`](docs/decisions/).
How to put it online: [`docs/deploy.md`](docs/deploy.md).

## Status: in progress

This is a student project being built in stages. What works today and what is still to come:

| Part | Status |
|---|---|
| Google sign-in and Gmail connection, encrypted token storage | Working |
| Gmail sync: reads the last 30 days, then checks for new mail every 5 minutes | Built and tested; first run on a real inbox still to do |
| Recent-email list (Inbox tab), with category, priority and summary | Built |
| AI sorting: fixed rules, then Claude Haiku 5.5 for category, priority, company, stage and deadlines | Built and tested; needs an `ANTHROPIC_API_KEY` to run (rules work without one) |
| Application board (Applied, Assessment, Interview, Offer, Rejected), filled from sorted emails; cards can also be added and moved by hand | Built and tested; cards from emails need the first real run |
| "Try the demo": a sample inbox of made-up emails, no Google account needed | Built and tested |
| Live site, free: Render (one service for the API and web app) with a Neon database, no payment card needed ([how to deploy](docs/deploy-render.md)) | Set up and tested locally under the free plan's limits; not deployed yet |
| Live site on Google Cloud Run, for when billing is available ([how to deploy](docs/deploy.md)) | Set up in Terraform and a Deploy workflow; not deployed |
| Reminders: a daily digest in your own Gmail inbox, and a "Needs attention" panel (deadlines in the next two days, bounced applications, no reply for 14 days), with snooze and done buttons and digest settings | Built and tested; the first real digest still to do |
| Browser notifications for the same reminders (once per item, never between 21:00 and 08:00), turned on per browser in Settings | Built and tested; needs VAPID keys, and not yet tried in a real browser |
| AI accuracy check: scores the sorting against 50 hand-labelled emails, next to the plan's targets ([how to run it](ai-testset/README.md#measuring-accuracy)) | Built and tested; no real score yet, as it needs the API key |

The description above is the goal, not what the app does yet.

## Layout

| Path | What |
|---|---|
| `frontend/` | React, Vite, TypeScript, Tailwind, TanStack Query |
| `backend/common/` | Entities, repositories, Flyway migrations, token encryption |
| `backend/api/` | Spring Boot REST API under `/api/v1`, Google sign-in |
| `backend/worker/` | Background worker: Gmail sync on a schedule, then AI sorting, then the application board |
| `infra/terraform/` | Google Cloud resources: Cloud Run, the sync job and its timer, secrets |
| `ai-testset/` | Hand-labelled emails for measuring the classifier |
| `docs/decisions/` | Why key choices were made (for example, the AI model and how emails become board cards) |
| `logo/` | Logo files (SVG and PNG, light and dark versions, app icon, favicon) |
| `.github/workflows/` | CI: tests, lint, image build and scan, Terraform validate |

## Run it locally

Needs JDK 21, Node 22 and Docker Desktop.

1. **Google OAuth client** (one time). In the Google Cloud console:
   - Enable the Gmail API.
   - OAuth consent screen: External, **Testing** mode, add your own Gmail as a test user,
     add the scope `https://www.googleapis.com/auth/gmail.modify`.
   - Credentials > Create OAuth client ID > Web application. Authorized redirect URI:
     `http://localhost:5173/api/v1/auth/google/callback`
2. **Config.** `cp .env.example .env` and fill it in. Generate the key with `openssl rand -base64 32`.
3. **Infrastructure.** `docker compose up -d` (Postgres on port 5433, Redis, Pub/Sub emulator).
   Port 5433 avoids clashing with a PostgreSQL already installed on your computer.
4. **API.** Load `.env` into your shell, then:
   ```sh
   cd backend && mvn -pl api -am spring-boot:run
   ```
   Flyway creates the schema on first start.
   The worker, in a second terminal (same `.env`), reads Gmail for every connected account:
   ```sh
   cd backend && mvn -pl worker -am spring-boot:run
   ```
5. **Frontend.**
   ```sh
   cd frontend && npm install && npm run dev
   ```
   Open http://localhost:5173 and sign in with Google. With `DEMO_ENABLED=true` in `.env`, the
   sign-in page also offers **Try the demo**.

To run everything in containers instead: `docker compose --profile app up -d --build`, then
open http://localhost:3000 (add `http://localhost:3000/api/v1/auth/google/callback` as a
redirect URI too).

## Tests

```sh
cd backend && mvn verify      # unit tests + Testcontainers integration tests (needs Docker)
cd frontend && npm run lint && npm run build
```

## Security notes

- Browser notifications are encrypted for each browser (RFC 8291) and signed (VAPID, RFC 8292) with the JDK's own crypto, checked against the RFC's worked example. The worker only sends to known push services (Google, Mozilla, Apple, Microsoft), so a made-up subscription can't make the server call other addresses.
- The daily digest is placed straight into your inbox with Gmail's `messages.insert`, so it is never sent over email. It comes from `digest@mailtracker.invalid`, a reserved address no one can send from, and the worker sorts it with a fixed rule instead of the AI.
- Email bodies are downloaded only to sort them and are never stored. The AI reads sender,
  subject and the first 2,000 characters of cleaned text; only its summary and fields are kept.
- Gmail refresh tokens are encrypted (AES-256-GCM) before they are stored, never logged
  and never sent to the browser. Production moves the key to Cloud KMS (week 7).
- The app asks only for `gmail.modify` (it includes read access), plus sign-in scopes.
- Sessions use HTTP-only cookies; state-changing requests need the CSRF header.
- `.env`, `*.tfvars` and `ai-testset/data/` are git-ignored.
