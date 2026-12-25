variable "project_id" {
  description = "Google Cloud project for this environment (staging and prod are separate projects)."
  type        = string
}

variable "environment" {
  description = "staging or prod."
  type        = string
  validation {
    condition     = contains(["staging", "prod"], var.environment)
    error_message = "environment must be staging or prod."
  }
}

variable "region" {
  description = "Region for Cloud Run, Pub/Sub and Artifact Registry. asia-south1 (Mumbai) is closest to Sri Lanka."
  type        = string
  default     = "asia-south1"
}

variable "db_jdbc_url" {
  description = "JDBC URL of the Postgres database, e.g. jdbc:postgresql://<neon-host>/neondb?sslmode=require. The password goes in the db-password secret, not here."
  type        = string
}

variable "db_user" {
  description = "Database user name."
  type        = string
}

variable "github_repository" {
  description = "owner/name of the GitHub repository whose main branch may deploy."
  type        = string
}

variable "demo_enabled" {
  description = "Show \"Try the demo\" on the sign-in page: a sample inbox for visitors without a Google account."
  type        = bool
  default     = true
}

variable "ai_enabled" {
  description = "Sort emails with Claude. Needs a real key in the anthropic-api-key secret."
  type        = bool
  default     = true
}

variable "sync_schedule" {
  description = "How often the worker job checks Gmail (cron, UTC). Every 15 minutes keeps it in the free tier."
  type        = string
  default     = "*/15 * * * *"
}

variable "vapid_public_key" {
  description = "Public half of the browser-push key pair (npx web-push generate-vapid-keys). Empty: notifications are off. The private half goes in the vapid-private-key secret."
  type        = string
  default     = ""
}
