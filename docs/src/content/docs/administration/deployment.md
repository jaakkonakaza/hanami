---
title: Deployment
description: Running the Hanami stack with Docker Compose.
---

The production Compose file starts Postgres, the Ktor backend, the SvelteKit
frontend, and this documentation site. Every published application and
database port binds to host loopback by default. Postgres is also isolated on
an internal Compose network that only the backend joins. The optional Caddy
profile publishes the application over HTTPS.

You need Docker Engine with the Compose plugin and a checkout of the Hanami
repository. The first build downloads the application dependencies and may
take several minutes.

:::note[Local development]
This page covers production deployment. Developers should use
[`scripts/dev.sh up`](/development/getting-started/) for the local Test Course
and live reload.
:::

## Quick start

```sh
cp .env.example .env
# Set POSTGRES_PASSWORD, FRONTEND_SESSION_ENCRYPTION_KEY,
# FRONTEND_SERVICE_SECRET, PRIVACY_CONTROLLER_NAME, and
# PRIVACY_CONTROLLER_CONTACT in .env.
docker compose up --build
```

Open http://localhost:3000 and sign in with an A+ API token (or via
[LTI](/administration/sign-in-lti/) once configured).

Check the containers and follow application logs if the page does not load:

```sh
docker compose ps
docker compose logs --tail=100 frontend backend db
```

`POSTGRES_PASSWORD` has no default, and `docker compose up` refuses to start
while it is empty. The backend requires a password of at least 16 UTF-8 bytes
and rejects common passwords.

Compose starts the frontend after `/health/ready` confirms that the backend can
query its database. `/health/live` reports process liveness. `/metrics` exposes
Prometheus metrics for Ktor, the JVM, and the Postgres connection pool. Keep
the backend port private or restrict access to `/metrics` at the reverse proxy.

The frontend port is also loopback-only by default. To reach Hanami directly
from another device, or from a reverse proxy on another host, set
`FRONTEND_BIND=0.0.0.0`. Restrict that port to the intended clients with the
host firewall. A proxy on the same host can keep the safer loopback default.

## Pointing at your A+ instance

A deployment talks to exactly **one** A+ instance, set with `APLUS_BASE_URL`
in `.env` (default: the production Aalto A+, `https://plus.cs.aalto.fi/api/v2/`).
Teachers configure courses from Hanami. See
[Course configuration](/administration/course-configuration/).

Set `APLUS_URL` as well when links opened by a user's browser need a different
origin from the backend API. This is common in local development, where the
backend uses `http://plus:8000/api/v2/` but the browser uses
`http://localhost:8000`. SvelteKit validates this runtime value at startup and
uses it for LTI form-post protection. To change it, restart the frontend
process. The image needs no rebuild.

## Production HTTPS with Caddy

The optional `edge` profile runs Caddy as the supported production reverse
proxy. Caddy obtains and renews the TLS certificate, redirects HTTP to HTTPS,
serves HTTP/2 and HTTP/3, compresses responses, and forwards streamed frontend
responses without buffering them.

Point the hostname's public A/AAAA record at the server and allow inbound TCP
80, TCP 443, and UDP 443. Then configure `.env`:

```ini
HANAMI_HOST=hanami.example.com
FRONTEND_ORIGIN=https://hanami.example.com
PROTOCOL_HEADER=x-forwarded-proto
HOST_HEADER=x-forwarded-host
ADDRESS_HEADER=x-forwarded-for
XFF_DEPTH=1
```

Start the stack with the edge profile:

```sh
docker compose --profile edge up -d --build
```

The frontend's direct port is bound to host loopback, so public traffic cannot
bypass Caddy. The `caddy-data` and `caddy-config` volumes persist certificates
and Caddy state across container replacement. `docker compose ps` reports
Caddy's health from its local HTTPS listener. The ordinary `docker compose up`
command starts the production services without bundled Caddy.

Caddy refuses to start when `HANAMI_HOST` or `FRONTEND_ORIGIN` is unset, and
when `FRONTEND_ORIGIN` is not an HTTPS origin. Every service uses the
`unless-stopped` restart policy, so a misconfigured edge shows up as a Caddy
container that Docker keeps restarting, and `docker compose logs caddy` names
the variable it wants. The same policy also restarts the whole stack,
including the public entrypoint, after a host reboot.

Caddy routes requests by path:

- `/api/v1` and its descendants go directly to Ktor.
- `/assess` and its descendants go to the A+ assess adapter when that profile
  runs.
- Everything else, including all browser pages, goes to SvelteKit.

The Ktor rule matches `/api/v1` as an exact path segment. A path such as
`/api/v10` shares the prefix string but is deliberately excluded, like every
other unrelated `/api` path. `/internal/frontend`, manual-grading routes,
health, and metrics are also not exposed as Ktor routes at the public edge.
Deferred manual grading therefore needs the adapter to reach the backend
privately, as described in
[Reaching the intake endpoint](/reference/environment-variables/#reaching-the-intake-endpoint).
The `/assess` route carries a request body cap and a rate limit. See the
[A+ assess adapter variables](/reference/environment-variables/#a-assess-adapter)
and [manual grading](/administration/manual-grading/) for the whole route.

Verify the deployment from another machine:

```sh
curl --http2 -I https://hanami.example.com
curl --http3-only -I https://hanami.example.com
```

The first response should report HTTP/2. The second requires a curl build with
HTTP/3 support and should report HTTP/3. UDP 443 must be reachable. Also
verify each of these:

- `http://hanami.example.com` redirects to HTTPS.
- A normal sign-in works.
- A large submission preview loads.
- The same submission's archive download streams.
- Deferred review content appears without waiting for the entire page
  response.

If an existing external proxy is used instead, preserve the same forwarded
headers, disable response buffering, keep compression enabled, and restrict the
frontend port from public access. A proxy on another host also needs
`FRONTEND_BIND=0.0.0.0`. Set `COOKIE_SECURE=true` if that proxy cannot provide
the scheme header.

## Before opening a production deployment

- Set a unique `POSTGRES_PASSWORD` of at least 16 UTF-8 bytes and keep `.env`
  readable only by the deployment account.
- Generate independent values for `FRONTEND_SESSION_ENCRYPTION_KEY` and
  `FRONTEND_SERVICE_SECRET`.
- Set `PRIVACY_CONTROLLER_NAME` and `PRIVACY_CONTROLLER_CONTACT` to the
  officially designated party and contact shown on the privacy page.
- Set `FRONTEND_ORIGIN` to the public HTTPS origin.
- Set `APLUS_URL` to the browser-facing A+ origin.
- Set `DOCS_URL` if the footer should link to a deployed copy of these docs.
- Configure SMTP only if staff should email feedback from Hanami.
- Configure LTI only after the A+ site administrator has created the matching
  service.
- Leave every `ALLOW_*` and weak-secret setting unset.
- Confirm that only ports 80 and 443 are public. Postgres and the direct
  frontend and backend ports should remain private.

## Feedback email

Staff can email feedback documents to students. Delivery is via SMTP and is
disabled until `SMTP_HOST` is set. See the
[environment variable reference](/reference/environment-variables/#feedback-email-delivery)
for the full set of `SMTP_*` variables.

## What state lives where

Postgres holds course configuration, rubrics, grading assignments, assessments,
feedback documents, code question uploads, user preferences, template
catalogs and extracted
template files, manual-grading delivery state, and frontend session metadata.
A+ tokens for active frontend sessions are encrypted before storage.
Submission content, points, and student profiles are fetched from A+ and
cached in process. Back up the Postgres volume. Process-local caches are
disposable.

For a portable backup, dump the database from the running container. Run the
pipeline under Bash with both error propagation and `pipefail`, then test the
compressed stream before treating it as a backup:

```sh
bash -o errexit -o nounset -o pipefail <<'BACKUP'
umask 077
mkdir -p backups
backup="$(mktemp backups/.hanami.sql.gz.XXXXXX)"
backup_id="${backup##*.}"
final_backup="backups/hanami-$(date -u +%Y%m%dT%H%M%SZ)-${backup_id}.sql.gz"
trap 'rm -f "$backup"' EXIT
docker compose exec -T db sh -c \
  'pg_dump -U "$POSTGRES_USER" "$POSTGRES_DB"' |
gzip > "$backup"
gzip -t "$backup"
ln "$backup" "$final_backup"
rm "$backup"
trap - EXIT
printf 'Backup written to %s\n' "$final_backup"
BACKUP
```

The dump contains student data, authored feedback and grading data, code
question uploads, configured grader profile snapshots, encrypted A+ tokens, and the metadata needed to
interpret those ciphertexts. Store it with the same access controls as the
live database. Protect the frontend session encryption keys and the active and
previous manual-grading encryption keys separately, and rehearse the restore
below on a scratch host before you need it.

`docker compose down` keeps named volumes. Do not use `docker compose down -v`
to reset the database: it also deletes the Caddy data and configuration
volumes.

## Restoring a dump

The dump loads into an **empty** database. The backend creates every table it
needs at startup, so a database that the backend has already touched will
reject the dump's `CREATE TABLE` statements. The Postgres image creates the
empty `POSTGRES_DB` only while it initializes a new data directory, which means
the restore target must be a fresh `pgdata` volume. On an existing host, resolve
and remove only the volume mounted by the database service. The label check
below keeps the resolution from picking another named volume:

```sh
bash -o errexit -o nounset -o pipefail <<'RESET_DATABASE'
docker compose create db >/dev/null
db_container="$(docker compose ps --all --quiet db)"
test -n "$db_container"
pgdata_volume="$(
  docker inspect --format \
    '{{range .Mounts}}{{if eq .Destination "/var/lib/postgresql"}}{{.Name}}{{end}}{{end}}' \
    "$db_container"
)"
test -n "$pgdata_volume"
test "$(
  docker volume inspect --format \
    '{{index .Labels "com.docker.compose.volume"}}' \
    "$pgdata_volume"
)" = "pgdata"
docker compose down
docker volume rm "$pgdata_volume"
RESET_DATABASE
```

Skip that reset on a new host. Then start the database service on its own, load
the dump, and only after a successful load start the application:

```sh
HANAMI_BACKUP_PATH=backups/hanami-20260727T120000Z-AbCd12.sql.gz \
bash -o errexit -o nounset -o pipefail <<'RESTORE'
dump="${HANAMI_BACKUP_PATH:?select a Hanami backup to restore}"
test -f "$dump"
gzip -t "$dump"
docker compose up -d --wait db
gunzip -c "$dump" |
  docker compose exec -T db sh -c \
    'psql --single-transaction -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"'
docker compose up -d --build
RESTORE
```

Add `--profile edge` to the last command on a deployment that runs Caddy.
Restore with the same `.env` secrets as the source deployment. Different
frontend session encryption keys leave the restored A+ tokens undecryptable,
and everyone has to sign in again. Missing manual-grading active or previous
encryption keys make outstanding callback capabilities undecryptable.

Verify the result before reopening the deployment: `docker compose ps` reports
all services healthy, sign-in works, and a course that had grading data still
shows its rubrics, assessments, and feedback documents.

See also the [security model](/administration/security-model/) for what the
deployment does and does not store about students.
