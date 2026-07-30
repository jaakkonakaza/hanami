# Releasing Hanami

Hanami is versioned and released as one application. The frontend, backend,
documentation, and deployment configuration do not have independent product
versions. Deploy every part from the same Git tag so the parts stay
compatible.

## Version scheme

Hanami uses Calendar Versioning in the form `YYYY.M.PATCH`:

- `YYYY` is the four-digit release year.
- `M` is the release month without a leading zero.
- `PATCH` starts at `0` and increments for every additional release in the
  same month.

For example, `2026.7.0` is the first July 2026 release and `2026.7.1` is the
next release that month. The date communicates only freshness. Breaking
deployment, configuration, or API changes must be called out in the changelog.

## Release process

1. Run `scripts/version.sh set YYYY.M.PATCH` from the repository root.
2. Move the relevant entries from `Unreleased` into a dated section in
   `CHANGELOG.md`.
3. Run `scripts/ci.sh all`. Then run
   `scripts/smoke-backend-container.sh --no-cache`,
   `scripts/smoke-frontend-container.sh --no-cache`,
   `(cd frontend && bun audit)`, and
   `(cd docs && bun audit)`.
4. Commit the release changes.
5. Create an annotated tag: `git tag -a vYYYY.M.PATCH -m "Hanami YYYY.M.PATCH"`.
6. Push the commit and tag, then wait for CI and the tag-triggered release audit
   to pass.
7. Update each deployment from that exact tag. Hanami does not publish images
   to a registry: a production deployment checks out the tag and rebuilds the
   backend, frontend, documentation, and optional Caddy edge and adapter
   images with Docker Compose, as the
   [deployment guide](https://jaakkonakaza.github.io/hanami/administration/deployment/)
   describes. GitHub Pages redeploys the public documentation site when the
   release commit reaches `main` (`.github/workflows/docs-pages.yml`).

`VERSION` is the canonical application version. The release script mirrors it
into package metadata needed by Bun and Gradle. `scripts/version.sh check` runs
as part of CI to prevent those values from drifting.

## Release audit

The release audit (`.github/workflows/dependency-audit.yml`) on GitHub Actions
does three things:

- audits all frontend and documentation dependencies
- rebuilds the backend, frontend, and documentation images without cached
  layers
- scans every production Compose image for high and critical vulnerabilities

The audit runs every Monday, on manual dispatch, and for release tags.

## Artifact checks

All external build, runtime, and CI images are pinned to immutable manifests or
action commits. `scripts/check-image-pins.py` enforces that boundary. The
frontend container smoke test extracts the production client bundle and checks
it for two kinds of problem. To catch leaked secrets, it rejects raw token
shapes, frontend service credentials, private Ktor paths, and private
environment modules. To keep syntax highlighting on the server and out of the
client bundle, it also rejects Shiki and its bulk grammars. Backend and
frontend container smoke tests run without cached layers before a release.
