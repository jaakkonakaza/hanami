#!/usr/bin/env bash
set -euo pipefail

ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
IMAGE=${CADDY_IMAGE:-caddy:2.11.4-alpine@sha256:5f5c8640aae01df9654968d946d8f1a56c497f1dd5c5cda4cf95ab7c14d58648}
EDGE_IMAGE=${CADDY_EDGE_IMAGE:-hanami-edge-smoke:local}
SUFFIX="$$"
NETWORK="hanami-edge-smoke-$SUFFIX"
BACKEND="hanami-edge-backend-$SUFFIX"
FRONTEND="hanami-edge-frontend-$SUFFIX"
ADAPTER="hanami-edge-adapter-$SUFFIX"
EDGE="hanami-edge-$SUFFIX"
ASSESS_BODY_BYTES=4096
ASSESS_RATE_LIMIT_EVENTS=20
HTTP_PORT=
HTTPS_PORT=
HTTP3_PORT=
HEADERS=$(mktemp "${TMPDIR:-/tmp}/hanami-edge-headers.XXXXXX")
BODY=$(mktemp "${TMPDIR:-/tmp}/hanami-edge-body.XXXXXX")
ARCHIVE=$(mktemp "${TMPDIR:-/tmp}/hanami-edge-archive.XXXXXX")

cleanup() {
  docker rm -f "$EDGE" "$BACKEND" "$FRONTEND" "$ADAPTER" >/dev/null 2>&1 || true
  docker network rm "$NETWORK" >/dev/null 2>&1 || true
  rm -f "$HEADERS" "$BODY" "$ARCHIVE"
}
trap cleanup EXIT

fail() {
  echo "Caddy edge smoke: $*" >&2
  exit 1
}

header_value() {
  local name=$1
  awk -v name="$name" 'tolower($1) == tolower(name ":") { sub(/^[^:]+:[[:space:]]*/, ""); sub(/\r$/, ""); value=$0 } END { print value }' "$HEADERS"
}

assert_security_headers() {
  [[ "$(header_value Strict-Transport-Security)" == "max-age=31536000; includeSubDomains" ]] \
    || fail "HSTS header is missing or invalid"
  [[ "$(header_value X-Content-Type-Options)" == nosniff ]] \
    || fail "content-type protection header is missing or invalid"
  [[ "$(header_value X-Frame-Options)" == DENY ]] \
    || fail "frame protection header is missing or invalid"
  [[ "$(header_value Referrer-Policy)" == strict-origin-when-cross-origin ]] \
    || fail "referrer policy header is missing or invalid"
}

assert_frontend() {
  local path=$1 status
  status=$(curl --insecure --silent --show-error --output "$BODY" --dump-header "$HEADERS" \
    --write-out '%{http_code}' "https://localhost:$HTTPS_PORT$path")
  [[ "$status" == 200 ]] || fail "$path returned $status from the SvelteKit fallback"
  [[ "$(cat "$BODY")" == "frontend:$path" ]] || fail "$path did not reach the SvelteKit fallback"
  assert_security_headers
}

if [[ -z "${CADDY_EDGE_IMAGE:-}" ]]; then
  docker build --quiet --tag "$EDGE_IMAGE" "$ROOT/deploy/caddy" >/dev/null
fi

docker network create "$NETWORK" >/dev/null
docker run --detach --name "$BACKEND" --network "$NETWORK" --network-alias backend \
  --volume "$ROOT/deploy/edge-smoke/backend.Caddyfile:/etc/caddy/Caddyfile:ro" \
  "$IMAGE" caddy run --config /etc/caddy/Caddyfile --adapter caddyfile >/dev/null
docker run --detach --name "$FRONTEND" --network "$NETWORK" --network-alias frontend \
  --volume "$ROOT/deploy/edge-smoke/frontend.Caddyfile:/etc/caddy/Caddyfile:ro" \
  "$IMAGE" caddy run --config /etc/caddy/Caddyfile --adapter caddyfile >/dev/null
docker run --detach --name "$ADAPTER" --network "$NETWORK" --network-alias adapter \
  --volume "$ROOT/deploy/edge-smoke/adapter.Caddyfile:/etc/caddy/Caddyfile:ro" \
  "$IMAGE" caddy run --config /etc/caddy/Caddyfile --adapter caddyfile >/dev/null
docker run --detach --name "$EDGE" --network "$NETWORK" \
  --env HANAMI_HOST=localhost \
  --env "ADAPTER_EDGE_MAX_BODY_BYTES=$ASSESS_BODY_BYTES" \
  --env "ADAPTER_EDGE_RATE_LIMIT_EVENTS=$ASSESS_RATE_LIMIT_EVENTS" \
  --publish "127.0.0.1::80" \
  --publish "127.0.0.1::443" \
  --publish "127.0.0.1::443/udp" \
  --volume "$ROOT/deploy/Caddyfile:/etc/caddy/Caddyfile:ro" \
  "$EDGE_IMAGE" caddy run --config /etc/caddy/Caddyfile --adapter caddyfile >/dev/null
HTTP_PORT=$(docker port "$EDGE" 80/tcp | sed -n 's/.*://p')
HTTPS_PORT=$(docker port "$EDGE" 443/tcp | sed -n 's/.*://p')
HTTP3_PORT=$(docker port "$EDGE" 443/udp | sed -n 's/.*://p')
[[ -n "$HTTP_PORT" && -n "$HTTPS_PORT" && -n "$HTTP3_PORT" ]] || fail "published ports are unavailable"

ready=false
for _ in {1..120}; do
  if curl --insecure --fail --silent --output /dev/null "https://localhost:$HTTPS_PORT/"; then
    ready=true
    break
  fi
  if [[ "$(docker inspect --format '{{.State.Running}}' "$EDGE")" != true ]]; then
    docker logs "$EDGE" >&2
    fail "edge process exited before TLS readiness"
  fi
  sleep 0.25
done
$ready || {
  docker logs "$EDGE" >&2
  fail "TLS readiness timed out"
}

status=$(curl --silent --show-error --output "$BODY" --dump-header "$HEADERS" \
  --write-out '%{http_code}' --header 'X-Request-ID: edge-request-123' \
  "http://localhost:$HTTP_PORT/api/v1/courses/321/settings?include=graders%20and%20tags&revision=41")
[[ "$status" == 308 ]] || fail "plain HTTP did not redirect to TLS (status $status)"
location=$(header_value Location)
[[ "$location" == "https://localhost/api/v1/courses/321/settings?include=graders%20and%20tags&revision=41" ]] \
  || fail "TLS redirect changed the path or query: $location"

status=$(curl --insecure --http2 --silent --show-error --output "$BODY" --dump-header "$HEADERS" \
  --write-out '%{http_code}' --header 'X-Request-ID: edge-request-123' \
  "https://localhost:$HTTPS_PORT/api/v1/courses/321/settings?include=graders%20and%20tags&revision=41")
[[ "$status" == 200 ]] || fail "public settings returned $status"
[[ "$(cat "$BODY")" == '{"path":"/api/v1/courses/321/settings","query":"include=graders%20and%20tags&revision=41"}' ]] \
  || fail "public path or query changed in transit"
etag=$(header_value ETag)
[[ "$etag" == '"41"' ]] || fail "ETag was not preserved: $etag"
[[ "$(header_value X-Request-ID)" == edge-request-123 ]] || fail "request ID was not preserved"
[[ "$(header_value Content-Type)" == application/json ]] || fail "settings content type was not preserved"
assert_security_headers

version=$(curl --insecure --http2 --silent --output /dev/null --write-out '%{http_version}' \
  "https://localhost:$HTTPS_PORT/api/v1/courses/321/settings")
[[ "$version" == 2 ]] || fail "TLS request did not negotiate HTTP/2 (reported $version)"

if curl --version | grep -q 'HTTP3'; then
  version=$(curl --insecure --http3-only --silent --output /dev/null --write-out '%{http_version}' \
    "https://localhost:$HTTP3_PORT/api/v1/courses/321/settings")
  [[ "$version" == 3 ]] || fail "QUIC request did not negotiate HTTP/3 (reported $version)"
else
  echo "Caddy edge smoke: HTTP/3 client proof skipped because curl does not advertise HTTP3"
fi

status=$(curl --insecure --silent --output "$BODY" --dump-header "$HEADERS" --write-out '%{http_code}' \
  --header 'X-Request-ID: edge-error-456' "https://localhost:$HTTPS_PORT/api/v1/error")
[[ "$status" == 409 ]] || fail "public error status changed (status $status)"
[[ "$(header_value X-Request-ID)" == edge-error-456 ]] || fail "error request ID was not preserved"
[[ "$(header_value Content-Type)" == application/json ]] || fail "error content type was not preserved"

curl --insecure --fail --silent --show-error --output "$BODY" --dump-header "$HEADERS" \
  "https://localhost:$HTTPS_PORT/api/v1/archive"
[[ "$(header_value Content-Type)" == application/zip ]] || fail "archive content type was not preserved"
[[ "$(header_value Content-Disposition)" == 'attachment; filename="edge-test.zip"' ]] \
  || fail "archive disposition was not preserved"
[[ "$(cat "$BODY")" == edge-archive ]] || fail "archive body changed in transit"

for path in \
  / /internal/frontend/session /api/internal/manual-grading /health /metrics \
  /api/v10 /api /api/unrelated /assessments; do
  assert_frontend "$path"
done

status=$(curl --insecure --silent --show-error --output "$BODY" --dump-header "$HEADERS" \
  --write-out '%{http_code}' "https://localhost:$HTTPS_PORT/assess?max_points=10&uid=7")
[[ "$status" == 200 ]] || fail "the assess route returned $status"
[[ "$(cat "$BODY")" == "adapter:/assess?max_points=10&uid=7" ]] \
  || fail "the assess path or query changed in transit"
assert_security_headers

head -c "$((ASSESS_BODY_BYTES + 1024))" /dev/zero >"$ARCHIVE"
status=$(curl --insecure --silent --output /dev/null --write-out '%{http_code}' \
  --form "file=@$ARCHIVE;filename=submission.zip" "https://localhost:$HTTPS_PORT/assess")
[[ "$status" == 413 ]] || fail "an oversized assess upload was not rejected (status $status)"

limited=false
for _ in $(seq 1 "$((ASSESS_RATE_LIMIT_EVENTS + 10))"); do
  status=$(curl --insecure --silent --output /dev/null --write-out '%{http_code}' \
    "https://localhost:$HTTPS_PORT/assess")
  if [[ "$status" == 429 ]]; then
    limited=true
    break
  fi
  [[ "$status" == 200 ]] || fail "the assess route returned $status during the burst"
done
$limited || fail "the assess route did not rate limit a burst"
status=$(curl --insecure --silent --output "$BODY" --write-out '%{http_code}' \
  "https://localhost:$HTTPS_PORT/api/v1/courses/321/settings")
[[ "$status" == 200 ]] || fail "the assess rate limit reached another route (status $status)"

docker stop --time 10 "$BACKEND" >/dev/null
status=$(curl --insecure --silent --output /dev/null --write-out '%{http_code}' \
  "https://localhost:$HTTPS_PORT/api/v1/courses/321/settings")
[[ "$status" == 502 ]] || fail "backend loss did not produce 502 (status $status)"
assert_frontend /backend-unavailable
docker start "$BACKEND" >/dev/null
for _ in {1..40}; do
  status=$(curl --insecure --silent --output /dev/null --write-out '%{http_code}' \
    "https://localhost:$HTTPS_PORT/api/v1/courses/321/settings")
  [[ "$status" == 200 ]] && break
  sleep 0.25
done
[[ "$status" == 200 ]] || fail "public API did not recover after backend restart"

echo "Caddy edge smoke: routing, assess limits, metadata, TLS, protocols, and upstream recovery passed"
