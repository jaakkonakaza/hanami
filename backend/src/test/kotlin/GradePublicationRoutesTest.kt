package fi.aalto.cs.hanami

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GradePublicationRoutesTest : GradingRouteTestSupport() {
    @Test
    fun `complete draft cannot be published until it is ready`() =
        withGrading { posted ->
            val rubricRevision = requireNotNull(putRubric().headers[HttpHeaders.ETag]).trim('"')
            val draft =
                assessmentJson
                    .replace(
                        "\"submissionId\": 501,",
                        "\"rubricRevision\": $rubricRevision, \"submissionId\": 501,",
                    ).replace("\"status\": \"READY\"", "\"status\": \"DRAFT\"")
            val saved =
                client.put("/internal/frontend/courses/1/grading/100/assessments/12") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(draft)
                }
            assertEquals(HttpStatusCode.NoContent, saved.status)

            val response =
                client.post("/internal/frontend/courses/1/grading/100/assessments/12/send") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(feedbackBody(assessmentRevision()))
                }

            assertEquals(HttpStatusCode.Conflict, response.status)
            assertTrue("assessment_not_ready" in response.bodyAsText())
            assertTrue(posted.isEmpty())
        }

    @Test
    fun `publication rejects exercise maximum drift instead of clamping the score`() {
        var exerciseMaxPoints = 10
        withGrading(
            GradingRouteFixture(exercise100MaxPoints = { exerciseMaxPoints }),
        ) { posted ->
            putRubric()
            putAssessment()
            exerciseMaxPoints = 9

            val response =
                client.post("/internal/frontend/courses/1/grading/100/assessments/12/send") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(feedbackBody(assessmentRevision()))
                }

            assertEquals(HttpStatusCode.Conflict, response.status)
            assertTrue("exercise_maximum_changed" in response.bodyAsText())
            assertTrue(posted.isEmpty())
        }
    }

    @Test
    fun `publication rejects changed submission membership`() {
        var submitters = listOf(12L)
        withGrading(
            GradingRouteFixture(submission501Submitters = { submitters }),
        ) { posted ->
            putRubric()
            putAssessment()
            submitters = listOf(12L, 13L)

            val response =
                client.post("/internal/frontend/courses/1/grading/100/assessments/12/send") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(feedbackBody(assessmentRevision()))
                }

            assertEquals(HttpStatusCode.Conflict, response.status)
            assertTrue("stale_submission" in response.bodyAsText())
            assertTrue(posted.isEmpty())
        }
    }

    @Test
    fun `sending requires a teacher and never reaches A+ for assistants`() =
        withGrading { posted ->
            putRubric()
            putAssessment()
            val response =
                client.post("/internal/frontend/courses/1/grading/100/assessments/12/send") {
                    tokenHeader(ASSISTANT_TOKEN)
                }
            assertEquals(HttpStatusCode.Forbidden, response.status)
            assertEquals(0, posted.size)
        }

    @Test
    fun `teacher send posts rendered feedback to A+ and marks sent`() =
        withGrading { posted ->
            val createdRubric = putRubric()
            putAssessment()
            val revision = assessmentRevision()
            val response =
                client.post("/internal/frontend/courses/1/grading/100/assessments/12/send") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(feedbackBody(revision))
                }
            assertEquals(HttpStatusCode.OK, response.status)
            assertTrue(""""state":"RECORDED""" in response.bodyAsText())
            assertTrue(""""points":8""" in response.bodyAsText())

            assertEquals(1, posted.size)
            val payload = posted[0]
            assertTrue(""""students_by_user_id":[12]""" in payload)
            assertTrue(""""points":8""" in payload)
            assertTrue("Rendered feedback" in payload)
            assertTrue("grading_data" in payload)

            val get = client.get("/internal/frontend/courses/1/grading/100/assessments/12") { tokenHeader(ASSISTANT_TOKEN) }
            assertTrue(""""status":"SENT"""" in get.bodyAsText())

            val duplicate =
                client.post("/internal/frontend/courses/1/grading/100/assessments/12/send") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(feedbackBody(revision))
                }
            assertEquals(HttpStatusCode.Conflict, duplicate.status)
            assertTrue("assessment_already_sent" in duplicate.bodyAsText())
            assertEquals(1, posted.size)

            assertEquals(HttpStatusCode.Conflict, putAssessment().status)

            // A published grade stays published: rubric drift after the send must not relabel the
            // refusal as a rubric conflict.
            val structuralEdit =
                client.put("/internal/frontend/courses/1/rubrics/100") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.IfMatch, requireNotNull(createdRubric.headers[HttpHeaders.ETag]))
                    contentType(ContentType.Application.Json)
                    setBody(rubricJson.replace("\"points\": -2", "\"points\": -3"))
                }
            assertEquals(HttpStatusCode.NoContent, structuralEdit.status)
            val duplicateAfterDrift =
                client.post("/internal/frontend/courses/1/grading/100/assessments/12/send") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(feedbackBody(revision))
                }
            assertEquals(HttpStatusCode.Conflict, duplicateAfterDrift.status)
            assertTrue("assessment_already_sent" in duplicateAfterDrift.bodyAsText())
            assertEquals(1, posted.size)
        }

    @Test
    fun `staff notes stay inside Hanami and never reach A+`() =
        withGrading { posted ->
            putRubric()
            val visibleAnnotation =
                singleLineAnnotation("Visible00001", 1, "Student-visible annotation")
                    .dropLast(1) + ""","categoryId":"Category0001"}"""
            val privateAnnotation =
                singleLineAnnotation("Private00001", 2, "Private annotation")
                    .dropLast(1) +
                    ""","categoryId":"Category0001","staffOnly":true}"""
            val saved =
                client.put("/internal/frontend/courses/1/grading/100/assessments/12") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        withCurrentRubricRevision(
                            assessmentJson.replace(
                                "\"generalFeedback\": \"Nice work\"",
                                """"fileAnnotations":{"10/m/hello.py@100:501":[$visibleAnnotation,$privateAnnotation]},""" +
                                    """"generalFeedback":"Nice work","staffNotes":"Internal grader note"""",
                            ),
                        ),
                    )
                }
            assertEquals(HttpStatusCode.NoContent, saved.status)
            val revision = assessmentRevision()

            val response =
                client.post("/internal/frontend/courses/1/grading/100/assessments/12/send") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(feedbackBody(revision))
                }

            assertEquals(HttpStatusCode.OK, response.status)
            val payload = posted.single()
            assertFalse("assistant_feedback" in payload, payload)
            assertFalse("Internal grader note" in payload, payload)
            assertFalse("Private annotation" in payload, payload)
            assertTrue("Student-visible annotation" in payload, payload)
            val gradingData =
                Json
                    .parseToJsonElement(
                        Json
                            .parseToJsonElement(payload)
                            .jsonObject
                            .getValue("grading_data")
                            .jsonPrimitive.content,
                    ).jsonObject
            val published = gradingData.getValue("hanami").jsonObject
            assertEquals("1", published.getValue("schemaVersion").jsonPrimitive.content)
            listOf(
                "submissionId",
                "memberIds",
                "rubricRevision",
                "rubricStructureHash",
                "rubricSnapshot",
                "staffNotes",
                "authorUserId",
            ).forEach { field ->
                assertFalse(field in published, "$field leaked in $gradingData")
            }
            assertTrue("Nice work" in published.getValue("generalFeedback").jsonPrimitive.content)
            val stored =
                client
                    .get("/internal/frontend/courses/1/grading/100/assessments/12") {
                        tokenHeader(TEACHER_TOKEN)
                    }.bodyAsText()
            assertTrue("Internal grader note" in stored, stored)
        }

    @Test
    fun `sent assessments can only be removed through the authenticated internal reset`() =
        withGrading { _ ->
            putRubric()
            putAssessment()
            val revision = assessmentRevision()
            assertEquals(
                HttpStatusCode.OK,
                client
                    .post("/internal/frontend/courses/1/grading/100/assessments/12/send") {
                        tokenHeader(TEACHER_TOKEN)
                        contentType(ContentType.Application.Json)
                        setBody(feedbackBody(revision))
                    }.status,
            )

            assertEquals(
                HttpStatusCode.NotFound,
                client
                    .delete("/internal/frontend/courses/1/grading/100/assessments/12") {
                        tokenHeader(TEACHER_TOKEN)
                    }.status,
            )
            assertTrue(
                "\"status\":\"SENT\"" in
                    client
                        .get("/internal/frontend/courses/1/grading/100/assessments/12") {
                            tokenHeader(TEACHER_TOKEN)
                        }.bodyAsText(),
            )

            assertEquals(
                HttpStatusCode.Forbidden,
                client
                    .delete("/api/internal/manual-grading/assessments?courseId=1&exerciseId=100&studentId=12") {
                        header("X-Hanami-Manual-Grading-Secret", "wrong")
                    }.status,
            )
            val reset =
                client.delete(
                    "/api/internal/manual-grading/assessments?courseId=1&exerciseId=100&studentId=12",
                ) {
                    header("X-Hanami-Manual-Grading-Secret", "test-manual-grading-registration-secret")
                }
            assertEquals(HttpStatusCode.OK, reset.status)
            assertTrue("\"deleted\":1" in reset.bodyAsText())
            assertEquals(
                HttpStatusCode.NotFound,
                client
                    .delete("/api/internal/grading/assessments?courseId=1&exerciseId=100&studentId=12") {
                        header("X-Hanami-Manual-Grading-Secret", "test-manual-grading-registration-secret")
                    }.status,
            )
            assertEquals(
                HttpStatusCode.NotFound,
                client
                    .get("/internal/frontend/courses/1/grading/100/assessments/12") {
                        tokenHeader(TEACHER_TOKEN)
                    }.status,
            )
        }

    @Test
    fun `send resolves grade recipients from the submission`() =
        withGrading { posted ->
            putRubric()
            assertEquals(HttpStatusCode.NoContent, putAssessment().status)
            val stored =
                client
                    .get("/internal/frontend/courses/1/grading/100/assessments/12") {
                        tokenHeader(TEACHER_TOKEN)
                    }.bodyAsText()
            assertTrue("\"memberIds\":[12]" in stored)
            assertTrue("\"sending\"" !in stored)
            val revision = assessmentRevision()

            val response =
                client.post("/internal/frontend/courses/1/grading/100/assessments/12/send") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(feedbackBody(revision))
                }

            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals(1, posted.size)
            assertTrue("\"students_by_user_id\":[12]" in posted.single())
        }

    @Test
    fun `ready assessments are available to teachers without posting`() =
        withGrading { posted ->
            putRubric()
            putAssessment()
            val second =
                client.put("/internal/frontend/courses/1/grading/100/assessments/13") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        withCurrentRubricRevision(
                            """
                            {"assessment": {"feedbackLanguage": "en", "selections": {"Category0001": {"reviewed": true}, "Category0002": {"reviewed": true}}}, "status": "READY"}
                            """.trimIndent(),
                        ),
                    )
                }
            assertEquals(HttpStatusCode.NoContent, second.status, second.bodyAsText())
            val response = client.get("/internal/frontend/courses/1/grading/100/ready") { tokenHeader(TEACHER_TOKEN) }
            assertEquals(HttpStatusCode.OK, response.status)
            val body = response.bodyAsText()
            assertEquals(0, posted.size)
            assertTrue(""""studentId":12""" in body)
            assertTrue(""""studentId":13""" in body)
            assertEquals(
                HttpStatusCode.Forbidden,
                client.get("/internal/frontend/courses/1/grading/100/ready") { tokenHeader(ASSISTANT_TOKEN) }.status,
            )
        }

    @Test
    fun `manual assessment without a submission returns a stable conflict`() =
        withGrading(
            fixture =
                GradingRouteFixture(
                    configuration = testCourseConfiguration().copy(manualGradingExercises = listOf(100)),
                ),
        ) { posted ->
            putRubric()
            val saved =
                client.put("/internal/frontend/courses/1/grading/100/assessments/12") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        withCurrentRubricRevision(
                            assessmentJson.replace("\"submissionId\": 501,", ""),
                        ),
                    )
                }
            assertEquals(HttpStatusCode.NoContent, saved.status)
            val revision = assessmentRevision()

            val response =
                client.post("/internal/frontend/courses/1/grading/100/assessments/12/send") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(feedbackBody(revision))
                }

            assertEquals(HttpStatusCode.Conflict, response.status)
            assertTrue("manual_submission_required" in response.bodyAsText())
            assertEquals(0, posted.size)
            assertEquals(HttpStatusCode.NoContent, putAssessment(expectedRevision = revision).status)
        }

    @Test
    fun `a structural rubric edit during the send refuses it and frees the row`() =
        withGrading { posted ->
            val createdRubric = putRubric()
            putAssessment()
            val revision = assessmentRevision()
            val structuralEdit =
                client.put("/internal/frontend/courses/1/rubrics/100") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.IfMatch, requireNotNull(createdRubric.headers[HttpHeaders.ETag]))
                    contentType(ContentType.Application.Json)
                    setBody(rubricJson.replace("\"points\": -2", "\"points\": -3"))
                }
            assertEquals(HttpStatusCode.NoContent, structuralEdit.status)
            val editedRevision = requireNotNull(structuralEdit.headers[HttpHeaders.ETag]).trim('"')

            val response =
                client.post("/internal/frontend/courses/1/grading/100/assessments/12/send") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(feedbackBody(revision))
                }

            assertEquals(HttpStatusCode.Conflict, response.status)
            assertTrue("stale_rubric" in response.bodyAsText())
            assertEquals(0, posted.size)
            val reGraded =
                client.put("/internal/frontend/courses/1/grading/100/assessments/12") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        assessmentJson
                            .replace(
                                "\"submissionId\": 501,",
                                "\"rubricRevision\": $editedRevision, \"submissionId\": 501,",
                            ).replace(
                                "\"status\": \"READY\"",
                                "\"status\": \"READY\", \"expectedRevision\": \"$revision\", " +
                                    "\"acknowledgeRubricRevision\": true",
                            ),
                    )
                }
            assertEquals(HttpStatusCode.NoContent, reGraded.status, reGraded.bodyAsText())
        }

    @Test
    fun `send rejects feedback rendered from a stale assessment`() =
        withGrading { posted ->
            putRubric()
            putAssessment()
            val response =
                client.post("/internal/frontend/courses/1/grading/100/assessments/12/send") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(feedbackBody("stale"))
                }

            assertEquals(HttpStatusCode.Conflict, response.status)
            assertTrue("stale_assessment" in response.bodyAsText())
            assertEquals(0, posted.size)
        }

    @Test
    fun `known A+ rejection releases the send claim`() =
        withGrading(
            fixture = GradingRouteFixture(gradeResponseStatus = HttpStatusCode.BadRequest),
        ) { posted ->
            putRubric()
            putAssessment()
            val revision = assessmentRevision()

            val response =
                client.post("/internal/frontend/courses/1/grading/100/assessments/12/send") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(feedbackBody(revision))
                }

            assertEquals(HttpStatusCode.BadGateway, response.status)
            assertTrue("aplus_rejected" in response.bodyAsText())
            assertEquals(0, posted.size)
            assertEquals(HttpStatusCode.NoContent, putAssessment(expectedRevision = revision).status)
        }

    @Test
    fun `A+ server failure keeps the send claim locked`() =
        withGrading(
            fixture = GradingRouteFixture(gradeResponseStatus = HttpStatusCode.BadGateway),
        ) { posted ->
            putRubric()
            putAssessment()
            val revision = assessmentRevision()

            val response =
                client.post("/internal/frontend/courses/1/grading/100/assessments/12/send") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(feedbackBody(revision))
                }

            assertEquals(HttpStatusCode.BadGateway, response.status)
            assertTrue("aplus_unavailable" in response.bodyAsText())
            assertEquals(0, posted.size)
            val save = putAssessment(expectedRevision = revision)
            assertEquals(HttpStatusCode.Conflict, save.status)
            assertTrue("assessment_sending" in save.bodyAsText())
        }

    @Test
    fun `ambiguous A+ failure keeps the send claim locked`() =
        withGrading(
            fixture = GradingRouteFixture(gradeFailure = IOException("connection reset")),
        ) { posted ->
            putRubric()
            putAssessment()
            val revision = assessmentRevision()

            val response =
                client.post("/internal/frontend/courses/1/grading/100/assessments/12/send") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(feedbackBody(revision))
                }

            assertEquals(HttpStatusCode.BadGateway, response.status)
            assertTrue("aplus_unavailable" in response.bodyAsText())
            assertEquals(0, posted.size)
            val save = putAssessment(expectedRevision = revision)
            assertEquals(HttpStatusCode.Conflict, save.status)
            assertTrue("assessment_sending" in save.bodyAsText())
        }
}
