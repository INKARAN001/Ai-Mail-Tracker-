# gmail-push:    Gmail users.watch publishes here when a mailbox changes.
# email-process: the API webhook queues one job per new message; the worker consumes it.
# Failed jobs go to email-process-dead-letter after 5 tries (plan: "Retries").

resource "google_pubsub_topic" "gmail_push" {
  name       = "gmail-push"
  depends_on = [google_project_service.enabled]
}

resource "google_pubsub_topic" "email_process" {
  name       = "email-process"
  depends_on = [google_project_service.enabled]
}

resource "google_pubsub_topic" "email_process_dead_letter" {
  name       = "email-process-dead-letter"
  depends_on = [google_project_service.enabled]
}

# Gmail can only publish to the topic if its own service account is allowed to.
# Without this, users.watch fails with a permission error.
resource "google_pubsub_topic_iam_member" "gmail_can_publish" {
  topic  = google_pubsub_topic.gmail_push.name
  role   = "roles/pubsub.publisher"
  member = "serviceAccount:gmail-api-push@system.gserviceaccount.com"
}

resource "google_pubsub_subscription" "email_process_worker" {
  name                 = "email-process-worker"
  topic                = google_pubsub_topic.email_process.id
  ack_deadline_seconds = 60

  retry_policy {
    minimum_backoff = "10s"
    maximum_backoff = "600s"
  }

  dead_letter_policy {
    dead_letter_topic     = google_pubsub_topic.email_process_dead_letter.id
    max_delivery_attempts = 5
  }
}

resource "google_pubsub_subscription" "dead_letter_hold" {
  name                       = "email-process-dead-letter-hold"
  topic                      = google_pubsub_topic.email_process_dead_letter.id
  message_retention_duration = "604800s"
}

# Pub/Sub's service agent must be able to move messages to the dead-letter topic
# and acknowledge them on the source subscription.
data "google_project" "this" {}

locals {
  pubsub_agent = "serviceAccount:service-${data.google_project.this.number}@gcp-sa-pubsub.iam.gserviceaccount.com"
}

resource "google_pubsub_topic_iam_member" "dead_letter_publisher" {
  topic  = google_pubsub_topic.email_process_dead_letter.name
  role   = "roles/pubsub.publisher"
  member = local.pubsub_agent
}

resource "google_pubsub_subscription_iam_member" "dead_letter_subscriber" {
  subscription = google_pubsub_subscription.email_process_worker.name
  role         = "roles/pubsub.subscriber"
  member       = local.pubsub_agent
}
