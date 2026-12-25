# Putting Ai Mail Tracker online for free (Render + Neon)

This setup costs nothing and needs no payment card. It runs the app, including **Try the
demo**, on Render's free plan, with Neon's free Postgres database.
([docs/deploy.md](deploy.md) describes the Google Cloud Run setup, which needs billing.)

| Piece | Where | What it is |
|---|---|---|
| `ai-mail-tracker` | Render, free web service | One Docker image that is both the API and the web app ([infra/render/Dockerfile](../infra/render/Dockerfile)), set up by [render.yaml](../render.yaml) |
| Database | Neon, free plan | Postgres. The API applies database changes when it starts. |

**What the free plan means**

- **It sleeps.** After 15 minutes without visitors the service stops. The next visitor waits
  about 3 minutes while it starts again (Render shows a loading page). Step 5 keeps it awake.
- **No Gmail sync.** The worker that reads Gmail isn't hosted, because Render charges for
  background jobs. The demo doesn't need it. To sync your own Gmail on the live site, run the
  worker from your laptop (step 6).
- **The database sleeps too.** Neon's free plan has 100 compute-hours a month, less than a
  month non-stop, so the app lets it sleep when nobody is using it: idle connections close
  after a minute, and expired sessions are cleared once a day. Health checks use
  `/actuator/health/liveness`, which doesn't touch the database.
- Render may restart free services at any time. That's fine for a portfolio demo.

## 1. Create the database on Neon

1. Sign up at [neon.tech](https://neon.tech) with your GitHub account. The free plan needs no card.
2. Create a project called `ai-mail-tracker`, in the region closest to Singapore.
3. Open **Connect** (Connection details). Turn **Connection pooling** off, so the host has no
   `-pooler` in it, and choose the **Java** tab. Keep this page open for step 2.

## 2. Create the service on Render

1. Sign up at [render.com](https://render.com) with your GitHub account, and allow Render to
   read the `Ai-Mail-Tracker-` repository.
2. Choose **New → Blueprint**, pick the repository, and keep the branch `main`. Render reads
   `render.yaml` and asks for the values it can't fill in itself:

   | Name | Value |
   |---|---|
   | `MAILTRACKER_DB_URL` | From Neon's Java tab, starting `jdbc:postgresql://`, **without** the user and password parts. For example `jdbc:postgresql://ep-cool-name-123456.ap-southeast-1.aws.neon.tech/neondb?sslmode=require` |
   | `MAILTRACKER_DB_USER` | Neon's user, for example `neondb_owner` |
   | `MAILTRACKER_DB_PASSWORD` | Neon's password |
   | `GOOGLE_CLIENT_ID` | From your `.env` |
   | `GOOGLE_CLIENT_SECRET` | From your `.env` |

   Render makes `TOKEN_ENCRYPTION_KEY` itself. Never change it later: it encrypts the Gmail
   connections stored in the database.
3. Click **Apply**. The first build takes about 5 minutes and the first start about 3.
   The address is shown at the top of the service page, such as
   `https://ai-mail-tracker.onrender.com` (Render adds letters if the name is taken).

After this, every merge to `main` deploys automatically.

## 3. Check the demo

Open the address and click **Try the demo**. You should see the board with six sample cards.
If the page shows an error instead, open **Logs** on the service page.

## 4. Let Google sign-in return to the live site

In the Google Cloud console, open **APIs & Services → Credentials** and edit the OAuth
client. Under **Authorized redirect URIs**, add:

```
https://<your address>/api/v1/auth/google/callback
```

The OAuth app is in Testing mode, so only the test users you listed can sign in with Google.
Everyone else uses **Try the demo**.

## 5. Optional: keep it awake

So that recruiters don't wait 3 minutes, have a free uptime checker visit the app every
5 minutes. One service running all month uses at most 744 of Render's 750 free hours.

1. Sign up at [uptimerobot.com](https://uptimerobot.com) (free plan, no card).
2. Add an **HTTP(s)** monitor for `https://<your address>/actuator/health/liveness`, every
   5 minutes.

Use the `/liveness` address exactly: the plain `/actuator/health` checks the database, which
would keep Neon awake all month and use up its free hours.

## 6. Optional: sync your own Gmail from your laptop

The worker reads Gmail, sorts emails with the AI and fills the board. To run one pass
against the live database, copy `TOKEN_ENCRYPTION_KEY` from the service's **Environment**
page on Render, then in Git Bash, from the repository root:

```bash
set -a; . ./.env; set +a      # Google client and ANTHROPIC_API_KEY from your .env
export MAILTRACKER_DB_URL='<the Neon JDBC URL>' MAILTRACKER_DB_USER='<user>' MAILTRACKER_DB_PASSWORD='<password>'
export TOKEN_ENCRYPTION_KEY='<from Render>' SYNC_RUN_ONCE=true
cd backend && mvn -pl worker -am spring-boot:run
```

It syncs every Gmail account that signed in on the live site, then stops.
