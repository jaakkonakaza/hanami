---
title: Testing
description: Choose the smallest reliable layer and run every gate.
---

Each test covers product behaviour, a security rule, an HTTP contract, or
database behaviour. Its name states what failure it catches, and it runs at the
lowest layer that can prove the result.

| Layer                   | Use                                                                                                 | Tests live in                                                             | Run with                                                           |
| ----------------------- | --------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------- | ------------------------------------------------------------------ |
| Unit                    | Parsing, mapping, scoring, state transitions, cache policy, and time boundaries                     | `backend/src/test/kotlin` and `frontend/src/**/*.test.ts`                 | `./gradlew test` in `backend/`, `bun run test:unit` in `frontend/` |
| Ktor route              | Production authentication, decoding, statuses, headers, safe errors, and rejected-call side effects | `backend/src/test/kotlin`                                                 | `./gradlew test` in `backend/`                                     |
| PostgreSQL integration  | Locks, cascades, atomic replacement, concurrent sessions, cleanup, and claim recovery               | `backend/src/integrationTest/kotlin`                                      | `scripts/postgres.sh test`                                         |
| OpenAPI contract        | Route inventory, exact schemas, statuses, headers, operation IDs, and security requirements         | `backend/src/test/kotlin`                                                 | `./gradlew test` in `backend/`                                     |
| Frontend adapter        | Bounded transport, malformed responses, request IDs, and wire-to-model mapping                      | server adapter `*.test.ts` files under `frontend/src/lib`                 | `bun run test:unit` in `frontend/`                                 |
| Component and Storybook | Rendering states, validation, focus, keyboard interaction, and accessibility                        | `*.browser.test.ts` and `*.stories.svelte` files under `frontend/src/lib` | `bun run test:browser` and `bun run test:storybook` in `frontend/` |
| Browser workflow        | Navigation, SSR, hydration, responsive workspaces, and cross-tab behaviour                          | `*.browser.test.ts` files under `frontend/src/routes`                     | `bun run test:browser` in `frontend/`                              |
| Live integration        | A+, Mailpit, manual callbacks, archive streaming, and role boundaries                               | `aplus/test-course/`                                                      | `scripts/dev.sh verify` and `scripts/dev.sh verify-live`           |

Tests use fixed clocks and deterministic fixture data. PostgreSQL concurrency
tests use the real database engine. Browser cases wait for observable state
instead of fixed sleeps. Mocks replace external boundaries, not the route,
service, component, or reducer under test.

A gate is one project's full check suite. Run every gate from the root:

```sh
scripts/ci.sh all
```

The Release audit workflow, `.github/workflows/dependency-audit.yml`, runs on
a weekly schedule and on release tags. It additionally runs:

```sh
scripts/smoke-backend-container.sh --no-cache
scripts/smoke-frontend-container.sh --no-cache
(cd frontend && bun audit)
(cd docs && bun audit)
```

The same workflow builds or pulls every image in the production Compose stack
and scans the application, documentation, edge, and database images for known
vulnerabilities. The image scan covers the Java and JavaScript libraries and
the base systems that a dependency audit alone cannot reach.

`scripts/dev.sh verify-live` checks the complete local Test Course boundary.
The container smokes above and the edge smoke, `scripts/smoke-caddy-edge.sh`,
separately check the production artifacts.

## Svelte test boundaries

Use the official [Svelte testing guidance](https://svelte.dev/docs/svelte/testing)
to choose a runner and render mode. Pure model and transformation tests run in
the unit project. Components that depend on browser layout, selection, focus,
observers, or hydration run in the Playwright-backed browser project. Tests
using runes outside a component use a `.svelte.test.ts` filename so the Svelte
compiler applies the same semantics as production code.

Remote-function tests cover input validation, owned result mapping, precise
query updates, and service failures. Route tests cover SSR, load parallelism,
cookies, redirects, and safe error mapping. The official
[remote-functions contract](https://svelte.dev/docs/kit/remote-functions)
defines the browser export as a generated caller whose implementation runs on
the server. Tests must exercise the relevant side of that boundary. Mocking the
transformed function does not test transport.
