# A+ assess adapter

A public exercise service that turns an A+ manual exercise into a Hanami manual-grading capability.
A capability is the backend record that marks one submission as awaiting manual grading.

A+ calls the service with an aplus-auth RSA JWT. The adapter verifies the signature, reads the
authoritative submission facts from A+, and hashes the submitted archive as it streams past. It then
registers the grading capability with the Hanami backend over the deployment-internal network. The
adapter stores nothing.

## Endpoints

| Route           | Purpose                                                              |
| --------------- | -------------------------------------------------------------------- |
| `GET /assess`   | Exercise page A+ embeds: one ZIP file input posting to `post_url`     |
| `POST /assess`  | Grade request from A+: registers the capability, then answers that the submission is accepted and waiting |
| `GET /health/live`, `GET /health/ready` | Container probes                             |

The `POST /assess` response carries the `status=accepted` and `wait=1` meta tags that A+ reads to
mark the submission as accepted and waiting for manual grading. Point the A+ exercise `service_url`
at the public URL that reaches this service's `/assess` route.

## Configuration

| Variable                                     | Required | Default    | Notes                                     |
| -------------------------------------------- | -------- | ---------- | ----------------------------------------- |
| `ADAPTER_APLUS_PUBLIC_KEY`                    | yes      |            | PEM `SubjectPublicKeyInfo` RSA key of the A+ instance, at least 2048 bits. Escaped newlines are accepted |
| `ADAPTER_APLUS_ORIGINS`                       | yes      |            | Comma-separated A+ origins the adapter may fetch from and render forms for |
| `ADAPTER_BACKEND_URL`                         | yes      |            | Hanami backend origin, for example `http://backend:8088` |
| `ADAPTER_MANUAL_GRADING_REGISTRATION_SECRET`  | yes      |            | Must match the backend's `MANUAL_GRADING_REGISTRATION_SECRET`, at least 32 UTF-8 bytes |
| `ADAPTER_APLUS_UID`                           | no       | aplus      | aplus-auth `UID` of the A+ instance. Tokens must carry it as issuer and subject |
| `ADAPTER_AUDIENCE`                            | no       |            | Audience pin. Requires a `TRUSTING_REMOTES` entry on the A+ side |
| `ADAPTER_MAX_ARCHIVE_BYTES`                   | no       | 20971520   | Matches the backend archive limit          |
| `ADAPTER_CAPABILITY_LIFETIME_DAYS`            | no       | 180        |                                            |
| `PORT`                                        | no       | 8090       |                                            |

## Development

```bash
./gradlew check        # spotless, detekt, unit and integration tests
./gradlew run          # requires the variables above
docker build -t hanami-adapter .
```

The registration payload shape is shared with the backend through
`test-fixtures/contracts/manual-grading-registration.json`. Both builds assert against it instead of
depending on each other.
