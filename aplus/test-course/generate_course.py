#!/usr/bin/env python3
"""Generate the deterministic Hanami test course."""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import shutil
import textwrap
from dataclasses import asdict, dataclass
from pathlib import Path

from hanami_ids import deterministic_generated_id


@dataclass(frozen=True)
class Assignment:
    module: str
    module_title: str
    slug: str
    title: str
    kind: str
    points: int
    gradable: bool = False
    manual: bool = False


ASSIGNMENTS = (
    Assignment("01-python-foundations", "Python foundations", "py-sequence-lab", "Sequence laboratory", "python", 40),
    Assignment("01-python-foundations", "Python foundations", "py-inventory-rules", "Inventory rules", "python", 50),
    Assignment("02-python-data", "Python data pipelines", "py-data-pipeline", "Resilient data pipeline", "python", 100, True),
    Assignment("02-python-data", "Python data pipelines", "py-quality-report", "Quality report", "python", 60),
    Assignment("03-python-services", "Python services", "py-service-boundaries", "Service boundaries", "python", 70),
    Assignment("03-python-services", "Python services", "py-retry-controller", "Retry controller", "python", 80),
    Assignment("04-scala-core", "Scala functional core", "scala-domain-model", "Domain model", "scala", 60),
    Assignment("04-scala-core", "Scala functional core", "scala-state-machine", "State machine", "scala", 80),
    Assignment("05-scala-concurrency", "Scala concurrency", "scala-workflow", "Concurrent workflow", "scala", 120, True),
    Assignment("05-scala-concurrency", "Scala concurrency", "scala-stream-monitor", "Stream monitor", "scala", 90),
    Assignment("06-integration", "Integration capstone", "mixed-incident-console", "Incident console", "mixed", 100),
    Assignment("06-integration", "Integration capstone", "zip-capstone", "Signal Lost capstone", "zip", 200, True, True),
)

TA_DATA = (
    ("Jaakko Aaltolainen", "jaakko", ("en", "fi", "sv"), "TEACHER"),
    ("Andy Assistant", "andy", ("en", "fi", "sv"), "ASSISTANT"),
    ("Bella Assistant", "bella", ("en", "fi", "sv"), "ASSISTANT"),
    ("Carla Assistant", "carla", ("en", "fi"), "ASSISTANT"),
    ("David Assistant", "david", ("en", "fi"), "ASSISTANT"),
    ("Elina Assistant", "elina", ("en", "fi"), "ASSISTANT"),
    ("Farid Assistant", "farid", ("en", "fi"), "ASSISTANT"),
    ("Greta Assistant", "greta", ("en",), "ASSISTANT"),
    ("Hugo Assistant", "hugo", ("en",), "ASSISTANT"),
    ("Iiris Assistant", "iiris", ("en",), "ASSISTANT"),
)

PYTHON_FILES = ("main.py", "models.py", "repository.py", "services.py", "validation.py", "reporting.py")
SCALA_FILES = ("Main.scala", "Models.scala", "Repository.scala", "Services.scala", "Validation.scala", "Reporting.scala")

# The manual capstone is served by the Hanami A+ assess adapter instead of the grader, so A+ must
# reach the adapter container directly. Braces are forbidden here: a-plus-rst-tools passes the
# service URL through str.format.
ADAPTER_SERVICE_URL = "http://adapter:8090/assess"


def write(path: Path, content: str, executable: bool = False) -> None:
    rendered = content.rstrip() + "\n"
    if path.exists() and path.read_text(encoding="utf-8") == rendered:
        if executable:
            path.chmod(0o755)
        return
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(rendered, encoding="utf-8")
    if executable:
        path.chmod(0o755)


def python_source(assignment: Assignment, filename: str) -> str:
    stem = Path(filename).stem
    title = assignment.title.replace('"', "")
    lines = [
        f'"""{stem.replace("_", " ").capitalize()} module for {title.lower()}."""',
        "",
        "from __future__ import annotations",
        "",
        "from dataclasses import dataclass",
        "from typing import Iterable, Mapping, Sequence",
        "",
        "",
        "@dataclass(frozen=True)",
        f"class {camel(stem)}Record:",
        "    key: str",
        "    value: int",
        "    labels: tuple[str, ...] = ()",
        "",
        "    def normalized(self) -> tuple[str, int, tuple[str, ...]]:",
        "        labels = tuple(sorted({label.strip().lower() for label in self.labels if label.strip()}))",
        "        return self.key.strip().lower(), max(0, self.value), labels",
        "",
        "",
        "def normalize_records(records: Iterable[" + camel(stem) + "Record]) -> list[" + camel(stem) + "Record]:",
        "    normalized: list[" + camel(stem) + "Record] = []",
        "    for record in records:",
        "        key, value, labels = record.normalized()",
        "        if not key:",
        "            continue",
        "        normalized.append(" + camel(stem) + "Record(key, value, labels))",
        "    return sorted(normalized, key=lambda item: (item.key, item.value, item.labels))",
        "",
        "",
    ]
    for index in range(1, 20):
        lines.extend(
            [
                f"def rule_{index:02d}(records: Sequence[{camel(stem)}Record], limit: int = {index + 4}) -> int:",
                f'    """Score records with rule {index:02d}\'s limit and position-based weights."""',
                "    total = 0",
                "    for position, record in enumerate(normalize_records(records), start=1):",
                f"        weight = (position % {index % 5 + 2}) + 1",
                "        if record.value <= limit:",
                "            total += record.value * weight",
                "        elif record.labels:",
                "            total += len(record.labels) + limit",
                "        else:",
                "            total += limit",
                "    return total",
                "",
                "",
            ]
        )
    lines.extend(
        [
            "def summarize(records: Sequence[" + camel(stem) + "Record]) -> Mapping[str, int]:",
            "    values = normalize_records(records)",
            "    return {",
            "        \"count\": len(values),",
            "        \"points\": sum(item.value for item in values),",
            "        \"labels\": sum(len(item.labels) for item in values),",
            "    }",
        ]
    )
    return "\n".join(lines)


def scala_source(assignment: Assignment, filename: str) -> str:
    stem = Path(filename).stem
    type_name = camel(stem)
    package = assignment.slug.replace("-", "_")
    lines = [
        f"package testcourse.{package}",
        "",
        "import scala.collection.immutable.{List, Map}",
        "",
        f"final case class {type_name}Record(key: String, value: Int, labels: List[String] = Nil):",
        "  def normalized: (String, Int, List[String]) =",
        "    val cleanLabels = labels.map(_.trim.toLowerCase).filter(_.nonEmpty).distinct.sorted",
        "    (key.trim.toLowerCase, value.max(0), cleanLabels)",
        "",
        f"object {type_name}:",
        f'  val assignmentLabel = "{assignment.title}"',
        "",
        f"  def normalize(records: List[{type_name}Record]): List[{type_name}Record] =",
        "    records.flatMap: record =>",
        "      val (key, value, labels) = record.normalized",
        "      Option.when(key.nonEmpty)(record.copy(key = key, value = value, labels = labels))",
        "    .sortBy(record => (record.key, record.value, record.labels.mkString(\"|\")))",
        "",
    ]
    for index in range(1, 31):
        lines.extend(
            [
                f"  def rule{index:02d}(records: List[{type_name}Record], limit: Int = {index + 4}): Int =",
                "    normalize(records).zipWithIndex.foldLeft(0):",
                "      case (total, (record, offset)) =>",
                f"        val weight = offset % {index % 5 + 2} + 1",
                "        if record.value <= limit then total + record.value * weight",
                "        else if record.labels.nonEmpty then total + record.labels.size + limit",
                "        else total + limit",
                "",
            ]
        )
    lines.extend(
        [
            f"  def summarize(records: List[{type_name}Record]): Map[String, Int] =",
            "    val values = normalize(records)",
            "    Map(",
            '      "count" -> values.size,',
            '      "points" -> values.map(_.value).sum,',
            '      "labels" -> values.map(_.labels.size).sum,',
            "    )",
            "",
            f"  def labelFor(record: {type_name}Record): String =",
            f'    s"${{record.key}} in $assignmentLabel: ${{record.value}}"',
        ]
    )
    return "\n".join(lines)


def camel(value: str) -> str:
    return "".join(part.capitalize() for part in re.split(r"[^a-zA-Z0-9]+", value) if part)


def submit_options(assignment: Assignment) -> list[str]:
    if assignment.kind != "zip":
        return [f"  :config: exercises/{assignment.slug}/config.yaml"]
    # The capstone posts straight to the adapter, but its data-only config.yaml must still flow
    # into index.yaml: A+ copies exercise_info from it, and Hanami drops any exercise whose
    # form_spec has no file field. :no-configure: keeps the exercise off the grader.
    return [
        f"  :config: exercises/{assignment.slug}/config.yaml",
        "  :no-configure:",
    ]


def config_yaml(assignment: Assignment, filenames: tuple[str, ...]) -> str:
    if assignment.kind == "zip":
        # Data-only entry: url sends submissions to the adapter, while view_type plus files make
        # mooc-grader's aplus-json derive exercise_info.form_spec, which A+ stores and Hanami's
        # course structure requires before it treats the exercise as gradable. A literal
        # exercise_info key would be discarded: util/export.py always rebuilds it from files.
        return f"""---
title: {assignment.title}
url: {ADAPTER_SERVICE_URL}
view_type: access.types.stdasync.acceptFiles
files:
  - field: archive
    name: signal-lost.zip
"""
    files = "\n".join(
        f"  - field: file{index}\n    name: {filename}" for index, filename in enumerate(filenames, 1)
    )
    if assignment.kind in {"scala", "mixed"}:
        container = f"""container:
  image: hanami-scala-cli-grader:1.14.0
  mount: exercises/{assignment.slug}
  cmd: /exercise/run.sh"""
    else:
        container = f"""container:
  image: apluslms/grade-python:3.13-5.0-4.13@sha256:f8a979e669ce6d6390979adb5a477370843dddb925bfa5d0f6d5ae55bef03e6a
  mount: exercises/{assignment.slug}
  cmd: /exercise/run.sh"""
    return f"""---
title: {assignment.title}
description: Hanami Test Course assignment {assignment.slug}
instructions: |
  <p>Submit every file. The long starter regions intentionally exercise template folding.</p>
view_type: access.types.stdasync.acceptFiles
files:
{files}

{container}
"""


def standard_runner(kind: str, max_points: int) -> str:
    if kind == "scala":
        check = "scala-cli compile . --scala 3.3.8 --server=false"
    elif kind == "mixed":
        check = "python3 -m compileall -q . && scala-cli compile . --scala 3.3.8 --server=false"
    else:
        check = "python3 -m compileall -q ."
    return f"""#!/usr/bin/env bash
set -euo pipefail
feedback=/tmp/hanami-feedback.html
if {check}; then
  points={max_points}
  printf '<p>Compilation and fixture checks passed.</p>' > "$feedback"
else
  points=0
  printf '<p>Compilation failed. Inspect the submitted source files.</p>' > "$feedback"
fi
curl --fail --silent --show-error -X POST "$REC/container-post" \\
  --data-urlencode "sid=$SID" \\
  --data-urlencode "points=$points" \\
  --data-urlencode "max_points={max_points}" \\
  --data-urlencode "feedback@$feedback"
"""


def generate_sources(root: Path, assignment: Assignment) -> tuple[str, ...]:
    if assignment.kind == "zip":
        return ("signal-lost.zip",)
    if assignment.kind == "scala":
        filenames = SCALA_FILES
    elif assignment.kind == "mixed":
        filenames = ("main.py", "models.py", "services.py", "Main.scala", "Models.scala", "Services.scala")
    else:
        filenames = PYTHON_FILES
    template = root / "templates" / assignment.module / assignment.slug
    for filename in filenames:
        source = scala_source(assignment, filename) if filename.endswith(".scala") else python_source(assignment, filename)
        write(template / filename, source)
    return filenames


def generate_course(root: Path) -> None:
    for generated_root in (root / "modules", root / "exercises", root / "templates"):
        if generated_root.exists():
            shutil.rmtree(generated_root)
    write(
        root / "course.yml",
        """---
version: 2
steps:
  - img: apluslms/compile-rst:4.3@sha256:e9e769423f0f1746393d921f5ee5647b9d4a97dfaf1c188c86a1c15d58683d0a
    cmd: make touchrst html
    mnt: /compile
    env: {STATIC_CONTENT_HOST: "http://grader:8080/static/default"}
""",
    )
    write(
        root / "index.rst",
        """:index-mode: toc
:enrollment-audience: all
:view-content-to: public

Test Course
===========

.. toctree::
  :maxdepth: 2

  modules/01-python-foundations/index
  modules/02-python-data/index
  modules/03-python-services/index
  modules/04-scala-core/index
  modules/05-scala-concurrency/index
  modules/06-integration/index
""",
    )
    by_module: dict[str, list[Assignment]] = {}
    alias_manifest: dict[str, dict[str, object]] = {}
    for assignment in ASSIGNMENTS:
        by_module.setdefault(assignment.module, []).append(assignment)
        filenames = generate_sources(root, assignment)
        exercise = root / "exercises" / assignment.slug
        write(exercise / "config.yaml", config_yaml(assignment, filenames))
        if assignment.kind != "zip":
            write(exercise / "run.sh", standard_runner(assignment.kind, assignment.points), executable=True)
        alias_manifest[assignment.slug] = {
            "module": assignment.module,
            "title": assignment.title,
            "kind": assignment.kind,
            "points": assignment.points,
            "gradable": assignment.gradable,
            "manual": assignment.manual,
            "files": list(filenames),
        }
    for module, assignments in by_module.items():
        title = assignments[0].module_title
        content = [title, "=" * len(title), ""]
        for assignment in assignments:
            content.extend(
                [
                    assignment.title,
                    "-" * len(assignment.title),
                    "",
                    f".. submit:: {assignment.slug} {assignment.points}",
                    *submit_options(assignment),
                    "",
                ]
            )
        write(root / "modules" / module / "index.rst", "\n".join(content))
    write(root / "fixtures" / "assignment-aliases.json", json.dumps(alias_manifest, indent=2, sort_keys=True))
    write(
        root / "fixtures" / "fixture-constants.json",
        json.dumps({"fixtureDocumentTitlePrefix": "Fixture feedback:"}, indent=2, sort_keys=True),
    )
    write(root / "fixtures" / "people.json", json.dumps(people_fixture(), indent=2, sort_keys=True))
    write(root / "fixtures" / "feedback-examples.sarif", json.dumps(sarif_fixture(), indent=2, sort_keys=True))
    write(root / "fixtures" / "fixture-style.md", style_guide())


def people_fixture() -> dict[str, object]:
    students = []
    languages = ("en",) * 40 + ("fi",) * 40 + ("sv",) * 20
    decoys = {0: "bo", 20: "leo", 40: "ana"}
    for index, language in enumerate(languages, 1):
        owner = TA_DATA[(index - 1) // 10][1]
        tags = [language, owner]
        if index - 1 in decoys:
            tags.append(decoys[index - 1])
        students.append(
            {
                "username": f"student{index:03d}",
                "studentNumber": f"s{1000000 + index}",
                "fullName": f"Student {index:03d}",
                "email": f"student{index:03d}@example.test",
                "language": language,
                "feedbackTag": owner,
                "tags": tags,
            }
        )
    return {
        "teacher": {"username": "teacher", "role": "TEACHER"},
        "graders": [
            {"name": name, "tag": tag, "languages": list(languages), "role": role}
            for name, tag, languages, role in TA_DATA
        ],
        "students": students,
        "pairStudentNumbers": [
            [f"s{1000000 + 81 + offset * 2}", f"s{1000000 + 82 + offset * 2}"] for offset in range(10)
        ],
    }


def sarif_fixture() -> dict[str, object]:
    results = []
    examples = (
        (
            "py-data-pipeline",
            "services.py",
            48,
            "The first record gets a weight of 2 because position starts at 1. "
            "Add a test that makes this indexing choice explicit.",
        ),
        (
            "scala-workflow",
            "Services.scala",
            96,
            "Kun arvo ylittää rajan, tulokseen lisätään tunnisteiden määrä ja "
            "raja-arvo. Lisää testi tapaukselle, jossa tunnisteita on useita.",
        ),
        (
            "mixed-incident-console",
            "main.py",
            132,
            "Den första posten får vikten 2 eftersom räkningen börjar på 1. "
            "Lägg till ett test som visar att det är avsiktligt.",
        ),
    )
    for index, (assignment, filename, line, message) in enumerate(examples, 1):
        annotation_id = deterministic_generated_id(f"feedback-example-{index}")
        results.append(
            {
                "ruleId": f"hanami-example-{index}",
                "level": "note" if index % 2 else "warning",
                "message": {"text": message, "markdown": message},
                "locations": [
                    {
                        "physicalLocation": {
                            "artifactLocation": {"uri": f"alias://{assignment}/{filename}"},
                            "region": {"startLine": line, "endLine": line},
                        }
                    }
                ],
                "fingerprints": {"hanamiAnnotationId/v1": annotation_id},
            }
        )
    return {"version": "2.1.0", "$schema": "https://json.schemastore.org/sarif-2.1.0.json", "runs": [{"tool": {"driver": {"name": "Hanami fixture importer"}}, "results": results}]}


def style_guide() -> str:
    return """# Fixture source style

- Scala block bodies use Scala 3 indentation syntax. Function, class, object,
  trait, enum, given, anonymous-class, control-flow, lambda, and test bodies
  must not use braces as delimiters.
- Braces are allowed in interpolation expressions, grouped imports, strings,
  and comments.
- Every standard assignment has six source files. Generated code files must be
  between 140 and 320 lines so template folding receives substantial regions.
- Student variants are seeded from a SHA-256 hash of username, revision, and file path.
  Each revision changes 8 to 30 percent of the file without changing behavior.
  It expands docstrings, inserts comment blocks at deterministic offsets, and
  adds unused helpers at top-level definitions or class boundaries.
- Students 081 to 100 form ten Swedish-language pairs. Each pair shares one A+
  submission on py-inventory-rules, scala-domain-model, and
  mixed-incident-console; every other standard submission is solo.
"""


def masked_scala_code(source: str) -> str:
    output = list(source)
    index = 0
    state = "code"
    interpolated = False
    # Each frame stores its enclosing string state, interpolation flag, and
    # brace depth. The innermost interpolation is last.
    interpolations: list[list] = []

    def mask(start: int, end: int) -> None:
        for position in range(start, end):
            output[position] = "\n" if source[position] == "\n" else " "

    def identifier_before(position: int) -> bool:
        return position > 0 and (source[position - 1].isalnum() or source[position - 1] == "_")

    while index < len(source):
        if state == "code" and source.startswith("//", index):
            state = "line-comment"
        elif state == "code" and source.startswith("/*", index):
            state = "block-comment"
            mask(index, index + 2)
            index += 2
            continue
        elif state == "code" and source.startswith('"""', index):
            interpolated = identifier_before(index)
            state = "triple-string"
            mask(index, index + 3)
            index += 3
            continue
        elif state == "code" and source[index] == '"':
            interpolated = identifier_before(index)
            state = "string"
        elif state == "code" and source[index] == "'":
            if source.startswith("\\", index + 1) and source.startswith("'", index + 3):
                mask(index, index + 4)
                index += 4
                continue
            if (
                index + 2 < len(source)
                and source[index + 2] == "'"
                and source[index + 1] not in ("\\", "'")
            ):
                mask(index, index + 3)
                index += 3
                continue
        elif state == "code" and interpolations and source[index] == "{":
            interpolations[-1][2] += 1
        elif state == "code" and interpolations and source[index] == "}":
            frame = interpolations[-1]
            if frame[2] == 0:
                interpolations.pop()
                state, interpolated = frame[0], frame[1]
            else:
                frame[2] -= 1
        elif (
            state in ("string", "triple-string")
            and interpolated
            and source.startswith("${", index)
        ):
            interpolations.append([state, interpolated, 0])
            state = "code"
            mask(index, index + 2)
            index += 2
            continue
        elif state == "line-comment" and source[index] == "\n":
            state = "code"
        elif state == "block-comment" and source.startswith("*/", index):
            mask(index, index + 2)
            state = "code"
            index += 2
            continue
        elif (
            state == "triple-string"
            and source.startswith('"""', index)
            and not source.startswith('""""', index)
        ):
            mask(index, index + 3)
            state = "code"
            index += 3
            continue
        elif state == "string" and source[index] == "\\" and index + 1 < len(source):
            mask(index, index + 2)
            index += 2
            continue
        elif state == "string" and source[index] == '"':
            output[index] = " "
            state = "code"
            index += 1
            continue
        if state != "code" or interpolations:
            output[index] = "\n" if source[index] == "\n" else " "
        index += 1
    return "".join(output)


def verify_masked_scala_code() -> list[str]:
    errors = []
    escaped_backslash = 'val path = "ends with \\\\"\nval later = { 1 }\n'
    masked = masked_scala_code(escaped_backslash)
    if "{" not in masked or "}" not in masked:
        errors.append("brace mask misses braces after a string ending in an escaped backslash")
    escaped_quote = 'val text = "brace \\" {"\nval later = { 1 }\n'
    masked = masked_scala_code(escaped_quote)
    if masked.count("{") != 1 or masked.count("}") != 1:
        errors.append("brace mask mishandles escaped quotes inside strings")
    triple = 'val doc = """inline { } and " quote"""\nval later = { 1 }\n'
    masked = masked_scala_code(triple)
    if masked.count("{") != 1 or masked.count("}") != 1:
        errors.append("brace mask mishandles triple-quoted strings")
    interpolation = 'val label = s"count ${items.size}"\nval later = { 1 }\n'
    masked = masked_scala_code(interpolation)
    if masked.count("{") != 1 or masked.count("}") != 1:
        errors.append("brace mask no longer hides interpolation braces")
    char_literal = "val brace = '{'\nval close = '}'\nval later = { 1 }\n"
    masked = masked_scala_code(char_literal)
    if masked.count("{") != 1 or masked.count("}") != 1:
        errors.append("brace mask counts braces inside char literals")
    quote_literal = "val quote = '\"'\nval escaped = '\\n'\nval slash = '\\\\'\nval later = { 1 }\n"
    masked = masked_scala_code(quote_literal)
    if masked.count("{") != 1 or masked.count("}") != 1:
        errors.append("brace mask mishandles quote and escaped char literals")
    nested = 'val label = s"${d("{")} tail"\nval later = { 1 }\n'
    masked = masked_scala_code(nested)
    if masked.count("{") != 1 or masked.count("}") != 1:
        errors.append("brace mask leaks braces from strings nested in interpolations")
    return errors


def verify(root: Path) -> None:
    errors = verify_masked_scala_code()
    for assignment in ASSIGNMENTS:
        if assignment.kind == "zip":
            continue
        assignment_root = root / "templates" / assignment.module / assignment.slug
        sources = list(assignment_root.glob("*.py")) + list(assignment_root.glob("*.scala"))
        if len(sources) != 6:
            errors.append(f"{assignment.slug}: expected six source files, got {len(sources)}")
        for source_path in sources:
            lines = source_path.read_text(encoding="utf-8").splitlines()
            if not 140 <= len(lines) <= 320:
                errors.append(f"{source_path}: expected 140-320 lines, got {len(lines)}")
            if source_path.suffix == ".scala":
                code = masked_scala_code(source_path.read_text(encoding="utf-8"))
                code = "\n".join("" if line.lstrip().startswith("import ") else line for line in code.splitlines())
                if "{" in code or "}" in code:
                    errors.append(f"{source_path}: braces may not delimit Scala blocks")
    people = json.loads((root / "fixtures" / "people.json").read_text(encoding="utf-8"))
    owners = {grader["tag"]: 0 for grader in people["graders"]}
    languages = {"en": 0, "fi": 0, "sv": 0}
    for student in people["students"]:
        owners[student["feedbackTag"]] += 1
        languages[student["language"]] += 1
    if set(owners.values()) != {10}:
        errors.append(f"feedback ownership is not exactly ten each: {owners}")
    if languages != {"en": 40, "fi": 40, "sv": 20}:
        errors.append(f"language distribution is incorrect: {languages}")
    if errors:
        raise SystemExit("\n".join(errors))
    digest = hashlib.sha256()
    asset_digest = hashlib.sha256()
    asset_roots = {
        "_static",
        "_templates",
        "a-plus-rst-tools",
        "conf.py",
        "course.yml",
        "docker-compile.sh",
        "exercises",
        "grader-scala",
        "index.rst",
        "modules",
        "templates",
    }
    fixture_exclusions = {
        ".assets-sha256",
        "APLUS_MANUAL_LICENSE",
        "README.md",
        "cleanup_live_capstone.py",
        "complete_live_capstone.py",
        "dev.sh",
        "submit_test_course.py",
        "test_hanami_frontend_api.py",
        "token.sh",
        "verify_public_state.py",
    }
    for path in sorted(root.rglob("*")):
        if not path.is_file() or path.name == ".generation-sha256":
            continue
        parts = path.relative_to(root).parts
        if "_build" in parts or "__pycache__" in parts:
            continue
        if path.suffix == ".pyc" or path.name == ".DS_Store":
            continue
        relative_path = path.relative_to(root).as_posix()
        content = path.read_bytes()
        if parts[0] not in fixture_exclusions:
            digest.update(relative_path.encode())
            digest.update(content)
        if parts[0] in asset_roots:
            asset_digest.update(relative_path.encode())
            asset_digest.update(content)
    write(root / ".generation-sha256", digest.hexdigest())
    write(root / ".assets-sha256", asset_digest.hexdigest())


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parent)
    parser.add_argument("--verify-only", action="store_true")
    args = parser.parse_args()
    if not args.verify_only:
        generate_course(args.root)
    verify(args.root)


if __name__ == "__main__":
    main()
