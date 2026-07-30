<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/public/hanami-lockup-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="docs/public/hanami-lockup-light.svg">
  <img alt="Hanami" src="docs/public/hanami-lockup-light.svg" width="240">
</picture>

Hanami is a code review and grading application for courses on the
[A+ LMS](https://apluslms.github.io/). Course staff use it to read submissions,
annotate code, apply rubrics, and return points and feedback to A+.

Hanami supports:

- grading queues for individual and group submissions
- code annotations, autograder output, and template-aware file views
- per-exercise rubrics with drafts, review, and teacher-only publication
- long-form feedback documents that staff can share in Hanami or send by email
- student code questions with uploaded files. Hanami deletes each question
  when its retention period ends.

Course, submission, and grade records remain in A+. Hanami stores its own
course settings, rubrics, assessments, feedback documents, code question
requests, and encrypted session credentials.

## Documentation

The [Hanami documentation](https://jaakkonakaza.github.io/hanami/) covers setup and use:

- [Teacher guide](https://jaakkonakaza.github.io/hanami/guides/teachers/)
- [Assistant guide](https://jaakkonakaza.github.io/hanami/guides/assistants/)
- [Deployment](https://jaakkonakaza.github.io/hanami/administration/deployment/)
- [Development setup](https://jaakkonakaza.github.io/hanami/development/getting-started/)

The documentation source is in [`docs/`](docs).

## Development

You need Docker Engine, Docker Compose 2.32 or newer, Git, and Python 3.10 or
newer. After cloning the repository, run:

```sh
scripts/dev.sh up
```

This starts Hanami, its documentation, Postgres, Mailpit, a local A+ instance,
and the grader. It also creates a Test Course with 100 students, staff accounts,
submissions, rubrics, feedback, and manual grading examples. Docker Compose
watches the frontend, backend, and documentation sources and reloads the
running services when they change.

Open Hanami at http://localhost:3000, A+ at http://localhost:8000, the
documentation at http://localhost:3001, and Mailpit at http://localhost:8025.
Sign in from the Test Course menu in A+. Every seeded account uses its username
as its password, for example `teacher` or `student001`. The development
credentials in `.env.dev` are fixed and disposable. Production deployments do
not use that file.

See the [development guide](https://jaakkonakaza.github.io/hanami/development/getting-started/)
for stack commands and the
[local A+ guide](https://jaakkonakaza.github.io/hanami/development/local-aplus/) for
accounts and fixture coverage.

## Tests

Use the local Test Course checks when working on A+ integration or browser
flows:

```sh
scripts/dev.sh verify     # checks the seeded course end to end, grader included
scripts/dev.sh benchmark  # runs the browser workflow and reports performance
```

Run all repository checks with:

```sh
scripts/ci.sh all
```

An optional Git hook can run the relevant checks before pushes:

```sh
git config core.hooksPath .githooks
```

## Deployment

Production deployments use `docker-compose.yml` and an `.env` based on
`.env.example`. Each deployment connects to one A+ instance. The
[deployment guide](https://jaakkonakaza.github.io/hanami/administration/deployment/)
documents required secrets, HTTPS, backups, health checks, and the optional
Caddy edge profile. Read the
[security model](https://jaakkonakaza.github.io/hanami/administration/security-model/)
before exposing a deployment.

## Releases

The frontend and backend share one Calendar Versioning release. See
[RELEASING.md](RELEASING.md) for the release process and
[CHANGELOG.md](CHANGELOG.md) for user-facing changes.

## License

Hanami is licensed under the
[GNU Affero General Public License v3.0 or later](LICENSE). If you offer a
modified version over a network, you must make its source available to your
users.
