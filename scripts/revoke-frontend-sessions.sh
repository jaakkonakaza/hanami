#!/usr/bin/env sh
set -eu

docker compose exec -T db sh -c '
  exec psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" --command "
    WITH revoked AS (
      UPDATE frontend_sessions
      SET revoked_at_millis = floor(extract(epoch FROM clock_timestamp()) * 1000)::bigint
      WHERE revoked_at_millis IS NULL
      RETURNING 1
    )
    SELECT count(*) AS revoked_sessions FROM revoked;
  "
'

docker compose exec -T db sh -c '
  exec psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" --tuples-only --command "
    SELECT count(*) FROM frontend_sessions WHERE revoked_at_millis IS NULL;
  "
' | awk '{$1=$1};1' | grep -qx '0'
