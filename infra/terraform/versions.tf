terraform {
  required_version = ">= 1.9"

  required_providers {
    google = {
      source  = "hashicorp/google"
      version = "~> 8.12"
    }
  }

  # State lives in a GCS bucket per environment. Create the bucket once by hand, then:
  #   terraform init -backend-config="bucket=<project-id>-tfstate" -backend-config="prefix=staging"
  backend "gcs" {}
}

provider "google" {
  project = var.project_id
  region  = var.region
}
