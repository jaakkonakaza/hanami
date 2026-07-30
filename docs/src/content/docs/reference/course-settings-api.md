---
title: Course settings JSON API
description: Read and replace Hanami course settings from scripts and administration tools.
---

Hanami exposes a versioned, teacher-only JSON interface for configuration
automation. Version 1 has one resource:

```text
/api/v1/courses/{courseId}/settings
```

Authenticate with an A+ API token belonging to a teacher of the configured
course. Keep the token outside scripts and shell history:

```bash
export HANAMI_URL=https://hanami.example.org
export APLUS_TOKEN='...'

curl --fail-with-body \
  -H "Authorization: Token $APLUS_TOKEN" \
  "$HANAMI_URL/api/v1/courses/123/settings"
```

`GET` returns the writable settings together with `revision`, `courseId`, and
the server-owned `tags` and `ltiLoginUrl` fields. Its `ETag` header contains the
same revision.

## Replace settings

`PUT` replaces every writable field. Start from a `GET` response, remove
`revision`, `courseId`, `tags`, and `ltiLoginUrl`, edit the remaining JSON, and
send the revision as a strong `If-Match` header:

```bash
curl --fail-with-body \
  -X PUT \
  -H "Authorization: Token $APLUS_TOKEN" \
  -H 'Content-Type: application/json' \
  -H 'If-Match: "4"' \
  --data-binary @course-settings.json \
  "$HANAMI_URL/api/v1/courses/123/settings"
```

The request object has these fields:

| Field                    | Type             | Notes                                                                    |
| ------------------------ | ---------------- | ------------------------------------------------------------------------ |
| `schemaVersion`          | integer          | Must be `1`.                                                             |
| `slug`                   | string           | Current lowercase URL slug. It must be sent unchanged.                   |
| `name`                   | string           | Non-empty course name.                                                   |
| `languages`              | string array     | At least one unique content language.                                    |
| `highlightLanguages`     | string array     | Unique supported syntax highlighters.                                    |
| `courseConfigUrl`        | string or `null` | HTTPS or HTTP course configuration URL.                                  |
| `templates`              | object           | `automaticExtensions`, `extensions`, and `excludedPathSegments`.         |
| `listed`                 | boolean          | Whether students can discover the course.                                |
| `visibleTagSlugs`        | string array     | Every slug must exist in the read-only `tags` list.                      |
| `graders`                | object array     | Each entry has `userId`, `languages`, `feedbackTags`, and `gradingTags`. |
| `manualGradingExercises` | integer array    | Unique positive A+ exercise ids.                                         |

Unknown fields are rejected. Hanami also rejects grader language or tag
references that are not configured, and verifies that every grader is current
A+ course staff. Refresh A+ tags and LTI metadata in the Hanami settings UI
before using newly created tags through this API.

The client sends `userId`, `languages`, `feedbackTags`, and `gradingTags` for
each grader. The server snapshots the grader's username, full name, email
address, and role from A+ during the write. Grader ids must be positive, and
the snapshotted role is `ASSISTANT` or `TEACHER`.

A successful `PUT` returns the updated resource and its new `ETag`. If another
writer changed the course, the request returns `412`. Fetch the current
document, reconcile the changes, and retry. Omitting `If-Match` returns `428`.

## Limits

The request body limit is 2 MB. The configuration also has these product
limits:

| Value                               | Maximum          |
| ----------------------------------- | ---------------- |
| Course name                         | 100 characters   |
| Each URL                            | 2,048 characters |
| Content languages                   | 20               |
| Syntax highlighters                 | 256              |
| A+ tags                             | 256              |
| Graders                             | 256              |
| Manual-grading exercises            | 2,048            |
| A+ tag name                         | 255 characters   |
| A+ tag description                  | 2,000 characters |
| A+ tag color                        | 64 characters    |
| Snapshotted grader username         | 255 characters   |
| Snapshotted grader full name        | 512 characters   |
| Snapshotted grader email address    | 320 characters   |
| Normalized UTF-8 JSON configuration | 1,750,000 bytes  |

Per-grader language and tag lists cannot exceed the corresponding course
limits. The 1,750,000-byte configuration limit leaves room for version
metadata and the response envelope below the frontend's 2 MB read limit.

## Errors

Version 1 errors always use one envelope. Validation errors include stable JSON
paths and machine-readable issue codes:

```json
{
  "error": {
    "code": "validation_failed",
    "message": "Request validation failed",
    "requestId": "9cb32531-bab4-4e8e-8887-30dd0d170945",
    "issues": [
      {
        "path": "$.visibleTagSlugs",
        "code": "invalid_value",
        "message": "visible tag is unknown"
      }
    ]
  }
}
```

Clients should branch on `error.code` and `issues[].code`, not the human-readable
messages. Relevant status codes are `400` for malformed or invalid input, `401`
for an invalid token, `403` when the caller does not teach the requested course,
`404` when a taught course has no Hanami configuration, `412` for a stale
revision, `413` for an oversized body, `415` for a non-JSON body, and `428` when
`If-Match` is missing.
