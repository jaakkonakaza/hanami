---
title: Manual grading
description: Route an A+ exercise through Hanami so staff grade it and A+ waits for the result.
---

Deferred manual grading turns an A+ exercise into work that Hanami owns. A+
calls the assess adapter as the exercise service instead of an autograder: the
adapter verifies the signed request, reads what the student actually submitted,
and registers an encrypted callback capability with the Hanami backend. A+ then
shows the submission as waiting for grading. When a teacher later sends the
assessment, Hanami spends that capability and the grade lands on the submission
the student already made. The [security model](/administration/security-model/)
describes what each capability is bound to, and which risks the callback path
accepts.

Setting this up involves three roles: the Hanami operator configures the
adapter and the shared secrets, the A+ site administrator supplies the
instance's signing key, and the course teacher owns the exercise and its
rubric. Work through the sections in order.

If students can submit before Hanami has claimed the exercise, the adapter
rejects every submission. Claiming an exercise means both pointing its service
URL at the adapter and flagging it in Hanami, as the sections below describe.
Keep the exercise hidden from students until the test submission in the last
section succeeds.

## What you need

- The deferred manual grading secrets configured on the backend.
- The A+ assess adapter deployed behind the public edge.
- The A+ instance's aplus-auth public key, from its site administrator.
- A teacher account on the A+ course, and the A+ rights needed to change the
  exercise's service URL.

## Enable deferred manual grading

The backend keeps callback capabilities encrypted and authenticates the
adapter with a shared secret. Set `MANUAL_GRADING_ENCRYPTION_KEY`,
`MANUAL_GRADING_REGISTRATION_SECRET`, and `MANUAL_GRADING_CALLBACK_ORIGINS` as
described under
[deferred manual grading](/reference/environment-variables/#deferred-manual-grading).
The allowlist must contain the origin of the A+ instance that owns the grader
callback, for example `https://plus.example.com`. The backend refuses to start
with manual grading enabled while the allowlist is empty.

These routes stay private. Nothing about this feature requires publishing
`/api/internal/manual-grading`, and the edge must not proxy it. See
[reaching the intake endpoint](/reference/environment-variables/#reaching-the-intake-endpoint).

## Deploy the adapter

Ask the A+ site administrator for the public half of the key that A+ signs
service requests with. On the A+ instance it is the `PUBLIC_KEY` entry of the
`APLUS_AUTH_LOCAL` settings, a PEM `SubjectPublicKeyInfo` RSA key. The adapter
verifies every request against exactly that key and answers `401` to anything
else, so an A+ instance that does not sign service requests cannot use this
route.

A signature alone does not say who sent the request, because A+ signs a token
with the same key for any logged-in user who asks its remote authenticator.
The adapter therefore also requires the token to name the A+ instance itself
as both issuer and subject. Set `ADAPTER_APLUS_UID` to the instance's UID,
which is `aplus` unless the site administrator changed `APLUS_AUTH["UID"]`.
That default configuration is enough for an A+ instance where the adapter is
the only exercise service.

On an instance that hosts other exercise services, pin the adapter to an
audience of its own. A pinned adapter is one with `ADAPTER_AUDIENCE` set, and
it accepts only tokens that A+ minted for that audience, so a token minted for
another service cannot be replayed here. A pinned adapter answers `401` until
A+ stamps the new audience, so follow this order:

1. Ask the A+ site administrator to map the adapter's URL to a UID of its own
   in `TRUSTING_REMOTES`.
2. Set `ADAPTER_AUDIENCE` to that UID and restart the adapter.

The development stack runs this pinned configuration and serves as a working
example: `aplus/test-course/aplus-local-settings.py` maps the adapter to
`hanami-adapter`, and `.env.dev` sets the matching `ADAPTER_AUDIENCE`.

The adapter also needs to know which origins belong to A+. Set
`ADAPTER_APLUS_ORIGINS` to cover both:

- Always include the origin A+ sends its callbacks on, its `SERVICE_BASE_URL`.
- Add the origin students see, its `BASE_URL`, when it differs from the
  callback origin.

The adapter fetches nothing outside that list, so it cannot be pointed at a
service inside the deployment network.

Configure the adapter's variables as listed under the
[A+ assess adapter](/reference/environment-variables/#a-assess-adapter), then
start the stack with both profiles:

```sh
docker compose --profile edge --profile adapter up -d --build
```

Compose supplies the backend URL, the port, and the registration secret, so the
secret has a single definition site. The adapter is not published on a host
port: A+ reaches it only through the edge, at `https://{HANAMI_HOST}/assess`.

Confirm the route before configuring anything in A+. An unsigned request must
be refused:

```sh
curl -o /dev/null -w '%{http_code}\n' https://hanami.example.com/assess
```

The expected response is `401` with an empty body. A `502` means the adapter
container is not running, and a page from the Hanami frontend means the edge
route is missing.

## Point the A+ exercise at the adapter

The exercise must be a submittable A+ exercise whose service URL is the
adapter's route:

```
https://hanami.example.com/assess
```

There are two ways to set the service URL:

- For a course built from an A+ course configuration, set the exercise's `url`
  value to the adapter's route. In a course written with the A+ RST tools,
  this means giving the exercise's `submit` directive a `:url:` option that
  points at the adapter. Remove any `:config:` option that points at a grader
  exercise. Then rebuild the course.
- A teacher can also set **Service URL** on the exercise in the A+ course edit
  views. The next course build restores whatever the course configuration
  declares, so treat this as a temporary override and put the URL in the
  course configuration as well.

Keep the exercise's maximum points equal to the maximum of the Hanami rubric.
Hanami refuses to send an assessment once the A+ maximum and the rubric
disagree.

The adapter renders one file input that accepts a single ZIP archive, and it
rejects a grade request carrying anything else. A+ stores the student's upload,
posts the stored bytes to the adapter, and marks the submission as waiting once
the adapter has registered it. A+ records no points at submission time.

The upload page carries a fifteen-minute cache stamp, so A+ serves it from its
own exercise cache instead of calling the adapter for every student who opens
the chapter. A+ revalidates once the stamp expires. When the adapter's page
has not changed since the adapter last started, the adapter answers with a
not-modified status and A+ keeps its copy.

## Flag the exercise in Hanami

Add the A+ exercise id to the course's `manualGradingExercises`. The id is the
number in the exercise's A+ edit URL, and in its `/api/v2/exercises/{id}/`
address. Two things depend on the flag:

- The adapter's registration is refused for an exercise that no configured
  course claims, so submissions error until the flag exists.
- Sending an assessment for an unflagged exercise posts a **new graded
  submission** to A+ instead of grading the student's own submission.

The flag also changes the grading workspace: for a flagged exercise Hanami
hides the A+ autograder panel and the automatic grade, because the adapter
answers with an intake receipt instead of feedback.

The Hanami settings UI does not edit this field directly. Use either path:

- In **Settings**, export the configuration as JSON, add the exercise id to
  `manualGradingExercises`, and import the file again.
- Or send the field through the
  [course settings JSON API](/reference/course-settings-api/).

A course may flag at most 2,048 exercises.

## Verify with a test submission

Submit a small ZIP archive to the exercise as a test student. In A+ the
submission page should report that the submission is waiting for manual
grading, and the exercise should show no points.

Then list the registered capability from inside the deployment. The commands
below reach the backend on its host port, which Compose binds to loopback as
`BACKEND_PORT`, `8088` by default. The registration secret travels only as a
header. Keep it out of scripts and shell history.

```sh
export HANAMI_MANUAL_SECRET='...'

curl --fail-with-body \
  -H "X-Hanami-Manual-Grading-Secret: $HANAMI_MANUAL_SECRET" \
  'http://127.0.0.1:8088/api/internal/manual-grading/capabilities?courseId=123&exerciseId=456'
```

`courseId` is the A+ course id, `exerciseId` the A+ exercise id. The response
lists capability metadata without the capability itself:

```json
{
  "items": [
    {
      "registrationKey": "live:123:456:78901",
      "courseId": 123,
      "courseRevision": 7,
      "exerciseId": 456,
      "submissionId": 78901,
      "archiveSha256": "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
      "filename": "signal-lost.zip",
      "submitterIds": [4242],
      "origin": "LIVE",
      "state": "ACTIVE",
      "expiresAtMillis": 1793404800000
    }
  ]
}
```

A live A+ submission always has `origin` `LIVE` and, before any send, state
`ACTIVE`. `exerciseId` is optional, and large courses page with `limit` and the
returned `nextCursor`.

Grade the test submission in Hanami and send it. A+ should show the points and
the composed feedback on that same submission, and the capability's state
becomes `COMPLETED`.

Remove the test capability afterwards. Deleting is also how a submission whose
grade was already spent is re-opened for another send.

```sh
curl --fail-with-body -X DELETE \
  -H "X-Hanami-Manual-Grading-Secret: $HANAMI_MANUAL_SECRET" \
  'http://127.0.0.1:8088/api/internal/manual-grading/capabilities/78901?courseId=123&exerciseId=456'
```

The response reports how many rows were deleted. While a delivery is in
flight, the request returns `409` with the code
`manual_grading_publication_in_progress`. Wait for the send to settle instead
of retrying the delete.

## Re-registering a submission

A+ staff can send a stored submission to the exercise service again, per
submission or through the exercise's mass regrade. The adapter registers it once
more, which is the repair path for a submission whose capability was lost,
expired, or registered before the exercise was flagged. The student does not
have to submit anything.

Prefer the mass regrade's **incomplete submissions** option. It covers exactly
the submissions that need repairing and skips the ones Hanami has already
graded. Regrading everything would send the graded submissions back to the
adapter as well, and the adapter refuses each of them with a staff error mail.

Re-registration replaces a capability that has not been delivered. Once a
delivery is under way or the grade has been sent, Hanami keeps the pinned
capability and answers the adapter with a conflict, and the adapter answers A+
with a conflict in turn. A+ reports that as a service error and leaves the
submission exactly as it was, so a mass regrade over a partly graded exercise
re-registers what is still ungraded and keeps the points of everything already
sent. Delete the capability first if a sent submission really has to be
re-opened.

## How failures reach the student

An unsigned or wrongly signed request is the only case the adapter answers with
`401`, and a conflicting re-registration is the only case it answers with `409`.
Every other failure returns an ordinary page that omits the accepted marker,
which makes A+ mark the submission as errored so the student can submit again.
The page tells the student to resubmit and shows a request reference. The same
reference appears in `docker compose logs adapter` next to the reason.

The status code carries that difference on purpose. A+ updates a submission only
from a page it received with a success status, so an error page is what marks a
submission errored, and a `401` or `409` is what leaves its state and points
untouched.

Neither the capability nor the registration secret appears in adapter logs,
error pages, or exception traces, so diagnosis works from the reference and the
reason text.

## Troubleshooting

A teacher usually sees only a generic send failure. The one named message a
teacher can see is the reconciliation warning, **Grade sent, status not
updated**, which the table below covers under `RECONCILIATION_REQUIRED`. The
codes below come from the backend response and its log line, both
carrying the request id, so match a teacher's report to the log by time and
student. An undelivered callback answers `manual_grading_failed` (`502`), which
the workspace shows as an unconfirmed send. Retrying the unchanged assessment
is always safe.

| Symptom                                                                                               | What it means                                                                                                                                                                                     | What to do                                                                                                                                                                               |
| ----------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Every submission errors, and the adapter logs a rejected unauthenticated A+ request                   | The JWT failed verification: `ADAPTER_APLUS_PUBLIC_KEY` is not the public half of the A+ signing key, is not a PEM `SubjectPublicKeyInfo` RSA key of at least 2048 bits, or the token is expired. | Re-read the key from the A+ instance's `APLUS_AUTH_LOCAL` settings, keep the `\n` escapes intact, and restart the adapter. Check that the A+ and adapter clocks agree.                   |
| The adapter logs a rejected request whose issuer, subject, or audience is wrong                       | `ADAPTER_APLUS_UID` is not the instance's `APLUS_AUTH["UID"]`, or `ADAPTER_AUDIENCE` is set to a UID the instance does not map the adapter URL to.                                                | Read both from the A+ settings. Leave `ADAPTER_AUDIENCE` unset until the adapter URL has an entry in the instance's `TRUSTING_REMOTES`.                                                  |
| Submissions error and the adapter logs that a URL is not on a configured A+ origin                    | `ADAPTER_APLUS_ORIGINS` misses the origin the A+ instance builds its callbacks or its form actions from.                                                                                          | Add the missing origin, scheme and host and port only, and restart the adapter. An instance that separates `SERVICE_BASE_URL` from `BASE_URL` needs both.                                |
| Submissions error and the adapter logs that the intake did not finish in time                         | The A+ or backend calls the adapter makes for one submission did not fit in the adapter's 12-second intake budget, which sits under A+'s 15-second exercise service timeout.                      | Find the slow upstream from the timings in the log. The budget exists to fail before A+ gives up, so the slow call is the problem to fix.                                                |
| A regraded submission shows a connection error in A+, and its points are unchanged                    | The adapter answered `409`: Hanami is delivering that submission's grade or has already sent it.                                                                                                  | Nothing, for a submission whose grade is already in A+. Delete the capability first if the submission really has to be re-opened for another send.                                       |
| Submissions error and the backend logs that a callback URL origin is not allowed                      | `MANUAL_GRADING_CALLBACK_ORIGINS` does not contain the A+ origin that owns the grader callback.                                                                                                   | Add that origin, scheme and host and port only with no path, and restart the backend.                                                                                                    |
| Submissions error and the backend answers the adapter with `403`                                      | The registration secret does not match on both sides.                                                                                                                                             | Under Compose the adapter derives it from `MANUAL_GRADING_REGISTRATION_SECRET`. An adapter run outside Compose needs `ADAPTER_MANUAL_GRADING_REGISTRATION_SECRET` set to the same value. |
| Submissions error and the backend answers `manual_grading_exercise_not_found`                         | No configured course flags the exercise.                                                                                                                                                          | Add the A+ exercise id to `manualGradingExercises`, then re-register the affected submissions from A+.                                                                                   |
| Submitting a large archive fails, or the edge answers `413`                                           | The archive is above `ADAPTER_MAX_ARCHIVE_BYTES`, or above the edge's `ADAPTER_EDGE_MAX_BODY_BYTES` relay cap.                                                                                    | Raise both, keeping the edge cap above the archive limit, or tell the course to bound submission size.                                                                                   |
| Sending fails with `manual_grading_expired` (`410`)                                                   | The capability outlived `ADAPTER_CAPABILITY_LIFETIME_DAYS`, so Hanami will not deliver onto it.                                                                                                   | Send the submission to the exercise service again from A+, which registers a fresh capability. Raise the lifetime for courses with long grading periods.                                 |
| Sending fails with `manual_grading_conflict` and a message about the archive, submitters, or exercise | What A+ reports for the submission no longer matches the registration, for example after its group membership changed.                                                                            | Send the submission to the exercise service again from A+ so the adapter re-registers it, then send the assessment.                                                                      |
| Sending fails with `manual_grading_conflict` about an unchanged assessment                            | A delivery is being resumed and the assessment was edited in between. The retry is pinned to the payload that was already posted.                                                                 | Restore the assessment to what was sent, or delete the capability and register a new submission.                                                                                         |
| Hanami reports **Grade sent, status not updated** (`RECONCILIATION_REQUIRED`)                         | A+ accepted the callback but did not confirm the grade in time, or the send claim was lost after delivery started. The grade may already be in A+.                                                | Send the same assessment again without editing it. Hanami checks A+ and records the sent state without publishing twice.                                                                 |
| Sending fails with `manual_grading_disabled`                                                          | The backend runs without the manual grading secrets.                                                                                                                                              | Configure them and restart the backend, or unflag the exercise if the deployment does not run this route.                                                                                |

An operator can always inspect the current state of a submission with the
capability listing above. `ACTIVE` means the grade has not been delivered,
`SENDING` and `CONFIRMING` mean a delivery is in flight and pinned to one
payload, and `COMPLETED` means the grade reached A+.
