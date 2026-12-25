# Putting Ai Mail Tracker online

> **No payment card?** [deploy-render.md](deploy-render.md) puts the app online for free on
> Render and Neon. This page needs billing turned on in Google Cloud.

The live site runs on Google Cloud Run, with a free Neon Postgres database. When nobody is
using it, nothing runs. That should keep it within the free allowances, apart from a few
cents for image storage and secret reads. Set a budget alert anyway (step 1).

What gets created:

| Piece | What it is |
|---|---|
| `mailtracker-web` | The public address. nginx serves the React app and passes `/api/` to the API. |
| `mailtracker-api` | The Spring Boot API. It applies database changes when it starts. |
| `mailtracker-sync` | The worker, as a job: one pass over every Gmail account (sync, sort, board, demo cleanup), then it stops. |
| Cloud Scheduler | Starts `mailtracker-sync` every 15 minutes. |
| Secret Manager | Passwords and keys. Their values are added by hand, so they never enter Terraform's state. |

You need: Docker Desktop, the [gcloud CLI](https://cloud.google.com/sdk/docs/install) and
[Terraform](https://developer.hashicorp.com/terraform/install) 1.9 or later. Run the commands
from Git Bash.

## 1. Turn on billing, with a budget alert

Cloud Run needs a billing account, even inside the free tier.

1. In the Google Cloud console, open **Billing** and link a billing account to the
   `ai-mail-tracker` project.
2. Under **Billing → Budgets & alerts**, create a budget of US$5 for the project, with email
   alerts at 50% and 100%.

## 2. Create the database on Neon

1. Sign up at [neon.tech](https://neon.tech) (the free plan is enough).
2. Create a project called `ai-mail-tracker`. Pick the region closest to Mumbai.
3. Open **Connection details**. Turn off **Connection pooling** so the host has no `-pooler`
   in it, then note the host, database name, user and password.

## 3. Sign in to Google Cloud from your laptop

```bash
gcloud auth login
gcloud auth application-default login   # Terraform uses this one
gcloud config set project ai-mail-tracker
```

## 4. Create the cloud setup with Terraform

```bash
cd infra/terraform

# Once: a bucket for Terraform's state.
gcloud storage buckets create gs://ai-mail-tracker-tfstate --location=asia-south1 --uniform-bucket-level-access
terraform init -backend-config="bucket=ai-mail-tracker-tfstate" -backend-config="prefix=staging"

cp staging.tfvars.example staging.tfvars   # git-ignored; fill in the Neon URL and user
```

Cloud Run won't start a service whose secrets are empty, so create the secrets first:

```bash
terraform apply -var-file=staging.tfvars -target=google_secret_manager_secret.app
```

Then add a value to each secret. Use the same Google client as on your laptop. Make a new
encryption key for the live site.
For browser notifications, make a key pair once with `npx web-push generate-vapid-keys`. Put the
private key in the secret below and the public key in `staging.tfvars` as `vapid_public_key`.

```bash
add() { printf %s "$2" | gcloud secrets versions add "$1" --data-file=-; }
add google-client-id     "<from .env>"
add google-client-secret "<from .env>"
add token-encryption-key "$(openssl rand -base64 32)"
add db-password          "<Neon password>"
add anthropic-api-key    "<Claude Console key>"   # none yet? use "none" and set ai_enabled = false
add vapid-private-key    "<privateKey from npx web-push generate-vapid-keys>"   # no push? use "none"
```

Now create everything else:

```bash
terraform apply -var-file=staging.tfvars
```

Note the three values it prints at the end: `web_url`, `github_workload_identity_provider` and
`deployer_service_account`.

## 5. Let Google sign-in return to the live site

In the Google Cloud console, open **APIs & Services → Credentials** and edit the OAuth client.
Under **Authorized redirect URIs**, add `<web_url>/api/v1/auth/google/callback`.

The OAuth app is in Testing mode, so only the test users you listed can sign in with Google.
Everyone else uses **Try the demo**, which needs no Google account.

## 6. Deploy the app

Terraform started the services with Google's sample page. Deploying swaps in the real app.

**From GitHub (once Actions works on your account):**

1. In the repository, open **Settings → Environments** and create an environment called
   `staging`.
2. Under **Settings → Secrets and variables → Actions → Variables**, add:
   `GCP_PROJECT_ID` = `ai-mail-tracker`, `GCP_REGION` = `asia-south1`, and the two values from
   step 4: `GCP_WORKLOAD_IDENTITY_PROVIDER` and `GCP_DEPLOY_SERVICE_ACCOUNT`.
3. Open **Actions → Deploy → Run workflow**. Only the `main` branch can deploy.

**From your laptop** (Docker Desktop running, from the repository root):

```bash
PROJECT_ID=ai-mail-tracker REGION=asia-south1 bash infra/deploy.sh
```

## 7. Check it works

1. Open `web_url` and click **Try the demo**. You should see the board with sample cards.
2. Sign in with Google as one of your test users, then run the sync once instead of waiting
   15 minutes:

   ```bash
   gcloud run jobs execute mailtracker-sync --region asia-south1 --wait
   ```

3. Logs are under **Cloud Run → mailtracker-sync → Logs** (and the same for the API).

## Updating later

Push to `main`, wait for CI to pass, then run the Deploy workflow again (or `infra/deploy.sh`).
Database changes are applied when the new API starts. Terraform only needs running again when
a `.tf` file changes.
