#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
COMPOSE_FILE="$ROOT/docker-compose.benchmark.yml"
command=${1:-}

case "$command" in
  test)
    PROJECT=hanami-backend-postgres-test
    PORT=${POSTGRES_TEST_PORT:-55434}
    POOL_SIZE=${POSTGRES_POOL_SIZE:-8}
    KEEP_DATABASE=${KEEP_POSTGRES_TEST_DB:-0}
    ;;
  benchmark)
    PROJECT=hanami-persistence-benchmark
    PORT=${BENCHMARK_POSTGRES_PORT:-55433}
    POOL_SIZE=${POSTGRES_POOL_SIZE:-10}
    KEEP_DATABASE=${KEEP_BENCHMARK_DB:-0}
    ;;
  *) echo "Usage: scripts/postgres.sh {test|benchmark}" >&2; exit 2 ;;
esac

compose() {
  BENCHMARK_POSTGRES_PORT="$PORT" docker compose -f "$COMPOSE_FILE" -p "$PROJECT" "$@"
}

cleanup() {
  if [ "$KEEP_DATABASE" = 1 ]; then
    echo "Keeping $PROJECT on port $PORT"
  else
    compose down -v --remove-orphans >/dev/null
  fi
}

trap cleanup EXIT
compose down -v --remove-orphans >/dev/null 2>&1 || true
compose up -d --wait db

export POSTGRES_URL="jdbc:postgresql://127.0.0.1:$PORT/hanami_benchmark"
export POSTGRES_USER=benchmark
export POSTGRES_PASSWORD=benchmark-only-password-change-me
export POSTGRES_POOL_SIZE="$POOL_SIZE"

cd "$ROOT/backend"
if [ "$command" = benchmark ]; then
  ./gradlew benchmarkPersistence --no-daemon
else
  ./gradlew --no-daemon --no-configuration-cache --rerun-tasks integrationTest
  BENCHMARK_STUDENTS=100 \
  BENCHMARK_EXERCISES=1 \
  BENCHMARK_DOCUMENTS_PER_STUDENT=1 \
  BENCHMARK_DOCUMENT_BYTES=64 \
  BENCHMARK_MANUAL_CAPABILITIES=0 \
  BENCHMARK_WARMUPS=0 \
  BENCHMARK_REPETITIONS=1 \
  BENCHMARK_VERIFY_PLANS=false \
    ./gradlew --no-daemon --no-configuration-cache benchmarkPersistence
fi
