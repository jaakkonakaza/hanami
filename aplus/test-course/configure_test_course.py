#!/usr/bin/env python3
"""Configure Hanami for the local A+ test course."""

from __future__ import annotations

import argparse
import json
import os
import time
import urllib.error
import urllib.request
from pathlib import Path

from hanami_frontend_api import backend_origin, fixture_token, open_url, request_headers

COURSE_SLUG = "test-course"
ROOT = Path(__file__).resolve().parent


def request_json(
    url: str,
    token: str | None = None,
    method: str = "GET",
    body: object | None = None,
    headers: dict[str, str] | None = None,
) -> tuple[int, object]:
    data = None if body is None else json.dumps(body).encode()
    combined_headers = {**request_headers(url, token), **(headers or {})}
    if data is not None:
        combined_headers["Content-Type"] = "application/json"
    request = urllib.request.Request(url, data=data, method=method, headers=combined_headers)
    try:
        with open_url(request) as response:
            payload = response.read()
            return response.status, json.loads(payload) if payload else None
    except urllib.error.HTTPError as error:
        payload = error.read()
        return error.code, json.loads(payload) if payload else None


def course_configuration(runtime: dict[str, object]) -> dict[str, object]:
    people = json.loads((ROOT / "fixtures/people.json").read_text(encoding="utf-8"))
    graders = [
        {
            "userId": runtime["graders"][grader["tag"]],
            "languages": grader["languages"],
            "feedbackTags": [grader["tag"]],
            "gradingTags": [],
        }
        for grader in people["graders"]
    ]
    visible_tags = ["en", "fi", "sv", "bo", "leo", "ana"] + [
        grader["tag"] for grader in people["graders"]
    ]
    return {
        "courseId": runtime["courseId"],
        "slug": COURSE_SLUG,
        "name": "Test Course",
        "languages": ["en", "fi", "sv"],
        "highlightLanguages": ["python", "scala"],
        "listed": True,
        "courseConfigUrl": (
            "http://grader:8080/static/default/_static/hanami_course_config.json"
        ),
        "visibleTagSlugs": visible_tags,
        "graders": graders,
        "manualGradingExercises": [runtime["exercises"]["zip-capstone"]],
    }


def wait_for_refresh(backend: str, course_id: object, job: object, token: str) -> None:
    if not isinstance(job, dict) or not isinstance(job.get("id"), str):
        raise RuntimeError(f"Hanami returned an invalid refresh job: {job}")
    url = f"{backend}/internal/frontend/courses/{course_id}/settings/refresh-jobs/{job['id']}"
    deadline = time.monotonic() + 120
    while time.monotonic() < deadline:
        status, current = request_json(url, token)
        if status != 200 or not isinstance(current, dict):
            raise RuntimeError(f"Could not inspect the Hanami refresh job: {status} {current}")
        if current.get("phase") == "completed":
            return
        if current.get("phase") == "failed":
            raise RuntimeError(f"Hanami could not refresh the Test Course: {current}")
        time.sleep(0.2)
    raise RuntimeError("Hanami Test Course refresh timed out")


def configure_course(backend: str, runtime: dict[str, object]) -> None:
    token = fixture_token("HANAMI_FIXTURE_TEACHER_TOKEN")
    course_id = runtime["courseId"]
    desired = course_configuration(runtime)
    status, current = request_json(
        f"{backend}/internal/frontend/courses/{course_id}/settings",
        token,
    )
    if status == 404:
        status, configured = request_json(
            f"{backend}/internal/frontend/course-configurations",
            token,
            "POST",
            desired,
        )
    elif status == 200:
        replacement = {
            **current,
            "name": desired["name"],
            "languages": desired["languages"],
            "highlightLanguages": desired["highlightLanguages"],
            "courseConfigUrl": desired["courseConfigUrl"],
            "visibleTagSlugs": desired["visibleTagSlugs"],
            "graders": desired["graders"],
            "manualGradingExercises": desired["manualGradingExercises"],
        }
        status, configured = request_json(
            f"{backend}/internal/frontend/courses/{course_id}/settings",
            token,
            "PATCH",
            replacement,
        )
    else:
        raise RuntimeError(f"Could not inspect Hanami course configuration: {status} {current}")
    if status not in (200, 201):
        raise RuntimeError(f"Could not configure Hanami: {status} {configured}")
    status, job = request_json(
        f"{backend}/internal/frontend/courses/{course_id}/settings/refresh",
        token,
        "POST",
        {"revision": configured["revision"]},
    )
    if status != 202:
        raise RuntimeError(f"Could not start the Hanami course refresh: {status} {job}")
    wait_for_refresh(backend, course_id, job, token)
    status, refreshed = request_json(
        f"{backend}/internal/frontend/courses/{course_id}/settings",
        token,
    )
    if status != 200 or not isinstance(refreshed, dict) or not refreshed.get("ltiLoginUrl"):
        raise RuntimeError(f"Could not discover the Hanami LTI menu item: {status} {refreshed}")
    status, job = request_json(
        f"{backend}/internal/frontend/courses/{course_id}/settings/templates/refresh",
        token,
        "POST",
        {},
    )
    if status != 202:
        raise RuntimeError(f"Could not start the Hanami template refresh: {status} {job}")
    wait_for_refresh(backend, course_id, job, token)


def configure_capabilities(
    backend: str,
    runtime: dict[str, object],
    registrations: list[dict[str, object]],
) -> None:
    secret = os.environ.get("MANUAL_GRADING_REGISTRATION_SECRET", "")
    if not secret:
        raise RuntimeError("MANUAL_GRADING_REGISTRATION_SECRET is required")
    headers = {"X-Hanami-Manual-Grading-Secret": secret}
    course_id = runtime["courseId"]
    exercise_id = runtime["exercises"]["zip-capstone"]
    status, response = request_json(
        f"{backend}/api/internal/manual-grading/capabilities"
        f"?courseId={course_id}&exerciseId={exercise_id}",
        method="DELETE",
        headers=headers,
    )
    if status != 200:
        raise RuntimeError(f"Could not reset capstone capabilities: {status} {response}")
    status, course = request_json(
        f"{backend}/api/internal/manual-grading/exercises/{exercise_id}/course",
        headers=headers,
    )
    if (
        status != 200
        or not isinstance(course, dict)
        or course.get("courseId") != course_id
        or not isinstance(course.get("courseRevision"), int)
        or course["courseRevision"] <= 0
    ):
        raise RuntimeError(f"Could not resolve capstone course generation: {status} {course}")
    for registration in registrations:
        registration = {**registration, "courseRevision": course["courseRevision"]}
        status, response = request_json(
            f"{backend}/api/internal/manual-grading/capabilities",
            method="POST",
            body=registration,
            headers=headers,
        )
        if status not in (200, 201):
            raise RuntimeError(f"Could not register capstone capability: {status} {response}")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("runtime", type=Path)
    parser.add_argument("registrations", type=Path)
    parser.add_argument("--backend", default="http://localhost:8088")
    args = parser.parse_args()
    backend = backend_origin(args.backend)
    os.environ["HANAMI_BACKEND_URL"] = backend
    runtime = json.loads(args.runtime.read_text(encoding="utf-8"))
    registrations = json.loads(args.registrations.read_text(encoding="utf-8"))
    configure_course(backend, runtime)
    configure_capabilities(backend, runtime, registrations)


if __name__ == "__main__":
    main()
