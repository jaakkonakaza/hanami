#!/usr/bin/env python3
"""Resolve runtime A+ IDs into the template catalog and Hanami settings."""

from __future__ import annotations

import argparse
import base64
import json
import math
import os
import shutil
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

from hanami_frontend_api import (
    fixture_token,
    open_url,
    require_resource_revision,
    write_precondition_headers,
)
from hanami_frontend_api import request_headers as frontend_request_headers
from hanami_ids import deterministic_generated_id
from hanami_source_excerpts import (
    capture_source_excerpt,
    relocate_region,
    selected_text,
)

CATEGORY_CORRECTNESS = "Category0001"
CATEGORY_DESIGN = "Category0002"
CATEGORY_COMMUNICATION = "Category0003"
CATEGORY_IDS = (CATEGORY_CORRECTNESS, CATEGORY_DESIGN, CATEGORY_COMMUNICATION)
COLUMN_IDS = ("Column000001", "Column000002", "Column000003", "Column000004")
# Each value is the percentage of a criterion's maximum awarded at that level.
COLUMN_FRACTIONS = (0, 25, 75, 100)
CODE_QUESTION_TITLE_PREFIX = "Fixture code question:"
COURSE_SLUG = "test-course"
RUBRIC_ASSIGNMENTS = (
    ("py-data-pipeline", "Resilient data pipeline", 100, "points"),
    ("py-quality-report", "Quality report", 60, "scale"),
    ("scala-workflow", "Concurrent workflow", 120, "scale"),
    ("zip-capstone", "Signal Lost capstone", 200, "matrix"),
)
RUBRIC_ALIASES = tuple(alias for alias, _, _, _ in RUBRIC_ASSIGNMENTS)
RUBRIC_FREE_ALIASES = (
    "py-sequence-lab",
    "py-inventory-rules",
    "py-service-boundaries",
    "py-retry-controller",
    "scala-domain-model",
    "scala-state-machine",
    "scala-stream-monitor",
    "mixed-incident-console",
)
ASSIGNMENT_ALIASES = RUBRIC_ALIASES + RUBRIC_FREE_ALIASES
RUBRIC_MAX_POINTS = {
    alias: maximum for alias, _, maximum, _ in RUBRIC_ASSIGNMENTS
}
# This draft rates only one criterion so the queue includes an unscored row and
# graders can verify that an incomplete rubric cannot be marked Ready.
INCOMPLETE_DRAFT = ("py-quality-report", 1)
# Student001 receives the first sent assessment so the fixture student account can
# exercise the student view. The other examples keep three rows in each workflow state.
SEEDED_ASSESSMENT_STATUSES = (
    "SENT",
    "DRAFT",
    "DRAFT",
    "DRAFT",
    "READY",
    "READY",
    "READY",
    "SENT",
    "SENT",
)
SEEDED_FEEDBACK_LANGUAGES = ("en", "fi", "sv")
SEEDED_CATEGORY_COMMENTS = {
    "en": {
        CATEGORY_CORRECTNESS: "The main case works. Add tests for the error paths.",
        CATEGORY_DESIGN: "It is easy to see which part of the code handles each task.",
        CATEGORY_COMMUNICATION: (
            "Add a short comment where the control flow is hard to follow."
        ),
    },
    "fi": {
        CATEGORY_CORRECTNESS: (
            "Päätoiminnot toimivat. Lisää testit myös virhetilanteille."
        ),
        CATEGORY_DESIGN: "Koodista näkee helposti, mikä osa vastaa mistäkin tehtävästä.",
        CATEGORY_COMMUNICATION: (
            "Lisää lyhyt kommentti kohtiin, joissa ohjelman kulkua on vaikea seurata."
        ),
    },
    "sv": {
        CATEGORY_CORRECTNESS: (
            "Normalfallet fungerar. Lägg också till testfall för felhanteringen."
        ),
        CATEGORY_DESIGN: "Det är lätt att se vilken del av koden som ansvarar för vad.",
        CATEGORY_COMMUNICATION: (
            "Lägg till en kort kommentar där det är svårt att följa programmets flöde."
        ),
    },
}
SEEDED_GENERAL_FEEDBACK = {
    "en": (
        "The solution works in most cases. Check the category feedback and fix the "
        "cases that still fail."
    ),
    "fi": (
        "Ratkaisu toimii jo pääosin. Käy kategoriakohtainen palaute läpi ja korjaa "
        "tapaukset, jotka eivät vielä toimi."
    ),
    "sv": (
        "Större delen av lösningen fungerar. Läs responsen för varje kategori och "
        "rätta sedan det som fortfarande inte fungerar."
    ),
}
def manual_grading_secret() -> str:
    secret = os.environ.get("MANUAL_GRADING_REGISTRATION_SECRET", "")
    if not secret:
        raise SystemExit(
            "MANUAL_GRADING_REGISTRATION_SECRET must be set (scripts/dev.sh sources it "
            "from .env.dev)"
        )
    return secret


def fixture_document_prefix(root: Path) -> str:
    constants = json.loads((root / "fixtures/fixture-constants.json").read_text(encoding="utf-8"))
    return constants["fixtureDocumentTitlePrefix"]


def write_zip(path: Path, root: str, source: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with ZipFile(path, "w") as archive:
        for file in sorted(source.rglob("*")):
            if not file.is_file():
                continue
            relative = file.relative_to(source)
            if "__pycache__" in relative.parts or file.suffix == ".pyc" or file.name == ".DS_Store":
                continue
            entry = ZipInfo(f"{root}/{file.relative_to(source).as_posix()}", (2026, 1, 1, 0, 0, 0))
            entry.compress_type = ZIP_DEFLATED
            entry.external_attr = 0o100644 << 16
            archive.writestr(entry, file.read_bytes())


def request_json(
    url: str,
    token: str | None,
    method: str = "GET",
    body: object | None = None,
    headers: dict[str, str] | None = None,
    token_origin: str | None = None,
):
    data = None if body is None else json.dumps(body).encode()
    request_headers = {
        **frontend_request_headers(url, token, token_origin),
        **(headers or {}),
    }
    if body is not None:
        request_headers["Content-Type"] = "application/json"
    request = urllib.request.Request(url, data=data, method=method, headers=request_headers)
    with open_url(request) as response:
        payload = response.read()
        return response.status, json.loads(payload) if payload else None


def request_status(
    url: str,
    token: str | None,
    method: str = "GET",
    body: object | None = None,
    headers: dict[str, str] | None = None,
    token_origin: str | None = None,
):
    try:
        return request_json(url, token, method, body, headers, token_origin)
    except urllib.error.HTTPError as error:
        payload = error.read()
        return error.code, json.loads(payload) if payload else None


def request_multipart(
    url: str,
    token: str,
    fields: dict[str, object],
    files: list[tuple[str, str]],
):
    boundary = "hanami-test-course-code-question"
    chunks = []
    for name, value in fields.items():
        chunks.extend(
            [
                f"--{boundary}\r\n".encode(),
                f'Content-Disposition: form-data; name="{name}"\r\n\r\n'.encode(),
                str(value).encode(),
                b"\r\n",
            ]
        )
    for filename, content in files:
        chunks.extend(
            [
                f"--{boundary}\r\n".encode(),
                (
                    f'Content-Disposition: form-data; name="files"; '
                    f'filename="{filename}"\r\n'
                ).encode(),
                b"Content-Type: text/plain; charset=utf-8\r\n\r\n",
                content.encode(),
                b"\r\n",
            ]
        )
    chunks.append(f"--{boundary}--\r\n".encode())
    request = urllib.request.Request(
        url,
        data=b"".join(chunks),
        method="POST",
        headers={
            **frontend_request_headers(url, token),
            "Content-Type": f"multipart/form-data; boundary={boundary}",
        },
    )
    try:
        with open_url(request) as response:
            payload = response.read()
            return response.status, json.loads(payload) if payload else None
    except urllib.error.HTTPError as error:
        payload = error.read()
        return error.code, json.loads(payload) if payload else None


def resolve_exercise_ids(aplus: str, course_id: int, token: str, aliases) -> dict[str, int]:
    url = f"{aplus}/api/v2/courses/{course_id}/exercises/"
    exercises = []
    while url:
        status, page = request_status(url, token, token_origin=aplus)
        if status == 404:
            return {}
        if status != 200:
            raise RuntimeError(f"Could not list A+ exercises for course {course_id}: {status} {page}")
        exercises.extend(item for module in page["results"] for item in module.get("exercises", []))
        url = page.get("next")
    resolved = {}
    for alias in aliases:
        matches = list(
            {
                item["id"]: item
                for item in exercises
                if item["html_url"].rstrip("/").endswith(alias)
            }.values()
        )
        if len(matches) > 1:
            raise RuntimeError(f"Alias {alias} matches multiple exercises: {matches}")
        if matches:
            resolved[alias] = matches[0]["id"]
    return resolved


def list_staff_documents(
    backend: str,
    course_id: int,
    token: str,
    student_id: int | None = None,
):
    base_url = f"{backend}/internal/frontend/courses/{course_id}/documents"
    cursor = None
    seen_cursors = set()
    while True:
        query = {"limit": 100}
        if student_id is not None:
            query["studentId"] = student_id
        if cursor is not None:
            query["cursor"] = cursor
        url = f"{base_url}?{urllib.parse.urlencode(query)}"
        status, page = request_status(url, token)
        if status != 200:
            raise RuntimeError(f"Could not list Hanami documents: {status} {page}")
        if not isinstance(page, dict) or not isinstance(page.get("items"), list):
            raise RuntimeError(f"Hanami returned an invalid document page: {page}")
        yield from page["items"]
        next_cursor = page.get("nextCursor")
        if next_cursor is None:
            return
        if (
            not isinstance(next_cursor, str)
            or not next_cursor
            or next_cursor in seen_cursors
        ):
            raise RuntimeError("Hanami returned an invalid document cursor")
        seen_cursors.add(next_cursor)
        cursor = next_cursor


def clear_fixture_state(backend: str, aplus: str, token: str, secret: str, prefix: str) -> None:
    status, catalog = request_status(f"{backend}/internal/frontend/courses/all", token)
    if status != 200:
        raise RuntimeError(f"Could not list Hanami courses: {status} {catalog}")
    course = next((item for item in catalog["courses"] if item["slug"] == COURSE_SLUG), None)
    if course is None:
        print(f"Clear: Hanami does not know course {COURSE_SLUG} yet, nothing to remove")
        return
    course_id = course["id"]

    removed_assessments = 0
    for alias, exercise_id in sorted(
        resolve_exercise_ids(aplus, course_id, token, ASSIGNMENT_ALIASES).items()
    ):
        status, result = request_status(
            f"{backend}/api/internal/manual-grading/assessments"
            f"?courseId={course_id}&exerciseId={exercise_id}",
            None,
            "DELETE",
            headers={"X-Hanami-Manual-Grading-Secret": secret},
        )
        if status != 200:
            raise RuntimeError(f"Could not clear the {alias} assessments: {status} {result}")
        removed_assessments += result["deleted"]

    removed_documents = 0
    for summary in list_staff_documents(backend, course_id, token):
        if not summary["title"].startswith(prefix):
            continue
        status, result = request_status(
            f"{backend}/internal/frontend/courses/{course_id}/students/{summary['studentId']}"
            f"/documents/{summary['id']}",
            token,
            "DELETE",
            headers={"If-Match": f'"{summary["updatedAtMillis"]}"'},
        )
        if status == 204:
            removed_documents += 1
        elif status != 404:
            raise RuntimeError(f"Could not delete fixture document {summary['id']}: {status} {result}")
    print(
        f"Cleared {removed_assessments} fixture assessments and "
        f"{removed_documents} fixture documents from course {course_id}"
    )
    removed_code_questions = clear_fixture_code_questions(
        backend,
        course_id,
        fixture_token("HANAMI_FIXTURE_STUDENT_TOKEN"),
    )
    print(f"Cleared {removed_code_questions} fixture code questions from course {course_id}")


def rubric(title: str, maximum: int) -> dict[str, object]:
    first = maximum * 3 // 10
    second = maximum * 4 // 10
    third = maximum - first - second
    return {
        "title": title,
        "type": "points",
        "aggregation": "sum",
        "categories": [
            {
                "id": CATEGORY_CORRECTNESS,
                "title": {
                    "en": "Functionality",
                    "fi": "Toiminnallisuus",
                    "sv": "Funktionalitet",
                },
                "maxPoints": first,
                "phrases": [
                    {
                        "id": "Phrase000001",
                        "points": 0,
                        "text": {
                            "en": "The required features work correctly.",
                            "fi": "Vaaditut ominaisuudet toimivat oikein.",
                            "sv": "De funktioner som krävs fungerar korrekt.",
                        },
                        "tone": "good",
                    },
                    {
                        "id": "Phrase000002",
                        "points": -5,
                        "text": {
                            "en": "A relevant error or boundary case is handled incorrectly.",
                            "fi": "Ohjelma käsittelee jonkin olennaisen virhe- tai rajatapauksen väärin.",
                            "sv": "Ett relevant fel- eller gränsfall hanteras felaktigt.",
                        },
                        "tone": "improve",
                    },
                ],
            },
            {
                "id": CATEGORY_DESIGN,
                "title": {
                    "en": "Code structure",
                    "fi": "Koodin rakenne",
                    "sv": "Kodstruktur",
                },
                "maxPoints": second,
                "phrases": [
                    {
                        "id": "Phrase000003",
                        "points": 0,
                        "text": {
                            "en": "Each part of the code has a clear responsibility.",
                            "fi": "Koodin osien vastuut on erotettu selkeästi.",
                            "sv": "Ansvarsområdena är tydligt åtskilda.",
                        },
                        "tone": "good",
                    }
                ],
            },
            {
                "id": CATEGORY_COMMUNICATION,
                "title": {
                    "en": "Code clarity",
                    "fi": "Koodin selkeys",
                    "sv": "Kodens tydlighet",
                },
                "maxPoints": third,
                "phrases": [
                    {
                        "id": "Phrase000004",
                        "points": 0,
                        "text": {
                            "en": "Clear names and documentation make the code easy to follow.",
                            "fi": "Koodia on helppo seurata selkeiden nimien ja dokumentaation avulla.",
                            "sv": "Koden är lätt att följa tack vare tydliga namn och dokumentation.",
                        },
                        "tone": "note",
                    }
                ],
            },
        ],
    }


def average_rubric(title: str, maximum: int) -> dict[str, object]:
    maxima = [30, 20, 10]
    titles = [
        {"en": "Functionality", "fi": "Toiminnallisuus", "sv": "Funktionalitet"},
        {"en": "Code structure", "fi": "Koodin rakenne", "sv": "Kodstruktur"},
        {"en": "Code clarity", "fi": "Koodin selkeys", "sv": "Kodens tydlighet"},
    ]
    categories = []
    for index, category_id in enumerate(CATEGORY_IDS):
        categories.append(
            {
                "id": category_id,
                "title": titles[index],
                "maxPoints": 0,
                "gradeScale": {"max": maxima[index], "step": 1},
                "phrases": [],
            }
        )
    return {
        "title": title,
        "type": "scale",
        "aggregation": "average",
        "outputMaxPoints": maximum,
        "categories": categories,
    }


def analytic_rubric(title: str, maximum: int) -> dict[str, object]:
    columns = [
        {
            "id": COLUMN_IDS[0],
            "title": {
                "en": "Does not meet requirements",
                "fi": "Ei täytä vaatimuksia",
                "sv": "Uppfyller inte kraven",
            },
            "fraction": COLUMN_FRACTIONS[0],
        },
        {
            "id": COLUMN_IDS[1],
            "title": {
                "en": "Partly meets requirements",
                "fi": "Täyttää vaatimukset osittain",
                "sv": "Uppfyller kraven delvis",
            },
            "fraction": COLUMN_FRACTIONS[1],
        },
        {
            "id": COLUMN_IDS[2],
            "title": {
                "en": "Meets requirements",
                "fi": "Täyttää vaatimukset",
                "sv": "Uppfyller kraven",
            },
            "fraction": COLUMN_FRACTIONS[2],
        },
        {
            "id": COLUMN_IDS[3],
            "title": {
                "en": "Exceeds requirements",
                "fi": "Ylittää vaatimukset",
                "sv": "Överträffar kraven",
            },
            "fraction": COLUMN_FRACTIONS[3],
        },
    ]
    criteria = [
        (
            CATEGORY_CORRECTNESS,
            {
                "en": "Functionality",
                "fi": "Toiminnallisuus",
                "sv": "Funktionalitet",
            },
            [
                {
                    "en": "The program does not perform all the required operations.",
                    "fi": "Ohjelma ei suorita kaikkia vaadittuja toimintoja.",
                    "sv": "Programmet utför inte alla uppgifter som krävs.",
                },
                {
                    "en": "Some of the main features work, but important cases still produce the wrong result.",
                    "fi": "Osa päätoiminnoista toimii, mutta joissakin tärkeissä tapauksissa tulos on vielä väärä.",
                    "sv": "En del av huvudfunktionerna fungerar, men viktiga fall ger fortfarande fel resultat.",
                },
                {
                    "en": "The required features work, apart from minor faults.",
                    "fi": "Vaaditut ominaisuudet toimivat pieniä virheitä lukuun ottamatta.",
                    "sv": "De funktioner som krävs fungerar, bortsett från mindre fel.",
                },
                {
                    "en": "The required features work reliably, including relevant error and boundary cases.",
                    "fi": "Vaaditut ominaisuudet toimivat luotettavasti myös olennaisissa virhe- ja rajatapauksissa.",
                    "sv": "De funktioner som krävs fungerar tillförlitligt även i relevanta fel- och gränsfall.",
                },
            ],
        ),
        (
            CATEGORY_DESIGN,
            {
                "en": "Code structure",
                "fi": "Koodin rakenne",
                "sv": "Kodstruktur",
            },
            [
                {
                    "en": "The code structure makes the solution difficult to understand or change.",
                    "fi": "Koodin rakenne vaikeuttaa ratkaisun ymmärtämistä ja muuttamista.",
                    "sv": "Kodstrukturen gör lösningen svår att förstå och ändra.",
                },
                {
                    "en": "Some responsibilities are separated, but important parts remain tightly coupled.",
                    "fi": "Osa vastuualueista on erotettu toisistaan, mutta keskeiset osat ovat edelleen tiukasti sidoksissa toisiinsa.",
                    "sv": "Vissa ansvarsområden är åtskilda, men viktiga delar är fortfarande tätt kopplade.",
                },
                {
                    "en": "Responsibilities are separated clearly, and the structure supports the requirements.",
                    "fi": "Koodin osien vastuut erottuvat selkeästi, ja rakenne tukee vaatimuksia.",
                    "sv": "Ansvarsområdena är tydligt åtskilda och strukturen stöder kraven.",
                },
                {
                    "en": "The code has clear boundaries and is easy to extend.",
                    "fi": "Koodin osien vastuut ovat selkeät, ja rakennetta on helppo laajentaa.",
                    "sv": "Koden har tydliga gränser och är lätt att vidareutveckla.",
                },
            ],
        ),
        (
            CATEGORY_COMMUNICATION,
            {
                "en": "Code clarity",
                "fi": "Koodin selkeys",
                "sv": "Kodens tydlighet",
            },
            [
                {
                    "en": "Naming and documentation make the code's purpose difficult to follow.",
                    "fi": "Nimeäminen ja dokumentaatio vaikeuttavat koodin tarkoituksen ymmärtämistä.",
                    "sv": "Namngivning och dokumentation gör kodens syfte svårt att förstå.",
                },
                {
                    "en": "The main idea is visible, but important decisions are left unexplained.",
                    "fi": "Koodin pääajatus käy ilmi, mutta tärkeitä ratkaisuja ei perustella.",
                    "sv": "Kodens huvudidé framgår, men viktiga beslut förklaras inte.",
                },
                {
                    "en": "Names and documentation make the solution easy to follow.",
                    "fi": "Ratkaisun toimintaa on helppo seurata nimien ja dokumentaation avulla.",
                    "sv": "Namn och dokumentation gör lösningen lätt att följa.",
                },
                {
                    "en": "Clear names and documentation explain how the solution works and why the main design choices were made.",
                    "fi": "Selkeät nimet ja dokumentaatio kertovat, miten ratkaisu toimii ja miksi tärkeimmät suunnitteluratkaisut on tehty.",
                    "sv": "Tydliga namn och dokumentation förklarar hur lösningen fungerar och varför de viktigaste designvalen gjordes.",
                },
            ],
        ),
    ]
    first = maximum * 3 // 10
    second = maximum * 4 // 10
    third = maximum - first - second
    category_max_points = {
        CATEGORY_CORRECTNESS: first,
        CATEGORY_DESIGN: second,
        CATEGORY_COMMUNICATION: third,
    }
    categories = []
    for category_index, (category_id, category_title, descriptors) in enumerate(criteria):
        categories.append(
            {
                "id": category_id,
                "title": category_title,
                "maxPoints": category_max_points[category_id],
                "levels": [
                    {
                        "id": f"Level{category_index * len(columns) + index + 1:07d}",
                        "columnId": column["id"],
                        "descriptor": descriptors[index],
                    }
                    for index, column in enumerate(columns)
                ],
                "phrases": [],
            }
        )
    return {
        "title": title,
        "type": "matrix",
        "aggregation": "sum",
        "columns": columns,
        "categories": categories,
    }


def rubric_plan() -> dict[str, dict[str, object]]:
    builders = {
        "points": rubric,
        "scale": average_rubric,
        "matrix": analytic_rubric,
    }
    return {
        alias: builders[rubric_type](title, maximum)
        for alias, title, maximum, rubric_type in RUBRIC_ASSIGNMENTS
    }


def seeded_target_points(maximum: int, index: int) -> int:
    return round(maximum * (index + 2) / 11)


def seeded_override_points(maximum: int, index: int) -> int:
    natural = seeded_target_points(maximum, index)
    return natural + 1 if natural < maximum else natural - 1


def seeded_assessment_status(index: int) -> str:
    if index >= len(SEEDED_ASSESSMENT_STATUSES):
        raise SystemExit(
            f"Grading example {index} has no seeded assessment status: keep "
            "GRADING_EXAMPLES_PER_EXERCISE in seed_test_course.py and "
            "SEEDED_ASSESSMENT_STATUSES in materialize_templates.py in step"
        )
    return SEEDED_ASSESSMENT_STATUSES[index]


def numeric_scale_grades(content: dict[str, object], maximum: int, index: int) -> dict[str, int]:
    ratio = seeded_target_points(maximum, index) / maximum
    return {
        category["id"]: round(category["gradeScale"]["max"] * ratio)
        for category in content["categories"]
    }


def normalized_mean_points(content: dict[str, object], grades: dict[str, int]) -> int:
    """The total the backend publishes for a scale rubric: the unweighted mean of
    grade over gradeScale maximum, scaled to the output maximum and rounded half up
    to match Kotlin's roundToInt."""
    categories = content["categories"]
    mean = sum(grades[category["id"]] / category["gradeScale"]["max"] for category in categories) / len(categories)
    return math.floor(content["outputMaxPoints"] * mean + 0.5)


def seeded_matrix_points(content: dict[str, object], maximum: int, index: int) -> int:
    column_index = min(3, round(3 * seeded_target_points(maximum, index) / maximum))
    fraction = COLUMN_FRACTIONS[column_index]
    return sum(
        math.floor(fraction / 100 * category["maxPoints"] + 0.5)
        for category in content["categories"]
    )


def annotation_examples_by_exercise(
    documents_path: Path,
) -> dict[int, list[tuple[str, dict, dict | None, dict | None]]]:
    """Load fixture annotations by exercise, retaining the file key prefix for
    use with each student's submission."""
    documents = json.loads(documents_path.read_text(encoding="utf-8"))
    by_exercise: dict[int, list[tuple[str, dict, dict | None, dict | None]]] = {}
    for item in documents:
        excerpts = item.get("sourceExcerpts", {})
        anchors = item.get("sourceAnchors", {})
        for file_key, annotations in item["document"]["fileAnnotations"].items():
            base, _, version = file_key.rpartition("@")
            exercise_id = int(version.split(":")[0])
            for annotation in annotations:
                by_exercise.setdefault(exercise_id, []).append(
                    (
                        base,
                        annotation,
                        excerpts.get(annotation["id"]),
                        anchors.get(annotation["id"]),
                    )
                )
    return by_exercise


def seeded_file_annotations(
    examples: list[tuple[str, dict, dict | None, dict | None]],
    exercise_id: int,
    student_id: int,
    submission_id: int,
    sources: dict[str, str],
) -> tuple[dict[str, list[dict]], dict[str, dict]]:
    file_annotations: dict[str, list[dict]] = {}
    source_excerpts: dict[str, dict] = {}
    for base, annotation, excerpt, anchor in examples:
        file_key = f"{base}@{exercise_id}:{submission_id}"
        seeded = json.loads(json.dumps(annotation))
        original_id = seeded["id"]
        seeded["id"] = deterministic_generated_id(
            f"{original_id}/student/{student_id}"
        )
        filename = urllib.parse.unquote(base.split("/", 2)[2])
        source = sources.get(filename)
        if excerpt is not None:
            if source is None:
                raise RuntimeError(
                    f"Submission {submission_id} is missing annotated source {filename}"
                )
            offset = excerpt["firstLine"] - 1
            excerpt_region = {
                key: value - offset if key in {"startLine", "endLine"} else value
                for key, value in seeded["region"].items()
            }
            selection = selected_text(excerpt["text"], excerpt_region)
            try:
                seeded["region"] = relocate_region(
                    source,
                    selection,
                    seeded["region"],
                    anchor,
                )
            except ValueError as error:
                raise ValueError(
                    f"Could not relocate annotation {original_id} in {file_key} "
                    f"for student {student_id}: {error}"
                ) from error
        file_annotations.setdefault(file_key, []).append(seeded)
        if excerpt is not None:
            source_excerpts[seeded["id"]] = capture_source_excerpt(
                source,
                seeded["region"],
                excerpt.get("sourceLanguage"),
            )
    return file_annotations, source_excerpts


def submission_sources(
    backend: str,
    course_id: int,
    exercise_id: int,
    submission_id: int,
    token: str,
) -> dict[str, str]:
    _, content = request_json(
        f"{backend}/internal/frontend/courses/{course_id}/grading/{exercise_id}"
        f"/submissions/{submission_id}/content",
        token,
    )
    sources = {}
    for file in content["files"]:
        encoded = file.get("contentBase64")
        if encoded is None:
            continue
        try:
            sources[file["filename"]] = base64.b64decode(encoded).decode()
        except (ValueError, UnicodeDecodeError) as error:
            raise RuntimeError(
                f"Could not decode submitted source {file['filename']}"
            ) from error
    return sources


def seed_rubrics_assessments(
    runtime: dict[str, object],
    backend: str,
    documents_path: Path,
    assessment_plan: Path,
) -> None:
    course_id = runtime["courseId"]
    token = fixture_token("HANAMI_FIXTURE_STAFF_TOKEN")
    annotation_examples = annotation_examples_by_exercise(documents_path)
    rubrics = rubric_plan()
    rubric_revisions = {}
    publication_targets = []
    unassigned_students = [
        {"studentId": student_id, "assigneeUserId": None}
        for student_id in runtime["students"].values()
    ]
    for alias in RUBRIC_FREE_ALIASES:
        exercise_id = runtime["exercises"][alias]
        request_json(
            f"{backend}/internal/frontend/courses/{course_id}/grading/{exercise_id}/assignments",
            token,
            "PUT",
            unassigned_students,
        )
        rubric_url = f"{backend}/internal/frontend/courses/{course_id}/rubrics/{exercise_id}"
        rubric_status, rubric_body = request_status(rubric_url, token)
        if rubric_status == 404:
            continue
        if rubric_status != 200:
            raise RuntimeError(
                f"Could not inspect the {alias} rubric: {rubric_status} {rubric_body}"
            )
        delete_status, delete_body = request_status(
            rubric_url,
            token,
            "DELETE",
            headers=write_precondition_headers(rubric_url, token),
        )
        if delete_status not in (200, 204):
            raise RuntimeError(
                f"Could not remove the {alias} rubric: {delete_status} {delete_body}"
            )

    for alias, content in rubrics.items():
        exercise_id = runtime["exercises"][alias]
        rubric_url = f"{backend}/internal/frontend/courses/{course_id}/rubrics/{exercise_id}"
        rubric_status, rubric_body = request_status(
            rubric_url,
            token,
            "PUT",
            content,
            headers=write_precondition_headers(rubric_url, token),
        )
        if rubric_status not in (200, 204):
            raise RuntimeError(
                f"Could not store the {alias} rubric: {rubric_status} {rubric_body}"
            )
        rubric_revisions[alias] = require_resource_revision(rubric_url, token)
        request_json(
            f"{backend}/internal/frontend/courses/{course_id}/grading/{exercise_id}/assignments/auto",
            token,
            "POST",
            {"replaceExisting": True},
        )

    for alias in RUBRIC_ALIASES:
        exercise_id = runtime["exercises"][alias]
        maximum = RUBRIC_MAX_POINTS[alias]
        content = rubrics[alias]
        for index, example in enumerate(runtime["gradingExamples"][alias]):
            seeded_status = seeded_assessment_status(index)
            status = "READY" if seeded_status == "SENT" else seeded_status
            incomplete = (alias, index) == INCOMPLETE_DRAFT
            feedback_language = SEEDED_FEEDBACK_LANGUAGES[
                index % len(SEEDED_FEEDBACK_LANGUAGES)
            ]
            category_comments = SEEDED_CATEGORY_COMMENTS[feedback_language]
            points = seeded_target_points(maximum, index)
            if content["type"] == "scale":
                grades = numeric_scale_grades(content, maximum, index)
                selections = {
                    category_id: {
                        "items": [],
                        "grade": grades[category_id],
                        "comment": category_comments[category_id],
                    }
                    for category_id in CATEGORY_IDS
                }
                points = normalized_mean_points(content, grades)
            elif content["type"] == "matrix":
                column_index = min(3, round(3 * points / maximum))
                column_id = COLUMN_IDS[column_index]
                # Rubric.levelPoints rounds each criterion separately before adding the total.
                points = seeded_matrix_points(content, maximum, index)
                selections = {
                    category_id: {
                        "items": [],
                        "ratingId": next(
                            level["id"]
                            for category in content["categories"]
                            if category["id"] == category_id
                            for level in category["levels"]
                            if level["columnId"] == column_id
                        ),
                        "comment": comment,
                    }
                    for category_id, comment in category_comments.items()
                }
            else:
                selections = {
                    CATEGORY_CORRECTNESS: {
                        "items": [],
                        "pointsOverride": min(points, maximum * 3 // 10),
                        "comment": category_comments[CATEGORY_CORRECTNESS],
                    },
                    CATEGORY_DESIGN: {
                        "items": [],
                        "pointsOverride": min(
                            maximum * 4 // 10,
                            max(0, points - maximum * 3 // 10),
                        ),
                        "comment": category_comments[CATEGORY_DESIGN],
                    },
                    CATEGORY_COMMUNICATION: {
                        "items": [],
                        "pointsOverride": min(
                            maximum * 3 // 10,
                            max(0, points - maximum * 7 // 10),
                        ),
                        "comment": category_comments[CATEGORY_COMMUNICATION],
                    },
                }
            if incomplete:
                selections = {CATEGORY_CORRECTNESS: selections[CATEGORY_CORRECTNESS]}
            examples = annotation_examples.get(exercise_id, [])
            sources = (
                submission_sources(
                    backend,
                    course_id,
                    exercise_id,
                    example["submissionId"],
                    token,
                )
                if examples
                else {}
            )
            file_annotations, source_excerpts = seeded_file_annotations(
                examples,
                exercise_id,
                example["studentId"],
                example["submissionId"],
                sources,
            )
            assessment = {
                "rubricRevision": rubric_revisions[alias],
                "submissionId": example["submissionId"],
                "feedbackLanguage": feedback_language,
                "selections": selections,
                "fileAnnotations": file_annotations,
                "sourceExcerpts": source_excerpts,
                "generalFeedback": SEEDED_GENERAL_FEEDBACK[feedback_language],
                "staffNotes": (
                    "Only functionality has been assessed so far. Finish the other "
                    "categories before marking this assessment ready."
                    if incomplete
                    else "Review the score and category feedback before sharing "
                    "this assessment."
                ),
            }
            if alias == "py-data-pipeline" and not incomplete:
                assessment["finalGrade"] = seeded_override_points(maximum, index)
            assessment_path = (
                f"/internal/frontend/courses/{course_id}/grading/{exercise_id}"
                f"/assessments/{example['studentId']}"
            )
            assessment_url = f"{backend}{assessment_path}"
            put_status, put_body = request_status(
                assessment_url, token, "PUT", {"assessment": assessment, "status": status}
            )
            if put_status != 204:
                raise RuntimeError(
                    f"Could not seed the {alias} assessment for student "
                    f"{example['studentId']} (expected a cleared fixture state): "
                    f"{put_status} {put_body}"
                )
            if seeded_status == "SENT":
                _, row = request_json(assessment_url, token)
                published_points = assessment.get("finalGrade", points)
                publication_targets.append(
                    {
                        "alias": alias,
                        "studentId": example["studentId"],
                        "assessmentPath": assessment_path,
                        "assessmentRevision": row["revision"],
                        "expectedPoints": published_points,
                        "expectedMaximum": maximum,
                        "rubric": content,
                        "assessment": row["assessment"],
                        "feedbackLanguage": feedback_language,
                    }
                )
    assessment_plan.parent.mkdir(parents=True, exist_ok=True)
    assessment_plan.write_text(
        json.dumps(publication_targets, indent=2, sort_keys=True) + "\n",
        encoding="utf-8",
    )


def send_assessments(rendered_path: Path, backend: str) -> int:
    token = fixture_token("HANAMI_FIXTURE_STAFF_TOKEN")
    targets = json.loads(rendered_path.read_text(encoding="utf-8"))
    sent = 0
    for target in targets:
        assessment_path = target["assessmentPath"]
        if (
            not assessment_path.startswith("/internal/frontend/courses/")
            or not assessment_path.endswith(f"/assessments/{target['studentId']}")
        ):
            raise RuntimeError(f"Invalid fixture assessment path: {assessment_path}")
        send_status, send_body = request_status(
            f"{backend}{assessment_path}/send",
            token,
            "POST",
            {
                "feedbackHtml": target["feedbackHtml"],
                "assessmentRevision": target["assessmentRevision"],
            },
        )
        if send_status != 200:
            raise RuntimeError(
                f"Could not send the {target['alias']} assessment for student "
                f"{target['studentId']}: {send_status} {send_body}"
            )
        if send_body["state"] != "RECORDED" or send_body["points"] != target["expectedPoints"]:
            raise RuntimeError(
                f"Unexpected publication result for {target['alias']}/{target['studentId']}: "
                f"{send_body}"
            )
        sent += 1
    return sent


def seed_documents(
    runtime: dict[str, object], documents_path: Path, backend: str, email_plan: Path | None
) -> None:
    documents = json.loads(documents_path.read_text(encoding="utf-8"))
    course_id = runtime["courseId"]
    token = fixture_token("HANAMI_FIXTURE_STAFF_TOKEN")
    created = []
    for item in documents:
        alias = item["alias"]
        student_id = item["studentId"]
        document = item["document"]
        url = f"{backend}/internal/frontend/courses/{course_id}/students/{student_id}/documents"
        for existing in list_staff_documents(backend, course_id, token, student_id):
            if existing.get("title") == document["title"]:
                request_json(
                    f"{url}/{existing['id']}",
                    token,
                    "DELETE",
                    headers={"If-Match": f'"{existing["updatedAtMillis"]}"'},
                )
        _, response = request_json(url, token, "POST", document)
        created.append((student_id, response["id"], alias))

    if email_plan is not None:
        plan = [
            {"alias": alias, "studentId": student_id, "documentId": document_id}
            for student_id, document_id, alias in created[:3]
        ]
        email_plan.write_text(json.dumps(plan, indent=2, sort_keys=True) + "\n", encoding="utf-8")


def clear_fixture_code_questions(backend: str, course_id: int, token: str) -> int:
    url = f"{backend}/internal/frontend/courses/{course_id}/code-questions"
    status, response = request_status(f"{url}/mine", token)
    if status != 200:
        raise RuntimeError(f"Could not list fixture code questions: {status} {response}")
    removed = 0
    for summary in response["items"]:
        if not summary["title"].startswith(CODE_QUESTION_TITLE_PREFIX):
            continue
        status, result = request_status(
            f"{url}/{summary['id']}",
            token,
            "DELETE",
            headers={"If-Match": f'"{summary["updatedAtMillis"]}"'},
        )
        if status != 204:
            raise RuntimeError(
                f"Could not delete fixture code question {summary['id']}: {status} {result}"
            )
        removed += 1
    return removed


def seed_code_questions(runtime: dict[str, object], backend: str) -> None:
    course_id = runtime["courseId"]
    token = fixture_token("HANAMI_FIXTURE_STUDENT_TOKEN")
    base_url = f"{backend}/internal/frontend/courses/{course_id}/code-questions"
    clear_fixture_code_questions(backend, course_id, token)
    fixtures = [
        {
            "title": f"{CODE_QUESTION_TITLE_PREFIX} retry boundary",
            "retentionDays": 1,
            "files": [
                (
                    "retry_controller.py",
                    "from dataclasses import dataclass\n\n"
                    "@dataclass\n"
                    "class RetryState:\n"
                    "    attempts: int = 0\n\n"
                    "def next_delay(state: RetryState) -> int:\n"
                    "    state.attempts += 1\n"
                    "    return min(30, 2 ** state.attempts)\n",
                ),
                (
                    "test_retry_controller.py",
                    "from retry_controller import RetryState, next_delay\n\n"
                    "def test_delay_is_bounded():\n"
                    "    state = RetryState(attempts=5)\n"
                    "    assert next_delay(state) == 30\n",
                ),
            ],
            "questions": [
                {
                    "id": "Question0001",
                    "path": "retry_controller.py",
                    "region": {"startLine": 7, "endLine": 9},
                    "markdown": (
                        "Should `next_delay` mutate the state, or would returning the next "
                        "state make retries easier to test?"
                    ),
                }
            ],
        },
        {
            "title": f"{CODE_QUESTION_TITLE_PREFIX} state transition",
            "retentionDays": 7,
            "files": [
                (
                    "Worker.scala",
                    "enum WorkerState:\n"
                    "  case Idle, Running, Failed\n\n"
                    "final case class Worker(state: WorkerState, failures: Int):\n"
                    "  def start: Worker = copy(state = WorkerState.Running)\n"
                    "  def fail: Worker = copy(state = WorkerState.Failed, failures = failures + 1)\n",
                ),
                (
                    "Main.scala",
                    "@main def runWorker(): Unit =\n"
                    "  val worker = Worker(WorkerState.Idle, 0).start.fail\n"
                    "  println(worker)\n",
                ),
            ],
            "questions": [
                {
                    "id": "Question0002",
                    "path": "Worker.scala",
                    "region": {"startLine": 4, "endLine": 6},
                    "markdown": (
                        "Is this immutable transition API enough to prevent invalid starts "
                        "from the failed state?"
                    ),
                },
                {
                    "id": "Question0003",
                    "path": "Main.scala",
                    "region": {"startLine": 1, "endLine": 3},
                    "markdown": "Where should transition failures be reported to the caller?",
                },
            ],
        },
        {
            "title": f"{CODE_QUESTION_TITLE_PREFIX} validation ownership",
            "retentionDays": 30,
            "files": [
                (
                    "validation.py",
                    "def normalized_limit(raw: str) -> int:\n"
                    "    value = int(raw.strip())\n"
                    "    if value < 1 or value > 100:\n"
                    "        raise ValueError('limit must be between 1 and 100')\n"
                    "    return value\n",
                ),
                (
                    "service.py",
                    "from validation import normalized_limit\n\n"
                    "def page_size(query: dict[str, str]) -> int:\n"
                    "    return normalized_limit(query.get('limit', '20'))\n",
                ),
                (
                    "README.md",
                    "# Validation boundary\n\n"
                    "The HTTP adapter passes query values to the service layer.\n",
                ),
            ],
            "questions": [
                {
                    "id": "Question0004",
                    "path": "validation.py",
                    "region": {"startLine": 1, "endLine": 5},
                    "markdown": (
                        "Does parsing belong here, or should the HTTP adapter pass a typed "
                        "integer into the service?"
                    ),
                }
            ],
        },
    ]
    created_ids = []
    for fixture in fixtures:
        status, created = request_multipart(
            base_url,
            token,
            {
                "title": fixture["title"],
                "retentionDays": fixture["retentionDays"],
            },
            fixture["files"],
        )
        if status != 201:
            raise RuntimeError(f"Could not create fixture code question: {status} {created}")
        request_id = created["id"]
        status, detail = request_status(f"{base_url}/{request_id}", token)
        if status != 200:
            raise RuntimeError(f"Could not read fixture code question {request_id}: {status} {detail}")
        files_by_path = {file["path"]: file["id"] for file in detail["files"]}
        questions = [
            {
                "id": question["id"],
                "fileId": files_by_path[question["path"]],
                "region": question["region"],
                "markdown": question["markdown"],
            }
            for question in fixture["questions"]
        ]
        status, result = request_status(
            f"{base_url}/{request_id}",
            token,
            "PUT",
            {
                "title": fixture["title"],
                "retentionDays": fixture["retentionDays"],
                "questions": questions,
            },
            headers={"If-Match": f'"{created["updatedAtMillis"]}"'},
        )
        if status != 204:
            raise RuntimeError(f"Could not annotate fixture code question: {status} {result}")
        created_ids.append(request_id)

    status, mine = request_status(f"{base_url}/mine", token)
    if status != 200:
        raise RuntimeError(f"Could not verify fixture code questions: {status} {mine}")
    summaries = {summary["id"]: summary for summary in mine["items"]}
    for fixture, request_id in zip(fixtures, created_ids, strict=True):
        summary = summaries.get(request_id)
        if summary is None or summary["title"] != fixture["title"]:
            raise RuntimeError(f"Fixture code question {request_id} is missing from the student list")
        status, detail = request_status(f"{base_url}/{request_id}", token)
        expected_paths = {path for path, _ in fixture["files"]}
        if (
            status != 200
            or {file["path"] for file in detail["files"]} != expected_paths
            or len(detail["questions"]) != len(fixture["questions"])
        ):
            raise RuntimeError(f"Fixture code question {request_id} failed verification: {detail}")


def send_emails(runtime: dict[str, object], emails_path: Path, backend: str) -> int:
    entries = json.loads(emails_path.read_text(encoding="utf-8"))
    course_id = runtime["courseId"]
    token = fixture_token("HANAMI_FIXTURE_STAFF_TOKEN")
    revisions = {
        summary["id"]: summary["updatedAtMillis"]
        for summary in list_staff_documents(backend, course_id, token)
    }
    for entry in entries:
        document_id = entry["documentId"]
        if document_id not in revisions:
            raise RuntimeError(f"Fixture feedback document {document_id} is missing")
        status, response = request_json(
            f"{backend}/internal/frontend/courses/{course_id}/students/{entry['studentId']}/email",
            token,
            "POST",
            {
                "subject": entry["subject"],
                "html": entry["html"],
                "documentId": document_id,
                "expectedUpdatedAtMillis": revisions[document_id],
            },
        )
        if status != 200:
            raise RuntimeError(f"Could not send fixture feedback email: {status} {response}")
    return len(entries)


def materialize_template_catalog(runtime: dict[str, object], root: Path) -> int:
    aliases = json.loads((root / "fixtures/assignment-aliases.json").read_text(encoding="utf-8"))
    static = root / "_static"
    modules_dir = static / "modules"
    if modules_dir.exists():
        shutil.rmtree(modules_dir)
    modules = []
    exercise_modules = {}
    for alias, metadata in sorted(aliases.items()):
        if alias == "zip-capstone":
            continue
        name = "".join(part.capitalize() for part in alias.split("-"))
        source = root / "templates" / metadata["module"] / alias
        write_zip(modules_dir / f"{name}-1.0.zip", name, source)
        modules.append(
            {
                "name": name,
                "url": f"http://grader:8080/static/default/_static/modules/{name}-1.0.zip",
                "version": "1.0",
                "language": "en",
            }
        )
        exercise_modules[str(runtime["exercises"][alias])] = {
            "en": name,
            "fi": name,
            "sv": name,
        }
    manifest = {
        "id": str(runtime["courseId"]),
        "name": "Test Course",
        "modules": modules,
        "exerciseModules": exercise_modules,
    }
    static.mkdir(parents=True, exist_ok=True)
    manifest_path = static / "hanami_course_config.json"
    manifest_path.write_text(
        json.dumps(manifest, indent=2, sort_keys=True) + "\n",
        encoding="utf-8",
    )
    compiled_static = root / "_build/html/_static"
    compiled_static.mkdir(parents=True, exist_ok=True)
    shutil.copytree(modules_dir, compiled_static / "modules", dirs_exist_ok=True)
    shutil.copy2(manifest_path, compiled_static / manifest_path.name)
    return len(modules)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--runtime", type=Path)
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parent)
    parser.add_argument("--backend", default="http://localhost:8088")
    parser.add_argument("--aplus", default="http://localhost:8000")
    parser.add_argument("--documents", type=Path)
    parser.add_argument("--catalog-only", action="store_true")
    parser.add_argument("--documents-only", action="store_true")
    parser.add_argument("--email-plan", type=Path)
    parser.add_argument("--send-emails", type=Path)
    parser.add_argument("--assessment-plan", type=Path)
    parser.add_argument("--send-assessments", type=Path)
    parser.add_argument("--clear", action="store_true")
    args = parser.parse_args()
    os.environ["HANAMI_BACKEND_URL"] = args.backend
    if args.clear:
        token = os.environ.get("HANAMI_FIXTURE_TOKEN", "")
        if not token:
            raise SystemExit("--clear requires the teacher token in HANAMI_FIXTURE_TOKEN")
        clear_fixture_state(
            args.backend,
            args.aplus,
            token,
            manual_grading_secret(),
            fixture_document_prefix(args.root),
        )
        return
    if args.runtime is None:
        parser.error("--runtime is required unless --clear is given")
    runtime = json.loads(args.runtime.read_text(encoding="utf-8"))
    if args.catalog_only:
        count = materialize_template_catalog(runtime, args.root)
        print(f"Materialized {count} template modules for A+ course {runtime['courseId']}")
        return
    if args.documents is None:
        parser.error("--documents is required")
    if args.send_assessments:
        sent = send_assessments(args.send_assessments, args.backend)
        print(f"Sent {sent} rendered fixture assessments to A+")
        return
    if args.send_emails:
        sent = send_emails(runtime, args.send_emails, args.backend)
        print(f"Sent {sent} rendered fixture feedback emails")
        return
    if args.documents_only:
        seed_documents(runtime, args.documents, args.backend, args.email_plan)
        print("Imported validated SARIF fixture documents")
        return
    if args.assessment_plan is None:
        parser.error("--assessment-plan is required")
    course_id = runtime["courseId"]
    seed_rubrics_assessments(runtime, args.backend, args.documents, args.assessment_plan)
    seed_documents(runtime, args.documents, args.backend, args.email_plan)
    seed_code_questions(runtime, args.backend)
    print(f"Materialized Hanami fixtures for A+ course {course_id}")


if __name__ == "__main__":
    main()
