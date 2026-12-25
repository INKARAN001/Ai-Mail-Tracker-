# Secret slots only. Values are added outside Terraform so they never enter state:
#   echo -n "<value>" | gcloud secrets versions add google-client-secret --data-file=-

locals {
  secrets = {
    # The worker refreshes Gmail access tokens, so it needs the OAuth client too.
    "google-client-id"     = [google_service_account.api.member, google_service_account.worker.member]
    "google-client-secret" = [google_service_account.api.member, google_service_account.worker.member]
    # Replaced by a Cloud KMS key in week 7; until then the AES key lives here.
    "token-encryption-key" = [google_service_account.api.member, google_service_account.worker.member]
    # Neon database password.
    "db-password" = [google_service_account.api.member, google_service_account.worker.member]
    # Signs browser push notifications (worker only). The public half is a plain setting.
    "vapid-private-key" = [google_service_account.worker.member]
    # Claude API key for AI sorting (worker only).
    "anthropic-api-key" = [google_service_account.worker.member]
  }

  secret_access = merge([
    for name, members in local.secrets : {
      for m in members : "${name}|${m}" => { secret = name, member = m }
    }
  ]...)
}

resource "google_secret_manager_secret" "app" {
  for_each  = local.secrets
  secret_id = each.key

  replication {
    auto {}
  }

  depends_on = [google_project_service.enabled]
}

resource "google_secret_manager_secret_iam_member" "access" {
  for_each  = local.secret_access
  secret_id = google_secret_manager_secret.app[each.value.secret].id
  role      = "roles/secretmanager.secretAccessor"
  member    = each.value.member
}
