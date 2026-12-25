#!/usr/bin/env bash
# Builds the three images, pushes them to Artifact Registry and points Cloud Run at them.
# Run by .github/workflows/deploy.yml, or by hand from the repository root after
# "gcloud auth login":
#   PROJECT_ID=ai-mail-tracker REGION=asia-south1 infra/deploy.sh
set -euo pipefail

: "${PROJECT_ID:?set PROJECT_ID}"
REGION="${REGION:-asia-south1}"
TAG="${TAG:-$(git rev-parse --short=12 HEAD)}"
REPO="${REGION}-docker.pkg.dev/${PROJECT_ID}/mailtracker"

gcloud auth configure-docker "${REGION}-docker.pkg.dev" --quiet

docker build -t "${REPO}/api:${TAG}" --build-arg MODULE=api backend
docker build -t "${REPO}/worker:${TAG}" --build-arg MODULE=worker backend
docker build -t "${REPO}/web:${TAG}" frontend
for image in api worker web; do
  docker push "${REPO}/${image}:${TAG}"
done

# The API first: it applies database changes when it starts, before the worker needs them.
gcloud run services update mailtracker-api --project "${PROJECT_ID}" --region "${REGION}" \
  --image "${REPO}/api:${TAG}" --quiet
gcloud run jobs update mailtracker-sync --project "${PROJECT_ID}" --region "${REGION}" \
  --image "${REPO}/worker:${TAG}" --quiet
gcloud run services update mailtracker-web --project "${PROJECT_ID}" --region "${REGION}" \
  --image "${REPO}/web:${TAG}" --quiet

echo "Deployed ${TAG}: $(gcloud run services describe mailtracker-web --project "${PROJECT_ID}" \
  --region "${REGION}" --format 'value(status.url)')"
