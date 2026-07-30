# Local A+

Hanami uses one local A+ course for development. Start Hanami, A+, the grader,
Mailpit, and the seeded Test Course from the repository root:

```sh
scripts/dev.sh up
```

The tracked course lives in `aplus/test-course/`. Its fixtures, compile
support, graders, and orchestration are versioned with Hanami. No separate A+
course repository is cloned.

See the [local A+ guide](../docs/src/content/docs/development/local-aplus.md)
for accounts, commands, fixture coverage, and verification.
