---
title: For assistants
description: Signing in, working the grading queue, annotating code, and marking assessments ready.
---

## Signing in

You can sign in one of two ways:

- **Via A+:** open Hanami from the Hanami item in the A+ course menu. You are
  signed in automatically. The first launch shows an A+ consent page. Tick
  _"automatically continue next time"_ to skip it on later launches.
- **Token paste:** copy the API token from your A+ profile page and paste it
  into Hanami's token prompt. Use this when the A+ course menu has no Hanami
  item, which means the automatic route is not configured for the course.

Both routes work the same way underneath. Hanami exchanges your personal A+
API token for an opaque browser session and keeps the encrypted token on the
server. You can only see what your own A+ account can access. The front page
lists every configured course where your token has an assistant or teacher
role.

## Work through your queue

An assignment appears in the queue after a teacher saves a
[rubric](/guides/teachers/#create-a-rubric) for it. Submissions are grouped
by student or group.

1. Open the course and choose **Grading**. Your queue contains the students or
   groups assigned to you.
2. Filter by status or search for a student or assignment. Open an entry to
   enter the grading workspace.
3. Work through the rubric categories. Select feedback phrases, adjust points
   when the presets do not fit, and annotate the relevant code or autograder
   feedback. [Annotate and assess](#annotate-and-assess) below explains these
   tools.
4. Open **Finalize** to review the total and the feedback the student will
   receive.
5. Leave the assessment as a draft if it needs more work. Choose **Mark ready**
   when a teacher can review and send it.

Each entry shows the submitted code, the tags of the A+ submission, and the
autograder output side by side. The same tags appear in the student list, and
the queue search matches tag names as well. Staff or an automatic grader can
add a tag in A+, so a tag can serve as a lightweight attention queue.

## Annotate and assess

Annotations attach to lines of the submitted code and can be linked to a
rubric category. To create one, select the code you want to comment on. Two
buttons appear: **Empty comment** starts a comment you write yourself, and
**Select phrase** attaches one of the rubric's preset phrases. The annotation
links to the category you have open. You can change or remove the link later.

Each category also has preset phrases with point changes. Selecting phrases
updates the category points. You can override the value when the presets do
not fit. Hanami builds the final feedback from the selected phrases and
annotations.

Changes autosave as a draft after you edit. The status in the navigation bar
shows when a save is pending or has failed. Wait for the save to complete
before you mark the assessment ready.

## Draft, ready, sent

Keep unfinished work as a **draft** and mark it **ready** when it is done. Only
a teacher can **send**, because the A+ grade API rejects assistants. A teacher
reviews ready work and sends it. The points and feedback then appear in A+ as
a new graded submission.

## Written feedback

Separate from per-exercise grading, you can write feedback documents for a
student. Open **Feedback**, select a student, and create a document. A document
can contain headings, comments, and pinned code files with annotations.

Choose **Email feedback** when the document is ready. You get a copy, replies
go to your address, and the document becomes visible in the student's
read-only Hanami view. If email is not configured, sending fails and the
document remains private to staff.

Each pinned file shows the tags of its exact A+ submission. This keeps flags
attached to the right version when a document contains files from multiple
submissions.

Each saved document has its own short URL, and every annotation and comment
has a **Copy link** action. The copied link points at that exact remark.
Opening it loads the document, reveals the file it belongs to, and scrolls to
the comment, which is handy for referring a colleague or the student to one
specific note.
