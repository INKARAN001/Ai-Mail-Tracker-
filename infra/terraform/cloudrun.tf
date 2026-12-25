# The live site: web (nginx + React) in front of the API, plus the worker as a job that Cloud
# Scheduler starts on a timer. Everything scales to zero when nobody is using it.
#
# Terraform creates the services with Google's sample image; the Deploy workflow
# (.github/workflows/deploy.yml) then swaps in the real images. Terraform ignores the image
# afterwards, so a later apply never rolls a deploy back.

locals {
  sample_image     = "us-docker.pkg.dev/cloudrun/container/hello"
  sample_job_image = "us-docker.pkg.dev/cloudrun/container/job"

  # Read by both the API and the worker.
  backend_env = {
    MAILTRACKER_DB_URL  = var.db_jdbc_url
    MAILTRACKER_DB_USER = var.db_user
    # Neon's free plan allows about 100 connections; keep each instance small.
    SPRING_DATASOURCE_HIKARI_MAXIMUMPOOLSIZE = "4"
  }
  backend_secrets = {
    MAILTRACKER_DB_PASSWORD = "db-password"
    GOOGLE_CLIENT_ID        = "google-client-id"
    GOOGLE_CLIENT_SECRET    = "google-client-secret"
    TOKEN_ENCRYPTION_KEY    = "token-encryption-key"
  }
}

resource "google_service_account" "web" {
  account_id   = "mailtracker-web"
  display_name = "Ai Mail Tracker web (Cloud Run), no permissions"
}

resource "google_cloud_run_v2_service" "api" {
  name                = "mailtracker-api"
  location            = var.region
  deletion_protection = false
  ingress             = "INGRESS_TRAFFIC_ALL"

  template {
    service_account = google_service_account.api.email
    scaling {
      min_instance_count = 0
      max_instance_count = 2
    }
    containers {
      image = local.sample_image
      resources {
        limits            = { cpu = "1", memory = "1Gi" }
        cpu_idle          = true
        startup_cpu_boost = true
      }
      dynamic "env" {
        for_each = merge(local.backend_env, {
          DEMO_ENABLED     = tostring(var.demo_enabled)
          VAPID_PUBLIC_KEY = var.vapid_public_key
        })
        content {
          name  = env.key
          value = env.value
        }
      }
      dynamic "env" {
        for_each = local.backend_secrets
        content {
          name = env.key
          value_source {
            secret_key_ref {
              secret  = google_secret_manager_secret.app[env.value].secret_id
              version = "latest"
            }
          }
        }
      }
    }
  }

  lifecycle {
    ignore_changes = [template[0].containers[0].image, client, client_version]
  }
  depends_on = [google_project_service.enabled, google_secret_manager_secret_iam_member.access]
}

resource "google_cloud_run_v2_service" "web" {
  name                = "mailtracker-web"
  location            = var.region
  deletion_protection = false
  ingress             = "INGRESS_TRAFFIC_ALL"

  template {
    service_account = google_service_account.web.email
    scaling {
      min_instance_count = 0
      max_instance_count = 2
    }
    containers {
      image = local.sample_image
      resources {
        limits   = { cpu = "1", memory = "256Mi" }
        cpu_idle = true
      }
      # nginx sends /api/ here, so the browser only ever talks to the web address.
      env {
        name  = "API_UPSTREAM"
        value = google_cloud_run_v2_service.api.uri
      }
    }
  }

  lifecycle {
    ignore_changes = [template[0].containers[0].image, client, client_version]
  }
}

# Both are public web pages; the API checks sign-in itself.
resource "google_cloud_run_v2_service_iam_member" "public" {
  for_each = {
    api = google_cloud_run_v2_service.api.name
    web = google_cloud_run_v2_service.web.name
  }
  name     = each.value
  location = var.region
  role     = "roles/run.invoker"
  member   = "allUsers"
}

# One pass over every Gmail account (sync, sort, board, demo cleanup), then exit.
resource "google_cloud_run_v2_job" "sync" {
  name                = "mailtracker-sync"
  location            = var.region
  deletion_protection = false

  template {
    task_count = 1
    template {
      service_account = google_service_account.worker.email
      max_retries     = 0 # the next scheduled run picks up anything left over
      timeout         = "900s"
      containers {
        image = local.sample_job_image
        resources {
          limits = { cpu = "1", memory = "1Gi" }
        }
        dynamic "env" {
          for_each = merge(local.backend_env, {
            SYNC_RUN_ONCE                    = "true"
            APP_URL                          = google_cloud_run_v2_service.web.uri
            SPRING_MAIN_WEB_APPLICATION_TYPE = "none"
            AI_ENABLED                       = tostring(var.ai_enabled)
            VAPID_PUBLIC_KEY                 = var.vapid_public_key
          })
          content {
            name  = env.key
            value = env.value
          }
        }
        dynamic "env" {
          for_each = merge(local.backend_secrets, {
            ANTHROPIC_API_KEY = "anthropic-api-key"
            VAPID_PRIVATE_KEY = "vapid-private-key"
          })
          content {
            name = env.key
            value_source {
              secret_key_ref {
                secret  = google_secret_manager_secret.app[env.value].secret_id
                version = "latest"
              }
            }
          }
        }
      }
    }
  }

  lifecycle {
    ignore_changes = [template[0].template[0].containers[0].image, client, client_version]
  }
  depends_on = [google_project_service.enabled, google_secret_manager_secret_iam_member.access]
}

resource "google_service_account" "scheduler" {
  account_id   = "mailtracker-scheduler"
  display_name = "Starts the sync job on a timer"
}

resource "google_cloud_run_v2_job_iam_member" "scheduler_starts_sync" {
  name     = google_cloud_run_v2_job.sync.name
  location = var.region
  role     = "roles/run.invoker"
  member   = google_service_account.scheduler.member
}

resource "google_cloud_scheduler_job" "sync" {
  name      = "mailtracker-sync"
  region    = var.region
  schedule  = var.sync_schedule
  time_zone = "Etc/UTC"

  http_target {
    http_method = "POST"
    uri         = "https://run.googleapis.com/v2/${google_cloud_run_v2_job.sync.id}:run"
    oauth_token {
      service_account_email = google_service_account.scheduler.email
      scope                 = "https://www.googleapis.com/auth/cloud-platform"
    }
  }

  depends_on = [google_cloud_run_v2_job_iam_member.scheduler_starts_sync]
}
