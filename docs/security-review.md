# Security and quality review

**Date:** 18 December 2026 · **Scope:** the whole repository at the end of week 1 · **Status:** code fixes done, two GitHub settings still to switch on

## Summary

Ai Mail Tracker holds two sensitive things: access to a user's Gmail and their sign-in session. The review found both well protected. No secrets have ever been committed, and nothing serious was exposed.

The gaps were in the safety nets around the code, not in the code itself. Nothing scanned the source for security bugs. Nothing kept dependencies up to date. Some production settings were only safe if someone remembered to set them. Most of these are now fixed. The rest is listed under [Still open](#still-open), each with the week it belongs to.

| | Count |
|---|---|
| Issues found | 11 security, 4 quality |
| Fixed in code | 8 |
| Waiting on a GitHub setting | 2 (secret scanning, branch protection) |
| Planned for a later week | 5 |
| Backend tests | 23 passing (4 new) |

## How the review was done

- Read every backend and frontend source file, plus the Dockerfiles, the nginx config, the CI workflow and the Terraform.
- Searched the full git history for leaked keys, tokens and passwords.
- Ran `npm audit` on the frontend and checked how Java dependency versions are chosen.
- Checked the recent CI runs on GitHub.
- After the fixes: ran the full backend build with `mvn verify` (unit tests and the database-backed integration tests). Built the web container and checked its response headers and which user its processes run as.

## What was already good

- **No secrets in git history.** `.env` and the labelled test emails (`ai-testset/data/labels.csv`) were never committed. The only token-like string in the history is a fake one inside a test.
- **The Gmail refresh token is well protected.** This is the key that lets the app read a user's mail in the background. It is encrypted with AES-256-GCM before it is stored. The app wipes its in-memory copy right after sign-in, and the token is never sent to the browser. A test checks that last point.
- **Sign-in is sound.** Users are matched by Google's permanent account id, not by email address. CSRF protection is on. The session cookie is HTTP-only and `SameSite=Lax`. Sessions are stored in Postgres, so any server instance can serve any user.
- **Dependencies are clean.** `npm audit` reports 0 known vulnerabilities. Every Java library version comes from Spring Boot 4.2.1; none are old versions pinned by hand.
- **Containers are hardened.** The backend containers run as a non-root user and install the latest security fixes when they are built. CI fails if Trivy finds any HIGH or CRITICAL vulnerability in an image.

## What was fixed

### 1. Automatic security scanning of the code (CodeQL)

**Problem.** CI checked the dependencies and the container images, but nothing read the code itself for security bugs such as injection, unsafe redirects or weak cryptography.

**Fix.** A new workflow, [`.github/workflows/codeql.yml`](../.github/workflows/codeql.yml), runs GitHub CodeQL on the Java and TypeScript code for every pull request, every push to `main`, and once a week. It uses the broader `security-extended` rule set. Results appear under the repository's *Security → Code scanning* tab.

### 2. Automatic dependency updates (Dependabot)

**Problem.** Updates were done by hand, so a security fix in a library could go unnoticed.

**Fix.** [`.github/dependabot.yml`](../.github/dependabot.yml) checks Maven, npm, GitHub Actions, Docker base images, docker-compose images and Terraform providers every week. Minor and patch updates are grouped into one pull request per ecosystem to keep the noise down. Major versions get their own pull request, because they can need code changes.

### 5. CI actions pinned to exact commits

**Problem.** The CI workflow used actions by tag, for example `actions/checkout@v7`. Whoever controls an action can move its tag to different code, and that code runs inside our CI.

**Fix.** Every action in [`ci.yml`](../.github/workflows/ci.yml) and `codeql.yml` is now pinned to a full commit SHA, with the readable version in a comment:

```yaml
- uses: actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1 # v7.0.1
```

Dependabot (fix 2) opens a pull request when a newer version comes out, so the pins don't go stale.

### 6. Session cookies secure by default

**Problem.** `COOKIE_SECURE` defaulted to `false`. If it were forgotten on Cloud Run, the session cookie could be sent over plain HTTP, where it can be intercepted.

**Fix.** [`application.yml`](../backend/api/src/main/resources/application.yml) now defaults to `true`. Only local development over plain HTTP sets `COOKIE_SECURE=false`, and `.env.example` explains this. A forgotten setting now fails safe.

### 7. Security headers on the web page

**Problem.** nginx served the React app without any browser security headers.

**Fix.** [`nginx.conf.template`](../frontend/nginx.conf.template) now adds these headers to every response, error pages included:

| Header | What it does |
|---|---|
| `Content-Security-Policy` | The page may load scripts, styles, images and API calls only from its own address. This blocks most injected-script attacks. `frame-ancestors 'none'` stops other sites from embedding the page. |
| `X-Frame-Options: DENY` | The same embedding protection, for older browsers. |
| `X-Content-Type-Options: nosniff` | Stops the browser treating a file as a different type than the server says. |
| `Referrer-Policy: strict-origin-when-cross-origin` | Other sites see only our domain, never the full page address. |
| `Strict-Transport-Security` | Once a browser has visited over HTTPS, it refuses plain HTTP for a year. Browsers ignore this header on plain HTTP, so it does no harm locally. |

nginx also no longer reports its version number (`server_tokens off`).

The policy can be this strict because the app loads nothing from other sites. If a later feature needs an outside service (fonts, analytics, a CDN), its address must be added to the policy.

### 8. nginx runs without root

**Problem.** The standard nginx image starts its main process as root.

**Fix.** [`frontend/Dockerfile`](../frontend/Dockerfile) now uses `nginxinc/nginx-unprivileged`, where every nginx process runs as an ordinary user. The build becomes root only for a moment, to install security fixes, then switches back.

**Checked:** in the built container, the master and worker processes all run as the `nginx` user.

### 11a. Access errors return the right status

**Problem.** If code inside a controller rejected a request for lack of permission, the catch-all error handler turned it into "500 Something went wrong". The correct answers are 403 (not allowed) or 401 (not signed in).

**Fix.** [`ApiErrorHandler.java`](../backend/api/src/main/java/app/mailtracker/api/web/ApiErrorHandler.java) now handles these two cases. Each has a test in `ApiErrorHandlerTest`. This becomes important in week 3, when users may only see their own emails and applications.

### 11b. Email already linked to a different Google account

**Problem.** Suppose a Google account is deleted and its email address later goes to a new account, which can happen with work and school accounts. The new account signing in failed with a 500 error, because the email was already in the database. Matching by email instead would be worse: it would give the new person the old person's mail data.

**Fix.** [`AccountLinkService.java`](../backend/api/src/main/java/app/mailtracker/api/auth/AccountLinkService.java) now detects this and refuses the link. [`GoogleLoginSuccessHandler.java`](../backend/api/src/main/java/app/mailtracker/api/auth/GoogleLoginSuccessHandler.java) then signs the user back out and sends them to the app with `?login_error=email_in_use`. The old account's data stays untouched. A unit test covers the sign-out and redirect. An integration test against a real Postgres database checks that no second user is created.

### Quality: test coverage is now measured

**Problem.** The plan targets 80% test coverage on domain code, but there was no way to measure it.

**Fix.** JaCoCo is added in [`backend/pom.xml`](../backend/pom.xml). Every `mvn verify` writes coverage reports for both unit and integration tests to `backend/<module>/target/site/jacoco/index.html` and `jacoco-it/index.html`. There is no minimum yet, because week 1 has little domain code. The 80% gate gets switched on in week 3.

## Still open

### Needs a GitHub setting (the repository owner does this)

| # | Issue | Steps |
|---|---|---|
| 3 | **Secret scanning is off.** Nothing would stop a pushed API key. | *Settings → Code security* → turn on **Secret scanning** and **Push protection**. Push protection rejects a push that contains a recognisable key. |
| 4 | **Anyone can push straight to `main`**, even with failing tests. | *Settings → Rules → Rulesets* → new branch ruleset for `main` → require a pull request and the status checks `backend`, `frontend`, `images` and `terraform`. Do this after CI has run once, so the checks appear in the list. |

### Planned for later weeks

| # | Issue | When | Plan |
|---|---|---|---|
| 9 | `/api/v1/webhooks/**` is open with no check. No code sits behind it yet, so nothing can be reached. | Week 2 | Verify Google's signed token on every Pub/Sub push request before trusting it. Add a test that an unsigned request is rejected. |
| 10 | Sessions last 7 days and store the user's name and email in Postgres. | Week 4 | "Delete account" must also delete that user's sessions. Decide whether 1–2 days suits users better than 7. |
| — | No backend style or lint check. | Week 3 | Add Checkstyle (named in the plan) or Spotless to `mvn verify`. It was left out now because applying a formatter would reformat every Java file in one large commit. |
| — | No frontend tests. | Week 4 | Add Vitest when the inbox screens arrive. |
| — | No quality dashboard. | Optional | SonarCloud is free for public repositories. It shows bugs, duplication and coverage on every pull request, and gives the README a badge. |

## Verification

| Check | Result |
|---|---|
| `mvn verify` (backend, all modules) | Build success. 23 tests, 0 failures. |
| New tests | `ApiErrorHandlerTest` (2), `GoogleLoginSuccessHandlerTest` email-in-use case (1), `AuthFlowIT` email-reuse case (1) |
| Coverage reports | Written for `common` and `api` (unit and integration) |
| Web container | All five headers present on responses. nginx master and workers run as `nginx`, not root. |
| CodeQL, Dependabot, pinned actions | Run on GitHub only; they take effect after the next push |
