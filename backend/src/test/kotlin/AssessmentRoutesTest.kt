package fi.aalto.cs.hanami

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AssessmentRoutesTest : GradingRouteTestSupport() {
    @Test
    fun `assessment write contract rejects persisted server-owned fields`() =
        withGrading { _ ->
            val rubricRevision = requireNotNull(putRubric().headers[HttpHeaders.ETag]).trim('"')
            val body =
                assessmentJson.replace(
                    "\"submissionId\": 501,",
                    "\"rubricRevision\": $rubricRevision, \"submissionId\": 501, \"memberIds\": [12],",
                )

            val response =
                client.put("/internal/frontend/courses/1/grading/100/assessments/12") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(body)
                }

            assertEquals(HttpStatusCode.BadRequest, response.status)
            assertTrue("\"code\":\"bad_request\"" in response.bodyAsText())
        }

    @Test
    fun `drafts accept text edits and require teacher acknowledgement for structural edits`() =
        withGrading { _ ->
            val created = putRubric()
            val firstRubricRevision = requireNotNull(created.headers[HttpHeaders.ETag])
            val firstRubricRevisionNumber = firstRubricRevision.trim('"')
            val draft =
                assessmentJson
                    .replace("\"submissionId\": 501,", "\"rubricRevision\": $firstRubricRevisionNumber, \"submissionId\": 501,")
                    .replace("\"status\": \"READY\"", "\"status\": \"DRAFT\"")
            val savedDraft =
                client.put("/internal/frontend/courses/1/grading/100/assessments/12") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(draft)
                }
            assertEquals(HttpStatusCode.NoContent, savedDraft.status)

            val textEdit =
                client.put("/internal/frontend/courses/1/rubrics/100") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.IfMatch, firstRubricRevision)
                    contentType(ContentType.Application.Json)
                    setBody(rubricJson.replace("Missing quit command", "Quit command is missing"))
                }
            assertEquals(HttpStatusCode.NoContent, textEdit.status)
            val secondRubricRevision = requireNotNull(textEdit.headers[HttpHeaders.ETag])
            val secondRubricRevisionNumber = secondRubricRevision.trim('"')
            val firstAssessmentRevision = assessmentRevision()
            val staleTextEdit =
                client.put("/internal/frontend/courses/1/grading/100/assessments/12") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        draft.replace(
                            "\"status\": \"DRAFT\"",
                            "\"status\": \"DRAFT\", \"expectedRevision\": \"$firstAssessmentRevision\"",
                        ),
                    )
                }
            assertEquals(HttpStatusCode.Conflict, staleTextEdit.status)
            assertTrue("\"code\":\"stale_rubric\"" in staleTextEdit.bodyAsText())
            val rebasedTextEdit =
                client.put("/internal/frontend/courses/1/grading/100/assessments/12") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        draft
                            .replace(
                                "\"rubricRevision\": $firstRubricRevisionNumber",
                                "\"rubricRevision\": $secondRubricRevisionNumber",
                            ).replace(
                                "\"status\": \"DRAFT\"",
                                "\"status\": \"DRAFT\", \"expectedRevision\": \"$firstAssessmentRevision\"",
                            ),
                    )
                }
            assertEquals(HttpStatusCode.NoContent, rebasedTextEdit.status)
            val refreshedSnapshot =
                client
                    .get("/internal/frontend/courses/1/grading/100/assessments/12") {
                        tokenHeader(TEACHER_TOKEN)
                    }.bodyAsText()
            assertTrue("Quit command is missing" in refreshedSnapshot)

            val structuralEdit =
                client.put("/internal/frontend/courses/1/rubrics/100") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.IfMatch, secondRubricRevision)
                    contentType(ContentType.Application.Json)
                    setBody(rubricJson.replace("\"points\": -2", "\"points\": -3"))
                }
            assertEquals(HttpStatusCode.NoContent, structuralEdit.status)
            val currentRubricRevision = requireNotNull(structuralEdit.headers[HttpHeaders.ETag]).trim('"')
            val secondAssessmentRevision = assessmentRevision()
            val stale =
                client.put("/internal/frontend/courses/1/grading/100/assessments/12") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        draft.replace(
                            "\"status\": \"DRAFT\"",
                            "\"status\": \"DRAFT\", \"expectedRevision\": \"$secondAssessmentRevision\"",
                        ),
                    )
                }
            assertEquals(HttpStatusCode.Conflict, stale.status)
            assertTrue("\"code\":\"stale_rubric\"" in stale.bodyAsText())

            val assistantAcknowledgement =
                client.put("/internal/frontend/courses/1/grading/100/assessments/12") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        draft
                            .replace(
                                "\"rubricRevision\": $firstRubricRevisionNumber",
                                "\"rubricRevision\": $currentRubricRevision",
                            ).replace(
                                "\"status\": \"DRAFT\"",
                                "\"status\": \"DRAFT\", \"expectedRevision\": \"$secondAssessmentRevision\", " +
                                    "\"acknowledgeRubricRevision\": true",
                            ),
                    )
                }
            assertEquals(HttpStatusCode.Conflict, assistantAcknowledgement.status)
            assertTrue("\"code\":\"stale_rubric\"" in assistantAcknowledgement.bodyAsText())

            val rebasedStructure =
                client.put("/internal/frontend/courses/1/grading/100/assessments/12") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        draft
                            .replace(
                                "\"rubricRevision\": $firstRubricRevisionNumber",
                                "\"rubricRevision\": $currentRubricRevision",
                            ).replace(
                                "\"status\": \"DRAFT\"",
                                "\"status\": \"DRAFT\", \"expectedRevision\": \"$secondAssessmentRevision\", " +
                                    "\"acknowledgeRubricRevision\": true",
                            ),
                    )
                }
            assertEquals(HttpStatusCode.NoContent, rebasedStructure.status)
        }

    @Test
    fun `wording-only rubric edits require the revision the client actually rendered`() =
        withGrading { _ ->
            val created = putRubric()
            val firstRevisionHeader = requireNotNull(created.headers[HttpHeaders.ETag])
            val firstRevision = firstRevisionHeader.trim('"')
            val draft =
                assessmentJson
                    .replace("\"submissionId\": 501,", "\"rubricRevision\": $firstRevision, \"submissionId\": 501,")
                    .replace("\"status\": \"READY\"", "\"status\": \"DRAFT\"")
            val firstSave =
                client.put("/internal/frontend/courses/1/grading/100/assessments/12") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(draft)
                }
            assertEquals(HttpStatusCode.NoContent, firstSave.status)
            assertEquals(firstRevision, firstSave.headers["X-Assessment-Rubric-Revision"])

            val firstEdit =
                client.put("/internal/frontend/courses/1/rubrics/100") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.IfMatch, firstRevisionHeader)
                    contentType(ContentType.Application.Json)
                    setBody(rubricJson.replace("Missing quit command", "Quit command is missing"))
                }
            assertEquals(HttpStatusCode.NoContent, firstEdit.status)
            val secondRevisionHeader = requireNotNull(firstEdit.headers[HttpHeaders.ETag])
            val secondRevision = secondRevisionHeader.trim('"')
            val secondSave =
                client.put("/internal/frontend/courses/1/grading/100/assessments/12") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        draft
                            .replace("\"rubricRevision\": $firstRevision", "\"rubricRevision\": $secondRevision")
                            .replace(
                                "\"status\": \"DRAFT\"",
                                "\"status\": \"DRAFT\", \"expectedRevision\": \"${assessmentRevision()}\"",
                            ),
                    )
                }
            assertEquals(HttpStatusCode.NoContent, secondSave.status)
            val echoedRevision = requireNotNull(secondSave.headers["X-Assessment-Rubric-Revision"])
            assertEquals(secondRevision, echoedRevision)

            val secondEdit =
                client.put("/internal/frontend/courses/1/rubrics/100") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.IfMatch, secondRevisionHeader)
                    contentType(ContentType.Application.Json)
                    setBody(rubricJson.replace("Missing quit command", "The quit command is absent"))
                }
            assertEquals(HttpStatusCode.NoContent, secondEdit.status)
            val thirdRevision = requireNotNull(secondEdit.headers[HttpHeaders.ETag]).trim('"')

            val trackedSave =
                client.put("/internal/frontend/courses/1/grading/100/assessments/12") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        draft
                            .replace("\"rubricRevision\": $firstRevision", "\"rubricRevision\": $echoedRevision")
                            .replace(
                                "\"status\": \"DRAFT\"",
                                "\"status\": \"DRAFT\", \"expectedRevision\": \"${assessmentRevision()}\"",
                            ),
                    )
                }
            assertEquals(HttpStatusCode.Conflict, trackedSave.status)
            assertTrue("\"code\":\"stale_rubric\"" in trackedSave.bodyAsText())

            val currentSave =
                client.put("/internal/frontend/courses/1/grading/100/assessments/12") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        draft
                            .replace("\"rubricRevision\": $firstRevision", "\"rubricRevision\": $thirdRevision")
                            .replace(
                                "\"status\": \"DRAFT\"",
                                "\"status\": \"DRAFT\", \"expectedRevision\": \"${assessmentRevision()}\"",
                            ),
                    )
                }
            assertEquals(HttpStatusCode.NoContent, currentSave.status)

            val untrackedSave =
                client.put("/internal/frontend/courses/1/grading/100/assessments/12") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        draft.replace(
                            "\"status\": \"DRAFT\"",
                            "\"status\": \"DRAFT\", \"expectedRevision\": \"${assessmentRevision()}\"",
                        ),
                    )
                }
            assertEquals(HttpStatusCode.Conflict, untrackedSave.status)
            assertTrue("\"code\":\"stale_rubric\"" in untrackedSave.bodyAsText())
        }

    @Test
    fun `stale rubric claims are refused for every role and acknowledgement combination`() =
        withGrading { _ ->
            val created = putRubric()
            val firstRevisionHeader = requireNotNull(created.headers[HttpHeaders.ETag])
            val firstRevision = firstRevisionHeader.trim('"')
            val draft =
                assessmentJson
                    .replace("\"submissionId\": 501,", "\"rubricRevision\": $firstRevision, \"submissionId\": 501,")
                    .replace("\"status\": \"READY\"", "\"status\": \"DRAFT\"")
            assertEquals(
                HttpStatusCode.NoContent,
                client
                    .put("/internal/frontend/courses/1/grading/100/assessments/12") {
                        tokenHeader(ASSISTANT_TOKEN)
                        contentType(ContentType.Application.Json)
                        setBody(draft)
                    }.status,
            )
            val structuralEdit =
                client.put("/internal/frontend/courses/1/rubrics/100") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.IfMatch, firstRevisionHeader)
                    contentType(ContentType.Application.Json)
                    setBody(rubricJson.replace("\"points\": -2", "\"points\": -3"))
                }
            assertEquals(HttpStatusCode.NoContent, structuralEdit.status)
            val currentRevision = requireNotNull(structuralEdit.headers[HttpHeaders.ETag]).trim('"')

            val teacherWithoutAcknowledgement =
                client.put("/internal/frontend/courses/1/grading/100/assessments/12") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        draft
                            .replace("\"rubricRevision\": $firstRevision", "\"rubricRevision\": $currentRevision")
                            .replace(
                                "\"status\": \"DRAFT\"",
                                "\"status\": \"DRAFT\", \"expectedRevision\": \"${assessmentRevision()}\"",
                            ),
                    )
                }
            assertEquals(HttpStatusCode.Conflict, teacherWithoutAcknowledgement.status)
            assertTrue("\"code\":\"stale_rubric\"" in teacherWithoutAcknowledgement.bodyAsText())

            val teacherAcknowledgingStaleRevision =
                client.put("/internal/frontend/courses/1/grading/100/assessments/12") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        draft.replace(
                            "\"status\": \"DRAFT\"",
                            "\"status\": \"DRAFT\", \"expectedRevision\": \"${assessmentRevision()}\", " +
                                "\"acknowledgeRubricRevision\": true",
                        ),
                    )
                }
            assertEquals(HttpStatusCode.Conflict, teacherAcknowledgingStaleRevision.status)
            assertTrue("\"code\":\"stale_rubric\"" in teacherAcknowledgingStaleRevision.bodyAsText())

            val freshStudentWithStaleClaim =
                client.put("/internal/frontend/courses/1/grading/100/assessments/13") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        """
                        {
                          "assessment": {
                            "rubricRevision": $firstRevision,
                            "selections": {"Category0002": {"reviewed": true}},
                            "generalFeedback": "First pass"
                          },
                          "status": "DRAFT"
                        }
                        """.trimIndent(),
                    )
                }
            assertEquals(HttpStatusCode.Conflict, freshStudentWithStaleClaim.status)
            assertTrue("\"code\":\"stale_rubric\"" in freshStudentWithStaleClaim.bodyAsText())
        }

    @Test
    fun `assessment item ids must be unique across categories`() =
        withGrading { _ ->
            putRubric()
            val response =
                client.put("/internal/frontend/courses/1/grading/100/assessments/12") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        withCurrentRubricRevision(
                            """
                            {
                              "assessment": {
                                "selections": {
                                  "Category0001": {"items": [{"id": "Item00000001", "content": "first"}]},
                                  "Category0002": {"items": [{"id": "Item00000001", "content": "second"}]}
                                }
                              },
                              "status": "DRAFT"
                            }
                            """.trimIndent(),
                        ),
                    )
                }

            assertEquals(HttpStatusCode.BadRequest, response.status)
            assertEquals(
                HttpStatusCode.NotFound,
                client
                    .get("/internal/frontend/courses/1/grading/100/assessments/12") {
                        tokenHeader(ASSISTANT_TOKEN)
                    }.status,
            )
        }

    @Test
    fun `invalid generated assessment ids are rejected before persistence`() =
        withGrading { _ ->
            putRubric()
            val response =
                client.put("/internal/frontend/courses/1/grading/100/assessments/12") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        withCurrentRubricRevision(
                            """
                            {
                              "assessment": {
                                "selections": {
                                  "invalid": {
                                    "items": [{"id": "also-invalid", "content": "note"}]
                                  }
                                }
                              },
                              "status": "DRAFT"
                            }
                            """.trimIndent(),
                        ),
                    )
                }

            assertEquals(HttpStatusCode.BadRequest, response.status)
            assertEquals(
                HttpStatusCode.NotFound,
                client
                    .get("/internal/frontend/courses/1/grading/100/assessments/12") {
                        tokenHeader(ASSISTANT_TOKEN)
                    }.status,
            )
        }

    @Test
    fun `assistants only see and edit their own assessments`() =
        withGrading { _ ->
            putRubric()
            assertEquals(HttpStatusCode.NoContent, putAssessment().status)

            assertEquals(
                HttpStatusCode.Forbidden,
                client.get("/internal/frontend/courses/1/grading/100/assessments/12") { tokenHeader(ASSISTANT2_TOKEN) }.status,
            )
            assertEquals(
                HttpStatusCode.Forbidden,
                putAssessment(ASSISTANT2_TOKEN).status,
                "a foreign draft must not be overwritten",
            )

            assertEquals(
                HttpStatusCode.OK,
                client.get("/internal/frontend/courses/1/grading/100/assessments/12") { tokenHeader(TEACHER_TOKEN) }.status,
            )
            val revision = assessmentRevision()
            assertEquals(HttpStatusCode.NoContent, putAssessment(TEACHER_TOKEN, revision).status)
            assertEquals(HttpStatusCode.Conflict, putAssessment(TEACHER_TOKEN, revision).status)
            val body =
                client
                    .get("/internal/frontend/courses/1/grading/100/assessments/12") { tokenHeader(ASSISTANT_TOKEN) }
                    .bodyAsText()
            assertTrue(""""graderUserId":11""" in body, "teacher edits keep the creator as grader: $body")
        }

    @Test
    fun `the all view unions unassigned grader claims`() =
        withGrading { _ ->
            putRubric()
            assertEquals(HttpStatusCode.NoContent, putAssessment().status)

            val body =
                client
                    .get("/internal/frontend/courses/1/grading/assignments?assignee=all") {
                        tokenHeader(TEACHER_TOKEN)
                    }.bodyAsText()
            assertTrue(
                """"studentId":12""" in body && """"assigneeUserId":11""" in body,
                "drafting without an assignment row shows in the teacher view: $body",
            )
            assertTrue(""""assessmentStatus":"READY"""" in body, "claimed rows carry their status: $body")

            val overview =
                client
                    .get("/internal/frontend/courses/1/grading/overview") {
                        tokenHeader(TEACHER_TOKEN)
                    }.bodyAsText()
            assertTrue(
                """"exerciseId":100,"assigned":1,"notStarted":0,"draft":0,"ready":1,"sent":0,"graders":1""" in overview,
                "overview includes implicit claims: $overview",
            )
        }

    @Test
    fun `assessment comments are stamped with their creator`() =
        withGrading { _ ->
            putRubric()
            val withAnnotation =
                withCurrentRubricRevision(
                    """
                    {
                      "assessment": {
                        "submissionId": 501,
                        "selections": {"Category0001": {"items": [{"id": "Item00000001", "phraseId": "Phrase000001", "content": "note"}]}},
                        "fileAnnotations": {"10/m/hello.py@100:501": [${singleLineAnnotation("Annot0000001", 1, "look")}]}
                      },
                      "status": "DRAFT"
                    }
                    """.trimIndent(),
                )
            assertEquals(
                HttpStatusCode.NoContent,
                client
                    .put("/internal/frontend/courses/1/grading/100/assessments/12") {
                        tokenHeader(ASSISTANT_TOKEN)
                        contentType(ContentType.Application.Json)
                        setBody(withAnnotation)
                    }.status,
            )
            val stored =
                client
                    .get("/internal/frontend/courses/1/grading/100/assessments/12") { tokenHeader(ASSISTANT_TOKEN) }
                    .bodyAsText()
            assertTrue(""""authorUserId":11""" in stored, "annotation and item are stamped: $stored")

            val extended =
                withAnnotation
                    .replace(
                        singleLineAnnotation("Annot0000001", 1, "look"),
                        singleLineAnnotation("Annot0000001", 1, "look") +
                            ", " +
                            singleLineAnnotation("Annot0000002", 2, "also"),
                    ).replace(
                        "\"status\": \"DRAFT\"",
                        "\"status\": \"DRAFT\", \"expectedRevision\": \"${assessmentRevision()}\"",
                    )
            assertEquals(
                HttpStatusCode.NoContent,
                client
                    .put("/internal/frontend/courses/1/grading/100/assessments/12") {
                        tokenHeader(TEACHER_TOKEN)
                        contentType(ContentType.Application.Json)
                        setBody(extended)
                    }.status,
            )
            val after =
                client
                    .get("/internal/frontend/courses/1/grading/100/assessments/12") { tokenHeader(TEACHER_TOKEN) }
                    .bodyAsText()
            assertTrue(
                """"id":"Annot0000001"""" in after &&
                    """"id":"Annot0000002"""" in after,
                after,
            )
            val a1Author =
                after
                    .substringAfter(""""id":"Annot0000001"""")
                    .substringAfter(""""authorUserId":""")
                    .takeWhile { it.isDigit() }
            val a2Author =
                after
                    .substringAfter(""""id":"Annot0000002"""")
                    .substringAfter(""""authorUserId":""")
                    .takeWhile { it.isDigit() }
            assertEquals("11", a1Author, "existing annotation keeps its creator: $after")
            assertEquals("10", a2Author, "new annotation is stamped with the teacher: $after")
        }

    @Test
    fun `assessment annotation files belong to the selected submission`() =
        withGrading { _ ->
            putRubric()
            val matchingKey = "10/m/hello.py@100:501"
            val matching =
                withCurrentRubricRevision(
                    """
                    {
                      "assessment": {
                        "submissionId": 501,
                        "fileAnnotations": {"$matchingKey": [${singleLineAnnotation("Annot0000001", 1, "look")}]},
                        "sourceExcerpts": {"Annot0000001": {"firstLine": 1, "text": "abc"}}
                      },
                      "status": "DRAFT"
                    }
                    """.trimIndent(),
                )
            assertEquals(
                HttpStatusCode.NoContent,
                client
                    .put("/internal/frontend/courses/1/grading/100/assessments/12") {
                        tokenHeader(ASSISTANT_TOKEN)
                        contentType(ContentType.Application.Json)
                        setBody(matching)
                    }.status,
            )
            val revision = assessmentRevision()
            val versioned =
                matching.replace(
                    "\"status\": \"DRAFT\"",
                    "\"status\": \"DRAFT\", \"expectedRevision\": \"$revision\"",
                )

            val mismatchedKeys =
                listOf(
                    "10/m/hello.py@999:501",
                    "10/m/hello.py@100:777",
                    "10/m/missing.py@100:501",
                )
            mismatchedKeys.forEach { mismatchedKey ->
                val response =
                    client.put("/internal/frontend/courses/1/grading/100/assessments/12") {
                        tokenHeader(ASSISTANT_TOKEN)
                        contentType(ContentType.Application.Json)
                        setBody(versioned.replace(matchingKey, mismatchedKey))
                    }
                assertEquals(HttpStatusCode.BadRequest, response.status)
            }
            val stored =
                client
                    .get("/internal/frontend/courses/1/grading/100/assessments/12") {
                        tokenHeader(ASSISTANT_TOKEN)
                    }.bodyAsText()
            assertTrue(matchingKey in stored)
            assertTrue(mismatchedKeys.none(stored::contains))

            val archiveEntryKey = "10/m/project%2Fsrc%2Fmain.py@100:504"
            val archiveEntry =
                versioned
                    .replace("\"submissionId\": 501", "\"submissionId\": 504")
                    .replace(matchingKey, archiveEntryKey)
            assertEquals(
                HttpStatusCode.NoContent,
                client
                    .put("/internal/frontend/courses/1/grading/100/assessments/12") {
                        tokenHeader(ASSISTANT_TOKEN)
                        contentType(ContentType.Application.Json)
                        setBody(archiveEntry)
                    }.status,
            )
        }

    @Test
    fun `assessments round-trip and students cannot touch them`() =
        withGrading { _ ->
            putRubric()
            assertEquals(HttpStatusCode.NoContent, putAssessment().status)

            val get = client.get("/internal/frontend/courses/1/grading/100/assessments/12") { tokenHeader(ASSISTANT_TOKEN) }
            assertEquals(HttpStatusCode.OK, get.status)
            val body = get.bodyAsText()
            assertTrue(""""status":"READY"""" in body)
            assertTrue(""""phraseId":"Phrase000001"""" in body)

            assertEquals(HttpStatusCode.Forbidden, putAssessment(STUDENT_TOKEN).status)
        }

    @Test
    fun `an assessment that would not fit beside its rubric snapshot is refused`() =
        withGrading { _ ->
            putRubric()

            val refused =
                client.put("/internal/frontend/courses/1/grading/100/assessments/12") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        withCurrentRubricRevision(
                            assessmentJson.replace("Nice work", "y".repeat(1_910_000)),
                        ),
                    )
                }
            assertEquals(HttpStatusCode.BadRequest, refused.status)

            assertEquals(HttpStatusCode.NoContent, putAssessment().status)
        }

    @Test
    fun `matrix column fractions are structural while column titles are wording`() =
        withGrading { _ ->
            val created =
                client.put("/internal/frontend/courses/1/rubrics/100") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.IfNoneMatch, "*")
                    contentType(ContentType.Application.Json)
                    setBody(matrixRubricJson)
                }
            assertEquals(HttpStatusCode.NoContent, created.status)
            val firstRubricRevision = requireNotNull(created.headers[HttpHeaders.ETag])
            val draft = matrixDraftJson(firstRubricRevision.trim('"'))
            assertEquals(
                HttpStatusCode.NoContent,
                client
                    .put("/internal/frontend/courses/1/grading/100/assessments/12") {
                        tokenHeader(ASSISTANT_TOKEN)
                        contentType(ContentType.Application.Json)
                        setBody(draft)
                    }.status,
            )

            val retitled =
                client.put("/internal/frontend/courses/1/rubrics/100") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.IfMatch, firstRubricRevision)
                    contentType(ContentType.Application.Json)
                    setBody(matrixRubricJson.replace("Accomplished", "Exemplary"))
                }
            assertEquals(HttpStatusCode.NoContent, retitled.status)
            val retitledRevision = requireNotNull(retitled.headers[HttpHeaders.ETag])
            val rebasedWording =
                client.put("/internal/frontend/courses/1/grading/100/assessments/12") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        matrixDraftJson(retitledRevision.trim('"'), expectedRevision = assessmentRevision()),
                    )
                }
            assertEquals(HttpStatusCode.NoContent, rebasedWording.status)

            val refractioned =
                client.put("/internal/frontend/courses/1/rubrics/100") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.IfMatch, retitledRevision)
                    contentType(ContentType.Application.Json)
                    setBody(matrixRubricJson.replace("\"fraction\": 50", "\"fraction\": 60"))
                }
            assertEquals(HttpStatusCode.NoContent, refractioned.status)
            val refractionedRevision = requireNotNull(refractioned.headers[HttpHeaders.ETag]).trim('"')
            val assessmentRevision = assessmentRevision()
            val assistantRebase =
                client.put("/internal/frontend/courses/1/grading/100/assessments/12") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        matrixDraftJson(
                            refractionedRevision,
                            expectedRevision = assessmentRevision,
                            acknowledge = true,
                        ),
                    )
                }
            assertEquals(HttpStatusCode.Conflict, assistantRebase.status)
            assertTrue("\"code\":\"stale_rubric\"" in assistantRebase.bodyAsText())

            val teacherRebase =
                client.put("/internal/frontend/courses/1/grading/100/assessments/12") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        matrixDraftJson(
                            refractionedRevision,
                            expectedRevision = assessmentRevision,
                            acknowledge = true,
                        ),
                    )
                }
            assertEquals(HttpStatusCode.NoContent, teacherRebase.status)
        }

    private val matrixRubricJson =
        """
        {
          "title": "Matrix",
          "type": "matrix",
          "aggregation": "sum",
          "columns": [
            {"id": "developing", "title": {"en": "Developing"}, "fraction": 50},
            {"id": "accomplished", "title": {"en": "Accomplished"}, "fraction": 100}
          ],
          "categories": [
            {"id": "Category0001", "title": {"en": "Basic requirements"}, "maxPoints": 6,
             "levels": [
               {"id": "basic-developing", "columnId": "developing", "descriptor": {"en": "Partially met"}},
               {"id": "basic-accomplished", "columnId": "accomplished", "descriptor": {"en": "Fully met"}}
             ]},
            {"id": "Category0002", "title": {"en": "Code quality"}, "maxPoints": 4,
             "levels": [
               {"id": "quality-developing", "columnId": "developing", "descriptor": {"en": "Partially clear"}},
               {"id": "quality-accomplished", "columnId": "accomplished", "descriptor": {"en": "Clear"}}
             ]}
          ]
        }
        """.trimIndent()

    private fun matrixDraftJson(
        rubricRevision: String,
        expectedRevision: String? = null,
        acknowledge: Boolean = false,
    ): String {
        val revisionField = expectedRevision?.let { ", \"expectedRevision\": \"$it\"" }.orEmpty()
        val acknowledgementField = if (acknowledge) ", \"acknowledgeRubricRevision\": true" else ""
        return """
            {
              "assessment": {
                "rubricRevision": $rubricRevision,
                "submissionId": 501,
                "feedbackLanguage": "en",
                "selections": {
                  "Category0001": {"ratingId": "basic-accomplished"},
                  "Category0002": {"ratingId": "quality-developing"}
                },
                "generalFeedback": "Nice work"
              },
              "status": "DRAFT"$revisionField$acknowledgementField
            }
            """.trimIndent()
    }
}
