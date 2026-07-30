#!/usr/bin/env bash
set -euo pipefail

COURSE=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
ROOT=$(cd "$COURSE/../.." && pwd)
ENV_FILE="${HANAMI_DEV_ENV_FILE:-$ROOT/.env.dev}"
PROJECT=hanami-dev
STATE_DIR="$COURSE/_build/dev"
RUNTIME="$STATE_DIR/hanami-test-course.json"
REGISTRATIONS="$STATE_DIR/hanami-test-course-registrations.json"
DOCUMENTS="$STATE_DIR/hanami-test-course-documents.json"
EMAIL_PLAN="$STATE_DIR/hanami-test-course-email-plan.json"
EMAILS="$STATE_DIR/hanami-test-course-emails.json"
ASSESSMENT_PLAN="$STATE_DIR/hanami-test-course-assessment-plan.json"
ASSESSMENTS="$STATE_DIR/hanami-test-course-assessments.json"
CONTAINER_RUNTIME=/tmp/hanami-test-course.json
CONTAINER_REGISTRATIONS=/tmp/hanami-test-course-registrations.json
PERSISTED_RUNTIME=/data/hanami-test-course.json
COURSE_FINGERPRINT="$COURSE/.generation-sha256"
ASSET_FINGERPRINT="$COURSE/.assets-sha256"
PREPARED_FINGERPRINT="$COURSE/_build/.prepared-sha256"
FIXTURE_STATE="$COURSE/_build/.fixture-state"

compose() {
  docker compose \
    -f "$ROOT/docker-compose.yml" \
    -f "$ROOT/docker-compose.dev.yml" \
    --env-file "$ENV_FILE" \
    -p "$PROJECT" \
    "$@"
}

env_value() {
  local value
  value=$(grep "^$1=" "$ENV_FILE" | cut -d= -f2-)
  if [ -z "$value" ]; then
    echo "$1 is not set in $ENV_FILE" >&2
    exit 1
  fi
  printf '%s' "$value"
}

optional_env_value() {
  grep "^$1=" "$ENV_FILE" | cut -d= -f2- || true
}

loopback_service_url() {
  printf 'http://127.0.0.1:%s' "$(env_value "$1")"
}

course_static_host() {
  local grader_public_url
  if [ -n "${COURSE_STATIC_HOST:-}" ]; then
    printf '%s' "$COURSE_STATIC_HOST"
    return
  fi
  grader_public_url=$(optional_env_value GRADER_PUBLIC_URL)
  grader_public_url=${grader_public_url:-http://localhost:8080}
  printf '%s/static/default' "${grader_public_url%/}"
}

fixture_token() {
  local token username
  username=$1
  token=$("$COURSE/token.sh" get "$username" | tail -n 1)
  if [[ ! "$token" =~ ^[a-f0-9]{40}$ ]]; then
    echo "A+ returned an invalid fixture token for $username" >&2
    exit 1
  fi
  printf '%s' "$token"
}

load_fixture_tokens() {
  HANAMI_FIXTURE_TEACHER_TOKEN=$(fixture_token teacher)
  HANAMI_FIXTURE_STAFF_TOKEN=$(fixture_token jaakko)
  HANAMI_FIXTURE_STUDENT_TOKEN=$(fixture_token student001)
  export HANAMI_FIXTURE_TEACHER_TOKEN HANAMI_FIXTURE_STAFF_TOKEN HANAMI_FIXTURE_STUDENT_TOKEN
}

load_browser_fixture_tokens() {
  HANAMI_FIXTURE_TEACHER_TOKEN=$(fixture_token teacher)
  HANAMI_FIXTURE_STUDENT_TOKEN=$(fixture_token student001)
  export HANAMI_FIXTURE_TEACHER_TOKEN
  export HANAMI_FIXTURE_STUDENT_TOKEN
}

generate_course() {
  python3 "$COURSE/generate_course.py" --root "$COURSE"
}

build_course_assets() {
  local static_host
  static_host=$(course_static_host)
  rm -f "$PREPARED_FINGERPRINT"
  (
    cd "$COURSE"
    COURSE_STATIC_HOST="$static_host" ./docker-compile.sh
  )
  docker build \
    --label "me.hanami.test-course.assets=$(cat "$ASSET_FINGERPRINT")" \
    -t hanami-scala-cli-grader:1.14.0 \
    "$COURSE/grader-scala"
  course_asset_state >"$PREPARED_FINGERPRINT.tmp"
  mv "$PREPARED_FINGERPRINT.tmp" "$PREPARED_FINGERPRINT"
}

verify_scala_templates() {
  docker run --rm --entrypoint bash \
    -v "$COURSE/templates:/templates:ro" \
    hanami-scala-cli-grader:1.14.0 \
    -lc 'set -euo pipefail; for project in /templates/04-scala-core/* /templates/05-scala-concurrency/* /templates/06-integration/mixed-incident-console; do scala-cli compile "$project" --scala 3.3.8 --server=false --workspace "/tmp/scala-$(basename "$project")"; done'
}

course_asset_state() {
  printf 'static=%s\n' "$(course_static_host)"
  python3 - "$ASSET_FINGERPRINT" "$COURSE/_build" <<'PY'
import hashlib
import sys
from pathlib import Path

fingerprint = Path(sys.argv[1]).read_text(encoding="utf-8").strip()
root = Path(sys.argv[2])
required = (
    root / "html/index.html",
    root / "yaml/index.yaml",
)
if not all(path.is_file() for path in required):
    raise SystemExit(1)
digest = hashlib.sha256()
runtime_paths = {
    Path("html/_static/hanami_course_config.json"),
}
runtime_directories = (
    Path("html/_static/modules"),
)
for directory in (root / "html", root / "yaml"):
    for path in sorted(candidate for candidate in directory.rglob("*") if candidate.is_file()):
        relative = path.relative_to(root)
        if relative in runtime_paths or any(relative.is_relative_to(item) for item in runtime_directories):
            continue
        digest.update(relative.as_posix().encode())
        digest.update(b"\0")
        digest.update(path.read_bytes())
        digest.update(b"\0")
print(f"asset={fingerprint}")
print(f"compiled={digest.hexdigest()}")
PY
  docker image inspect --format 'scala={{.Id}} label={{index .Config.Labels "me.hanami.test-course.assets"}}' \
    hanami-scala-cli-grader:1.14.0
}

course_assets_are_current() {
  local current
  [ -r "$PREPARED_FINGERPRINT" ] || return 1
  current=$(course_asset_state 2>/dev/null) || return 1
  [ "$(cat "$PREPARED_FINGERPRINT")" = "$current" ]
}

frontend_fixture_fingerprint() {
  python3 - "$ROOT/frontend" <<'PY'
import hashlib
import sys
from pathlib import Path

root = Path(sys.argv[1])
inputs = (
    root / "bun.lock",
    root / "hanami.css",
    root / "messages",
    root / "package.json",
    root / "scripts" / "materialize-test-course-sarif.ts",
    root / "scripts" / "render-test-course-assessments.ts",
    root / "scripts" / "render-test-course-emails.ts",
    root / "src",
    root / "svelte.config.js",
    root / "vite.config.ts",
)
digest = hashlib.sha256()
for entry in inputs:
    paths = sorted(path for path in entry.rglob("*") if path.is_file()) if entry.is_dir() else [entry]
    for path in paths:
        if not path.is_file():
            raise SystemExit(f"Missing frontend fixture input: {path}")
        relative = path.relative_to(root)
        digest.update(relative.as_posix().encode())
        digest.update(b"\0")
        digest.update(path.read_bytes())
        digest.update(b"\0")
print(digest.hexdigest())
PY
}

prepare_course() {
  generate_course
  mkdir -p "$STATE_DIR" "$ROOT/reports"
}

http_ready() {
  python3 - "$@" <<'PY'
import sys
import urllib.request

for url in sys.argv[1:]:
    try:
        with urllib.request.urlopen(url, timeout=2) as response:
            if response.status >= 400:
                raise SystemExit(1)
    except Exception:
        raise SystemExit(1)
PY
}

delete_url() {
  python3 - "$1" <<'PY'
import sys
import urllib.request

with urllib.request.urlopen(urllib.request.Request(sys.argv[1], method="DELETE"), timeout=10):
    pass
PY
}

materialize_sarif() {
  compose cp "$RUNTIME" frontend:/tmp/hanami-test-course.json
  compose exec -T frontend bun scripts/materialize-test-course-sarif.ts \
    --runtime /tmp/hanami-test-course.json \
    --fixture /test-course/fixtures/feedback-examples.sarif \
    --course-root /test-course \
    --output /tmp/hanami-test-course-documents.json
  compose cp frontend:/tmp/hanami-test-course-documents.json "$DOCUMENTS"
}

render_emails() {
  local frontend_origin
  frontend_origin=$(env_value FRONTEND_ORIGIN)
  compose cp "$RUNTIME" frontend:/tmp/hanami-test-course.json
  compose cp "$DOCUMENTS" frontend:/tmp/hanami-test-course-documents.json
  compose cp "$EMAIL_PLAN" frontend:/tmp/hanami-test-course-email-plan.json
  compose exec -T frontend bun scripts/render-test-course-emails.ts \
    --runtime /tmp/hanami-test-course.json \
    --documents /tmp/hanami-test-course-documents.json \
    --plan /tmp/hanami-test-course-email-plan.json \
    --course-root /test-course \
    --origin "$frontend_origin" \
    --output /tmp/hanami-test-course-emails.json
  compose cp frontend:/tmp/hanami-test-course-emails.json "$EMAILS"
}

render_assessments() {
  compose cp "$ASSESSMENT_PLAN" frontend:/tmp/hanami-test-course-assessment-plan.json
  compose exec -T frontend bun scripts/render-test-course-assessments.ts \
    --plan /tmp/hanami-test-course-assessment-plan.json \
    --output /tmp/hanami-test-course-assessments.json
  compose cp frontend:/tmp/hanami-test-course-assessments.json "$ASSESSMENTS"
}

wait_for_services() {
  local adapter_url aplus_url backend_url docs_url frontend_url grader_url mailpit_url
  adapter_url=$(loopback_service_url ADAPTER_PORT)
  aplus_url=$(loopback_service_url APLUS_PORT)
  backend_url=$(loopback_service_url BACKEND_PORT)
  docs_url=$(loopback_service_url DOCS_PORT)
  frontend_url=$(loopback_service_url FRONTEND_PORT)
  grader_url=$(loopback_service_url GRADER_PORT)
  mailpit_url=$(loopback_service_url MAILPIT_UI_PORT)
  for _ in $(seq 1 120); do
    if http_ready \
      "$aplus_url/" \
      "$grader_url/static/default/index.html" \
      "$adapter_url/health/ready" \
      "$backend_url/health/ready" \
      "$mailpit_url/api/v1/info" \
      "$frontend_url/" \
      "$docs_url/"; then
      return
    fi
    sleep 2
  done
  compose ps
  echo "Development services did not become ready" >&2
  exit 1
}

wait_for_stack() {
  local grader_url
  grader_url=$(loopback_service_url GRADER_PORT)
  wait_for_services
  for _ in $(seq 1 120); do
    if http_ready "$grader_url/static/default/_static/hanami_course_config.json"; then
      return
    fi
    sleep 2
  done
  compose ps
  echo "Development stack did not become ready" >&2
  exit 1
}

reload_course() {
  compose exec -T --user aplus plus sh -lc \
    'cd /srv/aplus && python3 manage.py reload_course_configuration test-course/master -u http://grader:8080/default/aplus-json'
}

install_runtime_manifest() {
  local target
  for target in "$CONTAINER_RUNTIME" "$PERSISTED_RUNTIME"; do
    compose cp "$RUNTIME" "plus:$target"
    compose exec -T plus chown aplus "$target"
  done
}

cleanup_smoke_submissions() {
  local ids=()
  while IFS= read -r id; do
    ids+=("$id")
  done < <(python3 - "$RUNTIME" <<'PY'
import json
import sys

runtime = json.load(open(sys.argv[1], encoding="utf-8"))
for submission_id in runtime.get("smokeSubmissions", []):
    print(int(submission_id))
PY
)
  if [ "${#ids[@]}" -eq 0 ]; then
    return
  fi
  compose exec -T --user aplus plus sh -lc \
    "cd /srv/aplus && python3 /srv/hanami-test-course/seed_test_course.py --delete-smoke ${ids[*]}"
  python3 - "$RUNTIME" <<'PY'
import json
import sys

path = sys.argv[1]
runtime = json.load(open(path, encoding="utf-8"))
runtime.pop("smokeSubmissions", None)
with open(path, "w", encoding="utf-8") as output:
    json.dump(runtime, output, indent=2, sort_keys=True)
    output.write("\n")
PY
  install_runtime_manifest
}

restore_runtime_manifest() {
  if [ ! -r "$RUNTIME" ]; then
    compose cp "plus:$PERSISTED_RUNTIME" "$RUNTIME" || return 1
  fi
  compose cp "$RUNTIME" "plus:$CONTAINER_RUNTIME" || return 1
  compose exec -T plus chown aplus "$CONTAINER_RUNTIME" || return 1
}

clear_fixture_state() {
  local token student_token errors
  errors="${TMPDIR:-/tmp}/hanami-test-course-token-errors.log"
  if ! token=$("$COURSE/token.sh" get jaakko 2>"$errors" | tail -n 1); then
    if grep -q 'DoesNotExist' "$errors"; then
      rm -f "$errors"
      echo "Skipping fixture state clear: no jaakko user yet (fresh stack)"
      return
    fi
    cat "$errors" >&2
    rm -f "$errors"
    echo "Could not resolve the jaakko token for fixture clearing" >&2
    exit 1
  fi
  rm -f "$errors"
  if ! printf '%s' "$token" | grep -Eq '^[a-f0-9]{40}$'; then
    echo "A+ returned an invalid fixture token" >&2
    exit 1
  fi
  student_token=$(fixture_token student001)
  HANAMI_FIXTURE_TOKEN="$token" \
    HANAMI_FIXTURE_STUDENT_TOKEN="$student_token" \
    FRONTEND_SERVICE_SECRET="$(env_value FRONTEND_SERVICE_SECRET)" \
    MANUAL_GRADING_REGISTRATION_SECRET="$(env_value MANUAL_GRADING_REGISTRATION_SECRET)" \
    python3 "$COURSE/materialize_templates.py" \
      --backend "$(loopback_service_url BACKEND_PORT)" \
      --aplus "$(loopback_service_url APLUS_PORT)" \
      --clear
}

seed() {
  local assessment_render_pid email_render_pid
  local assessment_render_status=0 email_render_status=0
  mkdir -p "$STATE_DIR"
  clear_fixture_state
  delete_url "$(loopback_service_url MAILPIT_UI_PORT)/api/v1/messages"
  reload_course
  compose exec -T plus rm -f "$CONTAINER_RUNTIME"
  compose exec -T plus rm -f "$CONTAINER_REGISTRATIONS"
  compose exec -T --user aplus plus sh -lc \
    'cd /srv/aplus && python3 /srv/hanami-test-course/seed_test_course.py'
  compose cp "plus:$CONTAINER_RUNTIME" "$RUNTIME"
  compose cp "plus:$CONTAINER_REGISTRATIONS" "$REGISTRATIONS"
  chmod 600 "$RUNTIME" "$REGISTRATIONS"
  load_fixture_tokens
  python3 "$COURSE/materialize_templates.py" \
    --runtime "$RUNTIME" \
    --root "$COURSE" \
    --catalog-only \
    --backend "$(loopback_service_url BACKEND_PORT)" \
    --aplus "$(loopback_service_url APLUS_PORT)"
  if ! FRONTEND_SERVICE_SECRET="$(env_value FRONTEND_SERVICE_SECRET)" \
    MANUAL_GRADING_REGISTRATION_SECRET="$(env_value MANUAL_GRADING_REGISTRATION_SECRET)" \
    python3 "$COURSE/configure_test_course.py" \
      "$RUNTIME" \
      "$REGISTRATIONS" \
      --backend "$(loopback_service_url BACKEND_PORT)"; then
    rm -f "$REGISTRATIONS"
    compose exec -T plus rm -f "$CONTAINER_REGISTRATIONS"
    return 1
  fi
  rm -f "$REGISTRATIONS"
  compose exec -T plus rm -f "$CONTAINER_REGISTRATIONS"
  install_runtime_manifest
  materialize_sarif
  FRONTEND_SERVICE_SECRET="$(env_value FRONTEND_SERVICE_SECRET)" \
    python3 "$COURSE/materialize_templates.py" \
      --runtime "$RUNTIME" --root "$COURSE" --documents "$DOCUMENTS" \
      --email-plan "$EMAIL_PLAN" \
      --assessment-plan "$ASSESSMENT_PLAN" \
      --backend "$(loopback_service_url BACKEND_PORT)" \
      --aplus "$(loopback_service_url APLUS_PORT)"
  render_assessments &
  assessment_render_pid=$!
  render_emails &
  email_render_pid=$!
  wait "$assessment_render_pid" || assessment_render_status=$?
  wait "$email_render_pid" || email_render_status=$?
  if [ "$assessment_render_status" -ne 0 ]; then
    return "$assessment_render_status"
  fi
  if [ "$email_render_status" -ne 0 ]; then
    return "$email_render_status"
  fi
  FRONTEND_SERVICE_SECRET="$(env_value FRONTEND_SERVICE_SECRET)" \
    python3 "$COURSE/materialize_templates.py" \
      --runtime "$RUNTIME" --root "$COURSE" --documents "$DOCUMENTS" \
      --send-assessments "$ASSESSMENTS" \
      --backend "$(loopback_service_url BACKEND_PORT)" \
      --aplus "$(loopback_service_url APLUS_PORT)"
  FRONTEND_SERVICE_SECRET="$(env_value FRONTEND_SERVICE_SECRET)" \
    python3 "$COURSE/materialize_templates.py" \
      --runtime "$RUNTIME" --root "$COURSE" --documents "$DOCUMENTS" \
      --send-emails "$EMAILS" \
      --backend "$(loopback_service_url BACKEND_PORT)" \
      --aplus "$(loopback_service_url APLUS_PORT)"
}

verify() {
  local cleanup_status=0
  local status=0
  load_fixture_tokens
  python3 "$COURSE/generate_course.py" --root "$COURSE" --verify-only
  verify_scala_templates
  compose exec -T --user aplus plus sh -lc \
    'cd /srv/aplus && python3 /srv/hanami-test-course/seed_test_course.py --verify'
  compose cp "plus:$CONTAINER_RUNTIME" "$RUNTIME"
  python3 "$COURSE/submit_test_course.py" \
    smoke \
    "$RUNTIME" \
    --aplus "$(loopback_service_url APLUS_PORT)" \
    --backend "$(loopback_service_url BACKEND_PORT)" \
    --manual-grading-secret "$(env_value MANUAL_GRADING_REGISTRATION_SECRET)" || status=$?
  if [ "$status" -eq 0 ]; then
    install_runtime_manifest
    FRONTEND_SERVICE_SECRET="$(env_value FRONTEND_SERVICE_SECRET)" \
      MANUAL_GRADING_REGISTRATION_SECRET="$(env_value MANUAL_GRADING_REGISTRATION_SECRET)" \
      python3 "$COURSE/verify_public_state.py" \
        "$RUNTIME" \
        --root "$COURSE" \
        --aplus "$(loopback_service_url APLUS_PORT)" \
        --hanami "$(loopback_service_url BACKEND_PORT)" \
        --mailpit "$(loopback_service_url MAILPIT_UI_PORT)" \
        --secret "$(env_value MANUAL_GRADING_REGISTRATION_SECRET)" || status=$?
    if [ "$status" -eq 0 ]; then
      http_ready "$(loopback_service_url DOCS_PORT)/" || status=$?
    fi
  fi
  cleanup_smoke_submissions || cleanup_status=$?
  if [ "$cleanup_status" -ne 0 ]; then
    return "$cleanup_status"
  fi
  return "$status"
}

current_fixture_state() {
  local course_fingerprint created_at frontend_fingerprint volume
  course_fingerprint=$(cat "$COURSE_FINGERPRINT") || return 1
  frontend_fingerprint=$(frontend_fixture_fingerprint) || return 1
  printf 'course=%s\n' "$course_fingerprint"
  printf 'frontend=%s\n' "$frontend_fingerprint"
  for volume in aplus-data mailpit-data pgdata; do
    created_at=$(docker volume inspect --format '{{.CreatedAt}}' "${PROJECT}_${volume}") || return 1
    printf '%s=%s\n' "$volume" "$created_at"
  done
}

reuse_fixture_state() {
  local current_state
  [ -r "$FIXTURE_STATE" ] || return 1
  [ -r "$EMAIL_PLAN" ] || return 1
  current_state=$(current_fixture_state) || return 1
  [ "$(cat "$FIXTURE_STATE")" = "$current_state" ] || return 1
  restore_runtime_manifest || return 1
  compose exec -T --user aplus plus sh -lc \
    'cd /srv/aplus && python3 /srv/hanami-test-course/seed_test_course.py --verify' || return 1
}

record_fixture_state() {
  local current_state
  current_state=$(current_fixture_state)
  printf '%s\n' "$current_state" >"$FIXTURE_STATE"
}

verify_live() {
  local completion_status=0
  local cleanup_status=0
  local live_submission
  # student001 through student009 own the seeded example assessments, and a sent assessment
  # refuses further writes, so the disposable live flow grades a student whose seeded state is
  # empty and returns to the canonical queue counts after cleanup.
  export TEST_COURSE_LIVE_USER=student010
  wait_for_stack
  load_fixture_tokens
  compose cp "plus:$CONTAINER_RUNTIME" "$RUNTIME"
  python3 "$COURSE/submit_test_course.py" \
    live \
    "$RUNTIME" \
    --aplus "$(loopback_service_url APLUS_PORT)" \
    --backend "$(loopback_service_url BACKEND_PORT)" \
    --manual-grading-secret "$(env_value MANUAL_GRADING_REGISTRATION_SECRET)"
  live_submission=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["liveCapstoneSubmission"])' "$RUNTIME")
  FRONTEND_SERVICE_SECRET="$(env_value FRONTEND_SERVICE_SECRET)" \
    python3 "$COURSE/complete_live_capstone.py" \
      "$RUNTIME" \
      --backend "$(loopback_service_url BACKEND_PORT)" \
      --aplus "$(loopback_service_url APLUS_PORT)" || completion_status=$?
  python3 "$COURSE/cleanup_live_capstone.py" \
    "$RUNTIME" \
    --backend "$(loopback_service_url BACKEND_PORT)" \
    --secret "$(env_value MANUAL_GRADING_REGISTRATION_SECRET)" || cleanup_status=$?
  compose exec -T --user aplus plus sh -lc \
    "cd /srv/aplus && python3 /srv/hanami-test-course/seed_test_course.py --delete-live $live_submission" || cleanup_status=$?
  if [ "$cleanup_status" -ne 0 ]; then
    return "$cleanup_status"
  fi
  if [ "$completion_status" -ne 0 ]; then
    return "$completion_status"
  fi
  verify
}

benchmark() {
  if ! http_ready "$(env_value FRONTEND_ORIGIN)/"; then
    echo "Development stack is not running; start it with scripts/dev.sh up" >&2
    return 1
  fi
  wait_for_stack
  load_browser_fixture_tokens
  mkdir -p "$ROOT/reports"
  compose --profile tools build browser-tests
  compose --profile tools run --rm --no-deps \
    --user "$(id -u):$(id -g)" \
    -e HANAMI_FIXTURE_TEACHER_TOKEN \
    -e HANAMI_FIXTURE_STUDENT_TOKEN \
    browser-tests
}

require_compose_watch() {
  local major minor version
  version=$(docker compose version --short)
  version=${version#v}
  IFS=. read -r major minor _ <<< "$version"
  if [[ ! "$major" =~ ^[0-9]+$ || ! "$minor" =~ ^[0-9]+$ ]] \
    || (( major < 2 || (major == 2 && minor < 32) )); then
    echo "Docker Compose 2.32 or newer is required; found $version" >&2
    exit 1
  fi
}

require_python() {
  local version
  if ! command -v python3 >/dev/null 2>&1; then
    echo "Python 3.10 or newer is required; python3 was not found" >&2
    exit 1
  fi
  if ! python3 -c 'import sys; raise SystemExit(sys.version_info < (3, 10))'; then
    version=$(python3 -c 'import platform; print(platform.python_version())')
    echo "Python 3.10 or newer is required; found $version" >&2
    exit 1
  fi
}

up() {
  local asset_build_pid=""
  local asset_build_status=0 compose_status=0
  local detached=false
  local settings_fingerprint
  if [ "${1:-}" = "--detach" ]; then
    detached=true
  elif [ -n "${1:-}" ]; then
    echo "Usage: scripts/dev.sh up [--detach]" >&2
    exit 2
  fi
  require_compose_watch
  prepare_course
  if course_assets_are_current; then
    echo "Course assets and grader images are current"
  else
    build_course_assets &
    asset_build_pid=$!
  fi
  settings_fingerprint=$(python3 - "$COURSE/aplus-local-settings.py" <<'PY'
import hashlib
import sys

print(hashlib.sha256(open(sys.argv[1], "rb").read()).hexdigest())
PY
)
  export HANAMI_APLUS_SETTINGS_FINGERPRINT="$settings_fingerprint"
  compose up -d --build || compose_status=$?
  if [ -n "$asset_build_pid" ]; then
    wait "$asset_build_pid" || asset_build_status=$?
  fi
  if [ "$compose_status" -ne 0 ]; then
    return "$compose_status"
  fi
  if [ "$asset_build_status" -ne 0 ]; then
    return "$asset_build_status"
  fi
  wait_for_services
  if reuse_fixture_state; then
    echo "Reusing the current Test Course data"
  else
    echo "Fixture inputs or live state changed; rebuilding the Test Course data"
    rm -f "$FIXTURE_STATE"
    seed
    record_fixture_state
  fi
  wait_for_stack
  echo "Hanami: $(env_value FRONTEND_ORIGIN)"
  echo "Documentation: $(env_value DOCS_URL)"
  echo "A+: $(env_value APLUS_URL)"
  echo "Mailpit: $(loopback_service_url MAILPIT_UI_PORT)"
  if ! $detached; then
    compose watch --no-up
  fi
}

down() {
  compose down
}

reset() {
  local args=("$@")
  compose down -v --remove-orphans
  # The grader stages its bind mounts on the host because Docker cannot mount from one container
  # into another. These are the directories its runner module creates under HOST_TMP.
  rm -rf -- /tmp/aplus/_courses /tmp/aplus/_personalized /tmp/aplus/_submissions
  rm -rf "$STATE_DIR"
  rm -f "$FIXTURE_STATE"
  up "${args[@]}"
}

command=${1:-up}
shift || true
case "$command" in
  up|reset|seed|verify|verify-live) require_python ;;
esac
case "$command" in
  up) up "$@" ;;
  reset) reset "$@" ;;
  seed) wait_for_services; rm -f "$FIXTURE_STATE"; seed; record_fixture_state ;;
  verify) wait_for_stack; verify ;;
  verify-live) verify_live ;;
  benchmark) benchmark ;;
  down) down ;;
  logs) compose logs --follow --tail=100 ;;
  ps) compose ps ;;
  token) exec "$COURSE/token.sh" "$@" ;;
  *)
    echo "Usage: scripts/dev.sh {up [--detach]|down|reset [--detach]|seed|verify|verify-live|benchmark|logs|ps|token COMMAND}" >&2
    exit 2
    ;;
esac
