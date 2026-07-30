#!/usr/bin/env bash
set -euo pipefail

ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
IMAGE="hanami-frontend-smoke:local-$$"
CONTAINER="hanami-frontend-smoke-$$"
BACKEND="hanami-frontend-backend-smoke-$$"
NETWORK="hanami-frontend-smoke-$$"
WORK_DIR=$(mktemp -d "${TMPDIR:-/tmp}/hanami-frontend-smoke.XXXXXX")
# check-client-artifacts.py scans everything under ARTIFACT_DIR, so scratch
# response files must live in a sibling directory outside the scanned tree.
ARTIFACT_DIR="$WORK_DIR/client"
SCRATCH_DIR="$WORK_DIR/scratch"
mkdir -p "$ARTIFACT_DIR" "$SCRATCH_DIR"
BUILD_OPTIONS=()

if [[ "${1:-}" == "--no-cache" ]]; then
  BUILD_OPTIONS+=(--no-cache)
fi

cleanup() {
  docker rm -f "$CONTAINER" "$BACKEND" >/dev/null 2>&1 || true
  docker network rm "$NETWORK" >/dev/null 2>&1 || true
  docker image rm "$IMAGE" >/dev/null 2>&1 || true
  rm -rf "$WORK_DIR"
}
trap cleanup EXIT

docker build "${BUILD_OPTIONS[@]}" --tag "$IMAGE" "$ROOT/frontend"
docker network create "$NETWORK" >/dev/null
docker run --detach --name "$BACKEND" --network "$NETWORK" --network-alias backend \
  --volume "$ROOT/deploy/frontend-smoke/backend.Caddyfile:/etc/caddy/Caddyfile:ro" \
  caddy:2.11.4-alpine@sha256:5f5c8640aae01df9654968d946d8f1a56c497f1dd5c5cda4cf95ab7c14d58648 \
  caddy run --config /etc/caddy/Caddyfile --adapter caddyfile >/dev/null
docker run --detach --name "$CONTAINER" \
  --network "$NETWORK" \
  --publish 127.0.0.1::3000 \
  --env BACKEND_URL=http://backend:8088 \
  --env FRONTEND_SERVICE_SECRET=smoke-frontend-service-secret-1234 \
  --env ORIGIN=http://localhost:3000 \
  --env ALLOW_INSECURE_HTTP=true \
  --env "PRIVACY_CONTROLLER_NAME=Smoke Test Operator" \
  --env PRIVACY_CONTROLLER_CONTACT=privacy@smoke.test \
  "$IMAGE" >/dev/null

port=$(docker port "$CONTAINER" 3000/tcp | sed -n 's/.*://p')
if [[ -z "$port" ]]; then
  echo "frontend container smoke: published port is unavailable" >&2
  exit 1
fi

for _ in {1..120}; do
  if [[ "$(curl --fail --silent "http://127.0.0.1:$port/health" 2>/dev/null)" == "ok" ]]; then
    break
  fi
  if [[ "$(docker inspect --format '{{.State.Running}}' "$CONTAINER")" != "true" ]]; then
    echo "frontend container smoke: process exited before readiness" >&2
    docker logs "$CONTAINER" >&2
    exit 1
  fi
  sleep 0.25
done

health=$(curl --fail --silent --show-error "http://127.0.0.1:$port/health")
if [[ "$health" != "ok" ]]; then
  echo "frontend container smoke: health endpoint did not become ready" >&2
  exit 1
fi

safe_body="$SCRATCH_DIR/body-with-safe-envelope"
over_body_limit="$SCRATCH_DIR/body-over-limit"
safe_body_response="$SCRATCH_DIR/body-with-safe-envelope-response"
over_limit_response="$SCRATCH_DIR/body-over-limit-response"
dd if=/dev/zero of="$safe_body" bs=2883584 count=1 2>/dev/null
dd if=/dev/zero of="$over_body_limit" bs=3145729 count=1 2>/dev/null
safe_body_status=$(curl --silent --output "$safe_body_response" --write-out '%{http_code}' \
  --request POST \
  --header 'Content-Type: application/json' \
  --header 'Expect:' \
  --header 'Host: localhost:3000' \
  --header 'Origin: http://localhost:3000' \
  --data-binary "@$safe_body" \
  "http://127.0.0.1:$port/auth/token")
safe_body_result=$(<"$safe_body_response")
if [[ "$safe_body_status" != "413" ]] ||
  [[ "$safe_body_result" != *'"code":"payload_too_large"'* ]]; then
  echo "frontend container smoke: production server rejected the largest valid request envelope" \
    "(status=$safe_body_status, response=${safe_body_result:0:512})" >&2
  exit 1
fi
touch "$over_limit_response"
over_limit_status=$(curl --silent --output "$over_limit_response" --write-out '%{http_code}' \
  --request POST \
  --header 'Content-Type: application/json' \
  --header 'Expect:' \
  --header 'Host: localhost:3000' \
  --header 'Origin: http://localhost:3000' \
  --data-binary "@$over_body_limit" \
  "http://127.0.0.1:$port/auth/token" || true)
over_limit_result=$(<"$over_limit_response")
if [[ "$over_limit_status" != "413" ]] ||
  [[ "$over_limit_result" == *'"code":"payload_too_large"'* ]]; then
  echo "frontend container smoke: production server accepted a body above the 3 MiB limit" \
    "(status=$over_limit_status, response=${over_limit_result:0:512})" >&2
  exit 1
fi

privacy_response="$SCRATCH_DIR/privacy-response"
privacy_status=$(curl --silent --show-error --output "$privacy_response" --write-out '%{http_code}' \
  "http://127.0.0.1:$port/privacy")
page=$(<"$privacy_response")
if [[ "$privacy_status" != "200" ]] || [[ "$page" != *Hanami* ]]; then
  echo "frontend container smoke: privacy page did not render Hanami" \
    "(status=$privacy_status, response=${page:0:512})" >&2
  docker logs "$CONTAINER" >&2
  exit 1
fi

catalog_response="$SCRATCH_DIR/catalog-response"
catalog_status=$(curl --silent --show-error --output "$catalog_response" --write-out '%{http_code}' \
  --header 'X-Request-ID: frontend-smoke-request' \
  "http://127.0.0.1:$port/")
catalog=$(<"$catalog_response")
if [[ "$catalog_status" != "200" ]] || [[ "$catalog" != *"BFF smoke course"* ]]; then
  echo "frontend container smoke: packaged BFF request did not reach the typed backend boundary" \
    "(status=$catalog_status, response=${catalog:0:512})" >&2
  docker logs "$CONTAINER" >&2
  exit 1
fi

docker stop --time 20 "$BACKEND" >/dev/null
health=$(curl --fail --silent --show-error \
  --header 'Cookie: hanami_session=stale-session' \
  "http://127.0.0.1:$port/health")
if [[ "$health" != "ok" ]]; then
  echo "frontend container smoke: health endpoint depends on backend session resolution" >&2
  exit 1
fi

docker cp "$CONTAINER:/app/build/client/." "$ARTIFACT_DIR"
python3 "$ROOT/scripts/check-client-artifacts.py" "$ARTIFACT_DIR"

docker stop --time 20 "$CONTAINER" >/dev/null
status=$(docker inspect --format '{{.State.ExitCode}}' "$CONTAINER")
if [[ "$status" -ne 0 && "$status" -ne 143 ]]; then
  echo "frontend container smoke: unexpected shutdown status $status" >&2
  docker logs "$CONTAINER" >&2
  exit 1
fi

echo "frontend container smoke: bounded request bodies, health isolation, production render, BFF transport, and graceful termination passed"
