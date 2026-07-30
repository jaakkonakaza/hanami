#!/usr/bin/env python3
"""Remove Hanami state created by the disposable live capstone check."""

from __future__ import annotations

import argparse
import json
import os
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path


def request_json(url: str, secret: str, method: str = "GET") -> tuple[int, object | None]:
    request = urllib.request.Request(
        url,
        method=method,
        headers={
            "Accept": "application/json",
            "X-Hanami-Manual-Grading-Secret": secret,
        },
    )
    try:
        with urllib.request.urlopen(request, timeout=30) as response:
            body = response.read()
            return response.status, json.loads(body) if body else None
    except urllib.error.HTTPError as error:
        body = error.read()
        return error.code, json.loads(body) if body else None


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("runtime", type=Path)
    parser.add_argument("--backend", default="http://localhost:8088")
    parser.add_argument("--secret", required=True)
    args = parser.parse_args()
    runtime = json.loads(args.runtime.read_text(encoding="utf-8"))
    course_id = runtime["courseId"]
    exercise_id = runtime["exercises"]["zip-capstone"]
    student_id = runtime["students"][os.environ.get("TEST_COURSE_LIVE_USER", "student001")]
    submission_id = runtime["liveCapstoneSubmission"]
    params = urllib.parse.urlencode(
        {"courseId": course_id, "exerciseId": exercise_id, "studentId": student_id}
    )
    status, result = request_json(
        f"{args.backend}/api/internal/manual-grading/assessments?{params}",
        args.secret,
        "DELETE",
    )
    if status != 200 or not isinstance(result, dict) or result.get("deleted") not in (0, 1):
        raise RuntimeError(f"Could not remove disposable assessment: {status} {result}")

    params = urllib.parse.urlencode({"courseId": course_id, "exerciseId": exercise_id})
    status, result = request_json(
        f"{args.backend}/api/internal/manual-grading/capabilities/{submission_id}?{params}",
        args.secret,
        "DELETE",
    )
    if status != 200 or not isinstance(result, dict) or result.get("deleted") not in (0, 1):
        raise RuntimeError(f"Could not remove disposable capability: {status} {result}")
    runtime.pop("liveCapstoneSubmission", None)
    args.runtime.write_text(json.dumps(runtime, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    print(f"Removed disposable Hanami state for capstone submission {submission_id}")


if __name__ == "__main__":
    main()
