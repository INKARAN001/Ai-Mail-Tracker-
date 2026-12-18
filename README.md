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

## Layout

| Path | What |
|---|---|
| `frontend/` | React, Vite, TypeScript, Tailwind, TanStack Query |
| `backend/common/` | Entities, repositories, Flyway migrations, token encryption |
| `backend/api/` | Spring Boot REST API under `/api/v1`, Google sign-in |
| `backend/worker/` | Background worker: Gmail sync, rules, LLM (from week 2) |
| `infra/terraform/` | Google Cloud resources |
| `ai-testset/` | Hand-labelled emails for measuring the classifier |
| `docs/decisions/` | Why key choices were made (for example, the AI model) |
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
5. **Frontend.**
   ```sh
   cd frontend && npm install && npm run dev
   ```
   Open http://localhost:5173 and sign in with Google.

To run everything in containers instead: `docker compose --profile app up -d --build`, then
open http://localhost:3000 (add `http://localhost:3000/api/v1/auth/google/callback` as a
redirect URI too).

## Tests

```sh
cd backend && mvn verify      # unit tests + Testcontainers integration tests (needs Docker)
cd frontend && npm run lint && npm run build
```

## Security notes

- Gmail refresh tokens are encrypted (AES-256-GCM) before they are stored, never logged
  and never sent to the browser. Production moves the key to Cloud KMS (week 7).
- The app asks only for `gmail.modify` (it includes read access), plus sign-in scopes.
- Sessions use HTTP-only cookies; state-changing requests need the CSRF header.
- `.env`, `*.tfvars` and `ai-testset/data/` are git-ignored.
