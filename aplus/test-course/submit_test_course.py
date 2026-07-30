#!/usr/bin/env python3

import argparse
import hashlib
import http.cookiejar
import json
import os
import re
import tempfile
import time
import urllib.parse
import urllib.request
import uuid
import zipfile
from pathlib import Path


def request_json(url: str, token: str):
    request = urllib.request.Request(url, headers={"Authorization": f"Token {token}"})
    with urllib.request.urlopen(request, timeout=30) as response:
        return json.load(response)


def multipart(fields: dict[str, str], files: list[tuple[str, Path]]) -> tuple[bytes, str]:
    boundary = uuid.uuid4().hex
    parts: list[bytes] = []
    for name, value in fields.items():
        parts.extend(
            (
                f"--{boundary}\r\n".encode(),
                f'Content-Disposition: form-data; name="{name}"\r\n\r\n'.encode(),
                value.encode(),
                b"\r\n",
            )
        )
    for name, path in files:
        filename = path.name.replace('"', "")
        parts.extend(
            (
                f"--{boundary}\r\n".encode(),
                f'Content-Disposition: form-data; name="{name}"; filename="{filename}"\r\n'.encode(),
                b"Content-Type: application/octet-stream\r\n\r\n",
                path.read_bytes(),
                b"\r\n",
            )
        )
    parts.append(f"--{boundary}--\r\n".encode())
    return b"".join(parts), f"multipart/form-data; boundary={boundary}"


class AplusBrowser:
    def __init__(self, base_url: str):
        self.base_url = base_url.rstrip("/")
        self.cookies = http.cookiejar.CookieJar()
        self.opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(self.cookies))

    def csrf_token(self) -> str:
        token = next((cookie.value for cookie in self.cookies if cookie.name == "csrftoken"), None)
        if token is None:
            raise RuntimeError("A+ did not set a CSRF token")
        return token

    def login(self, username: str) -> None:
        login_url = f"{self.base_url}/accounts/login/"
        self.opener.open(login_url, timeout=30).close()
        data = urllib.parse.urlencode(
            {
                "username": username,
                "password": username,
                "csrfmiddlewaretoken": self.csrf_token(),
            }
        ).encode()
        request = urllib.request.Request(login_url, data=data, headers={"Referer": login_url})
        self.opener.open(request, timeout=30).close()

    def submit(self, exercise_url: str, files: list[Path], field_names: list[str] | None = None) -> int:
        self.opener.open(exercise_url, timeout=30).close()
        names = field_names or [f"file{index}" for index in range(1, len(files) + 1)]
        if len(names) != len(files):
            raise ValueError("Each submitted file needs one field name")
        body, content_type = multipart(
            {"csrfmiddlewaretoken": self.csrf_token()},
            list(zip(names, files, strict=True)),
        )
        request = urllib.request.Request(
            exercise_url,
            data=body,
            headers={"Content-Type": content_type, "Referer": exercise_url},
        )
        with self.opener.open(request, timeout=60) as response:
            effective_url = response.geturl()
        match = re.search(r"/submissions/(\d+)/", effective_url)
        if match is None:
            raise RuntimeError(f"A+ did not create a submission: {effective_url}")
        return int(match.group(1))


def exercise_url(runtime: dict, alias: str, base_url: str, token: str) -> str:
    exercise = request_json(f"{base_url}/api/v2/exercises/{runtime['exercises'][alias]}", token)
    path = urllib.parse.urlsplit(exercise["html_url"]).path
    return base_url.rstrip("/") + path


def wait_for_submissions(base_url: str, token: str, submission_ids: list[int]) -> None:
    deadline = time.monotonic() + 240
    while True:
        states = []
        for submission_id in submission_ids:
            submission = request_json(f"{base_url}/api/v2/submissions/{submission_id}", token)
            states.append((submission_id, submission["status"], submission["grade"]))
        if all(status == "ready" for _, status, _ in states):
            return
        if time.monotonic() >= deadline:
            raise RuntimeError(f"Smoke submissions did not finish: {states}")
        time.sleep(2)


def smoke(runtime_path: Path, root: Path, base_url: str, token: str) -> None:
    runtime = json.loads(runtime_path.read_text(encoding="utf-8"))
    assignments = {
        "py-data-pipeline": (
            root / "templates/02-python-data/py-data-pipeline",
            ("main.py", "models.py", "repository.py", "services.py", "validation.py", "reporting.py"),
        ),
        "scala-workflow": (
            root / "templates/05-scala-concurrency/scala-workflow",
            ("Main.scala", "Models.scala", "Repository.scala", "Services.scala", "Validation.scala", "Reporting.scala"),
        ),
    }
    urls = {alias: exercise_url(runtime, alias, base_url, token) for alias in assignments}
    submission_ids = []
    for username in ("student010", "student011", "student050", "student051", "student090", "student091"):
        for alias, (source, filenames) in assignments.items():
            browser = AplusBrowser(base_url)
            browser.login(username)
            submission_ids.append(browser.submit(urls[alias], [source / name for name in filenames]))
    runtime["smokeSubmissions"] = submission_ids
    runtime_path.write_text(json.dumps(runtime, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    wait_for_submissions(base_url, token, submission_ids)
    print(f"Real grader smoke passed for {len(submission_ids)} submissions")


def create_capstone_archive(root: Path, destination: Path) -> str:
    sources = (
        root / "templates/02-python-data/py-data-pipeline",
        root / "templates/05-scala-concurrency/scala-workflow",
    )
    with zipfile.ZipFile(destination, "w", compression=zipfile.ZIP_DEFLATED) as archive:
        for source in sources:
            for path in sorted(candidate for candidate in source.rglob("*") if candidate.is_file()):
                archive.write(path, path.relative_to(root))
    return hashlib.sha256(destination.read_bytes()).hexdigest()


def wait_for_capability(backend: str, secret: str, course_id: int, exercise_id: int, submission_id: int):
    deadline = time.monotonic() + 120
    while True:
        cursor = None
        while True:
            query = {"courseId": course_id, "exerciseId": exercise_id, "limit": 200}
            if cursor is not None:
                query["cursor"] = cursor
            url = (
                f"{backend}/api/internal/manual-grading/capabilities?"
                f"{urllib.parse.urlencode(query)}"
            )
            request = urllib.request.Request(
                url,
                headers={"X-Hanami-Manual-Grading-Secret": secret},
            )
            with urllib.request.urlopen(request, timeout=30) as response:
                page = json.load(response)
            match = next(
                (row for row in page["items"] if row["submissionId"] == submission_id),
                None,
            )
            if match is not None:
                return match
            cursor = page["nextCursor"]
            if cursor is None:
                break
        if time.monotonic() >= deadline:
            raise RuntimeError(f"Live capability was not registered for submission {submission_id}")
        time.sleep(2)


def live(runtime_path: Path, root: Path, base_url: str, backend: str, secret: str, token: str) -> None:
    runtime = json.loads(runtime_path.read_text(encoding="utf-8"))
    username = os.environ.get("TEST_COURSE_LIVE_USER", "student001")
    student_number = os.environ.get("TEST_COURSE_LIVE_STUDENT_NUMBER", "s1000001")
    with tempfile.TemporaryDirectory() as temporary:
        archive = Path(temporary) / f"{student_number}-signal-lost.zip"
        archive_sha = create_capstone_archive(root, archive)
        url = exercise_url(runtime, "zip-capstone", base_url, token)
        browser = AplusBrowser(base_url)
        browser.login(username)
        submission_id = browser.submit(url, [archive], ["archive"])

        exercise_id = runtime["exercises"]["zip-capstone"]
        match = wait_for_capability(backend, secret, runtime["courseId"], exercise_id, submission_id)
        submission = request_json(f"{base_url}/api/v2/submissions/{submission_id}", token)
        checks = {
            "origin": match["origin"] == "LIVE",
            "state": match["state"] == "ACTIVE",
            "exercise": match["exerciseId"] == exercise_id,
            "filename": match["filename"] == archive.name,
            "sha256": match["archiveSha256"] == archive_sha,
            "submitters": match["submitterIds"] == [runtime["students"][username]],
            "waiting": submission["status"] == "waiting" and submission["grade"] == 0,
        }
        failed = [name for name, passed in checks.items() if not passed]
        if failed:
            raise RuntimeError(f"Live capability verification failed: {failed}")
    runtime["liveCapstoneSubmission"] = submission_id
    runtime_path.write_text(json.dumps(runtime, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    print(f"Live capstone submission {submission_id} registered and remains in grading")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("command", choices=("smoke", "live"))
    parser.add_argument("runtime", type=Path)
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parent)
    parser.add_argument("--aplus", default=os.environ.get("APLUS_URL", "http://localhost:8000"))
    parser.add_argument("--backend", default=os.environ.get("HANAMI_URL", "http://localhost:8088"))
    parser.add_argument(
        "--manual-grading-secret",
        default=os.environ.get("MANUAL_GRADING_REGISTRATION_SECRET"),
    )
    args = parser.parse_args()
    if args.command == "live" and not args.manual_grading_secret:
        parser.error(
            "--manual-grading-secret or MANUAL_GRADING_REGISTRATION_SECRET "
            "is required for live submissions"
        )
    token = os.environ["HANAMI_FIXTURE_TEACHER_TOKEN"]
    if args.command == "smoke":
        smoke(args.runtime, args.root, args.aplus.rstrip("/"), token)
    else:
        live(
            args.runtime,
            args.root,
            args.aplus.rstrip("/"),
            args.backend.rstrip("/"),
            args.manual_grading_secret,
            token,
        )


if __name__ == "__main__":
    main()
