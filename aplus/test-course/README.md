# Test Course

This deterministic A+ course is Hanami's development and product-testing
fixture. It contains:

- scale: six modules, twelve assignments, 100 students, and ten graders
- content: long Python and Scala 3 files, group submissions, realistic
  revision histories, and a manual ZIP capstone assignment
- grading fixtures: annotated feedback documents, SARIF import and export
  fixtures, and example email

Use the repository launcher:

```sh
scripts/dev.sh up
scripts/dev.sh verify
scripts/dev.sh verify-live
scripts/dev.sh benchmark
scripts/dev.sh down
```

`up` compiles and seeds the course when its fingerprint or development volumes
change. Otherwise it reuses the prepared assets and live fixture data. Run
`scripts/dev.sh reset --detach` to rebuild from empty volumes.

The seeded A+ menu contains a working **Hanami** LTI item. Passwords match
usernames. Start with `teacher`, `jaakko`, `andy`, or `student001`.

The seeder creates course settings, students, graders, submissions, rubrics,
assessments, documents, manual-grading capabilities, and example email. It
resolves all A+ IDs at runtime. Generated numeric identifiers and tokens are
not stored in the repository.

`verify` checks the generated course, compiles the Scala templates, sends real
Python and Scala submissions through the grader, and verifies A+, Hanami,
Mailpit, and the documentation server. `verify-live` additionally completes
and removes one deferred manual-grading submission.

Eleven assignments are graded by containers the grader launches. The ZIP
capstone is an external service exercise instead: its A+ service URL points at
the `adapter` container, which registers the submission for manual grading
with the Hanami backend (see [`adapter/README.md`](../../adapter/README.md)).
Nothing about it runs in the grader, so the compiled course carries the
exercise inline instead of as a grader configuration. The dev stack passes the
adapter the public key of the keypair built into the
`apluslms/run-aplus-front` image.

`benchmark` runs the browser workflow and writes
`reports/test-course-browser-benchmark.json`. It fails on request failures,
visible error boundaries, browser errors, console warnings, or excessive
layout shift, and also when sampled interaction latency is too slow.

Token commands are part of the same launcher:

```sh
scripts/dev.sh token users
scripts/dev.sh token get student001
scripts/dev.sh token self-test jaakko
```

The compile scaffolding comes from
[`apluslms/aplus-manual`](https://github.com/apluslms/aplus-manual) revision
`136a58a3feb9154129a03967f78a8d8e4fb2ee3b`. `APLUS_MANUAL_LICENSE` covers
`Makefile`, `conf.py`, `apps.meta`, `_templates/layout.html`, and the adapted
`docker-compile.sh`.

The retained files under `a-plus-rst-tools/` are based on
[`apluslms/a-plus-rst-tools`](https://github.com/apluslms/a-plus-rst-tools)
revision `86056883aff1ed75a8bc8cbce0fcf350af627122`. Their MIT license is retained
at `a-plus-rst-tools/LICENSE`. The subset contains the submit directive, course
index generation, and the active A+ theme. Course compilation uses the
`apluslms/compile-rst:4.3` image pinned by digest.
