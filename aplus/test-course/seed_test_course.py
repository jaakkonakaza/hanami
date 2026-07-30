#!/usr/bin/env python3
"""Seed the test course through A+ 1.31's Django models."""

from __future__ import annotations

import hashlib
import io
import json
import os
import sys
import zipfile
from contextlib import contextmanager
from datetime import timedelta
from functools import wraps
from pathlib import Path

sys.path.insert(0, "/srv/aplus")
os.environ.setdefault("DJANGO_SETTINGS_MODULE", "aplus.settings")

import django

django.setup()

from django.contrib.auth import get_user_model
from django.core.cache import cache
from django.core.files.base import ContentFile
from django.db import transaction
from django.db.models.signals import m2m_changed, post_delete, post_save, pre_delete
from django.utils import timezone

from course.models import CourseInstance, Enrollment, UserTag, UserTagging
from exercise.cache.points import prefetch_submitters
from exercise.exercisecollection_models import (
    ExerciseCollection,
    update_exercise_collection_submission,
)
from exercise.models import BaseExercise, Submission, SubmittedFile
from external_services.models import LTIService, MenuItem

ROOT = Path(__file__).resolve().parent
ALIASES = json.loads((ROOT / "fixtures" / "assignment-aliases.json").read_text(encoding="utf-8"))
PEOPLE = json.loads((ROOT / "fixtures" / "people.json").read_text(encoding="utf-8"))
LTI_CONSUMER_KEY = os.environ.get("LTI_CONSUMER_KEY", "hanami-test-course")
LTI_CONSUMER_SECRET = os.environ.get(
    "LTI_CONSUMER_SECRET",
    "test-course-lti-signing-secret-development-only",
)
LTI_LAUNCH_URL = os.environ.get("LTI_LAUNCH_URL", "http://localhost:3000/lti/launch")
APLUS_PUBLIC_URL = os.environ.get("APLUS_PUBLIC_URL", "http://localhost:8000").rstrip("/")
COURSE_SLUG = "test-course"
FIXTURE_MARKER = "test-course"
PAIR_ASSIGNMENT_ALIASES = ("py-inventory-rules", "scala-domain-model", "mixed-incident-console")
FIRST_PAIR_STUDENT_INDEX = 81
# materialize_templates.py distributes these into three drafts, three ready, and
# three sent assessments per rubric exercise.
GRADING_EXAMPLES_PER_EXERCISE = 9
SENT_CAPSTONE_ASSESSMENTS = 3
DOCUMENT_EXAMPLE_STUDENTS = {
    "py-data-pipeline": 1,
    "scala-workflow": 41,
    "mixed-incident-console": 81,
}


@contextmanager
def pause_redundant_submission_signals():
    disconnected = []
    signal_targets = (
        (post_save, Submission),
        (post_delete, Submission),
        (m2m_changed, Submission.submitters.through),
    )
    for signal, sender in signal_targets:
        synchronous, asynchronous = signal._live_receivers(sender)
        if asynchronous:
            raise RuntimeError("Unexpected asynchronous A+ submission signal")
        for receiver in synchronous:
            if receiver.__module__ == "lib.cache.cached" and signal.disconnect(receiver, sender=sender):
                disconnected.append((signal, sender, receiver))

    if pre_delete.disconnect(prefetch_submitters, sender=Submission):
        disconnected.append((pre_delete, Submission, prefetch_submitters))
    if not ExerciseCollection.objects.exists() and post_save.disconnect(
        update_exercise_collection_submission,
        sender=Submission,
    ):
        disconnected.append((post_save, Submission, update_exercise_collection_submission))

    try:
        yield
    finally:
        for signal, sender, receiver in disconnected:
            signal.connect(receiver, sender=sender, weak=False)


def batch_submission_maintenance(seed_function):
    @wraps(seed_function)
    def inner(*args, **kwargs):
        with pause_redundant_submission_signals():
            result = seed_function(*args, **kwargs)
            transaction.on_commit(cache.clear)
            return result

    return inner


def upsert_user(username: str, full_name: str, email: str, student_number: str = ""):
    user_model = get_user_model()
    user, _ = user_model.objects.get_or_create(username=username)
    first, _, last = full_name.partition(" ")
    user.first_name = first
    user.last_name = last
    user.email = email
    user.set_password(username)
    user.save()
    profile = user.userprofile
    profile.student_id = student_number
    profile.save(update_fields=["student_id"])
    return user


def exercise_map(instance: CourseInstance) -> dict[str, BaseExercise]:
    exercises = BaseExercise.objects.filter(course_module__course_instance=instance)
    resolved: dict[str, BaseExercise] = {}
    for alias in ALIASES:
        matches = [exercise for exercise in exercises if exercise.url.rstrip("/").endswith(alias)]
        if len(matches) != 1:
            raise RuntimeError(f"Expected one exercise for alias {alias}, got {[item.url for item in matches]}")
        resolved[alias] = matches[0]
    return resolved


def configure_lti(instance: CourseInstance) -> MenuItem:
    services = LTIService.objects.filter(consumer_key=LTI_CONSUMER_KEY).order_by("id")
    service = services.first()
    if service is None:
        service = LTIService(consumer_key=LTI_CONSUMER_KEY)
    else:
        services.exclude(id=service.id).delete()
    service.url = LTI_LAUNCH_URL
    service.destination_region = LTIService.DESTINATION_REGION.INTERNAL
    service.privacy_notice_url = ""
    service.menu_label = "Hanami"
    service.menu_icon_class = "postcard-heart"
    service.enabled = True
    service.access_settings = LTIService.LTI_ACCESS.PUBLIC_API_YES
    service.consumer_secret = LTI_CONSUMER_SECRET
    service.full_clean()
    service.save()

    menu_item, _ = MenuItem.objects.update_or_create(
        course_instance=instance,
        service_id=service.id,
        defaults={
            "access": MenuItem.ACCESS.STUDENT,
            "menu_label": "Hanami",
            "menu_icon_class": "postcard-heart",
            "menu_weight": 50,
            "enabled": True,
        },
    )
    menu_item.full_clean()
    menu_item.save()
    return menu_item


def reconcile_enrollment(instance: CourseInstance, student_users: list) -> int:
    keep = {user.username for user in student_users}
    keep.update(profile.user.username for profile in instance.teachers)
    keep.update(profile.user.username for profile in instance.assistants)
    keep.add("root")
    stale = Enrollment.objects.filter(course_instance=instance).exclude(
        user_profile__user__username__in=keep
    )
    stale_profile_ids = list(stale.values_list("user_profile_id", flat=True))
    UserTagging.objects.filter(course_instance=instance, user_id__in=stale_profile_ids).delete()
    return stale.delete()[0]


def fixture_submissions(exercise: BaseExercise):
    ids = [
        submission.id
        for submission in Submission.objects.filter(exercise=exercise).only("id", "meta_data")
        if isinstance(submission.meta_data, dict)
        and submission.meta_data.get("fixture") == FIXTURE_MARKER
    ]
    return Submission.objects.filter(id__in=ids)


def create_file(submission: Submission, param_name: str, filename: str, content: bytes) -> None:
    submitted = SubmittedFile(submission=submission, param_name=param_name)
    submitted.file_object.save(filename, ContentFile(content), save=True)


VARIANT_WORDS = (
    "audit", "batch", "cursor", "drift", "epoch", "fanout", "gauge", "harbor",
    "intake", "journal", "kernel", "ledger", "margin", "outline", "payload", "quorum",
)


def indentation_of(line: str) -> str:
    return line[: len(line) - len(line.lstrip())]


def variant_word(digest: bytes, index: int) -> str:
    return VARIANT_WORDS[digest[index % len(digest)] % len(VARIANT_WORDS)]


def docstring_indices(lines: list[str]) -> list[int]:
    indices = []
    for index, line in enumerate(lines):
        stripped = line.strip()
        if stripped.startswith('"""') and stripped.endswith('"""') and len(stripped) >= 7:
            indices.append(index)
    return indices


def anchor_indices(lines: list[str], is_scala: bool) -> list[int]:
    anchors = []
    for index, line in enumerate(lines):
        if is_scala:
            if line.startswith(("final case class ", "object ", "  def ")):
                anchors.append(index)
        elif line.startswith(("def ", "class ")):
            position = index
            while position > 0 and lines[position - 1].startswith("@"):
                position -= 1
            anchors.append(position)
    return anchors


def spread_picks(items: list[int], digest: bytes, byte_index: int, count: int) -> list[int]:
    if not items:
        return []
    count = min(count, len(items))
    stride = max(1, len(items) // count)
    start = digest[byte_index % len(digest)] % stride
    return items[start::stride][:count]


def docstring_block(indent: str, username: str, step: int, digest: bytes, salt: int) -> list[str]:
    return [
        f'{indent}"""{username} revision {step} rechecks the '
        f"{variant_word(digest, salt)} {variant_word(digest, salt + 1)} contract.",
        "",
        f"{indent}Checkpoints for the {variant_word(digest, salt + 2)} pass:",
        f"{indent}- the {variant_word(digest, salt + 3)} path is retraced end to end",
        f"{indent}- the {variant_word(digest, salt + 4)} margin is compared against the outline",
        f'{indent}"""',
    ]


def comment_block(indent: str, prefix: str, username: str, step: int, digest: bytes, salt: int) -> list[str]:
    block = [
        f"{indent}{prefix} {username} revision {step} notes: {variant_word(digest, salt)} review pass",
        f"{indent}{prefix} the {variant_word(digest, salt + 1)} path is retraced before the "
        f"{variant_word(digest, salt + 2)} stage",
        f"{indent}{prefix} the {variant_word(digest, salt + 3)} margin stays within the recorded outline",
        f"{indent}{prefix} outcome: the {variant_word(digest, salt + 4)} journal matches the epoch",
    ]
    if digest[salt % len(digest)] % 2:
        block.append(
            f"{indent}{prefix} follow-up: compare the {variant_word(digest, salt + 5)} gauge next revision"
        )
    return block


def python_helper(username: str, step: int, digest: bytes, offset: int) -> list[str]:
    suffix = digest.hex()[offset * 6:offset * 6 + 6]
    span = digest[5] % 4 + 3
    scale = digest[6] % 7 + 2
    return [
        f"def {username}_probe_{step}_{offset}_{suffix}(seed: int = {digest[4] % 90 + 10}) -> int:",
        f'    """Unused {variant_word(digest, 10 + offset)} probe kept for revision {step} bookkeeping."""',
        f"    checkpoint = seed + {digest[7] % 50 + 5}",
        f"    ledger = [checkpoint + position * {scale} for position in range({span})]",
        "    total = 0",
        "    for position, value in enumerate(ledger, start=1):",
        "        total += value * position",
        f"    if total % {digest[8] % 5 + 2} == 0:",
        f"        total += {digest[9] % 9 + 1}",
        "    return total",
    ]


def scala_helper(indent: str, username: str, step: int, digest: bytes, offset: int) -> list[str]:
    suffix = digest.hex()[offset * 6:offset * 6 + 6]
    span = digest[5] % 4 + 3
    scale = digest[6] % 7 + 2
    return [
        f"{indent}def {username}Probe{step}N{offset}X{suffix}(seed: Int = {digest[4] % 90 + 10}): Int =",
        f"{indent}  val checkpoint = seed + {digest[7] % 50 + 5}",
        f"{indent}  val ledger = List.tabulate({span})(position => checkpoint + position * {scale})",
        f"{indent}  val weighted = ledger.zipWithIndex.map((value, position) => value * (position + 1))",
        f"{indent}  val trimmed = weighted.filter(value => value % 2 == 0)",
        f"{indent}  val total = weighted.sum + trimmed.size",
        f"{indent}  if total % {digest[8] % 5 + 2} == 0 then total + {digest[9] % 9 + 1}",
        f"{indent}  else total",
    ]


def variant(source: str, username: str, revision: int, path: str) -> str:
    is_scala = path.endswith(".scala")
    prefix = "//" if is_scala else "#"
    lines = source.splitlines()
    for step in range(1, revision + 1):
        digest = hashlib.sha256(f"{username}:{step}:{path}".encode()).digest()
        operations = []
        expansions = 0
        if not is_scala:
            for offset, index in enumerate(spread_picks(docstring_indices(lines), digest, 0, 2)):
                indent = indentation_of(lines[index])
                operations.append((index, 1, docstring_block(indent, username, step, digest, 2 + offset * 5)))
                expansions += 1
        helper_count = 1 if expansions else 2
        comment_count = 1 if expansions else 2
        for offset, index in enumerate(spread_picks(anchor_indices(lines, is_scala), digest, 1, helper_count)):
            if is_scala:
                indent = indentation_of(lines[index])
                operations.append((index, 0, scala_helper(indent, username, step, digest, offset) + [""]))
            else:
                operations.append((index, 0, python_helper(username, step, digest, offset) + ["", ""]))
        segment = max(1, len(lines) // (comment_count + 1))
        for slot in range(comment_count):
            position = min(
                len(lines),
                (slot + 1) * segment + digest[(14 + slot) % len(digest)] % segment - segment // 2,
            )
            indent = next((indentation_of(line) for line in lines[position:] if line.strip()), "")
            operations.append(
                (position, 0, comment_block(indent, prefix, username, step, digest, 16 + slot * 6))
            )
        used = set()
        for position, removed, block in sorted(operations, key=lambda op: op[0], reverse=True):
            if position in used:
                continue
            used.add(position)
            lines[position:position + removed] = block
    return "\n".join(lines) + "\n"


def score_history(max_points: int, student_index: int, assignment_index: int, revisions: int) -> list[int]:
    band = (student_index * 7 + assignment_index * 11) % 10
    partial = round(max_points * (0.3 + (band % 5) * 0.1))
    if revisions == 1:
        return [0 if band == 0 else partial if band < 8 else max_points]
    if revisions == 2:
        return [0 if band < 3 else partial, max_points if band >= 6 else partial]
    if (student_index + assignment_index) % 5 == 0:
        return [partial, max_points, max(0, partial // 2)]
    return [0, partial, max_points]


def create_ready_submission(exercise: BaseExercise, users: list, score: int, files: dict[str, bytes], submitted_at) -> Submission:
    submission = Submission.objects.create(
        exercise=exercise,
        status=Submission.STATUS.INITIALIZED,
        feedback=f"<p>Deterministic fixture result: {score}/{exercise.max_points}.</p>",
        assistant_feedback="",
        submission_data={},
        grading_data={"fixture": True},
        meta_data={"fixture": FIXTURE_MARKER},
    )
    submission.submitters.add(*(user.userprofile for user in users))
    submission.set_points(score, exercise.max_points)
    submission.set_ready()
    submission.save()
    Submission.objects.filter(pk=submission.pk).update(submission_time=submitted_at)
    for index, (filename, content) in enumerate(sorted(files.items()), 1):
        create_file(submission, f"file{index}", filename, content)
    return submission


def capstone_archive(student_numbers: list[str]) -> tuple[str, bytes]:
    ordered = sorted(student_numbers)
    filename = "-".join(ordered) + "-signal-lost.zip"
    buffer = io.BytesIO()
    contents = {
        "signal-lost/README.md": "# Signal Lost\n\nManual capstone fixture.\n",
        "signal-lost/pyproject.toml": "[project]\nname = \"signal-lost\"\nversion = \"1.0.0\"\n",
        "signal-lost/src/incident/__init__.py": "\"\"\"Incident package.\"\"\"\n",
        "signal-lost/src/incident/report.py": (ROOT / "templates/02-python-data/py-data-pipeline/reporting.py").read_text(),
        "signal-lost/src/incident/services.py": (ROOT / "templates/03-python-services/py-service-boundaries/services.py").read_text(),
        "signal-lost/src/main/scala/incident/Models.scala": (ROOT / "templates/04-scala-core/scala-domain-model/Models.scala").read_text(),
        "signal-lost/src/main/scala/incident/Services.scala": (ROOT / "templates/05-scala-concurrency/scala-workflow/Services.scala").read_text(),
        "signal-lost/tests/test_report.py": "from incident.report import summarize\n\ndef test_placeholder():\n    assert callable(summarize)\n",
        "signal-lost/docs/architecture.md": "# Architecture\n\nPython intake and Scala workflow are kept in separate bounded contexts.\n",
        "signal-lost/assets/students.txt": "\n".join(ordered) + "\n",
    }
    with zipfile.ZipFile(buffer, "w", zipfile.ZIP_DEFLATED) as archive:
        for path, content in sorted(contents.items()):
            info = zipfile.ZipInfo(path, (2026, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o100644 << 16
            archive.writestr(info, content.encode())
    return filename, buffer.getvalue()


def create_waiting_capstone(exercise: BaseExercise, users: list, student_numbers: list[str]) -> tuple[Submission, dict[str, object]]:
    filename, archive = capstone_archive(student_numbers)
    submission = Submission.objects.create(
        exercise=exercise,
        status=Submission.STATUS.WAITING,
        grade=0,
        service_points=0,
        service_max_points=exercise.max_points,
        feedback="",
        assistant_feedback="",
        submission_data={},
        grading_data={},
        meta_data={"fixture": FIXTURE_MARKER, "manual": True},
    )
    submission.submitters.add(*(user.userprofile for user in users))
    create_file(submission, "archive", filename, archive)
    registration = {
        "registrationKey": f"seeded:{exercise.course_module.course_instance_id}:{exercise.id}:{submission.id}",
        "courseId": exercise.course_module.course_instance_id,
        "exerciseId": exercise.id,
        "submissionId": submission.id,
        "callbackUrl": f"http://plus:8000/api/v2/submissions/{submission.id}/grader/",
        "capability": f"s{submission.id:x}.{submission.hash}",
        "archiveSha256": hashlib.sha256(archive).hexdigest(),
        "filename": filename,
        "submitterIds": sorted(user.userprofile.id for user in users),
        "origin": "SEEDED",
        "expiresAtMillis": int((timezone.now() + timedelta(days=30)).timestamp() * 1000),
    }
    return submission, registration


@transaction.atomic
@batch_submission_maintenance
def seed() -> dict[str, object]:
    CourseInstance.objects.exclude(course__code=COURSE_SLUG).delete()
    instance = CourseInstance.objects.get(course__code="test-course", url="master")
    instance.instance_name = "Test Course"
    instance.group_work_allowed = True
    instance.visible_to_students = True
    instance.view_content_to = CourseInstance.VIEW_ACCESS.PUBLIC
    instance.enrollment_audience = CourseInstance.ENROLLMENT_AUDIENCE.ALL_USERS
    instance.save(update_fields=[
        "instance_name",
        "group_work_allowed",
        "visible_to_students",
        "view_content_to",
        "enrollment_audience",
    ])
    lti_menu_item = configure_lti(instance)
    exercises = exercise_map(instance)

    teacher = upsert_user("teacher", "Course Teacher", "teacher@example.test")
    grader_users = []
    for fixture in PEOPLE["graders"]:
        username = fixture["tag"]
        user = upsert_user(username, fixture["name"], f"{username}@example.test")
        grader_users.append((fixture, user))
    instance.set_teachers([teacher.userprofile, grader_users[0][1].userprofile])
    instance.set_assistants([user.userprofile for _, user in grader_users[1:]])

    student_users = []
    for fixture in PEOPLE["students"]:
        user = upsert_user(
            fixture["username"],
            fixture["fullName"],
            fixture["email"],
            fixture["studentNumber"],
        )
        instance.enroll_student(user)
        student_users.append(user)
    removed = reconcile_enrollment(instance, student_users)
    if removed:
        print(f"Removed {removed} non-fixture enrollments from the course instance")

    colors = ("#2563eb", "#059669", "#dc2626", "#7c3aed", "#d97706", "#0891b2")
    tag_names = ["en", "fi", "sv", "bo", "leo", "ana"] + [item["tag"] for item in PEOPLE["graders"]]
    tags = {}
    for index, slug in enumerate(tag_names):
        tag, _ = UserTag.objects.update_or_create(
            course_instance=instance,
            slug=slug,
            defaults={
                "name": slug.capitalize(),
                "description": f"Test Course fixture tag {slug}",
                "color": colors[index % len(colors)],
                "visible_to_students": True,
            },
        )
        tags[slug] = tag
    UserTagging.objects.filter(course_instance=instance, user__in=[user.userprofile for user in student_users]).delete()
    for fixture, user in zip(PEOPLE["students"], student_users, strict=True):
        for slug in fixture["tags"]:
            UserTagging.objects.create(course_instance=instance, user=user.userprofile, tag=tags[slug])

    for exercise in exercises.values():
        Submission.objects.filter(exercise=exercise).delete()

    base_time = timezone.now() - timedelta(days=45)
    standard_aliases = [alias for alias in ALIASES if alias != "zip-capstone"]
    grading_examples = {
        "py-data-pipeline": [],
        "py-quality-report": [],
        "scala-workflow": [],
    }
    document_examples = {}
    for assignment_index, alias in enumerate(standard_aliases):
        exercise = exercises[alias]
        meta = ALIASES[alias]
        template_root = ROOT / "templates" / meta["module"] / alias
        templates = {name: (template_root / name).read_text(encoding="utf-8") for name in meta["files"]}
        for student_index, user in enumerate(student_users, 1):
            paired = alias in PAIR_ASSIGNMENT_ALIASES and student_index >= FIRST_PAIR_STUDENT_INDEX
            if paired and student_index % 2 == 0:
                continue
            submitters = [user, student_users[student_index]] if paired else [user]
            revisions = 1 + ((student_index + assignment_index) % 3)
            scores = score_history(exercise.max_points, student_index, assignment_index, revisions)
            latest = None
            for revision, score in enumerate(scores, 1):
                files = {
                    name: variant(source, user.username, revision, name).encode()
                    for name, source in templates.items()
                }
                latest = create_ready_submission(
                    exercise,
                    submitters,
                    score,
                    files,
                    base_time + timedelta(hours=assignment_index * 180 + student_index * 2 + revision),
                )
            if alias in grading_examples and student_index <= GRADING_EXAMPLES_PER_EXERCISE:
                grading_examples[alias].append(
                    {
                        "studentId": user.userprofile.id,
                        "submissionId": latest.id,
                        "memberIds": [user.userprofile.id],
                        "weekId": exercise.course_module_id,
                        "files": [
                            {"id": file.id, "filename": file.filename}
                            for file in latest.files.order_by("id")
                        ],
                    }
                )
            if student_index == DOCUMENT_EXAMPLE_STUDENTS.get(alias):
                document_examples[alias] = {
                    "studentId": user.userprofile.id,
                    "submissionId": latest.id,
                    "weekId": exercise.course_module_id,
                    "feedbackLanguage": PEOPLE["students"][student_index - 1]["language"],
                    "files": [
                        {
                            "id": file.id,
                            "filename": file.filename,
                            "content": files[file.filename].decode(),
                        }
                        for file in latest.files.order_by("id")
                    ],
                }

    capstone = exercises["zip-capstone"]
    registrations = []
    for index in range(80):
        _, registration = create_waiting_capstone(
            capstone,
            [student_users[index]],
            [PEOPLE["students"][index]["studentNumber"]],
        )
        registrations.append(registration)
    for pair_index in range(10):
        first = 80 + pair_index * 2
        second = first + 1
        _, registration = create_waiting_capstone(
            capstone,
            [student_users[first], student_users[second]],
            [PEOPLE["students"][first]["studentNumber"], PEOPLE["students"][second]["studentNumber"]],
        )
        registrations.append(registration)

    grading_examples["zip-capstone"] = [
        {
            "studentId": registration["submitterIds"][0],
            "submissionId": registration["submissionId"],
            "memberIds": registration["submitterIds"],
        }
        for registration in registrations[:GRADING_EXAMPLES_PER_EXERCISE]
    ]

    runtime = {
        "courseId": instance.id,
        "coursePath": "test-course/master",
        "courseSlug": COURSE_SLUG,
        "ltiLoginUrl": f"{APLUS_PUBLIC_URL}/test-course/master/lti-login/{lti_menu_item.id}/",
        "exercises": {alias: exercise.id for alias, exercise in exercises.items()},
        "graders": {fixture["tag"]: user.userprofile.id for fixture, user in grader_users},
        "students": {fixture["username"]: user.userprofile.id for fixture, user in zip(PEOPLE["students"], student_users, strict=True)},
        "capstoneSubmissions": [registration["submissionId"] for registration in registrations],
        "gradingExamples": grading_examples,
        "documentExamples": document_examples,
    }
    runtime_path = Path("/tmp/hanami-test-course.json")
    registrations_path = Path("/tmp/hanami-test-course-registrations.json")
    runtime_path.write_text(json.dumps(runtime, indent=2, sort_keys=True))
    registrations_path.write_text(json.dumps(registrations, indent=2, sort_keys=True))
    runtime_path.chmod(0o600)
    registrations_path.chmod(0o600)
    return runtime


def verify() -> None:
    instance = CourseInstance.objects.get(course__code="test-course", url="master")
    assert list(CourseInstance.objects.values_list("id", flat=True)) == [instance.id]
    exercises = exercise_map(instance)
    capstones = fixture_submissions(exercises["zip-capstone"]).prefetch_related("submitters", "files")
    assert capstones.count() == 90, capstones.count()
    pending = [item for item in capstones if item.status == Submission.STATUS.WAITING]
    # Hanami sends the seeded SENT capstone assessments through the manual grading
    # callback, so those submissions are graded once the fixture is materialized.
    delivered = [item for item in capstones if item.status == Submission.STATUS.READY]
    assert len(pending) + len(delivered) == 90, (len(pending), len(delivered))
    assert len(delivered) <= SENT_CAPSTONE_ASSESSMENTS, len(delivered)
    assert all(submission.grade == 0 for submission in pending)
    assert all(submission.grade > 0 for submission in delivered)
    assert sum(submission.submitters.count() for submission in capstones) == 100
    assert all(
        all(profile.student_id in submission.files.first().filename for profile in submission.submitters.all())
        for submission in capstones
    )
    pair_usernames = {f"student{index:03d}" for index in range(FIRST_PAIR_STUDENT_INDEX, 101)}
    for alias in PAIR_ASSIGNMENT_ALIASES:
        groups = {
            tuple(sorted(profile.user.username for profile in submission.submitters.all()))
            for submission in fixture_submissions(exercises[alias]).prefetch_related("submitters__user")
        }
        pair_groups = {members for members in groups if len(members) == 2}
        assert len(pair_groups) == 10, (alias, sorted(pair_groups))
        assert {name for members in pair_groups for name in members} == pair_usernames
        solo_members = {members[0] for members in groups - pair_groups}
        assert solo_members.isdisjoint(pair_usernames), (alias, sorted(solo_members & pair_usernames))
    enrolled_usernames = {profile.user.username for profile in instance.students.all()}
    expected_usernames = {fixture["username"] for fixture in PEOPLE["students"]}
    assert enrolled_usernames == expected_usernames, sorted(
        enrolled_usernames.symmetric_difference(expected_usernames)
    )[:10]
    assert instance.teachers.filter(user__username="jaakko").exists()
    assert instance.assistants.filter(user__username__in=[item["tag"] for item in PEOPLE["graders"][1:]]).count() == 9
    lti_service = LTIService.objects.get(consumer_key=LTI_CONSUMER_KEY)
    lti_menu_item = MenuItem.objects.get(course_instance=instance, service_id=lti_service.id)
    assert lti_service.url == LTI_LAUNCH_URL
    assert lti_service.consumer_secret == LTI_CONSUMER_SECRET
    assert lti_service.api_access
    assert lti_service.menu_icon_class == "postcard-heart"
    assert lti_menu_item.is_enabled
    assert lti_menu_item.label == "Hanami"
    assert lti_menu_item.icon_class == "postcard-heart"
    print(
        f"A+ model verification passed: 100 students, 10 graders, {len(pending)} pending "
        f"and {len(delivered)} delivered capstones, 10 pair groups on 3 standard "
        "assignments, LTI menu configured"
    )


def delete_live_submission(submission_id: int) -> None:
    instance = CourseInstance.objects.get(course__code="test-course", url="master")
    exercise = exercise_map(instance)["zip-capstone"]
    submission = Submission.objects.get(pk=submission_id, exercise=exercise)
    if isinstance(submission.meta_data, dict) and submission.meta_data.get("fixture") == FIXTURE_MARKER:
        raise RuntimeError("refusing to delete a seeded capstone submission")
    submission.delete()
    print(f"Deleted disposable live capstone submission {submission_id}")


def delete_smoke_submissions(submission_ids: list[int]) -> None:
    instance = CourseInstance.objects.get(course__code="test-course", url="master")
    exercises = exercise_map(instance)
    allowed_exercise_ids = {exercises["py-data-pipeline"].id, exercises["scala-workflow"].id}
    submissions = list(Submission.objects.filter(pk__in=submission_ids))
    if {submission.id for submission in submissions} != set(submission_ids):
        raise RuntimeError("one or more smoke submissions do not exist")
    for submission in submissions:
        if submission.exercise_id not in allowed_exercise_ids:
            raise RuntimeError("refusing to delete a smoke submission from another exercise")
        if isinstance(submission.meta_data, dict) and submission.meta_data.get("fixture") == FIXTURE_MARKER:
            raise RuntimeError("refusing to delete a seeded smoke submission")
    Submission.objects.filter(pk__in=submission_ids).delete()
    print(f"Deleted {len(submission_ids)} disposable smoke submissions")


if __name__ == "__main__":
    if "--verify" in sys.argv:
        verify()
    elif "--delete-live" in sys.argv:
        delete_live_submission(int(sys.argv[sys.argv.index("--delete-live") + 1]))
    elif "--delete-smoke" in sys.argv:
        delete_smoke_submissions([int(value) for value in sys.argv[sys.argv.index("--delete-smoke") + 1 :]])
    else:
        seeded = seed()
        print(
            "Seeded Test Course "
            f"{seeded['courseId']} with {len(seeded['students'])} students and "
            f"{len(seeded['capstoneSubmissions'])} pending capstones"
        )
