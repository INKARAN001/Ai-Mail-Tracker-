output "image_repository" {
  description = "Push images here, e.g. <value>/api:<git-sha>."
  value       = "${var.region}-docker.pkg.dev/${var.project_id}/${google_artifact_registry_repository.images.repository_id}"
}

output "gmail_push_topic" {
  description = "Pass this to Gmail users.watch as topicName."
  value       = google_pubsub_topic.gmail_push.id
}

output "api_service_account" {
  value = google_service_account.api.email
}

output "worker_service_account" {
  value = google_service_account.worker.email
}

output "web_url" {
  description = "The live site. Add <value>/api/v1/auth/google/callback to the OAuth client's redirect URIs."
  value       = google_cloud_run_v2_service.web.uri
}

output "github_workload_identity_provider" {
  description = "GitHub variable GCP_WORKLOAD_IDENTITY_PROVIDER."
  value       = google_iam_workload_identity_pool_provider.github.name
}

output "deployer_service_account" {
  description = "GitHub variable GCP_DEPLOY_SERVICE_ACCOUNT."
  value       = google_service_account.deployer.email
}
