---
title: Code questions
description: How students ask about their own code, what course staff can see, and when uploads are deleted.
---

A code question is a small bundle of code a student uploads to ask for advice,
with the questions written directly beside the relevant lines. It is the only
content in Hanami that students create and edit themselves. Assistants and
teachers can read every active request in the course and delete any of them,
but cannot create or edit one.

## Ask a question about your code

This section describes what the student does. Staff can point students here
when explaining how to ask.

As a student, open the **Code questions** tab in your course and choose
**New code question**. The form asks for three things:

1. A **question title** of at most 120 characters, describing what you need
   help with.
2. How long to **keep files for**: 1, 7, 30, 90, or 180 days. The default is 180 days.
3. The **code files** themselves. They must be UTF-8 text files, chosen with
   the file picker. Hanami does not accept archives, and does not read files
   from your A+ submissions.

Submitting takes you into the workspace, where you write the questions. Select
the lines you want to ask about and a comment editor opens beside them, so
each question stays attached to the code it is about. You can also rename the
request, change its retention period, add more files, and remove files you no
longer need. There is always at least one file, so the last one cannot be
removed. Removing a file also removes the questions attached to it.

Your changes save as you work. If you have the same request open twice and
both copies try to save, Hanami keeps the first and tells the second that the
request changed.

Use **Copy share link** to give someone the address of a request. Only you and
the course staff can open it: another student who follows the link is told the
request does not exist.

## What course staff see

Assistants and teachers see one table of every active request in the course,
sorted by expiry date, with the student, the question title, the file and
question counts, and the dates. Opening a row shows the same workspace the
student sees, including the full contents of every uploaded file, with a link
to the student's A+ profile.

For staff the workspace is read-only. Hanami has no answer or comment field
for code questions, and it sends no email or notification about them, so
nobody is told when a request appears or when it is about to expire. Answer
the student through the course's usual communication channel, and check the
tab regularly if students are expected to use it. Staff can delete any request
in the course, which is the only staff action.

## Retention and deletion

The retention period starts when the files are uploaded, not when the request
was last edited. Changing the period later recalculates the deadline from the
original upload time, so editing a request never extends its life beyond the
period you choose.

When the period ends, the request disappears from every page immediately, for
the student and for staff alike. A background task then deletes the stored
files and questions, normally within a few minutes. Deletion is permanent:
Hanami keeps no copy, and an administrator cannot bring a request back.

:::caution[There is no reminder before a request expires]

Hanami does not warn students or staff that a request is about to be deleted.
If a discussion needs to outlive the retention period, copy what matters
somewhere else before the period ends, or choose a longer period up front.

:::

## Limits

Hanami limits uploads so that one course, or one student, cannot fill the
database. It refuses a request that exceeds a limit with an explanatory error
instead of truncating the upload.

| Scope       | Limit                                                                            |
| ----------- | -------------------------------------------------------------------------------- |
| Per request | 20 files, 512 KiB and 2000 lines per file, 100 questions, 10 000 characters each |
| Per student | 2 MiB of files, 512 KiB of question text, and 10 active requests in a course     |
| Per hour    | 20 MiB uploaded and 30 upload actions per student                                |

A course-wide file ceiling applies as well, and it is the one configurable
limit. The other limits are fixed. See
[Environment variables](/reference/environment-variables/#code-question-storage)
for the value.

## What Hanami stores

A code question stores the uploaded source code and the question text under
the student's A+ user id. The name and username staff see come from A+ at
read time. Hanami removes the stored content when the request expires. [Security model](/administration/security-model/) describes
the stored data in full.
