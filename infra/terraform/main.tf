# Week 1 foundations: APIs, image registry, queues, service accounts and secret slots.
# Cloud Run services and Cloud SQL come in week 4, when staging is first deployed.

locals {
  services = [
    "gmail.googleapis.com",
    "pubsub.googleapis.com",
    "run.googleapis.com",
    "sqladmin.googleapis.com",
    "secretmanager.googleapis.com",
    "cloudkms.googleapis.com",
    "artifactregistry.googleapis.com",
    "cloudscheduler.googleapis.com",
    "iamcredentials.googleapis.com",
  ]
}

resource "google_project_service" "enabled" {
  for_each           = toset(local.services)
  service            = each.value
  disable_on_destroy = false
}

resource "google_artifact_registry_repository" "images" {
  repository_id = "mailtracker"
  location      = var.region
  format        = "DOCKER"
  description   = "api, worker and web images"

  depends_on = [google_project_service.enabled]
}
