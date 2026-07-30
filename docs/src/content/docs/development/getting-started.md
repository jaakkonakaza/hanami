---
title: Getting started
description: Start Hanami and the Test Course after cloning the repository.
---

Hanami development uses Docker Engine, Docker Compose 2.32 or newer, Git, and
Python 3.10 or newer. Start the development services from the repository root:

```sh
scripts/dev.sh up
```

The command builds the application and grader images, compiles the Test
Course, starts every service, and seeds the course when its inputs or volumes
have changed. It then watches the frontend, backend, and documentation
sources. Frontend and documentation changes use hot module replacement.
Backend source changes restart the application with its Gradle dependency and
build caches intact.

The first run downloads images and prepares the course. Later runs reuse the
course build and persistent fixture volumes.

| Service       | URL                   |
| ------------- | --------------------- |
| Hanami        | http://localhost:3000 |
| Documentation | http://localhost:3001 |
| A+            | http://localhost:8000 |
| Grader        | http://localhost:8080 |
| Mailpit       | http://localhost:8025 |
| Backend       | http://localhost:8088 |

The tracked `.env.dev` supplies fixed credentials and local service URLs.
These credentials protect only disposable development data. Production Compose
continues to require independently supplied database and application secrets.

Press Ctrl+C to leave the watch process, then stop the containers with:

```sh
scripts/dev.sh down
```

Use `scripts/dev.sh up --detach` when a background stack is more convenient.

## Test Course

The Test Course is the only local A+ course. It contains 100 students, ten
graders, Python and Scala assignments, group submissions, grading histories,
rubrics, feedback documents, email, and manual ZIP grading. It is configured
automatically and includes an A+ LTI menu item for Hanami.

Passwords match usernames. Sign in as `teacher`, `jaakko`, `andy`, or
`student001`. Open A+ and select **Hanami** from the Test Course menu to use the
real LTI flow.

For a token-based sign-in:

```sh
scripts/dev.sh token get jaakko
```

The command prints the user's 40-character hexadecimal A+ API token. Paste it
into Hanami's token sign-in dialog at http://localhost:3000.

See [Local A+](/development/local-aplus/) for the account and fixture
reference.

## Stack commands

| Command                         | Effect                                                                     |
| ------------------------------- | -------------------------------------------------------------------------- |
| `scripts/dev.sh up`             | Start, seed, and watch the stack.                                          |
| `scripts/dev.sh up --detach`    | Start and seed without attaching the watcher.                              |
| `scripts/dev.sh logs`           | Follow logs for all development services.                                  |
| `scripts/dev.sh ps`             | Show development containers and health.                                    |
| `scripts/dev.sh seed`           | Recreate fixture-owned data without deleting Docker volumes.               |
| `scripts/dev.sh verify`         | Run generated course, Scala, grader, A+, Hanami, Mailpit, and docs checks. |
| `scripts/dev.sh verify-live`    | Exercise and clean up one deferred manual-grading submission.              |
| `scripts/dev.sh benchmark`      | Run the browser workflows and performance measurements.                    |
| `scripts/dev.sh reset --detach` | Delete development volumes, then rebuild and seed from empty state.        |
| `scripts/dev.sh down`           | Stop the stack while retaining its data.                                   |

## Repository checks

Set up the optional pre-push hook once:

```sh
git config core.hooksPath .githooks
```

A gate is one project's full check suite. `scripts/ci.sh all` runs every gate.
The push hook runs the gates of the projects you touched. CI runs every gate.
Run them all locally with:

```sh
scripts/ci.sh all
```

Individual projects still expose focused commands. In `frontend/`, use
`bun run check`, `bun run lint`, and `bun run test`. In `backend/`, use
`./gradlew check`. In `docs/`, use `bun run check`, `bun run lint`, and
`bun run build`.

## Regenerating API contracts

The Ktor route tree generates the committed OpenAPI documents and the typed
frontend client. After changing a frontend-consumed Ktor contract, regenerate
both:

```sh
cd backend
./gradlew generateFrontendOpenApi generatePublicOpenApi

cd ../frontend
bun run openapi:generate
```

CI runs both generators and fails if either committed artifact changes.
