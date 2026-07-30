---
title: What is Hanami?
description: Code feedback and grading for courses on the A+ LMS.
slug: introduction
---

Hanami is a code feedback and grading tool for courses running on the
[A+ LMS](https://apluslms.github.io/). Course staff use it to read student
submissions, annotate code, assess work against per-exercise rubrics, and send
the resulting points and feedback back to A+.

A+ remains the system of record for courses, submissions, and grades. Hanami
stores its own grading data, such as course configuration, rubrics,
in-progress assessments, and feedback documents. The
[security model](/administration/security-model/) lists everything Hanami
stores.

## Sign-in and access

Staff sign in by pasting their personal A+ API token or automatically through
an A+ course menu item ([Sign-in and LTI](/administration/sign-in-lti/)).
Every request to A+ uses the signed-in user's own token, so Hanami has only
the access that A+ grants that user. Ktor encrypts the token in Postgres. The
browser receives a random session identifier with no embedded credentials.

## The grading workflow

- Teachers define **rubrics** per exercise: categories with maximum points and
  preset phrases carrying point changes, in each course language.
- Grading happens in a **queue** per exercise. Each entry groups a student
  or group with their submissions, submitted code, and autograder output.
  Graders can link annotations to rubric categories, select preset phrases,
  and override the calculated category points.
- Assistants and teachers save **drafts** and mark assessments **ready**. Only
  a teacher can **send**. Sending posts a new graded submission to A+ with the
  points and the assembled feedback text.

The [teacher](/guides/teachers/) and [assistant](/guides/assistants/) guides
cover the workflow in detail.

## Where to start

- If you grade student work, start with the
  [assistant guide](/guides/assistants/).
- If you configure courses, rubrics, or grading assignments, use the
  [teacher guide](/guides/teachers/).
- If you operate Hanami, follow [Deployment](/administration/deployment/) and
  [Course configuration](/administration/course-configuration/).
- If you contribute code, choose a development loop in
  [Getting started](/development/getting-started/). Hanami is a SvelteKit
  frontend and a private Ktor API on Postgres, mapped in
  [Architecture](/development/architecture/). For realistic manual QA, use the
  [local Test Course](/development/local-aplus/).
