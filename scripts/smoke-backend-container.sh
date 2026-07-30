#!/usr/bin/env bash
set -euo pipefail

ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
IMAGE="hanami-backend-smoke:local-$$"
CONTAINER="hanami-backend-smoke-$$"
BUILD_OPTIONS=()

if [[ "${1:-}" == "--no-cache" ]]; then
  BUILD_OPTIONS+=(--no-cache)
fi

cleanup() {
  docker rm -f "$CONTAINER" >/dev/null 2>&1 || true
  docker image rm "$IMAGE" >/dev/null 2>&1 || true
}
trap cleanup EXIT

docker build "${BUILD_OPTIONS[@]}" --tag "$IMAGE" "$ROOT/backend"
docker run --detach --name "$CONTAINER" \
  --env ALLOW_IN_MEMORY_DATABASE=true \
  --env ALLOW_PUBLISHED_DEV_SECRETS=true \
  --env FRONTEND_SESSION_ENCRYPTION_KEY=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA= \
  --env FRONTEND_SERVICE_SECRET=smoke-frontend-service-secret-1234 \
  "$IMAGE" >/dev/null

for _ in {1..120}; do
  if docker exec "$CONTAINER" java -cp /app/app.jar fi.aalto.cs.hanami.app.HealthProbe >/dev/null 2>&1; then
    break
  fi
  if [[ "$(docker inspect --format '{{.State.Running}}' "$CONTAINER")" != "true" ]]; then
    echo "backend container smoke: process exited before readiness" >&2
    docker logs "$CONTAINER" >&2
    exit 1
  fi
  sleep 0.25
done

if ! docker exec "$CONTAINER" java -cp /app/app.jar fi.aalto.cs.hanami.app.HealthProbe >/dev/null; then
  echo "backend container smoke: readiness timed out" >&2
  docker logs "$CONTAINER" >&2
  exit 1
fi

docker stop --time 20 "$CONTAINER" >/dev/null
status=$(docker inspect --format '{{.State.ExitCode}}' "$CONTAINER")
if [[ "$status" -ne 0 && "$status" -ne 143 ]]; then
  echo "backend container smoke: unexpected shutdown status $status" >&2
  docker logs "$CONTAINER" >&2
  exit 1
fi

echo "backend container smoke: readiness and graceful termination passed"
