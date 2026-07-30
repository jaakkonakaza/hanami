---
title: Architecture
description: How the browser, SvelteKit, Ktor, database, and A+ fit together.
---

Hanami has three application boundaries:

1. The browser talks to SvelteKit through server loads and SvelteKit remote functions.
2. SvelteKit calls Ktor through the private `/internal/frontend` API.
3. Ktor calls A+ through four feature-owned ports for identity, courses, submissions, and grade publication.

The browser stores a random Hanami session identifier in an HttpOnly cookie. Ktor stores only its SHA-256 digest and encrypts the corresponding A+ token with AES-256-GCM. SvelteKit never returns the A+ token to the browser after sign-in.

## Frontend

Frontend code is grouped by product feature under `frontend/src/lib`. A feature can contain browser API entry points, owned models, server adapters, and reusable UI. Routes parse URL parameters, load navigation-critical data, and compose pages.

Remote functions are the browser data API. They validate their input with Valibot and call a feature server service. Initial route data still comes from parallel server loads when the page needs it before rendering.

The server hook resolves the opaque session into request-local identity and preferences, following SvelteKit's [authentication guidance](https://svelte.dev/docs/kit/auth). Route loads read that state from `event.locals`. They do not repeat authentication or share mutable identity state. The `handleError` hooks follow SvelteKit's [error-hook contract](https://svelte.dev/docs/kit/hooks#Shared-hooks-handleError): logs retain the full exception and request ID, while browser error objects contain only safe fields.

Ktor generates `backend/openapi/frontend.json` from the `/internal/frontend`
route tree and `backend/openapi/public-v1.json` for the public automation API.
The specifications have independent authentication and contracts.
`@hey-api/openapi-ts` generates the server-only typed operation SDK and fetch
client in `frontend/src/lib/server/generated/backend-api/`. Domain server
adapters call generated operations through the configured backend transport
and parse responses again with Valibot before returning frontend models.
Components and remote functions do not import generated DTOs.

Each eager JavaScript chunk has a 500 KiB raw limit. CI checks per-route byte budgets and keeps Shiki, the server-side syntax highlighter, on the server. It also rejects an unbounded grammar set for Highlight.js, the syntax highlighter that ships to the browser, and scans the built client for credentials, private Ktor routes, and server-only environment modules.

### Frontend conventions

These rules are normative for frontend code.

Hanami follows the ownership model in the [SvelteKit remote-functions documentation](https://svelte.dev/docs/kit/remote-functions). `query` reads dynamic data, `query.batch` combines related lookups, `command` handles programmatic mutations, and `form` is for progressively enhanced forms. Each input has a Standard Schema validator. Mutations update the affected queries instead of invalidating all page data.

Remote functions and component `await` are experimental SvelteKit features. A gate is one project's full check suite, and `scripts/ci.sh frontend` runs the frontend gate. After a dependency update that touches these features, run the frontend gate and review the generated remote endpoints under `frontend/.svelte-kit`.

Navigation-critical requests stay in parallel server loads. Component-level `await` is limited to independent regions with a nearby [`<svelte:boundary>`](https://svelte.dev/docs/svelte/svelte-boundary) for pending and failed states. The [Svelte await documentation](https://svelte.dev/docs/svelte/await-expressions) explains the rendering and synchronization semantics. This prevents nested component work from turning route loading into a request waterfall.

Request state is created per request or per component tree. Server loads do not mutate shared module state, following [SvelteKit state management](https://svelte.dev/docs/kit/state-management). Secrets, the generated Ktor client, and feature server adapters stay in `$lib/server` or `.server` modules so SvelteKit's [server-only module checks](https://svelte.dev/docs/kit/server-only-modules) reject client imports during development and builds. Effects that install observers, timers, or event handlers return cleanup functions according to the [Svelte lifecycle contract](https://svelte.dev/docs/svelte/lifecycle-hooks).

Route data and code preloading use SvelteKit's documented [link options](https://svelte.dev/docs/kit/link-options). Eager preloading is limited to likely destinations, and route loads stay parallel as recommended by the [SvelteKit performance guidance](https://svelte.dev/docs/kit/performance). `forkPreloads` stays disabled until repeatable production-browser measurements show at least a 10% improvement in median warm course navigation. The measurement must show no extra backend calls, hydration warnings, mutations, or focus changes. The flag is experimental and can change outside semantic-version guarantees, as described in the [SvelteKit configuration reference](https://svelte.dev/docs/kit/configuration#experimental).

## Backend

The backend is one Gradle module organized by feature. `Application.kt` creates the service graph explicitly. Route groups receive an authorizer and the feature service they call. Services own workflows, and repositories own database transactions.

All A+ wire DTOs and authenticated transport code live under `aplus`. Feature code sees Hanami models through these ports:

- `IdentitySource`
- `CourseSource`
- `SubmissionSource`
- `GradePublisher`

Every course request resolves the configured course and the caller's current role before a feature cache is read. Student submission access also checks submitter ownership.

Code questions let a student upload code and ask course staff about specific regions of it. They are the only course content that students author. A student uploads files, attaches questions to code regions, and picks a retention period. Course staff read the same workspace without editing it. A background task deletes expired requests and their files in bounded batches.

## Persistence

Postgres stores course settings, feedback documents, rubrics, assessments, grading assignments, manual-grading state, code question requests with their uploaded files, user preferences, and frontend sessions. `DatabaseSchema.initialize` creates the complete schema. Development databases are reset by deleting their Postgres volume. `scripts/dev.sh reset` recreates the development database and deterministic Test Course fixtures.

A+ remains the system of record for course membership, submissions, and
published grades. Hanami normally stores A+ user IDs and resolves current
profiles when needed. Serialized course configuration also keeps configured
graders' usernames, full names, email addresses, roles, and language and tag
assignments until staff update or remove them. Code question requests keep the
uploaded files and question text under the student's A+ user id until the
request expires.

## HTTP boundaries

| Boundary                       | Purpose                                  | Authentication                                                                          |
| ------------------------------ | ---------------------------------------- | --------------------------------------------------------------------------------------- |
| `/internal/frontend`           | SvelteKit to Ktor                        | Frontend service secret. Authenticated operations also require an opaque Hanami session |
| `/api/v1`                      | Supported course-settings automation API | A+ token                                                                                |
| `/api/internal/manual-grading` | Manual-grader intake and fixture tooling | Manual-grading registration secret                                                      |
| `/health/*` and `/metrics`     | Deployment health and metrics            | Private deployment network                                                              |

Internal frontend errors use `code`, optional safe `detail`, `requestId`, and optional `fieldErrors`. Ktor preserves useful status codes and revision headers without sending A+ bodies, upstream URLs, SQL errors, SMTP diagnostics, tokens, or service credentials.

## Source map

| Path             | Responsibility                                                 |
| ---------------- | -------------------------------------------------------------- |
| `app/`           | Validated configuration and lifecycle settings                 |
| `auth/`          | Identities, roles, token cache, and frontend sessions          |
| `concurrency/`   | Coalescing, concurrent mapping, cache pruning, and scopes      |
| `content/`       | Shared content sanitization                                    |
| `courseconfig/`  | Course configuration contracts and revisions                   |
| `http/`          | Root routing, frontend authentication, errors, and request IDs |
| `courses/`       | Course settings, discovery, structure, progress, and caches    |
| `codequestions/` | Student code questions, uploaded files, expiry, and cleanup    |
| `feedback/`      | Feedback documents, visibility, and email delivery             |
| `grading/`       | Rubrics, queues, assessments, assignments, and publication     |
| `submissions/`   | Submission authorization, previews, archives, and caches       |
| `templates/`     | Template catalogs, archives, matching, and enrichment          |
| `manualgrading/` | Deferred capabilities, callbacks, and delivery recovery        |
| `aplus/`         | A+ transport, wire mapping, and port implementation            |
| `outbound/`      | Shared bounded outbound resources and response handling        |
| `persistence/`   | Database lifecycle and schema initialization                   |
| `preferences/`   | User-scoped preferences                                        |
| `ids/`           | Generated Hanami identifiers and duplicate-key detection       |
| `validation/`    | Shared input validation                                        |

Backend `ArchitectureTest` checks package ownership and A+ internal isolation.

Two frontend terms need definitions. The canonical operation barrel is the generated SDK's single entry module, `frontend/src/lib/server/generated/backend-api/index.ts`, and all SDK imports go through it. Remote entry ownership means every remote module sits behind exactly one feature server facade, which owns its validation and result mapping.

`frontend/src/lib/architecture.test.ts` enforces these boundaries:

- "keeps the generated backend SDK at the server boundary" keeps the generated SDK server-only.
- "accesses the generated backend SDK only through its canonical barrel and client adapter" enforces the canonical operation barrel.
- "passes a request-scoped client to every generated backend operation" requires a request-scoped client.
- "keeps every remote module behind one feature server facade" enforces remote entry ownership.

The frontend gate's `bun run bundle:check` and `bun run artifact:check` protect the client bundle boundaries.

## Kotlin API reference

KDoc describes the contracts between backend features. It covers the four A+ ports, feature services, typed command outcomes, lifecycle rules, and the concurrency or security guarantees that callers must preserve. Private helpers, database tables, wire DTOs, and straightforward data containers rely on names and types instead of explanatory comments.

Generate the reference locally with:

```sh
cd backend
./gradlew dokkaGeneratePublicationHtml
```

Dokka writes the site to `backend/build/documentation/kdoc`. CI publishes the same directory as the `backend-kdoc` artifact, and the documentation image serves it under `/reference/kotlin/`. Dokka rejects malformed or unresolved documentation. Detekt checks sentence endings, stale parameter documentation, invalid property references, and missing documentation on supported service and port boundaries.

The generated KDoc does not duplicate HTTP reference material. Use the generated OpenAPI documents and the [backend API reference](/reference/backend-api/) for routes, authentication, headers, payloads, and status codes. Architecture and security explanations stay in this documentation site.

### Writing KDoc

Document behavior that a caller cannot learn from the signature. This includes authorization, ownership, lifecycle, cancellation, concurrency, ordering, limits, and failures that can escape the declaration. Use links to related declarations and add `@throws` only for exceptions that callers may receive.

Prefer a clearer name, type, or visibility when it can remove the need for a comment. KDoc must describe the current contract, not the reason a declaration changed. Private helpers, data containers, route installers, wire DTOs, and persistence tables usually do not need comments.

The [KDoc guide](https://kotlinlang.org/docs/kotlin-doc.html) defines syntax and links. Kotlin's [API documentation guidelines](https://kotlinlang.org/docs/api-guidelines-informative-documentation.html) cover summaries and contract details. Dokka's [Gradle configuration reference](https://kotlinlang.org/docs/dokka-gradle-configuration-options.html) and Detekt's [comment rules](https://detekt.dev/docs/rules/comments/) describe the checks used by this repository.
