---
title: Backend API
description: Ktor HTTP boundaries, authentication, and generated frontend contracts.
---

The Ktor service has separate HTTP boundaries for the SvelteKit frontend, automation clients, manual grading, and deployment health. Do not publish the internal frontend or manual-grading routes directly to browsers.

## Internal frontend API

SvelteKit uses `/internal/frontend`. Every request includes `X-Hanami-Frontend-Secret`. Authenticated operations also use `Authorization: Bearer <hanami-session-id>`.

The route tree generates `backend/openapi/frontend.json`. Each operation has a stable `operationId`, a feature tag such as `courses` or `grading`, typed request and success responses, and the shared error model. [Getting started](/development/getting-started/#regenerating-api-contracts) lists the commands that regenerate the committed contracts after a Ktor contract change.

### Session operations

| Method and path                      | Authentication      | Result                                                      |
| ------------------------------------ | ------------------- | ----------------------------------------------------------- |
| `POST /internal/frontend/sessions`   | Frontend service    | Validates one A+ token and creates an opaque Hanami session |
| `GET /internal/frontend/session`     | Service and session | Current identity and preferences                            |
| `DELETE /internal/frontend/session`  | Service and session | Revokes the current session                                 |
| `GET /internal/frontend/courses/all` | Frontend service    | Public configured-course navigation data                    |

All other operations require both credentials. The feature tags group them:

- `session`: sign-in, current identity, and sign-out
- `preferences`: user preferences
- `courses`: course discovery, students, points, and course snapshots
- `settings`: course configuration, grader profiles, imports, and refresh jobs
- `code-questions`: student code question uploads
- `feedback`: feedback documents, staff listing, and email delivery
- `grading`: grading queues, assignments, rubrics, and assessments
- `submissions`: submission content and archives

The generated specification defines the operations and transport schemas.
Frontend feature adapters still validate received JSON with Valibot before
returning frontend models.

### Revision preconditions

Course settings, feedback document, and rubric writes use revision
preconditions. A read returns the current revision in the `ETag` header. The
write sends that revision back in `If-Match` and succeeds with
`204 No Content` and the new `ETag`. Assessment saves carry the expected
revision in the request body and succeed with `204 No Content` and the new
revision in the `X-Assessment-Revision` header.

### Errors

Internal errors use this JSON shape:

```json
{
  "code": "invalid_csv",
  "detail": "CSV header must be email;languages;feedbackTags;gradingTags",
  "requestId": "9cb32531-bab4-4e8e-8887-30dd0d170945"
}
```

`detail` is optional. Ktor omits it when the error code and status are sufficient. Status codes carry their normal HTTP meaning.

Ktor does not include A+ bodies, authenticated upstream URLs, SQL errors, SMTP diagnostics, tokens, cookies, ciphertext, or service credentials in the response.

### Limits and transport behavior

- Ktor caps write bodies at 2 MB.
- SvelteKit caps normal JSON responses at 2 MiB and submission-content JSON at 25 MiB.
- Diagnostic error bodies are capped at 4 KiB.
- Archive responses stream through SvelteKit without buffering.
- Redirects from Ktor are rejected by the frontend transport.
- Writes and ambiguous grade delivery are not retried automatically.
- `X-Request-ID` is validated or generated in SvelteKit, forwarded to Ktor, and returned to the browser.

## Course settings API

`/api/v1` is the supported automation API. It accepts the caller's A+ token and remains separate from browser sessions and the frontend service secret.

The current API exposes course settings. Its deterministic OpenAPI 3.1 document is committed as `backend/openapi/public-v1.json` and served at `GET /api/v1/openapi.json`. The public and internal specifications remain separate so automation clients do not inherit browser-session contracts.

The documentation site provides a static [OpenAPI reference](/reference/openapi/)
with separate pages for each operation. The underlying document is available at
`/reference/openapi/public-v1.json`. The internal frontend specification is not
published.

See [Course settings JSON API](/reference/course-settings-api/) for requests, revisions, validation errors, and examples.

## Manual-grading API

Manual-grading routes stay under `/api/internal`. They use `X-Hanami-Manual-Grading-Secret` and are intended for the isolated grader and deterministic fixture tooling.

| Method and path                                                   | Purpose                                              |
| ----------------------------------------------------------------- | ---------------------------------------------------- |
| `POST /api/internal/manual-grading/capabilities`                  | Register an encrypted deferred callback capability   |
| `GET /api/internal/manual-grading/capabilities`                   | List capability metadata for one course and exercise |
| `DELETE /api/internal/manual-grading/capabilities`                | Delete capabilities for one course and exercise      |
| `DELETE /api/internal/manual-grading/capabilities/{submissionId}` | Delete one capability                                |
| `GET /api/internal/manual-grading/exercises/{exerciseId}/course`  | Resolve the configured course for an exercise        |
| `DELETE /api/internal/manual-grading/assessments`                 | Reset fixture-owned assessment state                 |

- The callback client rejects redirects, limits diagnostics, validates the
  allowlisted origin and path, and preserves ambiguous-send state when delivery
  may have succeeded.
- A registration accepts a callback URL of at most 2,048 characters, a
  capability of at most 1,024 UTF-8 bytes, and at most 100 submitter ids.
- Resolve the exercise with
  `GET /api/internal/manual-grading/exercises/{exerciseId}/course` immediately
  before registering, and send the returned `courseRevision` in the
  registration body.
- Registration and delivery reject a stale course generation with
  `409 stale_course`.
- Capability listing returns `{ items, nextCursor }`. Pass `nextCursor` back
  as the `cursor` query parameter and request at most 200 rows per page.

## Health and metrics

| Method and path     | Purpose                                          |
| ------------------- | ------------------------------------------------ |
| `GET /health/live`  | Process liveness                                 |
| `GET /health/ready` | Database-backed readiness                        |
| `GET /metrics`      | Prometheus metrics for Ktor, the JVM, and Hikari |

These endpoints are unauthenticated because the backend is expected to stay on the private deployment network. Restrict them at the proxy or firewall if Ktor is reachable elsewhere.
