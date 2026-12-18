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
