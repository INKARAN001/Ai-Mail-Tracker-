# One service account per service, each with only what it needs.

resource "google_service_account" "api" {
  account_id   = "mailtracker-api"
  display_name = "Ai Mail Tracker API (Cloud Run)"
}

resource "google_service_account" "worker" {
  account_id   = "mailtracker-worker"
  display_name = "Ai Mail Tracker worker (Cloud Run)"
}

# The API queues jobs; the worker reads them.
resource "google_pubsub_topic_iam_member" "api_publishes_jobs" {
  topic  = google_pubsub_topic.email_process.name
  role   = "roles/pubsub.publisher"
  member = google_service_account.api.member
}

resource "google_pubsub_subscription_iam_member" "worker_reads_jobs" {
  subscription = google_pubsub_subscription.email_process_worker.name
  role         = "roles/pubsub.subscriber"
  member       = google_service_account.worker.member
}
