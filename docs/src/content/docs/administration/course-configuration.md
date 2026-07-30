---
title: Course configuration
description: Add an A+ course to Hanami and configure its languages, templates, tags, and grading team.
---

Each Hanami course points to one course on the deployment's configured A+
instance. A teacher creates and maintains the configuration. Assistants can
use the course but cannot change its settings.

## Add a course

1. Sign in with the A+ account that teaches the course.
2. On the Hanami front page, choose **New course**.
3. Select the A+ course. Hanami lists only courses you teach that are not
   already configured.
4. Create an empty configuration or copy compatible settings from another
   Hanami course.
5. Review the draft, then choose **Create**.

To copy, select the source course in step 4. Hanami then fills the draft
automatically with that course's languages, template settings, visible tags,
and graders. Hanami omits tags and staff that do not exist in the target
course and reports what it left out. You can still edit the draft before
choosing **Create**.

The course's URL slug is fixed after creation. The display name and other
settings remain editable.

## Configure the course

Open the course's **Settings** tab. Work through the sections in this order:

| Section        | Configure                                                                                                         |
| -------------- | ----------------------------------------------------------------------------------------------------------------- |
| General        | Display name, course languages, default language, syntax highlighting, and whether the course is publicly listed. |
| Integration    | A+ course structure URL and the discovered A+ sign-in status.                                                     |
| Code templates | Which starter-code files Hanami retains and uses to mark unchanged lines during review.                           |
| Tag visibility | Which A+ tags assistants may see. Teachers always see every snapshotted tag.                                      |
| Graders        | Grading team, grading languages, feedback ownership tags, and grading claim tags.                                 |

Save changes before refreshing A+ tags, refreshing the template catalog, or
opening an import dialog. If someone else saves first, Hanami discards your
unsaved edits and loads their newer revision into the form. Make your changes
again on top of it and save.

### Languages and highlighting

The first course language is the default for rubric phrases and composed
feedback. A grader's languages must match values from this list exactly.

Syntax-highlighting languages control which Shiki grammars Hanami loads for
submitted files. An empty selection keeps the files readable as plain text.
When automatic extension selection is enabled, described under
[course structure and code templates](#course-structure-and-code-templates),
this selection also decides which source extensions Hanami retains from
template archives.

### Course structure and code templates

In the **Integration** section, set the A+ course structure URL to the JSON
published with the A+ course. Hanami uses the structure to map assignments
into modules and to discover template archives. The template settings
themselves live in the **Code templates** section.

When the cached template manifest is older than six hours, Hanami starts one
background refresh and continues serving the cached catalog for up to 24
hours. Teachers can also choose **Refresh catalog** in Settings. A catalog
refresh reads metadata only. Hanami downloads a module archive when a mapped
assignment is opened for review.

Template archives are stored in Postgres after download. The configured source
extensions and excluded path segments decide which files are retained. To
retain no template files, turn off automatic extension selection and leave the
manual extension list empty.

The structure JSON and its template catalog have these maximums:

| Field                          | Maximum          |
| ------------------------------ | ---------------- |
| Structure JSON size            | 5 MiB            |
| Modules                        | 512              |
| Mapped exercises               | 2,048            |
| Language mappings per exercise | 20               |
| Language mappings in total     | 10,000           |
| Course id length               | 64 characters    |
| Course and module name length  | 255 characters   |
| URL length                     | 2,048 characters |
| Version length                 | 21 characters    |
| Language code length           | 64 characters    |

The ids, names, URLs, versions, and language codes must not be blank. A
malformed or oversized catalog replaces
the cached catalog with an error state, so an outdated template mapping is
never presented as current. A network failure keeps a previously valid catalog
available until its 24-hour maximum age.

:::note[Private course URLs]
Hanami rejects course structure and module archive URLs on private or loopback
hosts. The local development stack can opt out with
`ALLOW_PRIVATE_COURSE_CONFIG_URL=true`. Never use that setting in production.
:::

### A+ tags and graders

Choose **Refresh from A+** after adding or changing course tags in A+. The
refresh also updates the course's
[LTI launch URL](/administration/sign-in-lti/). If the `Hanami` menu item was
removed in A+, the status changes to not configured.

Add graders by exact email address. Hanami asks A+ to resolve the address, then
stores the A+ user id instead of the email. For each grader:

- Grading languages steer automatic assignment for students carrying a
  matching language tag.
- Feedback ownership tags decide which students appear in that grader's
  feedback work.
- Grading claim tags reserve matching grading work for that grader and take
  priority over language matching.

After changing tags or graders, open **Grading**, choose **Submissions**, and
check the unassigned count for each rubric-backed assignment (an assignment
with a Hanami rubric).

## Import and export

The Settings page can transfer the complete configuration as JSON or only the
grader list as semicolon-separated CSV. JSON import replaces all editable
settings. Both CSV import and CSV export use this header:

```text
email;languages;feedbackTags;gradingTags
```

Use the [course settings JSON API](/reference/course-settings-api/) for
supported automation. The API reference documents the complete writable
schema, optimistic concurrency, validation errors, and the advanced
`manualGradingExercises` field. [Manual grading](/administration/manual-grading/)
explains what flagging an exercise there sets up.

## One A+ instance per deployment

Every configured course must exist on the A+ instance selected by
`APLUS_BASE_URL`. Hanami lists a stored course as unavailable when it cannot be
found on that instance. Run separate Hanami deployments for courses hosted by
different A+ instances.
