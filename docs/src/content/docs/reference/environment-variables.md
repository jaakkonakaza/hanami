---
title: Environment variables
description: Every variable read by the compose stack, backend, and frontend.
---

The production Compose services read `.env` in the repository root. Start from
`.env.example`. Teachers configure courses from Hanami as described in
[Course configuration](/administration/course-configuration/). No variable
configures exercise template storage. Hanami fetches templates lazily from
course module archives.

In the tables below, `-` in the Default column means the variable has no
default. A variable that must be set carries a bold **Required** note in its
Meaning column.

## A+ instance

| Variable                            | Default                              | Meaning                                                                                                                         |
| ----------------------------------- | ------------------------------------ | ------------------------------------------------------------------------------------------------------------------------------- |
| `APLUS_BASE_URL`                    | `https://plus.cs.aalto.fi/api/v2/`   | The one A+ instance this deployment talks to. `.env.dev` points the development services to `http://plus:8000/api/v2/`.         |
| `APLUS_URL`                         | origin derived from `APLUS_BASE_URL` | Browser-facing A+ origin returned by Ktor and trusted by SvelteKit for LTI form posts. `.env.dev` uses `http://localhost:8000`. |
| `HANAMI_APLUS_SETTINGS_FINGERPRINT` | -                                    | Hash managed by the test-course launcher to recreate the local A+ container when its settings change. Do not set it manually.   |

## Postgres

| Variable                        | Default        | Meaning                                                                                                                                                                                    |
| ------------------------------- | -------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `POSTGRES_USER`                 | `hanami`       | Database user.                                                                                                                                                                             |
| `POSTGRES_PASSWORD`             | -              | **Required.** `docker compose up` refuses to start while it is empty. When a Postgres connection is configured, the backend requires at least 16 UTF-8 bytes and rejects common passwords. |
| `POSTGRES_POOL_SIZE`            | `10`           | Maximum backend JDBC connection pool size (`1`-`100`).                                                                                                                                     |
| `POSTGRES_DB`                   | `hanami`       | Database name.                                                                                                                                                                             |
| `POSTGRES_PORT`                 | `5432`         | Loopback port for local debugging (`psql -h localhost`). Other machines cannot reach it.                                                                                                   |
| `POSTGRES_URL`                  | set by compose | JDBC URL the backend connects to. Required unless native development explicitly enables ephemeral H2.                                                                                      |
| `ALLOW_IN_MEMORY_DATABASE`      | `false`        | Set to `true` only for native development without `POSTGRES_URL`. Data vanishes on restart. It cannot be combined with `POSTGRES_URL`.                                                     |
| `POSTGRES_HEALTHCHECK_INTERVAL` | `10s`          | Compose interval for the Postgres readiness probe.                                                                                                                                         |

## Code question storage

This limit bounds active student uploads in Postgres, applied per course.

| Variable                          | Default      | Meaning                                        |
| --------------------------------- | ------------ | ---------------------------------------------- |
| `CODE_QUESTION_COURSE_FILE_BYTES` | `5368709120` | Maximum active uploaded file bytes per course. |

## Published ports and origin

| Variable                          | Default                 | Meaning                                                                                                                                                                                 |
| --------------------------------- | ----------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `BACKEND_PORT`                    | `8088`                  | Published backend port.                                                                                                                                                                 |
| `FRONTEND_PORT`                   | `3000`                  | Published frontend port.                                                                                                                                                                |
| `BODY_SIZE_LIMIT`                 | `3145728`               | Maximum request body accepted by the Bun frontend. The 3 MiB bound covers the largest valid code-question multipart body plus transport overhead. Backend route limits remain stricter. |
| `FRONTEND_BIND`                   | `127.0.0.1`             | Host address for the published frontend port. Set `0.0.0.0` only for intentional remote access and protect the port with a firewall.                                                    |
| `DOCS_PORT`                       | `3001`                  | Published documentation site port.                                                                                                                                                      |
| `FRONTEND_ORIGIN`                 | `http://localhost:3000` | Public origin the frontend is served from (SvelteKit CSRF / same-origin checks). Set to the public `https://` URL in production.                                                        |
| `PROTOCOL_HEADER` / `HOST_HEADER` | -                       | Behind a TLS-terminating proxy forwarding plain HTTP, set to `x-forwarded-proto` / `x-forwarded-host` so SvelteKit sees the real scheme and host.                                       |
| `ADDRESS_HEADER` / `XFF_DEPTH`    | - / `1`                 | With the bundled Caddy edge, set these to `x-forwarded-for` / `1` so SvelteKit uses the client address added by the single trusted proxy.                                               |
| `BACKEND_HEALTHCHECK_INTERVAL`    | `10s`                   | Compose interval for the backend readiness probe.                                                                                                                                       |

## Production edge

The optional `edge` Compose profile runs Caddy in front of the frontend.

| Variable            | Default                    | Meaning                                                                                                   |
| ------------------- | -------------------------- | --------------------------------------------------------------------------------------------------------- |
| `HANAMI_HOST`       | -                          | **Required for the `edge` profile.** Public DNS hostname served by Caddy.                                 |
| `HTTP_PORT`         | `80`                       | Published TCP port for HTTP and automatic HTTPS redirects.                                                |
| `HTTPS_PORT`        | `443`                      | Published TCP and UDP port for HTTPS over HTTP/2 and HTTP/3.                                              |
| `CADDY_HEALTH_URL`  | `https://127.0.0.1/health` | URL the Caddy container's health check requests. Keep it on the container's loopback interface.           |
| `CADDY_HEALTH_HOST` | `HANAMI_HOST`              | Optional `Host` header override for the Caddy health check, useful when the probe URL uses an IP address. |

Caddy is built from `deploy/caddy/Dockerfile` because the `/assess` route of the
[A+ assess adapter](#a-assess-adapter) needs a rate limiter, which the stock
Caddy binary does not carry. These limits apply to that route only:

| Variable                      | Default    | Meaning                                                                                                                                                                                                                                                   |
| ----------------------------- | ---------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `ADAPTER_EDGE_MAX_BODY_BYTES` | `22020096` | Bytes of an `/assess` request body the edge relays before answering 413. The default is the 20 MiB archive limit plus multipart overhead. Keep it above `ADAPTER_MAX_ARCHIVE_BYTES`, which is the limit that reports an oversized archive to the student. |

## Public application metadata

| Variable           | Default                                  | Meaning                                                                                                                                  |
| ------------------ | ---------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------- |
| `GITHUB_URL`       | `https://github.com/jaakkonakaza/hanami` | Source repository linked from the frontend footer.                                                                                       |
| `DOCS_URL`         | -                                        | Deployed documentation origin linked from the frontend footer. Local development uses `http://localhost:3001`.                           |
| `LICENSE_URL`      | `{GITHUB_URL}/blob/main/LICENSE`         | License page linked from the frontend footer.                                                                                            |
| `HANAMI_VERSION`   | package version                          | Optional deployment override for the application version shown in the footer. Releases normally use the version embedded in the package. |
| `PUBLIC_TIME_ZONE` | `Europe/Helsinki`                        | IANA time zone used for dates and times shown by the frontend.                                                                           |

## Privacy contact

`PRIVACY_CONTROLLER_NAME` and `PRIVACY_CONTROLLER_CONTACT` are required in
production. The frontend refuses to start without them. The development server
and the build start without them.

Use the official designation and contact of the party legally responsible for
this deployment's handling of personal data. The institution designates that
party. When the team operating the service and the course staff are different,
do not infer the responsibility from technical ownership. Confirm the
institution's allocation before opening the deployment. Hanami shows the
configured name and contact on the public privacy page. It does not determine
those roles.

| Variable                     | Default | Meaning                                                                                                                    |
| ---------------------------- | ------- | -------------------------------------------------------------------------------------------------------------------------- |
| `PRIVACY_CONTROLLER_NAME`    | -       | **Required.** Legal name of the party responsible for personal data in this deployment, shown on the privacy page.         |
| `PRIVACY_CONTROLLER_CONTACT` | -       | **Required.** Email address or HTTP(S) URL where students reach that party about their data, linked from the privacy page. |

## Security hardening

See the [security model](/administration/security-model/) before changing these values.

| Variable                          | Default | Meaning                                                                                                                                                               |
| --------------------------------- | ------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `COOKIE_SECURE`                   | `false` | Set to `true` to force the session cookie's `Secure` flag even when SvelteKit computed an `http://` origin.                                                           |
| `ALLOW_INSECURE_HTTP`             | `false` | Set to `true` to allow non-loopback HTTP session cookies for disposable local development. Never use this in production.                                              |
| `ALLOW_PRIVATE_COURSE_CONFIG_URL` | `false` | Set to `true` in throwaway local Compose or native-backend development only. It allows a `courseConfigUrl` on a private or loopback host. Never set it in production. |
| `ALLOW_PUBLISHED_DEV_SECRETS`     | `false` | Set to `true` in throwaway local development only. It accepts the published `.env.dev` secrets and the all-zero session key. Never set it in a real deployment.       |
| `LTI_ALLOW_WEAK_SECRET`           | `false` | Set to `true` for local A+ development only. It accepts LTI launches signed with the well-known development secret.                                                   |

## Frontend sessions

`FRONTEND_SESSION_ENCRYPTION_KEY` and `FRONTEND_SERVICE_SECRET` are required. Supply both through deployment secrets. Keep them out of image layers and the database.

| Variable                                    | Default | Meaning                                                                                      |
| ------------------------------------------- | ------- | -------------------------------------------------------------------------------------------- |
| `FRONTEND_SESSION_ENCRYPTION_KEY`           | -       | **Required.** Base64 encoding of exactly 32 random bytes used for new A+ token ciphertext    |
| `FRONTEND_SESSION_KEY_VERSION`              | `v1`    | Version stored with sessions created by the active encryption key                            |
| `FRONTEND_SESSION_PREVIOUS_ENCRYPTION_KEYS` | empty   | Comma-separated `version=base64` keys retained while sessions from a routine rotation expire |
| `FRONTEND_SERVICE_SECRET`                   | -       | **Required.** Shared SvelteKit-to-Ktor credential with at least 32 visible ASCII characters  |
| `FRONTEND_SESSION_STUDENT_IDLE_DAYS`        | `7`     | Student idle timeout, from 1 to 30 days                                                      |
| `FRONTEND_SESSION_STUDENT_ABSOLUTE_DAYS`    | `90`    | Student absolute timeout, from 7 to 365 days                                                 |
| `FRONTEND_SESSION_STAFF_IDLE_DAYS`          | `1`     | Teacher and assistant idle timeout, from 1 to 7 days                                         |
| `FRONTEND_SESSION_STAFF_ABSOLUTE_DAYS`      | `30`    | Teacher and assistant absolute timeout, from 1 to 90 days                                    |
| `FRONTEND_SESSION_CREATION_ENABLED`         | `true`  | Set to `false` to stop new sign-ins during incident response                                 |

## A+ LTI auto-login

These settings are optional. See [Sign-in and LTI](/administration/sign-in-lti/).

| Variable                                   | Meaning                                                                                                                                          |
| ------------------------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------ |
| `LTI_CONSUMER_KEY` / `LTI_CONSUMER_SECRET` | Key and secret of the LTI 1.1 service configured in the A+ site admin. Leave empty to disable and keep only the manual token gate.               |
| `LTI_LAUNCH_URL`                           | Override the launch URL used to verify the OAuth1 signature, only if the origin SvelteKit sees differs from what A+ signs (e.g. behind a proxy). |

## Feedback email delivery

Unset `SMTP_HOST` disables sending. `scripts/dev.sh up` starts Mailpit and loads
the development SMTP values from `.env.dev`. Read local mail at
http://localhost:8025. SMTP credentials require `SMTP_STARTTLS=true` unless
`ALLOW_INSECURE_SMTP_AUTH=true` (throwaway local dev only).

| Variable                      | Default            |
| ----------------------------- | ------------------ |
| `SMTP_HOST`                   | -                  |
| `SMTP_PORT`                   | `25`               |
| `SMTP_FROM`                   | `hanami@localhost` |
| `SMTP_USER` / `SMTP_PASSWORD` | -                  |
| `SMTP_STARTTLS`               | `false`            |
| `ALLOW_INSECURE_SMTP_AUTH`    | `false`            |

## Deferred manual grading

Leave both secrets unset to disable deferred manual grading. Use independent,
random values in a deployment. Both secrets must contain at least 32 UTF-8
bytes. [Manual grading](/administration/manual-grading/) walks through the
end-to-end setup these values belong to.

| Variable                                  | Default | Meaning                                                                                                     |
| ----------------------------------------- | ------- | ----------------------------------------------------------------------------------------------------------- |
| `MANUAL_GRADING_ENCRYPTION_KEY`           | -       | Active key that encrypts A+ callback capabilities at rest.                                                  |
| `MANUAL_GRADING_PREVIOUS_ENCRYPTION_KEYS` | -       | Comma-separated retired keys, newest first, that still decrypt outstanding callbacks during a rotation.     |
| `MANUAL_GRADING_CAPABILITY_LIFETIME_DAYS` | `180`   | Maximum expiry a new registration may request. An accepted registration keeps its declared expiry.          |
| `MANUAL_GRADING_REGISTRATION_SECRET`      | -       | Authenticates the assess adapter's registrations and fixture reset requests.                                |
| `MANUAL_GRADING_CALLBACK_ORIGINS`         | -       | **Required when manual grading is enabled.** Comma-separated callback origins accepted during registration. |
| `MANUAL_GRADING_COMPLETED_RETENTION_DAYS` | `90`    | Days to retain completed capability rows before deleting their encrypted callback credential (`1`-`3650`).  |

### Reaching the intake endpoint

The A+ assess adapter registers capabilities against
`POST /api/internal/manual-grading/capabilities` on the backend. The
`X-Hanami-Manual-Grading-Secret` header is the only credential involved, and no
user session takes part. These routes are private: the Caddy edge forwards
only `/api/v1` and its descendants to Ktor, and the published backend port
binds to host loopback. Do not proxy the intake endpoint publicly.

The adapter therefore has to reach the backend from inside the deployment:

- On the same host, through `http://127.0.0.1:8088` (or the configured
  `BACKEND_PORT`).
- From a container attached to the same Compose network, through
  `http://backend:8088`.

Set `MANUAL_GRADING_CALLBACK_ORIGINS` to the origins used by the deployment's
A+ instance and grader. The backend refuses to start with manual grading enabled
until the allowlist is explicit. The tracked `.env.dev` uses
`http://grader:8080,http://plus:8000`. Leave the manual-grading secrets unset
when the deployment does not run the assess adapter.

## A+ assess adapter

The optional `adapter` Compose profile runs the A+ assess adapter, the public
exercise service that registers a manual-grading capability for each A+
submission. Start it together with the edge profile, which is the only way A+
reaches it:

```sh
docker compose --profile edge --profile adapter up -d --build
```

The adapter requires the deferred manual grading settings above. It is not
published on a host port: A+ calls it at `https://{HANAMI_HOST}/assess`, which
is the service URL to configure on the A+ exercise, and it registers
capabilities over the internal Compose network. See
[manual grading](/administration/manual-grading/) for the A+ side of that
configuration.

| Variable                           | Default    | Meaning                                                                                                                                                                                                                                                                            |
| ---------------------------------- | ---------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `ADAPTER_APLUS_PUBLIC_KEY`         | -          | **Required for the `adapter` profile.** PEM `SubjectPublicKeyInfo` RSA public key of the A+ instance, at least 2048 bits. Escaped `\n` newlines keep it on one `.env` line. Requests signed by any other key are rejected.                                                         |
| `ADAPTER_APLUS_ORIGINS`            | -          | **Required for the `adapter` profile.** Comma-separated A+ origins, scheme and host and port only. The adapter fetches no URL outside them and renders no form for one. List both the origin A+ calls back on (its `SERVICE_BASE_URL`) and the one it shows students (`BASE_URL`). |
| `ADAPTER_APLUS_UID`                | `aplus`    | The A+ instance's aplus-auth `UID`. A request is accepted only when its token names that UID as both issuer and subject, which is what separates A+'s own service requests from tokens A+ signs for its logged-in users.                                                           |
| `ADAPTER_AUDIENCE`                 | -          | Optional audience the token must carry. Set it to the UID A+ maps the adapter URL to in its `TRUSTING_REMOTES`, which pins tokens to this adapter instead of accepting any token A+ signed for a service.                                                                          |
| `ADAPTER_MAX_ARCHIVE_BYTES`        | `20971520` | Largest submission archive the adapter hashes (`65536`-`1073741824`). Raising it also requires raising `ADAPTER_EDGE_MAX_BODY_BYTES`.                                                                                                                                              |
| `ADAPTER_CAPABILITY_LIFETIME_DAYS` | `180`      | Expiry requested for each registered capability (`1`-`365`). The backend refuses a value above `MANUAL_GRADING_CAPABILITY_LIFETIME_DAYS`. The adapter subtracts a five-minute margin so equal settings tolerate clock skew between hosts.                                          |

Compose supplies the remaining three variables the adapter process reads:
`PORT=8090`, `ADAPTER_BACKEND_URL=http://backend:8088`, and
`ADAPTER_MANUAL_GRADING_REGISTRATION_SECRET` from
`MANUAL_GRADING_REGISTRATION_SECRET`, so the shared secret is configured once.
A deployment that runs the adapter outside Compose sets those three itself. The
adapter refuses to start while any of them is missing, and it keeps the secret
and the A+ capability out of its logs and error responses.

## Development stack

The tracked `.env.dev` defines these values for `docker-compose.dev.yml`.
Production deployments do not use them.

| Variable                       | Default                 | Meaning                                                                                      |
| ------------------------------ | ----------------------- | -------------------------------------------------------------------------------------------- |
| `APLUS_PORT`                   | `8000`                  | Published A+ front port.                                                                     |
| `APLUS_BIND`                   | `127.0.0.1`             | Host address for the A+ development port. Change it only for intentional remote test access. |
| `GRADER_PORT`                  | `8080`                  | Published grader port.                                                                       |
| `GRADER_BIND`                  | `127.0.0.1`             | Host address for the grader development port. Change it only for intentional remote access.  |
| `GRADER_PUBLIC_URL`            | `http://localhost:8080` | Browser-facing grader URL advertised by the local A+ service.                                |
| `ADAPTER_PORT`                 | `8090`                  | Published A+ assess adapter port.                                                            |
| `ADAPTER_BIND`                 | `127.0.0.1`             | Host address for the adapter development port. Change it only for intentional remote access. |
| `ADAPTER_APLUS_PUBLIC_KEY`     | see `.env.dev`          | Public key of the keypair built into the `apluslms/run-aplus-front` image.                   |
| `ADAPTER_APLUS_ORIGINS`        | see `.env.dev`          | Development A+ origins: the container name the callbacks use and the browser-facing address. |
| `COMPOSE_NETWORK_NAME`         | `hanami-dev_default`    | Concrete Compose network name used by development services.                                  |
| `GRADER_RUNNER_MODULE_NETWORK` | `hanami-dev_default`    | Network attached to grader-runner containers.                                                |
| `MAILPIT_UI_PORT`              | `8025`                  | Published Mailpit web UI port.                                                               |
| `MAILPIT_SMTP_PORT`            | `1025`                  | Published Mailpit SMTP port.                                                                 |

The optional `tools` profile also accepts these browser-benchmark controls:

| Variable                              | Default                                       | Meaning                                                                                         |
| ------------------------------------- | --------------------------------------------- | ----------------------------------------------------------------------------------------------- |
| `HANAMI_TEST_COURSE_BENCHMARK_OUTPUT` | `/reports/test-course-browser-benchmark.json` | Report path inside the browser-test container.                                                  |
| `HANAMI_TEST_COURSE_NETWORK`          | -                                             | Browser network profile. Leave it unset or `none` for native speed, or set `4g` for throttling. |
| `HANAMI_TEST_COURSE_ROUTE`            | -                                             | Run only the benchmark route whose display name exactly matches this value.                     |
| `HANAMI_TEST_COURSE_VIEWPORT_HEIGHT`  | `1000`                                        | Positive browser viewport height in pixels.                                                     |
| `HANAMI_TEST_COURSE_VIEWPORT_WIDTH`   | `1440`                                        | Positive browser viewport width in pixels.                                                      |
| `HANAMI_TEST_COURSE_WORKFLOWS`        | enabled                                       | Set to `false` to skip the interactive workflow portion of the benchmark.                       |

## Native frontend development

A native `bun dev` frontend reads `frontend/.env.local`. The normal
development flow uses `scripts/dev.sh up`. See
[Getting started](/development/getting-started/).

| Variable                  | Meaning                                                                                                                              |
| ------------------------- | ------------------------------------------------------------------------------------------------------------------------------------ |
| `BACKEND_URL`             | Backend to proxy API calls to (default `http://localhost:8088`).                                                                     |
| `APLUS_URL`               | Origin trusted for LTI form posts. It must match the backend's browser-facing A+ origin; `frontend/.env.example` matches `.env.dev`. |
| `BODY_SIZE_LIMIT`         | Production Bun request-body limit. Native Vite development does not use it.                                                          |
| `DOCS_URL`                | Documentation origin for the footer (default `http://localhost:3001` in the development helpers).                                    |
| `GITHUB_URL`              | Source repository for the footer.                                                                                                    |
| `PUBLIC_TIME_ZONE`        | IANA time zone used for displayed dates and times (default `Europe/Helsinki`).                                                       |
| `FRONTEND_SERVICE_SECRET` | Must match the Ktor service secret. Native scripts provide a local development value.                                                |

## Tooling internals

Repository scripts and test tooling set these. A normal deployment does not:

| Variable                         | Purpose                                                                                                             |
| -------------------------------- | ------------------------------------------------------------------------------------------------------------------- |
| `DOCKER_DEV`                     | Enables Vite's Docker HMR settings in `docker-compose.dev.yml`.                                                     |
| `SVELTE_KIT_OUT_DIR`             | Keeps `svelte-check` output separate from the live development build.                                               |
| `VITEST`                         | Selects the isolated SvelteKit output directory used by Vitest.                                                     |
| `HANAMI_FIXTURE_BACKEND_ORIGINS` | Exact comma-separated origins that local fixture provisioning may contact in addition to loopback development URLs. |
