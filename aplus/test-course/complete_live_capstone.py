#!/usr/bin/env python3
"""Complete one disposable capstone through Hanami's real manual send flow."""

from __future__ import annotations

import argparse
import json
import os
import urllib.error
import urllib.request
from pathlib import Path

from hanami_frontend_api import fixture_token, open_url, request_headers, require_resource_revision


def request_json(url: str, token: str, method: str = "GET", body: object | None = None):
    data = None if body is None else json.dumps(body).encode()
    headers = request_headers(url, token)
    if data is not None:
        headers["Content-Type"] = "application/json"
    request = urllib.request.Request(url, data=data, method=method, headers=headers)
    with open_url(request) as response:
        payload = response.read()
        return response.status, json.loads(payload) if payload else None


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("runtime", type=Path)
    parser.add_argument("--backend", default="http://localhost:8088")
    parser.add_argument("--aplus", default="http://localhost:8000")
    parser.add_argument("--points", type=int, default=173)
    args = parser.parse_args()
    os.environ["HANAMI_BACKEND_URL"] = args.backend
    runtime = json.loads(args.runtime.read_text(encoding="utf-8"))
    course_id = runtime["courseId"]
    exercise_id = runtime["exercises"]["zip-capstone"]
    student_id = runtime["students"][os.environ.get("TEST_COURSE_LIVE_USER", "student001")]
    submission_id = runtime["liveCapstoneSubmission"]
    token = fixture_token("HANAMI_FIXTURE_STAFF_TOKEN")
    teacher_token = fixture_token("HANAMI_FIXTURE_TEACHER_TOKEN")

    assessment = {
        "rubricRevision": require_resource_revision(
            f"{args.backend}/internal/frontend/courses/{course_id}/rubrics/{exercise_id}",
            token,
        ),
        "submissionId": submission_id,
        "feedbackLanguage": "en",
        "selections": {},
        "fileAnnotations": {},
        "generalFeedback": "Disposable live-capstone callback verification.",
        "staffNotes": "Created only for runtime verification.",
        "finalGrade": args.points,
    }
    assessment_url = (
        f"{args.backend}/internal/frontend/courses/{course_id}/grading/{exercise_id}"
        f"/assessments/{student_id}"
    )
    request_json(assessment_url, token, "PUT", {"assessment": assessment, "status": "READY"})
    _, row = request_json(assessment_url, token)
    _, result = request_json(
        f"{assessment_url}/send",
        token,
        "POST",
        {
            "feedbackHtml": (
                "<section><h2>Manual capstone result</h2>"
                f"<p>Disposable callback smoke test: {args.points}/200.</p></section>"
            ),
            "assessmentRevision": row["revision"],
        },
    )
    if result["state"] != "RECORDED" or result["points"] != args.points:
        raise RuntimeError(f"manual assessment was not sent: {result}")

    request = urllib.request.Request(
        f"{args.aplus}/api/v2/submissions/{submission_id}",
        headers={"Authorization": f"Token {teacher_token}"},
    )
    with open_url(request) as response:
        submission = json.load(response)
    if submission["status"] != "ready" or submission["grade"] != args.points:
        raise RuntimeError(f"A+ did not confirm the exact manual grade: {submission}")

    try:
        request_json(
            f"{assessment_url}/send",
            token,
            "POST",
            {
                "feedbackHtml": "<p>This replay must not be accepted.</p>",
                "assessmentRevision": row["revision"],
            },
        )
    except urllib.error.HTTPError as error:
        if error.code not in (400, 409):
            raise
    else:
        raise RuntimeError("manual callback replay was unexpectedly accepted")
    print(f"Manual callback completed exact A+ submission {submission_id} at {args.points}/200")


if __name__ == "__main__":
    main()
