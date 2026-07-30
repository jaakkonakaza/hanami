---
title: Local A+
description: Accounts, fixtures, and verification for the local Test Course.
---

The development stack includes one local A+ course: **Test Course**. Start it
with the rest of Hanami:

```sh
scripts/dev.sh up
```

The course is generated deterministically, compiled for A+, configured in
Hanami, and seeded when its inputs or development volumes change. No manual A+
course configuration or API-token creation is required.

## Accounts

Passwords match usernames.

| Username     | Role                                        |
| ------------ | ------------------------------------------- |
| `teacher`    | Course teacher                              |
| `jaakko`     | Teacher and configured grader               |
| `andy`       | Assistant with language and tag assignments |
| `student001` | Student with submissions and feedback       |

List every seeded account and role, or retrieve an API token:

```sh
scripts/dev.sh token users
scripts/dev.sh token get jaakko
```

Token lifecycle checks are available through the same command:

```sh
scripts/dev.sh token verify student001
scripts/dev.sh token self-test jaakko
scripts/dev.sh token rotate student001
scripts/dev.sh token revoke student001
```

| Subcommand  | Effect                                                                                    |
| ----------- | ----------------------------------------------------------------------------------------- |
| `verify`    | Confirms a username's token, or a pasted raw token, against the A+ profile API.           |
| `self-test` | Rotates and revokes a staff user's token and checks that A+ and Hanami reject stale ones. |
| `rotate`    | Deletes the user's token and prints a newly created one.                                  |
| `revoke`    | Deletes the user's token without creating a replacement.                                  |

Log in to A+ at http://localhost:8000 and open **Hanami** from the Test Course
menu to test the complete LTI consent and sign-in flow.

## Fixture data

The course contains 100 students and ten graders across English, Finnish, and
Swedish tag assignments. Its twelve assignments cover Python, Scala 3,
mixed-language projects, group submissions, multiple revisions, long files,
and files that partly match course templates.

The capstone is the course's final ZIP-submission assignment, and staff grade
it manually in Hanami. The seed also creates rubrics, grader assignments,
draft and ready assessments, sent grading examples, annotated feedback
documents, rendered email, and 90 pending manual ZIP capstone submissions.
Hanami uses SARIF, the Static Analysis Results Interchange Format, only to
import and export feedback documents, so no seeded fixture depends on it.
Grading and feedback views are already populated after startup.

## Verification

```sh
scripts/dev.sh verify
scripts/dev.sh verify-live
scripts/dev.sh benchmark
```

`verify` validates the generated course, compiles every Scala template, sends
real Python and Scala submissions through the grader, and checks the stored
A+, Hanami, Mailpit, and documentation state.

`verify-live` creates and grades one disposable capstone submission through
the deferred callback, removes it, and then runs the full verification. The 90
seeded capstones remain untouched.

`benchmark` opens the main frontend pages in a real browser. It records navigation
and web-vital timings, request failures, visible error boundaries, browser
errors, and console warnings. The report is written to
`reports/test-course-browser-benchmark.json`.

Use `scripts/dev.sh seed` to replace fixture-owned data. Use
`scripts/dev.sh reset --detach` to delete all development volumes and test the
setup from an empty state.

The grader mounts `/var/run/docker.sock` so it can start submission
containers. Keep the development stack on a trusted machine and do not expose
it to untrusted users.
