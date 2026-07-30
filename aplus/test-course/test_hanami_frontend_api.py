from __future__ import annotations

import io
import json
import os
import re
import tempfile
import unittest
import urllib.error
import urllib.request
from pathlib import Path
from unittest.mock import Mock, patch

from generate_course import sarif_fixture
from hanami_file_refs import file_key, file_key_to_artifact_uri
from hanami_frontend_api import (
    SameOriginRedirectHandler,
    backend_origin,
    request_headers,
    write_precondition_headers,
)
from hanami_ids import deterministic_generated_id
from hanami_source_excerpts import (
    capture_source_excerpt,
    normalized_lines,
    relocate_region,
    selected_text,
)
from materialize_templates import (
    CODE_QUESTION_TITLE_PREFIX,
    CATEGORY_IDS,
    RUBRIC_ASSIGNMENTS,
    RUBRIC_FREE_ALIASES,
    SEEDED_CATEGORY_COMMENTS,
    SEEDED_GENERAL_FEEDBACK,
    analytic_rubric,
    clear_fixture_code_questions,
    list_staff_documents,
    request_multipart,
    rubric,
    rubric_plan,
    send_assessments,
    seed_code_questions,
)
from verify_public_state import grading_queue_entries, verify_student_assessment_override


class HanamiFrontendApiTest(unittest.TestCase):
    def test_sarif_feedback_examples_target_source_assignments(self) -> None:
        results = sarif_fixture()["runs"][0]["results"]
        aliases = [
            result["locations"][0]["physicalLocation"]["artifactLocation"]["uri"]
            .removeprefix("alias://")
            .split("/", 1)[0]
            for result in results
        ]

        self.assertEqual(
            aliases,
            ["py-data-pipeline", "scala-workflow", "mixed-incident-console"],
        )
        self.assertIn(
            "zip-capstone",
            {alias for alias, _, _, _ in RUBRIC_ASSIGNMENTS},
        )
        for index, result in enumerate(results, 1):
            self.assertEqual(
                result["fingerprints"],
                {
                    "hanamiAnnotationId/v1": deterministic_generated_id(
                        f"feedback-example-{index}"
                    )
                },
            )
            self.assertNotIn("partialFingerprints", result)

    def test_source_excerpt_helpers_use_utf16_columns(self) -> None:
        source = "prefix 😀 value\nnext"
        value_region = {
            "startLine": 1,
            "startColumn": 11,
            "endLine": 1,
            "endColumn": 16,
        }

        self.assertEqual(selected_text(source, value_region), "value")
        self.assertEqual(
            relocate_region(source, "value", value_region),
            value_region,
        )
        self.assertEqual(
            capture_source_excerpt(source, value_region, "text"),
            {
                "firstLine": 1,
                "text": source,
                "sourceLanguage": "text",
            },
        )
        self.assertEqual(
            selected_text(
                source,
                {
                    "startLine": 1,
                    "startColumn": 8,
                    "endLine": 1,
                    "endColumn": 10,
                },
            ),
            "😀",
        )
        self.assertEqual(normalized_lines("line\n"), ["line", ""])

    def test_rendered_assessment_feedback_is_sent_with_its_revision(self) -> None:
        targets = [
            {
                "alias": "py-data-pipeline",
                "studentId": 501,
                "assessmentPath": (
                    "/internal/frontend/courses/3/grading/23/assessments/501"
                ),
                "assessmentRevision": "revision-1",
                "expectedPoints": 75,
                "expectedMaximum": 100,
                "feedbackHtml": "<section><p>Actual rendered feedback</p></section>",
            }
        ]
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "assessments.json"
            path.write_text(json.dumps(targets), encoding="utf-8")
            with (
                patch("materialize_templates.fixture_token", return_value="staff-token"),
                patch(
                    "materialize_templates.request_status",
                    return_value=(200, {"state": "RECORDED", "points": 75}),
                ) as request_status,
            ):
                self.assertEqual(send_assessments(path, "http://localhost:8088"), 1)

        request_status.assert_called_once_with(
            "http://localhost:8088/internal/frontend/courses/3/grading/23/assessments/501/send",
            "staff-token",
            "POST",
            {
                "feedbackHtml": "<section><p>Actual rendered feedback</p></section>",
                "assessmentRevision": "revision-1",
            },
        )

    def test_grading_queue_verification_traverses_every_cursor_page(self) -> None:
        pages = [
            {
                "entries": [{"studentId": 1}],
                "filteredTotal": 2,
                "nextCursor": "student:1",
            },
            {
                "entries": [{"studentId": 2}],
                "filteredTotal": 2,
                "nextCursor": None,
            },
        ]
        with patch("verify_public_state.request_json", side_effect=pages) as request_json:
            entries = grading_queue_entries(
                "http://localhost:8088",
                3,
                16,
                "staff-token",
            )

        self.assertEqual(entries, [{"studentId": 1}, {"studentId": 2}])
        self.assertEqual(
            [call.args[0] for call in request_json.call_args_list],
            [
                "http://localhost:8088/internal/frontend/courses/3/grading/16/queue?limit=50",
                "http://localhost:8088/internal/frontend/courses/3/grading/16/queue"
                "?limit=50&cursor=student%3A1",
            ],
        )

    def test_python_matches_the_shared_deterministic_id_contract(self) -> None:
        root = os.path.dirname(os.path.dirname(os.path.dirname(__file__)))
        with open(
            os.path.join(root, "test-fixtures/contracts/generated-id-cases.json"),
            encoding="utf-8",
        ) as source:
            cases = json.load(source)

        for case in cases:
            with self.subTest(seed=case["seed"]):
                self.assertEqual(deterministic_generated_id(case["seed"]), case["id"])

    def test_python_matches_the_shared_file_key_contract(self) -> None:
        root = os.path.dirname(os.path.dirname(os.path.dirname(__file__)))
        with open(
            os.path.join(root, "test-fixtures/contracts/file-key-cases.json"),
            encoding="utf-8",
        ) as source:
            cases = json.load(source)

        for case in cases:
            with self.subTest(case=case["name"]):
                ref = case["ref"]
                key = file_key(
                    ref["weekId"],
                    ref["module"],
                    ref["filename"],
                    ref["exerciseId"],
                    ref["submissionId"],
                )
                self.assertEqual(key, case["key"])
                self.assertEqual(file_key_to_artifact_uri(key), case["artifactUri"])

    def test_staff_document_listing_traverses_every_cursor_page(self) -> None:
        pages = [
            {
                "items": [{"id": "Document0001"}],
                "nextCursor": "modified:Document0001",
            },
            {
                "items": [{"id": "Document0002"}],
                "nextCursor": None,
            },
        ]
        with patch(
            "materialize_templates.request_status",
            side_effect=[(200, page) for page in pages],
        ) as request_status:
            documents = list(
                list_staff_documents(
                    "http://localhost:8088",
                    1,
                    "staff-token",
                    student_id=42,
                )
            )

        self.assertEqual(
            documents,
            [{"id": "Document0001"}, {"id": "Document0002"}],
        )
        self.assertEqual(
            [call.args[0] for call in request_status.call_args_list],
            [
                "http://localhost:8088/internal/frontend/courses/1/documents"
                "?limit=100&studentId=42",
                "http://localhost:8088/internal/frontend/courses/1/documents"
                "?limit=100&studentId=42&cursor=modified%3ADocument0001",
            ],
        )

    def test_student_assessment_verification_traverses_every_cursor_page(self) -> None:
        runtime = {
            "courseId": 1,
            "exercises": {
                "py-data-pipeline": 100,
                "py-quality-report": 101,
                "scala-workflow": 102,
                "zip-capstone": 103,
            },
        }
        pages = [
            {
                "items": [
                    {
                        "exerciseId": 100,
                        "totalPoints": 19,
                        "maxPoints": 100,
                        "overridden": True,
                    }
                ],
                "nextCursor": "100:12",
            },
            {"items": [{"exerciseId": 101}], "nextCursor": "101:12"},
            {"items": [{"exerciseId": 102}], "nextCursor": "102:12"},
            {"items": [{"exerciseId": 103}], "nextCursor": None},
        ]
        with (
            patch("verify_public_state.fixture_token", return_value="student-token"),
            patch("verify_public_state.request_json", side_effect=pages) as request_json,
        ):
            verify_student_assessment_override(runtime, "http://localhost:8088")

        self.assertEqual(
            [call.args[0] for call in request_json.call_args_list],
            [
                "http://localhost:8088/internal/frontend/courses/1/my/assessments",
                "http://localhost:8088/internal/frontend/courses/1/my/assessments?cursor=100%3A12",
                "http://localhost:8088/internal/frontend/courses/1/my/assessments?cursor=101%3A12",
                "http://localhost:8088/internal/frontend/courses/1/my/assessments?cursor=102%3A12",
            ],
        )

    def test_code_question_multipart_uses_frontend_credentials_and_encodes_files(self) -> None:
        response = Mock()
        response.__enter__ = Mock(return_value=response)
        response.__exit__ = Mock(return_value=False)
        response.status = 201
        response.read.return_value = b'{"id":"Request00001","updatedAtMillis":42}'
        with (
            patch(
                "materialize_templates.frontend_request_headers",
                return_value={"Authorization": "Bearer fixture-session"},
            ),
            patch("materialize_templates.open_url", return_value=response) as open_url,
        ):
            status, payload = request_multipart(
                "http://localhost:8088/internal/frontend/courses/1/code-questions",
                "student-token",
                {"title": "Question", "retentionDays": 7},
                [("main.py", "print('hello')\n")],
            )

        request = open_url.call_args.args[0]
        self.assertEqual(status, 201)
        self.assertEqual(payload["id"], "Request00001")
        self.assertEqual(request.get_method(), "POST")
        self.assertEqual(request.get_header("Authorization"), "Bearer fixture-session")
        self.assertIn("multipart/form-data; boundary=", request.get_header("Content-type"))
        self.assertIn(b'name="retentionDays"\r\n\r\n7', request.data)
        self.assertIn(b'filename="main.py"', request.data)
        self.assertIn(b"print('hello')\n", request.data)

    def test_fixture_cleanup_removes_only_owned_fixture_questions(self) -> None:
        with patch(
            "materialize_templates.request_status",
            side_effect=[
                (
                    200,
                    {
                        "items": [
                            {
                                "id": "Request00001",
                                "title": f"{CODE_QUESTION_TITLE_PREFIX} one",
                                "updatedAtMillis": 42,
                            },
                            {
                                "id": "Request00002",
                                "title": "Student scratch work",
                                "updatedAtMillis": 43,
                            },
                        ]
                    },
                ),
                (204, None),
            ],
        ) as request_status:
            removed = clear_fixture_code_questions(
                "http://localhost:8088",
                1,
                "student-token",
            )

        self.assertEqual(removed, 1)
        self.assertEqual(request_status.call_count, 2)
        self.assertEqual(
            request_status.call_args_list[1].args,
            (
                "http://localhost:8088/internal/frontend/courses/1/code-questions/Request00001",
                "student-token",
                "DELETE",
            ),
        )
        self.assertEqual(
            request_status.call_args_list[1].kwargs,
            {"headers": {"If-Match": '"42"'}},
        )

    def test_code_question_fixture_lifecycle_creates_annotates_and_verifies(self) -> None:
        stored = {}

        def create(url, token, fields, files):
            request_number = len(stored) + 1
            request_id = f"Request{request_number:05d}"
            stored[request_id] = {
                "title": fields["title"],
                "retentionDays": fields["retentionDays"],
                "updatedAtMillis": 100 + request_number,
                "files": [
                    {
                        "id": f"File{request_number:04d}{index:04d}",
                        "path": path,
                    }
                    for index, (path, _) in enumerate(files, start=1)
                ],
                "questions": [],
            }
            return 201, {
                "id": request_id,
                "updatedAtMillis": stored[request_id]["updatedAtMillis"],
            }

        def request(url, token, method="GET", body=None, headers=None, token_origin=None):
            if url.endswith("/mine"):
                return 200, {
                    "items": [
                        {"id": request_id, "title": value["title"]}
                        for request_id, value in stored.items()
                    ]
                }
            request_id = url.rsplit("/", 1)[1]
            if method == "PUT":
                self.assertEqual(
                    headers,
                    {"If-Match": f'"{stored[request_id]["updatedAtMillis"]}"'},
                )
                stored[request_id]["questions"] = body["questions"]
                return 204, None
            return 200, stored[request_id]

        with (
            patch("materialize_templates.fixture_token", return_value="student-token"),
            patch("materialize_templates.clear_fixture_code_questions", return_value=0),
            patch("materialize_templates.request_multipart", side_effect=create),
            patch("materialize_templates.request_status", side_effect=request),
        ):
            seed_code_questions(
                {"courseId": 1},
                "http://localhost:8088",
            )

        self.assertEqual(len(stored), 3)
        self.assertEqual(sum(len(value["questions"]) for value in stored.values()), 4)
        self.assertEqual(
            {value["retentionDays"] for value in stored.values()},
            {1, 7, 30},
        )

    def test_fixture_rubric_uses_generated_hanami_ids(self) -> None:
        generated_id = re.compile(r"^[0-9A-Za-z]{12}$")
        content = rubric("Fixture", 100)
        categories = content["categories"]

        self.assertTrue(all(generated_id.fullmatch(category["id"]) for category in categories))
        self.assertTrue(
            all(
                generated_id.fullmatch(phrase["id"])
                for category in categories
                for phrase in category["phrases"]
            )
        )

    def test_fixture_keeps_rubric_free_assignments_and_matches_rubric_maxima(self) -> None:
        root = Path(__file__).resolve().parent
        assignments = json.loads(
            (root / "fixtures" / "assignment-aliases.json").read_text(encoding="utf-8")
        )
        plan = rubric_plan()

        self.assertEqual(set(plan), {alias for alias, _, _, _ in RUBRIC_ASSIGNMENTS})
        self.assertEqual(set(assignments) - set(plan), set(RUBRIC_FREE_ALIASES))
        for alias, content in plan.items():
            maximum = (
                content["outputMaxPoints"]
                if content["aggregation"] == "average"
                else sum(category["maxPoints"] for category in content["categories"])
            )
            self.assertEqual(maximum, assignments[alias]["points"], alias)

    def test_matrix_rubric_uses_complete_requirement_labels_in_each_language(self) -> None:
        content = analytic_rubric("Fixture", 100)

        self.assertEqual(
            [column["title"] for column in content["columns"]],
            [
                {
                    "en": "Does not meet requirements",
                    "fi": "Ei täytä vaatimuksia",
                    "sv": "Uppfyller inte kraven",
                },
                {
                    "en": "Partly meets requirements",
                    "fi": "Täyttää vaatimukset osittain",
                    "sv": "Uppfyller kraven delvis",
                },
                {
                    "en": "Meets requirements",
                    "fi": "Täyttää vaatimukset",
                    "sv": "Uppfyller kraven",
                },
                {
                    "en": "Exceeds requirements",
                    "fi": "Ylittää vaatimukset",
                    "sv": "Överträffar kraven",
                },
            ],
        )

    def test_seeded_feedback_reads_like_grader_feedback_in_each_language(self) -> None:
        for language in ("en", "fi", "sv"):
            self.assertEqual(set(SEEDED_CATEGORY_COMMENTS[language]), set(CATEGORY_IDS))
            visible_text = [
                *SEEDED_CATEGORY_COMMENTS[language].values(),
                SEEDED_GENERAL_FEEDBACK[language],
            ]
            for text in visible_text:
                lowered = text.lower()
                self.assertNotIn("deterministic", lowered)
                self.assertNotIn("fixture", lowered)
                self.assertNotIn("seeded", lowered)

    def test_service_credential_is_limited_to_the_configured_backend_origin(self) -> None:
        environment = {
            "FRONTEND_SERVICE_SECRET": "fixture-service-secret-with-32-bytes",
            "HANAMI_BACKEND_URL": "https://hanami.example",
            "HANAMI_FIXTURE_BACKEND_ORIGINS": "https://hanami.example",
        }
        with patch.dict(os.environ, environment, clear=True):
            with self.assertRaisesRegex(RuntimeError, "Refusing to send Hanami frontend credentials"):
                request_headers("https://attacker.example/internal/frontend/courses/all")

    def test_non_loopback_backend_requires_an_explicit_allowlist(self) -> None:
        with patch.dict(os.environ, {}, clear=True):
            with self.assertRaisesRegex(RuntimeError, "not allowlisted"):
                backend_origin("https://hanami.example")

    def test_allowlist_matches_the_complete_origin(self) -> None:
        environment = {"HANAMI_FIXTURE_BACKEND_ORIGINS": "https://hanami.example:8443"}
        with patch.dict(os.environ, environment, clear=True):
            self.assertEqual(backend_origin("https://hanami.example:8443"), "https://hanami.example:8443")
            with self.assertRaisesRegex(RuntimeError, "not allowlisted"):
                backend_origin("https://hanami.example")

    def test_allowlist_entries_must_be_origins(self) -> None:
        environment = {"HANAMI_FIXTURE_BACKEND_ORIGINS": "https://hanami.example/internal"}
        with patch.dict(os.environ, environment, clear=True):
            with self.assertRaisesRegex(RuntimeError, "entries must contain only origins"):
                backend_origin("https://hanami.example")

    def test_backend_base_rejects_path_query_fragment_and_user_information(self) -> None:
        invalid_urls = (
            "http://localhost:8088/internal/frontend",
            "http://localhost:8088?secret=value",
            "http://localhost:8088#fragment",
            "http://user@localhost:8088",
        )
        with patch.dict(os.environ, {}, clear=True):
            for url in invalid_urls:
                with self.subTest(url=url), self.assertRaises(RuntimeError):
                    backend_origin(url)

    def test_aplus_token_is_limited_to_its_expected_origin(self) -> None:
        with self.assertRaisesRegex(RuntimeError, r"Refusing to send an A\+ token"):
            request_headers(
                "https://attacker.example/api/v2/submissions/1",
                "token",
                "https://plus.example",
            )

    def test_cross_origin_redirect_is_rejected_before_credentials_are_forwarded(self) -> None:
        handler = SameOriginRedirectHandler()
        request = urllib.request.Request(
            "https://plus.example/api/v2/submissions/1",
            headers={"Authorization": "Token secret"},
        )
        with self.assertRaisesRegex(
            urllib.error.HTTPError,
            "Cross-origin redirect rejected",
        ) as raised:
            handler.redirect_request(
                request,
                io.BytesIO(),
                302,
                "Found",
                {},
                "https://attacker.example/capture",
            )
        raised.exception.close()

    def test_same_origin_redirect_retains_the_authorization_header(self) -> None:
        handler = SameOriginRedirectHandler()
        request = urllib.request.Request(
            "https://plus.example/api/v2/submissions/1",
            headers={"Authorization": "Token secret"},
        )
        redirected = handler.redirect_request(
            request,
            None,
            302,
            "Found",
            {},
            "https://plus.example/api/v2/submissions/2",
        )
        self.assertEqual(redirected.get_header("Authorization"), "Token secret")

    def test_frontend_credentials_are_not_redirected(self) -> None:
        handler = SameOriginRedirectHandler()
        request = urllib.request.Request(
            "https://hanami.example/internal/frontend/session",
            headers={
                "Authorization": "Bearer opaque-session",
                "X-Hanami-Frontend-Secret": "service-secret",
            },
        )
        with self.assertRaisesRegex(urllib.error.HTTPError, "credential redirect rejected") as raised:
            handler.redirect_request(
                request,
                io.BytesIO(),
                307,
                "Temporary Redirect",
                {},
                "https://hanami.example/internal/frontend/session-elsewhere",
            )
        raised.exception.close()

    def test_frontend_credentials_reject_path_normalization(self) -> None:
        environment = {
            "FRONTEND_SERVICE_SECRET": "fixture-service-secret-with-32-bytes",
            "HANAMI_BACKEND_URL": "http://localhost:8088",
        }
        unsafe_paths = (
            "/internal/frontend/../session",
            "/internal/frontend/%2e%2e/session",
            "/internal/frontend//session",
            "/internal/frontend\\session",
        )
        with patch.dict(os.environ, environment, clear=True):
            for path in unsafe_paths:
                with self.subTest(path=path), self.assertRaisesRegex(RuntimeError, "unsafe path"):
                    request_headers(f"http://localhost:8088{path}", "token")

    def test_new_resource_write_uses_if_none_match(self) -> None:
        error = urllib.error.HTTPError(
            "http://localhost:8088/internal/frontend/courses/1/rubrics/2",
            404,
            "Not Found",
            {},
            io.BytesIO(),
        )
        environment = {
            "FRONTEND_SERVICE_SECRET": "fixture-service-secret-with-32-bytes",
            "HANAMI_BACKEND_URL": "http://localhost:8088",
        }
        with (
            patch.dict(os.environ, environment, clear=True),
            patch("hanami_frontend_api.request_headers", return_value={"Authorization": "Bearer session"}),
            patch("hanami_frontend_api.open_url", side_effect=error),
        ):
            self.assertEqual(
                write_precondition_headers(
                    "http://localhost:8088/internal/frontend/courses/1/rubrics/2",
                    "token",
                ),
                {"If-None-Match": "*"},
            )

    def test_existing_resource_write_uses_its_strong_etag(self) -> None:
        response = Mock()
        response.__enter__ = Mock(return_value=response)
        response.__exit__ = Mock(return_value=False)
        response.headers = {"ETag": '"42"'}
        environment = {
            "FRONTEND_SERVICE_SECRET": "fixture-service-secret-with-32-bytes",
            "HANAMI_BACKEND_URL": "http://localhost:8088",
        }
        with (
            patch.dict(os.environ, environment, clear=True),
            patch("hanami_frontend_api.request_headers", return_value={"Authorization": "Bearer session"}),
            patch("hanami_frontend_api.open_url", return_value=response),
        ):
            self.assertEqual(
                write_precondition_headers(
                    "http://localhost:8088/internal/frontend/courses/1/rubrics/2",
                    "token",
                ),
                {"If-Match": '"42"'},
            )

    def test_resource_write_rejects_a_missing_or_weak_etag(self) -> None:
        environment = {
            "FRONTEND_SERVICE_SECRET": "fixture-service-secret-with-32-bytes",
            "HANAMI_BACKEND_URL": "http://localhost:8088",
        }
        for etag in (None, 'W/"42"', '"0"'):
            response = Mock()
            response.__enter__ = Mock(return_value=response)
            response.__exit__ = Mock(return_value=False)
            response.headers = {} if etag is None else {"ETag": etag}
            with (
                self.subTest(etag=etag),
                patch.dict(os.environ, environment, clear=True),
                patch("hanami_frontend_api.request_headers", return_value={"Authorization": "Bearer session"}),
                patch("hanami_frontend_api.open_url", return_value=response),
                self.assertRaisesRegex(RuntimeError, "strong numeric ETag"),
            ):
                write_precondition_headers(
                    "http://localhost:8088/internal/frontend/courses/1/rubrics/2",
                    "token",
                )


if __name__ == "__main__":
    unittest.main()
