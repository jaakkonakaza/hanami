---
title: For teachers
description: Defining rubrics, reviewing assessments, and sending grades to A+.
---

As a teacher you do everything an [assistant](/guides/assistants/) does, plus
course setup, rubric editing, work distribution, and sending grades to A+.

## Set up a course

1. On the Hanami front page, choose **New course**.
2. Select an A+ course where you are a teacher. Start with an empty
   configuration or copy compatible settings from another Hanami course.
3. Review the name, URL slug, course languages, and syntax-highlighting
   languages.
4. Open the course's **Settings** tab to configure A+ tags, code templates,
   tag visibility, and the grading team.
5. Save the settings. The same tab has actions that fetch the A+ tag list
   and the code template catalog, and those actions read the saved
   configuration.

The [course configuration guide](/administration/course-configuration/)
explains each section and the order in which to configure it.

## Create a rubric

Open **Grading**, choose **Rubrics**, and select an assignment under **New
rubric**. An assignment enters the grading workflow after its rubric is saved.

For each rubric:

- Give it a title that graders can recognize in the queue.
- Add categories and set the maximum points for each category.
- Add reusable feedback phrases. A phrase can add or subtract points and can
  have text in every course language.
- Add an optional grade scale when the assignment uses one.
- Save the rubric, then open **Submissions** to check that the expected
  students or groups appear.

You can duplicate an existing rubric into another assignment when the
categories are similar, then edit the copy.

## Distribute grading work

Open **Grading** and choose **Submissions**. Select an assignment before
changing its distribution.

You can assign a student or group directly, or use **Auto-assign**. Automatic
assignment uses the grading languages and tag claims configured for each
grader in **Settings** under
[A+ tags and graders](/administration/course-configuration/#a-tags-and-graders).
A tag claim sends every student who carries the claimed A+ tag to that grader,
and it takes priority over language matching. Check the unassigned
count before grading starts, especially after changing the team or importing
new A+ tags.

The **Overview** page shows progress by assignment and grader. Use it to find
unassigned work, drafts that have stalled, and assessments waiting to be sent.

## Reviewing and sending

Assessments move through three states: **draft**, **ready**, and **sent**.
Assistants and teachers write drafts and mark them ready. Sending is
teacher-only, because the A+ grade API itself rejects assistants.

Review a ready assessment in the workspace before sending it, or use
**Submissions** to send one ready row or all ready assessments for the selected
assignment. A send cannot be undone or edited in Hanami. Handle corrections in
A+ according to the course's grading policy.

Sending posts a **new graded submission** to A+ via the teacher submissions
API, carrying the points and the assembled feedback text. Grading in A+ is
asynchronous but typically completes in seconds. A+ remains the system of
record for official points.

:::caution[A+ constraints to know]

- The grade API is **teacher-only**: assistants get a 403 from A+ itself,
  which is why the ready-then-send flow exists.
- Under A+ **best-grade** mode, a manual grade _lower_ than an existing
  autograde does not become the official points. A+ keeps the best
  submission's grade.
- The teacher submissions API does not create an A+ student notification.
  Announce released grades through the course's normal communication channel
  when students need a prompt to check their feedback.

:::

## Exercises without submissions

A+ teacher-graded `noSubmission` exercises (e.g. essays or project work graded
outside A+) have nothing to download or annotate. Hanami grades these
rubric-only, against the course's student list instead of a submission queue.
Sending works the same way.

## Exercises graded only in Hanami

An operator can route an exercise so that A+ waits for Hanami's grade instead
of grading at submission time. Students see the submission as waiting for
manual grading, and Hanami hides the autograder panel because there is no
automatic feedback to show. Sending differs in these ways:

- The grade lands on the **student's existing submission**, changing it from
  waiting to graded, and A+ does not create an extra graded submission.
- The grade is bound to the exact archive A+ stored, so it reaches that
  submission only. When a student submits again, grade the new submission.
- Grading has a deadline: the operator configures how long a waiting submission
  stays gradable, 180 days by default. After that the send fails. To recover,
  send the submission to the exercise service again from A+, which makes it
  gradable again
  ([re-registering a submission](/administration/manual-grading/#re-registering-a-submission)).
- If a send does not complete, send **the same assessment** again. Hanami
  resumes the delivery it already started, and refuses a retry whose points or
  feedback changed in between.
- **Grade sent, status not updated** means A+ has the grade but Hanami did not
  record it. Send again. Hanami checks A+ and updates the status without
  publishing the grade twice.

Setting these exercises up is an administration task, described in
[manual grading](/administration/manual-grading/).

## Written feedback and email

Beyond per-exercise grading, staff can write feedback documents (titles,
comments, code annotations) per student and email a feedback document to the
student, with the sender copied and set as reply-to. Emailing a document also
marks it shared, making it visible to the student in Hanami's read-only
student view.

Email is available only when the deployment has SMTP configured. If the send
action is unavailable, ask the Hanami operator to check the
[email settings](/reference/environment-variables/#feedback-email-delivery).
