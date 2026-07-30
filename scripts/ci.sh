#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"

frontend() (
  gate="${1:-all}"
  if [ "$gate" = "all" ] || [ "$gate" = "quality" ]; then
    "$ROOT/scripts/version.sh" check
    python3 -m unittest discover -s "$ROOT/aplus/test-course" -p 'test_hanami_frontend_api.py'
    python3 -m unittest discover -s "$ROOT/scripts" -p 'test_client_artifacts.py'
  fi
  cd "$ROOT/frontend"
  export FRONTEND_SERVICE_SECRET="${FRONTEND_SERVICE_SECRET:-ci-frontend-service-secret-12345}"
  bunx paraglide-js compile --project ./project.inlang --outdir ./src/lib/paraglide
  bun run prepare
  if [ "$gate" = "all" ] || [ "$gate" = "quality" ]; then
    generated_snapshot=$(mktemp -d)
    trap 'rm -rf "$generated_snapshot"' EXIT
    cp -R src/lib/server/generated/backend-api/. "$generated_snapshot"
    bun run openapi:generate
    diff -ru "$generated_snapshot" src/lib/server/generated/backend-api
    bun run check
    bun run lint
    bun run dead-code
  fi
  if [ "$gate" = "all" ] || [ "$gate" = "tests" ]; then
    if [ -n "${CI:-}" ]; then
      bun run test:unit
      rm -rf node_modules/.cache/vite-unit node_modules/.cache/svelte-kit-unit
      bun run test:browser
      rm -rf node_modules/.cache/vite-browser node_modules/.cache/svelte-kit-browser
      bun run test:browser:webkit
      rm -rf node_modules/.cache/vite-webkit node_modules/.cache/svelte-kit-webkit
      for shard in 1/4 2/4 3/4 4/4; do
        bun run test:storybook:light --shard "$shard"
        rm -rf node_modules/.cache/vite-storybook-light
      done
      for shard in 1/4 2/4 3/4 4/4; do
        bun run test:storybook:dark --shard "$shard"
        rm -rf node_modules/.cache/vite-storybook-dark
      done
    else
      bun run test
    fi
  fi
  if [ "$gate" = "all" ] || [ "$gate" = "builds" ]; then
    bun run build
    bun run build-storybook
    bun run bundle:check
    bun run artifact:check
  fi
)

docs() (
  cd "$ROOT/docs"
  export DOCS_URL="${DOCS_URL:-https://docs.example.test}"
  bun run lint
  bun run check
  bun run dead-code
  bun run build
  bun run artifact:check
)

backend() (
  "$ROOT/scripts/version.sh" check
  cd "$ROOT/backend"
  ./gradlew --no-daemon --build-cache check compileBenchmarkKotlin buildFatJar
  ./gradlew --no-daemon --build-cache dokkaGeneratePublicationHtml
  frontend_snapshot=$(mktemp)
  public_snapshot=$(mktemp)
  trap 'rm -f "$frontend_snapshot" "$public_snapshot"' EXIT
  cp openapi/frontend.json "$frontend_snapshot"
  cp openapi/public-v1.json "$public_snapshot"
  ./gradlew --no-daemon --no-configuration-cache generateFrontendOpenApi generatePublicOpenApi
  cmp "$frontend_snapshot" openapi/frontend.json
  cmp "$public_snapshot" openapi/public-v1.json
  if [ -n "${POSTGRES_URL:-}" ]; then
    ./gradlew --no-daemon --build-cache integrationTest
    BENCHMARK_STUDENTS=10000 \
    BENCHMARK_EXERCISES=10 \
    BENCHMARK_DOCUMENTS_PER_STUDENT=1 \
    BENCHMARK_DOCUMENT_BYTES=64 \
    BENCHMARK_MANUAL_CAPABILITIES=10000 \
    BENCHMARK_WARMUPS=0 \
    BENCHMARK_REPETITIONS=1 \
    BENCHMARK_VERIFY_PLANS="${BENCHMARK_VERIFY_PLANS:-true}" \
      ./gradlew --no-daemon --build-cache benchmarkPersistence
  else
    "$ROOT/scripts/postgres.sh" test
  fi
  "$ROOT/scripts/smoke-backend-container.sh"
)

adapter() (
  cd "$ROOT/adapter"
  ./gradlew --no-daemon --build-cache check buildFatJar
)

all() {
  "$ROOT/scripts/smoke-caddy-edge.sh"
  python3 "$ROOT/scripts/check-image-pins.py"
  python3 "$ROOT/scripts/check-runtime-boundaries.py"
  frontend
  "$ROOT/scripts/smoke-frontend-container.sh"
  docs
  backend
  adapter
  git -C "$ROOT" diff --check HEAD
}

case "${1:-all}" in
  all) all ;;
  frontend) frontend "${2:-all}" ;;
  docs) docs ;;
  backend) backend ;;
  adapter) adapter ;;
  *) echo "Usage: scripts/ci.sh [all|frontend [all|quality|tests|builds]|docs|backend|adapter]" >&2; exit 2 ;;
esac
