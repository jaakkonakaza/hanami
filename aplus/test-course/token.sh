#!/usr/bin/env bash
set -euo pipefail

COURSE=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
ROOT=$(cd "$COURSE/../.." && pwd)
ENV_FILE="${HANAMI_DEV_ENV_FILE:-$ROOT/.env.dev}"
PROJECT=hanami-dev
CLEAR_CACHE=false

compose() {
  docker compose \
    -f "$ROOT/docker-compose.yml" \
    -f "$ROOT/docker-compose.dev.yml" \
    --env-file "$ENV_FILE" \
    -p "$PROJECT" \
    "$@"
}

aplus_request() {
  APLUS_REQUEST_TOKEN=$1 APLUS_REQUEST_URL=$2 python3 - <<'PY'
import os
import sys
import urllib.request

request = urllib.request.Request(
    os.environ["APLUS_REQUEST_URL"],
    headers={"Accept": "application/json", "Authorization": f"Token {os.environ['APLUS_REQUEST_TOKEN']}"},
)
try:
    with urllib.request.urlopen(request, timeout=30) as response:
        sys.stdout.buffer.write(response.read())
except Exception:
    raise SystemExit(1)
PY
}

frontend_secret() {
  local secret
  secret=$(grep '^FRONTEND_SERVICE_SECRET=' "$ENV_FILE" | cut -d= -f2-)
  test -n "$secret"
  printf '%s' "$secret"
}

create_hanami_session() {
  local token=$1
  HANAMI_REQUEST_TOKEN=$token \
    HANAMI_REQUEST_SECRET="$(frontend_secret)" \
    HANAMI_REQUEST_URL="$(hanami_origin)/internal/frontend/sessions" \
    python3 - <<'PY'
import json
import os
import urllib.request

request = urllib.request.Request(
    os.environ["HANAMI_REQUEST_URL"],
    data=json.dumps({"token": os.environ["HANAMI_REQUEST_TOKEN"]}).encode(),
    method="POST",
    headers={
        "Accept": "application/json",
        "Content-Type": "application/json",
        "X-Hanami-Frontend-Secret": os.environ["HANAMI_REQUEST_SECRET"],
    },
)
with urllib.request.urlopen(request, timeout=30) as response:
    print(json.load(response)["sessionId"])
PY
}

hanami_status() {
  local session=$1
  local path=$2
  HANAMI_REQUEST_SESSION=$session \
    HANAMI_REQUEST_SECRET="$(frontend_secret)" \
    HANAMI_REQUEST_URL="$(hanami_origin)$path" \
    python3 - <<'PY'
import os
import urllib.error
import urllib.request

request = urllib.request.Request(
    os.environ["HANAMI_REQUEST_URL"],
    headers={
        "Authorization": f"Bearer {os.environ['HANAMI_REQUEST_SESSION']}",
        "X-Hanami-Frontend-Secret": os.environ["HANAMI_REQUEST_SECRET"],
    },
)
try:
    with urllib.request.urlopen(request, timeout=30) as response:
        print(response.status)
except urllib.error.HTTPError as error:
    print(error.code)
PY
}

hanami_origin() {
  local port
  port=$(grep '^BACKEND_PORT=' "$ENV_FILE" | cut -d= -f2-)
  test -n "$port"
  printf 'http://127.0.0.1:%s' "$port"
}

aplus_origin() {
  local port
  port=$(grep '^APLUS_PORT=' "$ENV_FILE" | cut -d= -f2-)
  test -n "$port"
  printf 'http://127.0.0.1:%s' "$port"
}

hanami_me_status() {
  hanami_status "$1" "/internal/frontend/session"
}

hanami_queue_status() {
  hanami_status "$1" "/internal/frontend/courses/$COURSE_ID/grading/$EXERCISE_ID/queue"
}

resolve_self_test_ids() {
  local runtime="$COURSE/_build/dev/hanami-test-course.json"
  local ids
  if ! ids=$(python3 -c '
import json, sys
runtime = json.load(open(sys.argv[1]))
print(runtime["courseId"], runtime["exercises"]["py-data-pipeline"])
' "$runtime" 2>/dev/null); then
    echo "Runtime manifest $runtime is missing or unreadable; run scripts/dev.sh seed first" >&2
    exit 1
  fi
  read -r COURSE_ID EXERCISE_ID <<< "$ids"
  if [[ ! "$COURSE_ID" =~ ^[0-9]+$ || ! "$EXERCISE_ID" =~ ^[0-9]+$ ]]; then
    echo "Runtime manifest $runtime contains invalid self-test IDs" >&2
    exit 1
  fi
}

require_staff_username() {
  local runtime="$COURSE/_build/dev/hanami-test-course.json"
  local people="$COURSE/fixtures/people.json"
  if ! python3 -c '
import json, sys
runtime = json.load(open(sys.argv[1]))
people = json.load(open(sys.argv[2]))
allowed = set(runtime["graders"]) | {people["teacher"]["username"]}
sys.exit(0 if sys.argv[3] in allowed else 1)
' "$runtime" "$people" "$argument"; then
    echo "self-test needs a configured grader or teacher username" \
      "(see: $0 users); refusing to rotate tokens for $argument" >&2
    exit 1
  fi
}

if [ "${1:-}" = "--clear-hanami-cache" ]; then
  CLEAR_CACHE=true
  shift
fi

restart_backend_if_requested() {
  if $CLEAR_CACHE; then
    compose restart backend
  fi
}
trap restart_backend_if_requested EXIT

command=${1:-users}
argument=${2:-}
if [ -n "$argument" ] && ! printf '%s' "$argument" | grep -Eq '^[A-Za-z0-9_.@+-]+$'; then
  echo "Invalid user or token value" >&2
  exit 2
fi

django() {
  local code=$1
  compose exec -T --user aplus -e TOKEN_ARGUMENT="$argument" plus sh -lc \
    "cd /srv/aplus && python3 manage.py shell -c '$code'"
}

case "$command" in
  users)
    django 'from django.contrib.auth import get_user_model; from course.models import CourseInstance; i=CourseInstance.objects.get(course__code="test-course",url="master"); roles={**{p.user.username:"student" for p in i.students},**{p.user.username:"assistant" for p in i.assistants},**{p.user.username:"teacher" for p in i.teachers}}; print("\n".join(f"{name}\t{role}" for name,role in sorted(roles.items())))'
    ;;
  get)
    test -n "$argument"
    django 'import os; from django.contrib.auth import get_user_model; from rest_framework.authtoken.models import Token; u=get_user_model().objects.get(username=os.environ["TOKEN_ARGUMENT"]); print(Token.objects.get_or_create(user=u)[0].key)'
    ;;
  rotate)
    test -n "$argument"
    django 'import os; from django.contrib.auth import get_user_model; from rest_framework.authtoken.models import Token; u=get_user_model().objects.get(username=os.environ["TOKEN_ARGUMENT"]); Token.objects.filter(user=u).delete(); print(Token.objects.create(user=u).key)'
    ;;
  revoke)
    test -n "$argument"
    django 'import os; from django.contrib.auth import get_user_model; from rest_framework.authtoken.models import Token; u=get_user_model().objects.get(username=os.environ["TOKEN_ARGUMENT"]); deleted=Token.objects.filter(user=u).delete()[0]; print(f"revoked={deleted}")'
    ;;
  verify)
    test -n "$argument"
    token=$argument
    if ! printf '%s' "$argument" | grep -Eq '^[a-f0-9]{40}$'; then
      token=$(django 'import os; from django.contrib.auth import get_user_model; from rest_framework.authtoken.models import Token; u=get_user_model().objects.get(username=os.environ["TOKEN_ARGUMENT"]); print(Token.objects.get(user=u).key)' | tail -1)
    fi
    aplus_request "$token" "$(aplus_origin)/api/v2/users/me/" | python3 -m json.tool
    ;;
  self-test)
    test -n "$argument"
    resolve_self_test_ids
    require_staff_username
    old=$(django 'import os; from django.contrib.auth import get_user_model; from rest_framework.authtoken.models import Token; u=get_user_model().objects.get(username=os.environ["TOKEN_ARGUMENT"]); print(Token.objects.get_or_create(user=u)[0].key)' | tail -1)
    aplus_request "$old" "$(aplus_origin)/api/v2/users/me/" >/dev/null
    old_session=$(create_hanami_session "$old")
    status=$(hanami_me_status "$old_session")
    if [ "$status" != "200" ]; then
      echo "Hanami rejected the original token ($status)" >&2
      exit 1
    fi
    new=$(django 'import os; from django.contrib.auth import get_user_model; from rest_framework.authtoken.models import Token; u=get_user_model().objects.get(username=os.environ["TOKEN_ARGUMENT"]); Token.objects.filter(user=u).delete(); print(Token.objects.create(user=u).key)' | tail -1)
    test "$old" != "$new"
    aplus_request "$new" "$(aplus_origin)/api/v2/users/me/" >/dev/null
    if aplus_request "$old" "$(aplus_origin)/api/v2/users/me/" >/dev/null; then
      echo "Rotated token still works" >&2
      exit 1
    fi
    status=$(hanami_queue_status "$old_session")
    if [ "$status" != "401" ]; then
      echo "Hanami did not reject the rotated-away token upstream ($status)" >&2
      exit 1
    fi
    status=$(hanami_me_status "$old_session")
    if [ "$status" != "401" ]; then
      echo "Hanami still accepts the rotated-away token ($status)" >&2
      exit 1
    fi
    new_session=$(create_hanami_session "$new")
    status=$(hanami_me_status "$new_session")
    if [ "$status" != "200" ]; then
      echo "Hanami rejected the rotated token ($status)" >&2
      exit 1
    fi
    django 'import os; from django.contrib.auth import get_user_model; from rest_framework.authtoken.models import Token; u=get_user_model().objects.get(username=os.environ["TOKEN_ARGUMENT"]); Token.objects.filter(user=u).delete()' >/dev/null
    if aplus_request "$new" "$(aplus_origin)/api/v2/users/me/" >/dev/null; then
      echo "Revoked token still works" >&2
      exit 1
    fi
    status=$(hanami_queue_status "$new_session")
    if [ "$status" != "401" ]; then
      echo "Hanami did not reject the revoked token upstream ($status)" >&2
      exit 1
    fi
    status=$(hanami_me_status "$new_session")
    if [ "$status" != "401" ]; then
      echo "Hanami still accepts the revoked token after upstream rejection ($status)" >&2
      exit 1
    fi
    fresh=$(django 'import os; from django.contrib.auth import get_user_model; from rest_framework.authtoken.models import Token; u=get_user_model().objects.get(username=os.environ["TOKEN_ARGUMENT"]); print(Token.objects.get_or_create(user=u)[0].key)' | tail -1)
    echo "Token creation, rotation, revocation, upstream rejection, and Hanami cache eviction passed for $argument"
    echo "Fresh token for $argument: $fresh"
    ;;
  *)
    echo "Usage: $0 [--clear-hanami-cache] {users|get USER|rotate USER|revoke USER|verify USER_OR_TOKEN|self-test USER}" >&2
    exit 2
    ;;
esac
