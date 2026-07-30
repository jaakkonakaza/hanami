#!/usr/bin/env python3
"""Verify the generated fixture through A+ and Hanami's public APIs."""

from __future__ import annotations

import argparse
import base64
import collections
import json
import os
import urllib.parse
import urllib.request
from pathlib import Path

from hanami_file_refs import file_key
from hanami_frontend_api import fixture_token, open_url, request_headers
from hanami_source_excerpts import normalized_lines, selected_text
from materialize_templates import (
    INCOMPLETE_DRAFT,
    RUBRIC_ALIASES,
    RUBRIC_FREE_ALIASES,
    SEEDED_ASSESSMENT_STATUSES,
    SEEDED_CATEGORY_COMMENTS,
    SEEDED_FEEDBACK_LANGUAGES,
    SEEDED_GENERAL_FEEDBACK,
    list_staff_documents,
    normalized_mean_points,
    numeric_scale_grades,
    rubric_plan,
    request_status,
    seeded_assessment_status,
    seeded_matrix_points,
    seeded_override_points,
    seeded_target_points,
)


def request_json(url: str, token: str | None = None, token_origin: str | None = None):
    request = urllib.request.Request(url, headers=request_headers(url, token, token_origin))
    with open_url(request) as response:
        return json.load(response)


def manual_capabilities(hanami: str, secret: str, course_id: int, exercise_id: int) -> list[dict]:
    rows: list[dict] = []
    cursor = None
    while True:
        query = {"courseId": course_id, "exerciseId": exercise_id, "limit": 200}
        if cursor is not None:
            query["cursor"] = cursor
        request = urllib.request.Request(
            f"{hanami}/api/internal/manual-grading/capabilities?{urllib.parse.urlencode(query)}",
            headers={"X-Hanami-Manual-Grading-Secret": secret},
        )
        with open_url(request) as response:
            page = json.load(response)
        rows.extend(page["items"])
        cursor = page["nextCursor"]
        if cursor is None:
            return rows


def aplus_page(url: str, token: str) -> list[dict[str, object]]:
    rows = []
    token_origin = url
    while url:
        page = request_json(url, token, token_origin)
        if isinstance(page, list):
            return page
        rows.extend(page.get("results", []))
        url = page.get("next")
    return rows


def grading_queue_entries(
    hanami: str,
    course_id: int,
    exercise_id: int,
    token: str,
) -> list[dict[str, object]]:
    entries = []
    cursor = None
    seen_cursors = set()
    filtered_total = None
    while True:
        query = {"limit": 50}
        if cursor is not None:
            query["cursor"] = cursor
        page = request_json(
            f"{hanami}/internal/frontend/courses/{course_id}/grading/{exercise_id}/queue"
            f"?{urllib.parse.urlencode(query)}",
            token,
        )
        page_total = page["filteredTotal"]
        if filtered_total is None:
            filtered_total = page_total
        assert page_total == filtered_total, (page_total, filtered_total)
        entries.extend(page["entries"])
        cursor = page["nextCursor"]
        if cursor is None:
            break
        assert cursor not in seen_cursors, cursor
        seen_cursors.add(cursor)
    assert len(entries) == filtered_total, (len(entries), filtered_total)
    return entries


def all_strings(value: object):
    if isinstance(value, str):
        yield value
    elif isinstance(value, dict):
        for item in value.values():
            yield from all_strings(item)
    elif isinstance(value, list):
        for item in value:
            yield from all_strings(item)


def verify_people(root: Path) -> None:
    people = json.loads((root / "fixtures/people.json").read_text(encoding="utf-8"))
    students = people["students"]
    graders = people["graders"]
    assert len(students) == 100
    assert len(graders) == 10
    assert collections.Counter(student["language"] for student in students) == {
        "en": 40,
        "fi": 40,
        "sv": 20,
    }
    owner_slugs = {grader["tag"] for grader in graders}
    ownership = collections.Counter()
    for student in students:
        owners = owner_slugs.intersection(student["tags"])
        assert len(owners) == 1
        ownership.update(owners)
    assert set(ownership.values()) == {10}
    assert {"bo", "leo", "ana"}.issubset({tag for student in students for tag in student["tags"]})


def verify_students(runtime: dict[str, object], aplus: str, root: Path) -> None:
    people = json.loads((root / "fixtures/people.json").read_text(encoding="utf-8"))
    expected_usernames = {student["username"] for student in people["students"]}
    expected_numbers = {student["studentNumber"] for student in people["students"]}
    rows = aplus_page(
        f"{aplus}/api/v2/courses/{runtime['courseId']}/students/?limit=500",
        fixture_token("HANAMI_FIXTURE_TEACHER_TOKEN"),
    )
    assert len(rows) == 100, len(rows)
    assert {row["id"] for row in rows} == set(runtime["students"].values())
    if all(row.get("username") for row in rows):
        usernames = {row["username"] for row in rows}
        assert usernames == expected_usernames, sorted(
            usernames.symmetric_difference(expected_usernames)
        )[:10]
    else:
        numbers = {row.get("student_id") for row in rows}
        assert numbers == expected_numbers, sorted(
            value for value in numbers.symmetric_difference(expected_numbers) if value
        )[:10]


def verify_lti(runtime: dict[str, object], aplus: str, hanami: str) -> None:
    courses = request_json(f"{hanami}/internal/frontend/courses/all")
    course = next(item for item in courses["courses"] if item["id"] == runtime["courseId"])
    assert course["ltiLoginUrl"] == runtime["ltiLoginUrl"]
    with urllib.request.urlopen(f"{aplus}/test-course/master/", timeout=30) as response:
        page = response.read().decode()
    assert f'href="/test-course/master/lti-login/' in page
    assert ">Hanami</span>" in page


def verify_revision_history(runtime: dict[str, object], aplus: str) -> None:
    exercise_id = runtime["exercises"]["py-data-pipeline"]
    submissions = aplus_page(
        f"{aplus}/api/v2/exercises/{exercise_id}/submissions/?limit=500",
        fixture_token("HANAMI_FIXTURE_TEACHER_TOKEN"),
    )
    fixture_students = set(runtime["students"].values())
    by_student = collections.defaultdict(list)
    grades = set()
    maximum = None
    for brief in submissions:
        submission = request_json(
            f"{aplus}/api/v2/submissions/{brief['id']}",
            fixture_token("HANAMI_FIXTURE_TEACHER_TOKEN"),
            aplus,
        )
        submitters = [item["id"] for item in submission["submitters"]]
        if len(submitters) != 1 or submitters[0] not in fixture_students:
            continue
        by_student[submitters[0]].append(submission)
        grades.add(submission["grade"])
        maximum = submission["exercise"]["max_points"]
    assert set(by_student) == fixture_students
    assert 0 in grades and maximum in grades and any(0 < grade < maximum for grade in grades)
    assert any(
        sorted(rows, key=lambda row: row["submission_time"])[-1]["grade"]
        < max(row["grade"] for row in rows)
        for rows in by_student.values()
    )


PAIR_ASSIGNMENT_ALIASES = ("py-inventory-rules", "scala-domain-model", "mixed-incident-console")


def verify_pair_submissions(runtime: dict[str, object], aplus: str) -> None:
    students = runtime["students"]
    pair_member_ids = {students[f"student{index:03d}"] for index in range(81, 101)}
    fixture_students = set(students.values())
    for alias in PAIR_ASSIGNMENT_ALIASES:
        exercise_id = runtime["exercises"][alias]
        submissions = aplus_page(
            f"{aplus}/api/v2/exercises/{exercise_id}/submissions/?limit=500",
            fixture_token("HANAMI_FIXTURE_TEACHER_TOKEN"),
        )
        pair_groups = set()
        solo_ids = set()
        for brief in submissions:
            submission = request_json(
                f"{aplus}/api/v2/submissions/{brief['id']}",
                fixture_token("HANAMI_FIXTURE_TEACHER_TOKEN"),
                aplus,
            )
            submitters = tuple(sorted(item["id"] for item in submission["submitters"]))
            if not set(submitters) <= fixture_students:
                continue
            if len(submitters) == 2:
                pair_groups.add(submitters)
            else:
                assert len(submitters) == 1, (alias, submitters)
                solo_ids.add(submitters[0])
        assert len(pair_groups) == 10, (alias, sorted(pair_groups))
        assert {member for pair in pair_groups for member in pair} == pair_member_ids
        assert solo_ids == fixture_students - pair_member_ids


# Mirrors the assessment plan in materialize_templates.py: nine seeded examples
# per rubric exercise, with one draft left deliberately incomplete.
SEEDED_EXAMPLES_PER_STATUS = 3
SEEDED_EXAMPLES = len(SEEDED_ASSESSMENT_STATUSES)


def verify_rubrics(runtime: dict[str, object], hanami: str) -> None:
    token = fixture_token("HANAMI_FIXTURE_STAFF_TOKEN")
    course_id = runtime["courseId"]
    for alias, expected in rubric_plan().items():
        exercise_id = runtime["exercises"][alias]
        actual = request_json(
            f"{hanami}/internal/frontend/courses/{course_id}/rubrics/{exercise_id}",
            token,
        )
        assert actual["title"] == expected["title"], (alias, actual["title"])
        assert actual["type"] == expected["type"], (alias, actual["type"])
        assert actual["aggregation"] == expected["aggregation"], (
            alias,
            actual["aggregation"],
        )
        maximum = (
            actual["outputMaxPoints"]
            if actual["aggregation"] == "average"
            else sum(category["maxPoints"] for category in actual["categories"])
        )
        expected_maximum = (
            expected["outputMaxPoints"]
            if expected["aggregation"] == "average"
            else sum(category["maxPoints"] for category in expected["categories"])
        )
        assert maximum == expected_maximum, (alias, maximum, expected_maximum)

    for alias in RUBRIC_FREE_ALIASES:
        exercise_id = runtime["exercises"][alias]
        status, body = request_status(
            f"{hanami}/internal/frontend/courses/{course_id}/rubrics/{exercise_id}",
            token,
        )
        assert status == 404, (alias, status, body)

    overview = request_json(
        f"{hanami}/internal/frontend/courses/{course_id}/grading/overview",
        token,
    )
    expected_exercise_ids = {
        runtime["exercises"][alias] for alias in rubric_plan()
    }
    assert {
        exercise["exerciseId"] for exercise in overview["exercises"]
    } == expected_exercise_ids


def verify_queue(runtime: dict[str, object], hanami: str) -> None:
    token = fixture_token("HANAMI_FIXTURE_STAFF_TOKEN")
    course_id = runtime["courseId"]
    automatic = {
        "py-data-pipeline": 100,
        "py-quality-report": 60,
        "scala-workflow": 120,
    }
    rubrics = rubric_plan()
    for alias in automatic:
        exercise_id = runtime["exercises"][alias]
        queue = grading_queue_entries(hanami, course_id, exercise_id, token)
        assert len(queue) == 100
        assert {row["gradingMode"] for row in queue} == {"AUTOMATIC"}
        statuses = collections.Counter(row["assessmentStatus"] for row in queue)
        assert statuses["DRAFT"] == 3
        assert statuses["READY"] == 3
        assert statuses["SENT"] == 3
        queue_by_student = {row["studentId"]: row for row in queue}
        examples = runtime["gradingExamples"][alias]
        assert len(examples) == SEEDED_EXAMPLES, (alias, len(examples))
        for index, example in enumerate(examples):
            row = queue_by_student[example["studentId"]]
            assert row["submissionId"] == example["submissionId"], (alias, example, row)
            assert row["assessmentStatus"] == seeded_assessment_status(index), (alias, index, row)
            if seeded_assessment_status(index) == "SENT":
                content = rubrics[alias]
                advertised = (
                    seeded_override_points(automatic[alias], index)
                    if alias == "py-data-pipeline"
                    else normalized_mean_points(
                        content, numeric_scale_grades(content, automatic[alias], index)
                    )
                    if alias in ("py-quality-report", "scala-workflow")
                    else seeded_target_points(automatic[alias], index)
                )
                assert row["assessmentPoints"] == advertised, (
                    alias,
                    index,
                    row["assessmentPoints"],
                    advertised,
                )
        unrated = [
            index
            for index, example in enumerate(examples)
            if queue_by_student[example["studentId"]]["assessmentPoints"] is None
        ]
        expected_unrated = [INCOMPLETE_DRAFT[1]] if alias == INCOMPLETE_DRAFT[0] else []
        assert unrated == expected_unrated, (alias, unrated)
        workloads = collections.Counter(row["assigneeUserId"] for row in queue)
        assert None not in workloads and len(workloads) == 10
        assert max(workloads.values()) - min(workloads.values()) <= 2

    exercise_id = runtime["exercises"]["zip-capstone"]
    queue = grading_queue_entries(hanami, course_id, exercise_id, token)
    fixture_ids = set(runtime["capstoneSubmissions"])
    queue = [row for row in queue if row["submissionId"] in fixture_ids]
    assert len(queue) == 90
    assert {row["gradingMode"] for row in queue} == {"MANUAL"}
    statuses = collections.Counter(row["assessmentStatus"] for row in queue)
    assert statuses["DRAFT"] == 3
    assert statuses["READY"] == 3
    assert statuses["SENT"] == 3
    assert statuses[None] == 81
    queue_by_submission = {row["submissionId"]: row for row in queue}
    capstone_examples = runtime["gradingExamples"]["zip-capstone"]
    assert len(capstone_examples) == SEEDED_EXAMPLES, len(capstone_examples)
    for index, example in enumerate(capstone_examples):
        row = queue_by_submission[example["submissionId"]]
        assert row["studentId"] == example["studentId"]
        assert row["assessmentStatus"] == seeded_assessment_status(index), (index, row)
        assert row["assessmentPoints"] is not None, index
    assert sum(len(row["members"]) for row in queue) == 100
    assert sum(len(row["members"]) == 2 for row in queue) == 10
    assert len({member["id"] for row in queue for member in row["members"]}) == 100
    workloads = collections.Counter(row["assigneeUserId"] for row in queue)
    assert None not in workloads and len(workloads) == 10
    assert max(workloads.values()) - min(workloads.values()) <= 2

    content = request_json(
        f"{hanami}/internal/frontend/courses/{course_id}/grading/{exercise_id}"
        f"/submissions/{runtime['capstoneSubmissions'][0]}/content",
        token,
    )
    strings = set(all_strings(content))
    assert any("src/incident/report.py" in value for value in strings)
    assert any("docs/architecture.md" in value for value in strings)


def verify_incomplete_draft(runtime: dict[str, object], hanami: str) -> None:
    token = fixture_token("HANAMI_FIXTURE_STAFF_TOKEN")
    course_id = runtime["courseId"]
    alias, index = INCOMPLETE_DRAFT
    example = runtime["gradingExamples"][alias][index]
    exercise_id = runtime["exercises"][alias]
    row = request_json(
        f"{hanami}/internal/frontend/courses/{course_id}/grading/{exercise_id}"
        f"/assessments/{example['studentId']}",
        token,
    )
    assert row["status"] == "DRAFT", row["status"]
    rubric = request_json(
        f"{hanami}/internal/frontend/courses/{course_id}/rubrics/{exercise_id}",
        token,
    )
    selections = row["assessment"]["selections"]
    assert len(selections) == 1, sorted(selections)
    assert len(rubric["categories"]) > len(selections), len(rubric["categories"])
    assert set(selections).issubset(category["id"] for category in rubric["categories"])
    assert row["assessment"].get("finalGrade") is None, row["assessment"].get("finalGrade")
    assert row["assessment"]["feedbackLanguage"] == SEEDED_FEEDBACK_LANGUAGES[
        index % len(SEEDED_FEEDBACK_LANGUAGES)
    ]


def verify_student_assessment_override(runtime: dict[str, object], hanami: str) -> None:
    token = fixture_token("HANAMI_FIXTURE_STUDENT_TOKEN")
    course_id = runtime["courseId"]
    exercise_id = runtime["exercises"]["py-data-pipeline"]
    assessments = []
    cursor = None
    seen_cursors = set()
    while True:
        query = "" if cursor is None else f"?{urllib.parse.urlencode({'cursor': cursor})}"
        page = request_json(
            f"{hanami}/internal/frontend/courses/{course_id}/my/assessments{query}",
            token,
        )
        assert len(page["items"]) == 1, page
        assessments.extend(page["items"])
        cursor = page["nextCursor"]
        if cursor is None:
            break
        assert cursor not in seen_cursors, cursor
        seen_cursors.add(cursor)

    expected_exercises = {
        runtime["exercises"][alias]
        for alias in ("py-data-pipeline", "py-quality-report", "scala-workflow", "zip-capstone")
    }
    assert {item["exerciseId"] for item in assessments} == expected_exercises, assessments
    assert len(assessments) == len(expected_exercises), assessments
    assert len(seen_cursors) == len(assessments) - 1, seen_cursors
    row = next(item for item in assessments if item["exerciseId"] == exercise_id)
    expected = seeded_override_points(100, 0)
    assert expected != seeded_target_points(100, 0)
    assert row["totalPoints"] == expected, row
    assert row["maxPoints"] == 100, row
    assert row["overridden"] is True, row


def verify_published_assessment_feedback(runtime: dict[str, object], aplus: str) -> None:
    token = fixture_token("HANAMI_FIXTURE_TEACHER_TOKEN")
    rubrics = rubric_plan()
    old_summary_headings = (
        "Assessment complete",
        "Arviointi valmis",
        "Bedömningen är klar",
    )
    verified = 0
    for alias in RUBRIC_ALIASES:
        exercise_id = runtime["exercises"][alias]
        briefs = aplus_page(
            f"{aplus}/api/v2/exercises/{exercise_id}/submissions/?limit=500",
            token,
        )
        submissions = [
            request_json(
                f"{aplus}/api/v2/submissions/{brief['id']}",
                token,
                aplus,
            )
            for brief in briefs
        ]

        for index, example in enumerate(runtime["gradingExamples"][alias]):
            if seeded_assessment_status(index) != "SENT":
                continue
            feedback_language = SEEDED_FEEDBACK_LANGUAGES[
                index % len(SEEDED_FEEDBACK_LANGUAGES)
            ]
            matching = [
                detail
                for detail in submissions
                if example["studentId"] in {item["id"] for item in detail["submitters"]}
                and SEEDED_GENERAL_FEEDBACK[feedback_language] in (detail["feedback"] or "")
            ]
            assert len(matching) == 1, (alias, example["studentId"], len(matching))
            detail = matching[0]
            feedback = detail["feedback"]
            maximum = detail["exercise"]["max_points"]
            content = rubrics[alias]
            expected_points = (
                seeded_override_points(maximum, index)
                if alias == "py-data-pipeline"
                else normalized_mean_points(
                    content, numeric_scale_grades(content, maximum, index)
                )
                if alias in ("py-quality-report", "scala-workflow")
                else seeded_matrix_points(content, maximum, index)
            )
            assert detail["status"] == "ready", (alias, detail["id"], detail["status"])
            assert detail["grade"] == expected_points, (alias, detail["id"], detail["grade"])
            assert f"{expected_points}/{maximum}" in feedback, (
                alias,
                detail["id"],
            )
            assert SEEDED_GENERAL_FEEDBACK[feedback_language] in feedback, (
                alias,
                detail["id"],
            )
            for comment in SEEDED_CATEGORY_COMMENTS[feedback_language].values():
                assert comment in feedback, (alias, detail["id"], comment)
            assert not any(heading in feedback for heading in old_summary_headings), (
                alias,
                detail["id"],
            )
            assert "text-align:center" not in feedback.replace(" ", ""), (alias, detail["id"])
            assert "Sum of category points" not in feedback, (alias, detail["id"])
            assert "Kategorioiden pisteiden summa" not in feedback, (alias, detail["id"])
            verified += 1
    assert verified == len(RUBRIC_ALIASES) * SEEDED_EXAMPLES_PER_STATUS, verified


SEEDED_ANNOTATION_TEXTS = {
    "py-data-pipeline": (
        "The first record gets a weight of 2 because position starts at 1. "
        "Add a test that makes this indexing choice explicit."
    ),
    "scala-workflow": (
        "Kun arvo ylittää rajan, tulokseen lisätään tunnisteiden määrä ja "
        "raja-arvo. Lisää testi tapaukselle, jossa tunnisteita on useita."
    ),
}


def verify_seeded_annotations(runtime: dict[str, object], hanami: str, root: Path) -> None:
    token = fixture_token("HANAMI_FIXTURE_STAFF_TOKEN")
    course_id = runtime["courseId"]
    manifest = json.loads(
        (root / "_static/hanami_course_config.json").read_text(encoding="utf-8")
    )
    fixture = json.loads((root / "fixtures/feedback-examples.sarif").read_text(encoding="utf-8"))
    expected_counts = collections.Counter(
        result["locations"][0]["physicalLocation"]["artifactLocation"]["uri"]
        .removeprefix("alias://")
        .split("/")[0]
        for result in fixture["runs"][0]["results"]
    )
    for alias, text in SEEDED_ANNOTATION_TEXTS.items():
        exercise_id = runtime["exercises"][alias]
        module = manifest["exerciseModules"][str(exercise_id)]["en"]
        assert expected_counts[alias] > 0, alias
        annotation_ids = []
        for index, example in enumerate(runtime["gradingExamples"][alias]):
            row = request_json(
                f"{hanami}/internal/frontend/courses/{course_id}/grading/{exercise_id}"
                f"/assessments/{example['studentId']}",
                token,
            )
            assert row["status"] == seeded_assessment_status(index), (alias, index, row["status"])
            assert row["assessment"]["feedbackLanguage"] == SEEDED_FEEDBACK_LANGUAGES[
                index % len(SEEDED_FEEDBACK_LANGUAGES)
            ]
            file_annotations = row["assessment"]["fileAnnotations"]
            source_excerpts = row["assessment"]["sourceExcerpts"]
            assert file_annotations, (alias, index)
            content = request_json(
                f"{hanami}/internal/frontend/courses/{course_id}/grading/{exercise_id}"
                f"/submissions/{example['submissionId']}/content",
                token,
            )
            week_ids = (
                {example["weekId"]}
                if "weekId" in example
                else {int(key.split("/", 1)[0]) for key in file_annotations}
            )
            submission_keys = {
                file_key(
                    week_id,
                    module,
                    file["filename"],
                    exercise_id,
                    example["submissionId"],
                )
                for week_id in week_ids
                for file in content["files"]
            }
            source_by_key = {
                file_key(
                    week_id,
                    module,
                    file["filename"],
                    exercise_id,
                    example["submissionId"],
                ): base64.b64decode(file["contentBase64"]).decode()
                for week_id in week_ids
                for file in content["files"]
                if file.get("contentBase64") is not None
            }
            unmatched = set(file_annotations) - submission_keys
            assert not unmatched, (alias, index, sorted(unmatched), sorted(submission_keys))
            annotations = [item for values in file_annotations.values() for item in values]
            assert len(annotations) == expected_counts[alias], (alias, index, len(annotations))
            assert any(item["markdown"] == text for item in annotations), (alias, index)
            for annotation_file_key, values in file_annotations.items():
                for item in values:
                    assert not {
                        "ruleId",
                        "message",
                        "locations",
                        "fingerprints",
                        "properties",
                    }.intersection(item), (alias, index, item)
                    region = item["region"]
                    excerpt = source_excerpts[item["id"]]
                    lines = normalized_lines(excerpt["text"])
                    assert 1 <= len(lines) <= 5, (alias, index, excerpt)
                    assert len(excerpt["text"]) <= 240, (alias, index, excerpt)
                    assert excerpt["firstLine"] <= region["startLine"], (
                        alias,
                        index,
                        item,
                        excerpt,
                    )
                    assert region.get("endLine", region["startLine"]) <= (
                        excerpt["firstLine"] + len(lines) - 1
                    ), (alias, index, item, excerpt)
                    assert excerpt.get("sourceLanguage"), (alias, index, excerpt)
                    source = source_by_key.get(annotation_file_key)
                    assert source is not None, (alias, index, annotation_file_key)
                    source_lines = normalized_lines(source)
                    first = excerpt["firstLine"] - 1
                    assert excerpt["text"] == "\n".join(
                        source_lines[first : first + len(lines)]
                    ), (alias, index, item, excerpt)
                    relative_region = {
                        key: value - first if key in {"startLine", "endLine"} else value
                        for key, value in region.items()
                    }
                    assert selected_text(source, region) == selected_text(
                        excerpt["text"],
                        relative_region,
                    ), (alias, index, item, excerpt)
            serialized = json.dumps(row["assessment"])
            for forbidden in (
                "hanamiStaticCode",
                "colorDark",
                '"highlighted"',
                '"tokens"',
            ):
                assert forbidden not in serialized, (alias, index, forbidden)
            annotation_ids.extend(item["id"] for item in annotations)
        assert len(annotation_ids) == len(set(annotation_ids)), (
            alias,
            sorted(annotation_ids),
        )


def verify_capstones(runtime: dict[str, object], aplus: str, hanami: str, secret: str) -> None:
    token = fixture_token("HANAMI_FIXTURE_TEACHER_TOKEN")
    exercise_id = runtime["exercises"]["zip-capstone"]
    fixture_ids = set(runtime["capstoneSubmissions"])
    submissions = aplus_page(
        f"{aplus}/api/v2/exercises/{exercise_id}/submissions/?limit=500",
        token,
    )
    seeded = {
        row["id"]: request_json(f"{aplus}/api/v2/submissions/{row['id']}", token, aplus)
        for row in submissions
        if row["id"] in fixture_ids
    }
    assert len(seeded) == 90
    # The three sent capstone assessments were delivered through the manual grading
    # callback, so A+ has graded exactly those submissions.
    pending_ids = {
        submission_id for submission_id, row in seeded.items() if row["status"] == "waiting"
    }
    delivered_ids = {
        submission_id for submission_id, row in seeded.items() if row["status"] == "ready"
    }
    assert len(delivered_ids) == SEEDED_EXAMPLES_PER_STATUS, sorted(delivered_ids)
    assert len(pending_ids) == 90 - SEEDED_EXAMPLES_PER_STATUS, len(pending_ids)
    assert all(seeded[submission_id]["grade"] == 0 for submission_id in pending_ids)
    assert all(seeded[submission_id]["grade"] > 0 for submission_id in delivered_ids)
    assert sum(len(row["submitters"]) for row in seeded.values()) == 100

    rows = manual_capabilities(hanami, secret, runtime["courseId"], exercise_id)
    seeded_capabilities = [row for row in rows if row["origin"] == "SEEDED"]
    assert len(seeded_capabilities) == 90
    assert {row["submissionId"] for row in seeded_capabilities} == fixture_ids
    states = collections.Counter(row["state"] for row in seeded_capabilities)
    assert states["COMPLETED"] == SEEDED_EXAMPLES_PER_STATUS, states
    assert states["ACTIVE"] == 90 - SEEDED_EXAMPLES_PER_STATUS, states
    assert {
        row["submissionId"] for row in seeded_capabilities if row["state"] == "COMPLETED"
    } == delivered_ids, states


def verify_smoke(runtime: dict[str, object], aplus: str) -> None:
    ids = runtime.get("smokeSubmissions", [])
    assert len(ids) == 12
    for submission_id in ids:
        submission = request_json(
            f"{aplus}/api/v2/submissions/{submission_id}",
            fixture_token("HANAMI_FIXTURE_TEACHER_TOKEN"),
            aplus,
        )
        assert submission["status"] == "ready"


def verify_documents_and_mail(
    runtime: dict[str, object], hanami: str, mailpit: str, prefix: str
) -> None:
    token = fixture_token("HANAMI_FIXTURE_STAFF_TOKEN")
    course_id = runtime["courseId"]
    titles = []
    for example in runtime["documentExamples"].values():
        documents = list_staff_documents(
            hanami,
            course_id,
            token,
            example["studentId"],
        )
        titles.extend(document["title"] for document in documents)
    expected_titles = {
        f"{prefix} py-data-pipeline",
        f"{prefix} scala-workflow",
        f"{prefix} mixed-incident-console",
    }
    fixture_titles = [title for title in titles if title.startswith(prefix)]
    assert set(fixture_titles) == expected_titles, fixture_titles
    assert len(fixture_titles) == len(expected_titles), fixture_titles
    messages = request_json(f"{mailpit}/api/v1/messages")
    assert messages["total"] >= 3
    bodies = {}
    for summary in messages["messages"]:
        detail = request_json(f"{mailpit}/api/v1/message/{summary['ID']}")
        bodies[detail["Subject"]] = detail["HTML"]
    expected_phrases = {
        f"{prefix} py-data-pipeline": (
            "The first record gets a weight of 2 because position starts at 1. "
            "Add a test that makes this indexing choice explicit."
        ),
        f"{prefix} scala-workflow": (
            "Kun arvo ylittää rajan, tulokseen lisätään tunnisteiden määrä ja "
            "raja-arvo. Lisää testi tapaukselle, jossa tunnisteita on useita."
        ),
        f"{prefix} mixed-incident-console": (
            "Den första posten får vikten 2 eftersom räkningen börjar på 1. "
            "Lägg till ett test som visar att det är avsiktligt."
        ),
    }
    expected_general_feedback = {
        f"{prefix} py-data-pipeline": (
            "The main features work. Next, improve the error handling "
            "and explain any design choices that are not obvious from the code."
        ),
        f"{prefix} scala-workflow": (
            "Keskeiset toiminnot ovat kunnossa. Korjaa seuraavaksi virhetilanteiden "
            "käsittely ja perustele ratkaisut, jotka eivät käy ilmi suoraan koodista."
        ),
        f"{prefix} mixed-incident-console": (
            "De viktigaste funktionerna fungerar. Förbättra sedan felhanteringen "
            "och förklara de designval som inte framgår direkt av koden."
        ),
    }
    for subject, phrase in expected_phrases.items():
        assert subject in bodies, sorted(bodies)
        assert phrase in bodies[subject], subject
        assert expected_general_feedback[subject] in bodies[subject], subject
        assert "Jaakko Aaltolainen" in bodies[subject], subject
        assert "Submission:" not in bodies[subject], subject
        assert "Arial" not in bodies[subject], subject
        assert "DM Mono" not in bodies[subject], subject
    english_body = bodies[f"{prefix} py-data-pipeline"]
    assert "Open feedback in Hanami" in english_body
    assert (
        "Replying to this email sends your message to the assistant at "
        "jaakko@example.test."
    ) in english_body


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("runtime", type=Path)
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parent)
    parser.add_argument("--aplus", default="http://localhost:8000")
    parser.add_argument("--hanami", default="http://localhost:8088")
    parser.add_argument("--mailpit", default="http://localhost:8025")
    parser.add_argument(
        "--secret",
        default=os.environ.get("MANUAL_GRADING_REGISTRATION_SECRET", ""),
    )
    args = parser.parse_args()
    os.environ["HANAMI_BACKEND_URL"] = args.hanami
    if not args.secret:
        raise SystemExit(
            "Pass --secret or set MANUAL_GRADING_REGISTRATION_SECRET (scripts/dev.sh "
            "sources it from .env.dev)"
        )
    constants = json.loads(
        (args.root / "fixtures/fixture-constants.json").read_text(encoding="utf-8")
    )
    prefix = constants["fixtureDocumentTitlePrefix"]
    runtime = json.loads(args.runtime.read_text(encoding="utf-8"))
    verify_people(args.root)
    verify_students(runtime, args.aplus, args.root)
    verify_lti(runtime, args.aplus, args.hanami)
    verify_revision_history(runtime, args.aplus)
    verify_pair_submissions(runtime, args.aplus)
    verify_smoke(runtime, args.aplus)
    verify_capstones(runtime, args.aplus, args.hanami, args.secret)
    verify_rubrics(runtime, args.hanami)
    verify_queue(runtime, args.hanami)
    verify_incomplete_draft(runtime, args.hanami)
    verify_student_assessment_override(runtime, args.hanami)
    verify_published_assessment_feedback(runtime, args.aplus)
    verify_seeded_annotations(runtime, args.hanami, args.root)
    verify_documents_and_mail(runtime, args.hanami, args.mailpit, prefix)
    print(
        "Public verification passed for A+, Hanami, rubrics, documents, ZIP submissions, "
        "pairs, queues, rendered A+ assessments, annotations, and Mailpit"
    )


if __name__ == "__main__":
    main()
