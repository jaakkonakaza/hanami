# Hanami frontend

SvelteKit UI built and served with Bun. The browser holds an opaque Hanami
session cookie. Server loads and remote functions call Ktor through the
generated OpenAPI client and validate response data before mapping it into
frontend models.

```sh
bun install
bun dev            # http://localhost:5173, expects backend on :8088
bun run check      # Svelte and TypeScript diagnostics
bun run lint       # formatting, Oxlint, and Svelte-specific ESLint rules
bun run test       # unit, browser, and Storybook Vitest projects
bun run build      # production build
bun run bundle:check # eager chunk and route bundle budgets
bun run artifact:check # client credential and server-boundary scan
```

## Storybook

Stories are colocated with their Svelte components as `*.stories.svelte` files.

```sh
bun run storybook        # http://localhost:6006
bun run test:storybook   # render and accessibility tests in Chromium
bun run build-storybook  # production catalogue in storybook-static/
```

Use `scripts/dev.sh up` from the repository root for the complete live-reload
stack and seeded Test Course. See
[getting started](../docs/src/content/docs/development/getting-started.md) and
[Local A+](../docs/src/content/docs/development/local-aplus.md).
