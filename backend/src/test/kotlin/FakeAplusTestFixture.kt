package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.aplus.AplusClient
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

internal typealias AplusRequestLog = CopyOnWriteArrayList<String>

internal fun fakeAplus(
    postedGrades: MutableList<String> = mutableListOf(),
    requestedPaths: AplusRequestLog? = null,
    gradeResponseStatus: HttpStatusCode = HttpStatusCode.Created,
    gradeFailure: IOException? = null,
    exercise100MaxPoints: () -> Int = { 10 },
    submission501Submitters: () -> List<Long> = { listOf(12) },
    teacherCourseIds: List<Long> = listOf(1, 2),
    requestedUrls: AplusRequestLog? = null,
    gradingQueueStudentCount: Int? = null,
): AplusClient {
    val engine =
        MockEngine { request ->
            val token = request.headers[HttpHeaders.Authorization]?.removePrefix("Token ")
            val path = request.url.encodedPath
            requestedPaths?.add(path)
            requestedUrls?.add(request.url.toString())

            if (request.method == HttpMethod.Post && path.endsWith("/exercises/100/submissions")) {
                if (token != TEACHER_TOKEN) {
                    return@MockEngine jsonResponse(
                        """{"detail":"Only a teacher can make submissions via this API"}""",
                        HttpStatusCode.Forbidden,
                    )
                }
                gradeFailure?.let { throw it }
                if (gradeResponseStatus.isSuccess()) {
                    postedGrades.add(String(request.body.toByteArray()))
                }
                return@MockEngine jsonResponse(
                    if (gradeResponseStatus.isSuccess()) "" else """{"detail":"grade rejected"}""",
                    gradeResponseStatus,
                )
            }

            if (path.endsWith("/users/me")) {
                return@MockEngine when (token) {
                    TEACHER_TOKEN -> jsonResponse(usersMeBody(10, "teacher", teacher = teacherCourseIds))
                    ASSISTANT_TOKEN -> jsonResponse(usersMeBody(11, "assistant", assistant = listOf(1)))
                    ASSISTANT2_TOKEN -> jsonResponse(usersMeBody(15, "assistant2", assistant = listOf(1)))
                    STUDENT_TOKEN -> jsonResponse(usersMeBody(12, "student", enrolled = listOf(1)))
                    OTHER_STUDENT_TOKEN -> jsonResponse(usersMeBody(16, "other-student", enrolled = listOf(1)))
                    else -> jsonResponse("""{"detail":"Invalid token."}""", HttpStatusCode.Unauthorized)
                }
            }

            if (path.matches(Regex(".*/users/\\d+/?$"))) {
                val id = path.trimEnd('/').substringAfterLast('/').toLong()
                val profile: Triple<String, List<Long>, List<Long>> =
                    when (id) {
                        10L -> Triple("teacher", listOf(1L, 2L), emptyList())
                        11L -> Triple("assistant", emptyList(), listOf(1L))
                        15L -> Triple("assistant2", emptyList(), listOf(1L))
                        12L -> Triple("student", emptyList(), emptyList())
                        16L -> Triple("other-student", emptyList(), emptyList())
                        else -> Triple("user$id", emptyList(), emptyList())
                    }
                val (username, teacher, assistant) = profile
                return@MockEngine jsonResponse(usersMeBody(id, username, teacher, assistant))
            }

            if (path.endsWith("/users") || path.endsWith("/users/")) {
                val search =
                    request.url.parameters["search"]
                        .orEmpty()
                        .trim()
                val matches =
                    listOf(
                        10L to "teacher",
                        11L to "assistant",
                        15L to "assistant2",
                        12L to "student",
                        16L to "other-student",
                    ).filter { (_, username) ->
                        search.equals("$username@example.invalid", ignoreCase = true) ||
                            search.equals(username, ignoreCase = true)
                    }
                val results =
                    matches.joinToString(",") { (id, username) ->
                        """{"id":$id,"username":"$username","is_external":false,"full_name":"Full $username","email":"$username@example.invalid"}"""
                    }
                return@MockEngine jsonResponse(
                    """{"count":${matches.size},"next":null,"previous":null,"results":[$results]}""",
                )
            }

            if (path == "/def/") {
                return@MockEngine respond(
                    content =
                        """
                        <nav>
                          <a href="/def/current/lti-login/7/"><span>Hanami</span></a>
                        </nav>
                        """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Html.toString()),
                )
            }

            if (
                token !in
                setOf(
                    TEACHER_TOKEN,
                    ASSISTANT_TOKEN,
                    ASSISTANT2_TOKEN,
                    STUDENT_TOKEN,
                    OTHER_STUDENT_TOKEN,
                )
            ) {
                return@MockEngine jsonResponse("""{"detail":"Invalid token."}""", HttpStatusCode.Unauthorized)
            }

            if (path.endsWith("/files/501/hello.py")) {
                return@MockEngine respond(
                    content = "print('hello')",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Plain.toString()),
                )
            }

            if (path.endsWith("/files/504/project.zip")) {
                return@MockEngine respond(
                    content = submissionArchive(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Zip.toString()),
                )
            }

            when {
                path.endsWith("/courses/1/submissiondata") &&
                    request.url.parameters["exercise_id"] == "100" &&
                    request.url.parameters["best"] == "no" -> {
                    val responseBody =
                        if (gradingQueueStudentCount != null) {
                            (1..gradingQueueStudentCount).joinToString(",", prefix = "[", postfix = "]") { index ->
                                val studentId = 1_000 + index
                                val submissionId = 10_000 + index
                                """
                                {
                                  "SubmissionID": $submissionId,
                                  "ExerciseID": 100,
                                  "Status": "ready",
                                  "Time": "2026-06-${(index % 28 + 1).toString().padStart(2, '0')}T10:00:00Z",
                                  "UserID": $studentId,
                                  "Grade": ${index % 11},
                                  "GraderEmail": null,
                                  "Tags": "queue-$index"
                                }
                                """.trimIndent()
                            }
                        } else {
                            """
                            [
                              {
                                "SubmissionID": 500, "ExerciseID": 100, "Status": "ready",
                                "Time": "2026-06-01T10:00:00Z", "UserID": 12,
                                "Grade": 4, "GraderEmail": null, "Tags": "retry"
                              },
                              {
                                "SubmissionID": 501, "ExerciseID": 100, "Status": "ready",
                                "Time": "2026-06-02T10:00:00Z", "UserID": 12,
                                "Grade": 6, "GraderEmail": null, "Tags": "suspicious|needs-review"
                              },
                              {
                                "SubmissionID": 502, "ExerciseID": 100, "Status": "ready",
                                "Time": "2026-06-03T10:00:00Z", "UserID": 13,
                                "Grade": 0, "GraderEmail": null, "Tags": "group"
                              },
                              {
                                "SubmissionID": 502, "ExerciseID": 100, "Status": "ready",
                                "Time": "2026-06-03T10:00:00Z", "UserID": 14,
                                "Grade": 0, "GraderEmail": null, "Tags": "group"
                              },
                              {
                                "SubmissionID": 505, "ExerciseID": 100, "Status": "ready",
                                "Time": "2026-06-04T10:00:00Z", "UserID": 12,
                                "Grade": 8, "GraderEmail": "grader@example.invalid", "Tags": "graded"
                              }
                            ]
                            """.trimIndent()
                        }
                    jsonResponse(
                        responseBody,
                    )
                }

                path.endsWith("/courses/1/submissiondata") &&
                    request.url.parameters["exercise_id"] == "200" &&
                    request.url.parameters["best"] == "no" -> {
                    jsonResponse("[]")
                }

                path.endsWith("/courses/1") -> {
                    jsonResponse(
                        """{"id":1,"html_url":"http://aplus.test/def/","ending_time":"2027-01-01T00:00:00Z","image":null}""",
                    )
                }

                path.endsWith("/courses/2") -> {
                    jsonResponse(
                        """{"id":2,"html_url":"http://aplus.test/def/","ending_time":"2027-01-01T00:00:00Z","image":null}""",
                    )
                }

                path.endsWith("/courses/1/exercises") -> {
                    jsonResponse(
                        """
                        {
                          "count": 1, "next": null, "previous": null,
                          "results": [
                            {
                              "id": 10, "url": "u", "html_url": "h", "display_name": "Week 1",
                              "is_open": true, "closing_time": "2027-01-01T00:00:00Z",
                              "exercises": [
                                {
                                  "id": 100, "url": "u", "html_url": "h", "display_name": "Hello",
                                  "max_points": ${exercise100MaxPoints()}, "max_submissions": 10,
                                  "hierarchical_name": "1.1 Hello", "difficulty": "",
                                  "has_submittable_files": true
                                },
                                {
                                  "id": 101, "url": "u", "html_url": "h", "display_name": "Quiz",
                                  "max_points": 5, "max_submissions": 10,
                                  "hierarchical_name": "1.2 Quiz", "difficulty": "",
                                  "has_submittable_files": []
                                },
                                {
                                  "id": 200, "url": "u", "html_url": "h", "display_name": "Teacher graded",
                                  "max_points": 50, "max_submissions": 10,
                                  "hierarchical_name": "1.3 Teacher graded", "difficulty": "",
                                  "has_submittable_files": true
                                }
                              ]
                            }
                          ]
                        }
                        """.trimIndent(),
                    )
                }

                path.endsWith("/exercises/100") -> {
                    jsonResponse(
                        """
                        {
                          "id": 100,
                          "display_name": "Hello",
                          "max_points": ${exercise100MaxPoints()},
                          "exercise_info": {
                            "form_spec": [{"type": "file", "required": true, "title": "hello.py", "key": "file1"}],
                            "form_i18n": {"hello.py": {"en": "hello.py"}}
                          }
                        }
                        """.trimIndent(),
                    )
                }

                path.endsWith("/exercises/100/submissions") || path.endsWith("/exercises/100/submissions/12") -> {
                    jsonResponse(
                        """
                        {
                          "count": 4, "next": null, "previous": null,
                          "results": [
                            {"id": 500, "url": "u", "submission_time": "2026-06-01T10:00:00Z", "grade": 4},
                            {"id": 501, "url": "u", "submission_time": "2026-06-02T10:00:00Z", "grade": 6},
                            {"id": 502, "url": "u", "submission_time": "2026-06-03T10:00:00Z", "grade": 0},
                            {"id": 505, "url": "u", "submission_time": "2026-06-04T10:00:00Z", "grade": 8}
                          ]
                        }
                        """.trimIndent(),
                    )
                }

                path.endsWith("/submissions/500") -> {
                    jsonResponse(
                        submissionBody(id = 500, grade = 4, submitters = listOf(12), time = "2026-06-01T10:00:00Z"),
                    )
                }

                path.endsWith("/submissions/501") -> {
                    jsonResponse(
                        submissionBody(
                            id = 501,
                            grade = 6,
                            submitters = submission501Submitters(),
                            time = "2026-06-02T10:00:00Z",
                        ),
                    )
                }

                path.endsWith("/submissions/502") -> {
                    jsonResponse(
                        submissionBody(id = 502, grade = 0, submitters = listOf(13, 14), time = "2026-06-03T10:00:00Z"),
                    )
                }

                path.endsWith("/submissions/503") -> {
                    jsonResponse(
                        submissionBody(id = 503, grade = 0, submitters = listOf(13, 12), time = "2026-06-04T10:00:00Z"),
                    )
                }

                path.endsWith("/submissions/504") -> {
                    jsonResponse(
                        submissionBody(id = 504, grade = 2, submitters = listOf(12), time = "2026-06-05T10:00:00Z"),
                    )
                }

                path.endsWith("/submissions/505") -> {
                    jsonResponse(
                        submissionBody(
                            id = 505,
                            grade = 8,
                            submitters = listOf(12),
                            time = "2026-06-04T10:00:00Z",
                            metadata = SubmissionBodyMetadata(graderId = 10),
                        ),
                    )
                }

                path.contains("/courses/1/points/") -> {
                    jsonResponse(
                        """
                        {
                          "id": 12, "url": "u", "username": "student", "student_id": "12345",
                          "email": "student@example.invalid", "full_name": "Stacy Student",
                          "is_external": false, "tags": [], "role": "Student",
                          "submission_count": 1, "points": 4, "max_points": 10,
                          "points_by_difficulty": {"": 1, "A": 3},
                          "max_points_by_difficulty": {"": 5, "A": 5},
                          "modules": [
                            {
                              "id": 10, "name": "Week 1", "max_points": 10, "points_to_pass": 0,
                              "submission_count": 1, "points": 4, "points_by_difficulty": {}, "passed": true,
                              "exercises": [
                                {
                                  "url": "u", "best_submission": "http://aplus.test/api/v2/submissions/500",
                                  "submissions": ["s"], "submissions_with_points": [],
                                  "id": 100, "name": "Hello", "difficulty": "", "max_points": 10,
                                  "points_to_pass": 0, "submission_count": 1, "points": 4,
                                  "passed": true, "official": true
                                }
                              ]
                            }
                          ]
                        }
                        """.trimIndent(),
                    )
                }

                path.endsWith("/exercises/200") -> {
                    jsonResponse(
                        """{"id": 200, "display_name": "Teacher graded", "max_points": 50, "exercise_info": null}""",
                    )
                }

                path.endsWith("/exercises/200/submissions") -> {
                    jsonResponse(
                        """{"count": 0, "next": null, "previous": null, "results": []}""",
                    )
                }

                path.endsWith("/courses/1/students") -> {
                    val requestedIds =
                        request.url.parameters["field"]
                            ?.takeIf { it == "id" }
                            ?.let {
                                request.url.parameters["values"]
                                    .orEmpty()
                                    .split(',')
                                    .mapNotNull(String::toLongOrNull)
                                    .toSet()
                            }
                    val students =
                        (
                            gradingQueueStudentCount?.let { count ->
                                (1..count).map { index ->
                                    val studentId = 1_000 + index
                                    """
                                    {
                                      "id": $studentId, "url": "u", "username": "student$index",
                                      "full_name": "Student ${index.toString().padStart(3, '0')}",
                                      "student_id": "$studentId", "email": "student$index@example.invalid",
                                      "is_external": false, "tag_slugs": ["en"], "points": "p",
                                      "summary_html": "http://aplus.test/def/current/teachers/participants/$studentId"
                                    }
                                    """.trimIndent()
                                }
                            } ?: listOf(
                                """
                                {
                                  "id": 12, "url": "u", "username": "student", "full_name": "Stacy Student",
                                  "student_id": "12345", "email": "student@example.invalid",
                                  "is_external": false, "tag_slugs": ["en"], "points": "p",
                                  "summary_html": "http://aplus.test/def/current/teachers/participants/12"
                                }
                                """.trimIndent(),
                                """
                                {
                                  "id": 13, "url": "u", "username": "pair1", "full_name": "Frida Finnish",
                                  "student_id": "12346", "email": "pair1@example.invalid",
                                  "is_external": false, "tag_slugs": ["fi"], "points": "p",
                                  "summary_html": "http://aplus.test/def/current/teachers/participants/13"
                                }
                                """.trimIndent(),
                                """
                                {
                                  "id": 14, "url": "u", "username": "pair2", "full_name": "Sven Swedish",
                                  "student_id": "12347", "email": "pair2@example.invalid",
                                  "is_external": false, "tag_slugs": ["sv", "extra-tag"], "points": "p",
                                  "summary_html": "http://aplus.test/def/current/teachers/participants/14"
                                }
                                """.trimIndent(),
                            )
                        ).filter { body ->
                            requestedIds == null ||
                                Regex(""""id":\s*(\d+)""")
                                    .find(body)
                                    ?.groupValues
                                    ?.get(1)
                                    ?.toLong() in requestedIds
                        }
                    jsonResponse(
                        """
                        {
                          "count": ${students.size}, "next": null, "previous": null,
                          "results": [${students.joinToString(",")}]
                        }
                        """.trimIndent(),
                    )
                }

                path.matches(Regex(".*/courses/[12]/usertags/?$")) -> {
                    jsonResponse(
                        """
                        {
                          "count": 6, "next": null, "previous": null,
                          "results": [
                            {
                              "id": 8, "url": "u", "slug": "en", "name": "English",
                              "description": "Grading in English", "visible_to_students": false,
                              "color": "#1e88e5", "font_color": "#000", "font_white": false,
                              "taggings": "t"
                            },
                            {
                              "id": 16, "url": "u", "slug": "fi", "name": "Finnish",
                              "description": "", "visible_to_students": false,
                              "color": "#43a047", "font_color": "#000", "font_white": false,
                              "taggings": "t"
                            },
                            {
                              "id": 17, "url": "u", "slug": "sv", "name": "Swedish",
                              "description": "", "visible_to_students": false,
                              "color": "#fb8c00", "font_color": "#000", "font_white": false,
                              "taggings": "t"
                            },
                            {
                              "id": 9, "url": "u", "slug": "extra-tag", "name": "Extra",
                              "description": "", "visible_to_students": false,
                              "color": "#8e24aa", "font_color": "#FFF", "font_white": true,
                              "taggings": "t"
                            },
                            {
                              "id": 10, "url": "u", "slug": "andy", "name": "Andy",
                              "description": "", "visible_to_students": false,
                              "color": "#6d4c41", "font_color": "#000", "font_white": false,
                              "taggings": "t"
                            },
                            {
                              "id": 11, "url": "u", "slug": "group-a", "name": "Group A",
                              "description": "", "visible_to_students": false,
                              "color": "#546e7a", "font_color": "#000", "font_white": false,
                              "taggings": "t"
                            }
                          ]
                        }
                        """.trimIndent(),
                    )
                }

                else -> {
                    jsonResponse("""{"detail":"Not found."}""", HttpStatusCode.NotFound)
                }
            }
        }
    return AplusClient("http://aplus.test/api/v2/", engine)
}
