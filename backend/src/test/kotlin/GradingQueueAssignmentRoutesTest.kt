package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.courses.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GradingQueueAssignmentRoutesTest : GradingRouteTestSupport() {
    @Test
    fun `grading queues and assignments expose bounded pages plus point lookups`() =
        withGrading { _ ->
            putRubric()
            replaceGraders(listOf(CourseGrader(11, languages = listOf("en", "fi", "sv"))))
            assertEquals(
                HttpStatusCode.NoContent,
                client
                    .put("/internal/frontend/courses/1/grading/100/assignments") {
                        tokenHeader(TEACHER_TOKEN)
                        contentType(ContentType.Application.Json)
                        setBody(
                            """[{"studentId":12,"assigneeUserId":11},{"studentId":13,"assigneeUserId":11}]""",
                        )
                    }.status,
            )

            val firstAssignments =
                client.get("/internal/frontend/courses/1/grading/100/assignments?limit=1") {
                    tokenHeader(ASSISTANT_TOKEN)
                }
            val firstAssignmentBody = Json.parseToJsonElement(firstAssignments.bodyAsText()).jsonObject
            assertTrue(""""studentId":12""" in firstAssignments.bodyAsText())
            val assignmentCursor = requireNotNull(firstAssignmentBody["nextCursor"]).jsonPrimitive.content
            val secondAssignments =
                client.get(
                    "/internal/frontend/courses/1/grading/100/assignments?limit=1&cursor=$assignmentCursor",
                ) {
                    tokenHeader(ASSISTANT_TOKEN)
                }
            assertTrue(""""studentId":13""" in secondAssignments.bodyAsText())
            assertTrue(""""nextCursor":null""" in secondAssignments.bodyAsText())
            assertEquals(
                HttpStatusCode.BadRequest,
                client
                    .get(
                        "/internal/frontend/courses/1/grading/100/assignments?limit=2&cursor=$assignmentCursor",
                    ) {
                        tokenHeader(ASSISTANT_TOKEN)
                    }.status,
                "a cursor cannot be reused with another page size",
            )
            assertEquals(
                HttpStatusCode.OK,
                client
                    .get("/internal/frontend/courses/1/grading/100/assignments/13") {
                        tokenHeader(ASSISTANT_TOKEN)
                    }.status,
            )

            val firstQueue =
                client.get("/internal/frontend/courses/1/grading/100/queue?limit=1") {
                    tokenHeader(ASSISTANT_TOKEN)
                }
            val queueCursor =
                requireNotNull(
                    Json.parseToJsonElement(firstQueue.bodyAsText()).jsonObject["nextCursor"],
                ).jsonPrimitive.content
            val secondQueue =
                client.get("/internal/frontend/courses/1/grading/100/queue?limit=1&cursor=$queueCursor") {
                    tokenHeader(ASSISTANT_TOKEN)
                }
            assertTrue(""""studentId":12""" in secondQueue.bodyAsText())
            assertEquals(
                HttpStatusCode.OK,
                client
                    .get("/internal/frontend/courses/1/grading/100/queue/13") {
                        tokenHeader(ASSISTANT_TOKEN)
                    }.status,
            )
        }

    @Test
    fun `assignment overview rejects unknown assignee scopes`() =
        withGrading {
            val response =
                client.get("/internal/frontend/courses/1/grading/assignments?assignee=someone") {
                    tokenHeader(TEACHER_TOKEN)
                }
            assertEquals(HttpStatusCode.BadRequest, response.status)
        }

    @Test
    fun `queue status spelling matches the assignment overview`() =
        withGrading {
            assertEquals(
                HttpStatusCode.OK,
                client
                    .get("/internal/frontend/courses/1/grading/100/queue?status=NOT_STARTED") {
                        tokenHeader(ASSISTANT_TOKEN)
                    }.status,
            )
            assertEquals(
                HttpStatusCode.BadRequest,
                client
                    .get("/internal/frontend/courses/1/grading/100/queue?status=not-started") {
                        tokenHeader(ASSISTANT_TOKEN)
                    }.status,
            )
        }

    @Test
    fun `queue queries globally before paging and anchors beyond the first page`() =
        withGrading(GradingRouteFixture(gradingQueueStudentCount = 75)) { _ ->
            putRubric()

            val searched =
                client.get("/internal/frontend/courses/1/grading/100/queue") {
                    tokenHeader(ASSISTANT_TOKEN)
                    url {
                        parameters.append("search", "Student 075")
                        parameters.append("limit", "10")
                    }
                }
            assertEquals(HttpStatusCode.OK, searched.status)
            val searchedBody = Json.parseToJsonElement(searched.bodyAsText()).jsonObject
            assertEquals(
                75,
                searchedBody
                    .getValue("summary")
                    .jsonObject
                    .getValue("total")
                    .jsonPrimitive.content
                    .toInt(),
            )
            assertEquals(
                1,
                searchedBody
                    .getValue("filteredTotal")
                    .jsonPrimitive.content
                    .toInt(),
            )
            assertEquals(
                1075,
                searchedBody
                    .getValue("entries")
                    .jsonArray
                    .single()
                    .jsonObject
                    .getValue("studentId")
                    .jsonPrimitive
                    .content
                    .toInt(),
            )

            val anchored =
                client.get(
                    "/internal/frontend/courses/1/grading/100/queue?limit=10&sort=student-id&anchorStudentId=1075",
                ) {
                    tokenHeader(ASSISTANT_TOKEN)
                }
            assertEquals(HttpStatusCode.OK, anchored.status)
            val anchoredBody = Json.parseToJsonElement(anchored.bodyAsText()).jsonObject
            val anchoredIds =
                anchoredBody
                    .getValue("entries")
                    .jsonArray
                    .map {
                        it.jsonObject
                            .getValue("studentId")
                            .jsonPrimitive.content
                            .toInt()
                    }
            assertEquals((1071..1075).toList(), anchoredIds)
            val previousCursor = anchoredBody.getValue("previousCursor").jsonPrimitive.content
            val previous =
                client.get(
                    "/internal/frontend/courses/1/grading/100/queue?limit=10&sort=student-id&anchorStudentId=1075&cursor=$previousCursor",
                ) {
                    tokenHeader(ASSISTANT_TOKEN)
                }
            assertEquals(HttpStatusCode.OK, previous.status)
            assertTrue(""""studentId":1061""" in previous.bodyAsText(), previous.bodyAsText())
            assertTrue(""""studentId":1070""" in previous.bodyAsText(), previous.bodyAsText())

            assertEquals(
                HttpStatusCode.BadRequest,
                client
                    .get(
                        "/internal/frontend/courses/1/grading/100/queue?limit=10&sort=student-id&anchorStudentId=1075&search=changed&cursor=$previousCursor",
                    ) {
                        tokenHeader(ASSISTANT_TOKEN)
                    }.status,
                "every query dimension is bound into the opaque cursor",
            )
            val missing =
                client.get(
                    "/internal/frontend/courses/1/grading/100/queue?limit=10&sort=student-id&anchorStudentId=999999",
                ) {
                    tokenHeader(ASSISTANT_TOKEN)
                }
            assertEquals(HttpStatusCode.NotFound, missing.status)
            assertTrue("queue_anchor_not_found" in missing.bodyAsText())
        }

    @Test
    fun `workspace scope is authorized before aggregation and retains an explicit anchor`() =
        withGrading { _ ->
            putRubric()
            replaceGraders(
                listOf(
                    CourseGrader(11, languages = listOf("en")),
                    CourseGrader(15, languages = listOf("fi")),
                ),
            )
            assertEquals(HttpStatusCode.NoContent, putAssessment(ASSISTANT_TOKEN).status)
            assertEquals(
                HttpStatusCode.NoContent,
                client
                    .put("/internal/frontend/courses/1/grading/100/assignments") {
                        tokenHeader(TEACHER_TOKEN)
                        contentType(ContentType.Application.Json)
                        setBody("""[{"studentId":13,"assigneeUserId":15}]""")
                    }.status,
            )

            val assistant =
                client.get("/internal/frontend/courses/1/grading/100/queue?scope=workspace") {
                    tokenHeader(ASSISTANT_TOKEN)
                }
            val assistantBody = Json.parseToJsonElement(assistant.bodyAsText()).jsonObject
            assertEquals(HttpStatusCode.OK, assistant.status)
            assertEquals(
                listOf(12),
                assistantBody
                    .getValue("entries")
                    .jsonArray
                    .map {
                        it.jsonObject
                            .getValue("studentId")
                            .jsonPrimitive.content
                            .toInt()
                    },
            )
            assertEquals(
                1,
                assistantBody
                    .getValue("summary")
                    .jsonObject
                    .getValue("total")
                    .jsonPrimitive.content
                    .toInt(),
                "summary is computed after assistant authorization",
            )

            val anchored =
                client.get(
                    "/internal/frontend/courses/1/grading/100/queue?scope=workspace&sort=student-id&anchorStudentId=13",
                ) {
                    tokenHeader(ASSISTANT_TOKEN)
                }
            assertEquals(HttpStatusCode.OK, anchored.status)
            val anchoredIds =
                Json
                    .parseToJsonElement(anchored.bodyAsText())
                    .jsonObject
                    .getValue("entries")
                    .jsonArray
                    .map {
                        it.jsonObject
                            .getValue("studentId")
                            .jsonPrimitive.content
                            .toInt()
                    }
            assertEquals(listOf(12, 13), anchoredIds, "an explicit deep-link anchor remains directly addressable")

            val secondAssistant =
                client.get("/internal/frontend/courses/1/grading/100/queue?scope=workspace") {
                    tokenHeader(ASSISTANT2_TOKEN)
                }
            assertTrue(""""studentId":13""" in secondAssistant.bodyAsText())
            assertTrue(""""studentId":12""" !in secondAssistant.bodyAsText())
        }

    @Test
    fun `queue groups submissions by submitters and keeps the latest`() =
        withGrading { _ ->
            putRubric()
            putAssessment()
            val response = client.get("/internal/frontend/courses/1/grading/100/queue") { tokenHeader(ASSISTANT_TOKEN) }
            assertEquals(HttpStatusCode.OK, response.status)
            val body = response.bodyAsText()

            assertTrue(""""submissionId":501""" in body, "latest submission of student 12 wins: $body")
            assertTrue(""""submissionId":500""" !in body)
            assertTrue(""""submissionId":505""" !in body, "staff-created grade records are not student uploads")
            assertTrue(""""autoGrade":6""" in body, "automatic exercises expose the autograder points: $body")
            assertTrue(
                """"submissionTags":["needs-review","suspicious"]""" in body,
                "queue carries tags from the latest submission: $body",
            )
            assertTrue(""""submissionTags":["retry"]""" !in body, "older submission tags stay out: $body")
            assertTrue(""""members":[{"id":13,"fullName":"Frida Finnish"},{"id":14,"fullName":"Sven Swedish"}]""" in body)
            assertTrue(""""languageTags":["fi","sv"]""" in body)
            assertTrue(""""claimedTagSlugs":[]""" in body)
            assertTrue(""""assessmentStatus":"READY"""" in body)
            assertTrue(""""assessmentPoints":8""" in body, "6-2+4 points: $body")
            assertTrue(""""exerciseMaxPoints":10""" in body)
            assertTrue(""""tagSlugs":""" !in body, "raw participant tags stay out of the queue response: $body")
            assertTrue(""""memberIds":""" !in body, "member ids are represented once through members: $body")
        }

    @Test
    fun `queue entry serialization is pinned field for field`() =
        withGrading { _ ->
            putRubric()
            putAssessment()
            val body =
                client
                    .get("/internal/frontend/courses/1/grading/100/queue") { tokenHeader(ASSISTANT_TOKEN) }
                    .bodyAsText()

            val assessedEntry =
                """{"studentId":12,"submissionId":501,"submissionTime":"2026-06-02T10:00:00Z","autoGrade":6,""" +
                    """"submissionTags":["needs-review","suspicious"],"languageTags":["en"],"claimedTagSlugs":[],""" +
                    """"assessmentStatus":"READY","assessmentPoints":8,"graderUserId":11,""" +
                    """"members":[{"id":12,"fullName":"Stacy Student"}],"assigneeUserId":null,""" +
                    """"gradingMode":"AUTOMATIC"}"""
            assertTrue(assessedEntry in body, body)
            assertTrue(""""summary":{"total":2,"unassigned":1,"draft":0,"ready":1,"sent":0}""" in body, body)
            assertTrue(""""graderUserIds":[11]""" in body, body)
        }

    @Test
    fun `queue scores saved assessments with their rubric snapshot`() =
        withGrading { _ ->
            val created = putRubric()
            assertEquals(HttpStatusCode.NoContent, created.status)
            assertEquals(HttpStatusCode.NoContent, putAssessment().status)
            val changed =
                client.put("/internal/frontend/courses/1/rubrics/100") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.IfMatch, requireNotNull(created.headers[HttpHeaders.ETag]))
                    contentType(ContentType.Application.Json)
                    setBody(rubricJson.replace("\"points\": -2", "\"points\": -4"))
                }
            assertEquals(HttpStatusCode.NoContent, changed.status)

            val body =
                client
                    .get("/internal/frontend/courses/1/grading/100/queue") {
                        tokenHeader(ASSISTANT_TOKEN)
                    }.bodyAsText()
            assertTrue(""""assessmentPoints":8""" in body, body)
            assertTrue(""""assessmentPoints":6""" !in body, body)
        }

    @Test
    fun `manual queue entries hide the autograder grade`() =
        testApplication {
            val aplus = fakeAplus()
            application {
                mainModule(
                    testServices(
                        aplus = aplus,
                        configuration = testCourseConfiguration().copy(manualGradingExercises = listOf(100)),
                    ),
                )
            }
            putRubric()
            val body =
                client
                    .get("/internal/frontend/courses/1/grading/100/queue") { tokenHeader(ASSISTANT_TOKEN) }
                    .bodyAsText()
            assertTrue(""""gradingMode":"MANUAL"""" in body, body)
            assertTrue(""""autoGrade":null""" in body, "manual entries never carry autograder points: $body")
            assertTrue(""""autoGrade":6""" !in body, body)
        }

    @Test
    fun `queue surfaces explicit assignments`() =
        withGrading { _ ->
            putRubric()
            replaceGraders(listOf(CourseGrader(11, languages = listOf("sv"))))
            val put =
                client.put("/internal/frontend/courses/1/grading/100/assignments") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody("""[{"studentId": 13, "assigneeUserId": 11}]""")
                }
            assertEquals(HttpStatusCode.NoContent, put.status)

            val body =
                client
                    .get("/internal/frontend/courses/1/grading/100/queue") { tokenHeader(ASSISTANT_TOKEN) }
                    .bodyAsText()
            assertTrue(""""studentId":13""" in body)
            assertTrue(""""assigneeUserId":11""" in body, "assignment reaches the queue: $body")
        }

    @Test
    fun `assignment writes are teacher-only and reads staff-only`() =
        withGrading { _ ->
            assertEquals(
                HttpStatusCode.Forbidden,
                client
                    .put("/internal/frontend/courses/1/grading/100/assignments") {
                        tokenHeader(ASSISTANT_TOKEN)
                        contentType(ContentType.Application.Json)
                        setBody("""[{"studentId": 13, "assigneeUserId": 11}]""")
                    }.status,
            )
            assertEquals(
                HttpStatusCode.Forbidden,
                client
                    .post("/internal/frontend/courses/1/grading/100/assignments/auto") {
                        tokenHeader(ASSISTANT_TOKEN)
                        contentType(ContentType.Application.Json)
                        setBody("""{}""")
                    }.status,
            )
            assertEquals(
                HttpStatusCode.Forbidden,
                client.get("/internal/frontend/courses/1/grading/100/assignments") { tokenHeader(STUDENT_TOKEN) }.status,
            )
            assertEquals(
                HttpStatusCode.OK,
                client.get("/internal/frontend/courses/1/grading/100/assignments") { tokenHeader(ASSISTANT_TOKEN) }.status,
            )
        }

    @Test
    fun `assignment writes require unique students and configured graders`() =
        withGrading { _ ->
            replaceGraders(listOf(CourseGrader(11, languages = listOf("en"))))

            val duplicateStudents =
                client.put("/internal/frontend/courses/1/grading/100/assignments") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        """[{"studentId":13,"assigneeUserId":11},{"studentId":13,"assigneeUserId":null}]""",
                    )
                }
            assertEquals(HttpStatusCode.BadRequest, duplicateStudents.status)

            val unknownGrader =
                client.put("/internal/frontend/courses/1/grading/100/assignments") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody("""[{"studentId":13,"assigneeUserId":999}]""")
                }
            assertEquals(HttpStatusCode.BadRequest, unknownGrader.status)

            val stored =
                client.get("/internal/frontend/courses/1/grading/100/assignments") {
                    tokenHeader(TEACHER_TOKEN)
                }
            assertEquals("""{"items":[],"nextCursor":null}""", stored.bodyAsText())
        }

    @Test
    fun `auto-assign routes tag-claimed students ahead of language matching`() =
        withGrading { _ ->
            putRubric()
            replaceGraders(
                listOf(
                    CourseGrader(11, languages = listOf("en", "fi", "sv")),
                    CourseGrader(15, languages = listOf("fi"), gradingTags = listOf("extra-tag")),
                ),
            )

            val response =
                client.post("/internal/frontend/courses/1/grading/100/assignments/auto") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody("""{}""")
                }
            assertEquals(HttpStatusCode.OK, response.status)
            val body = response.bodyAsText()
            assertEquals("""{"assignmentCount":2}""", body)
            val assignments =
                client
                    .get("/internal/frontend/courses/1/grading/100/assignments") {
                        tokenHeader(TEACHER_TOKEN)
                    }.bodyAsText()
            assertTrue(
                """"studentId":13,"assigneeUserId":15""" in assignments,
                "the group carrying extra-tag goes to its claimant, not the language match: $assignments",
            )
            assertTrue(
                """"studentId":12,"assigneeUserId":11""" in assignments,
                "unclaimed en student language-matches: $assignments",
            )
        }

    @Test
    fun `auto-assign matches languages and persists`() =
        withGrading { _ ->
            putRubric()
            replaceGraders(listOf(CourseGrader(11, languages = listOf("fi"))))

            val response =
                client.post("/internal/frontend/courses/1/grading/100/assignments/auto") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody("""{}""")
                }
            assertEquals(HttpStatusCode.OK, response.status)
            val body = response.bodyAsText()
            assertEquals("""{"assignmentCount":1}""", body)

            val stored =
                client
                    .get("/internal/frontend/courses/1/grading/100/assignments") { tokenHeader(ASSISTANT_TOKEN) }
                    .bodyAsText()
            assertTrue(""""studentId":13""" in stored, "assignments persisted: $stored")

            val overview =
                client.get("/internal/frontend/courses/1/grading/assignments?assignee=me") {
                    tokenHeader(ASSISTANT_TOKEN)
                }
            assertEquals(HttpStatusCode.OK, overview.status)
            val overviewBody = overview.bodyAsText()
            assertTrue(""""exerciseId":100""" in overviewBody)
            assertTrue(""""fullName":"Frida Finnish"""" in overviewBody, "overview joins names: $overviewBody")

            assertEquals(
                HttpStatusCode.Forbidden,
                client
                    .get("/internal/frontend/courses/1/grading/assignments?assignee=all") {
                        tokenHeader(ASSISTANT_TOKEN)
                    }.status,
                "the all view is teacher-only",
            )
            val teacherOverview =
                client.get("/internal/frontend/courses/1/grading/assignments?assignee=all") {
                    tokenHeader(TEACHER_TOKEN)
                }
            assertEquals(HttpStatusCode.OK, teacherOverview.status)
            val teacherOverviewBody = teacherOverview.bodyAsText()
            assertTrue(
                """"studentId":13""" in teacherOverviewBody,
                "the all view lists every assignee's rows: $teacherOverviewBody",
            )
            val searchedByStudentId =
                client.get("/internal/frontend/courses/1/grading/assignments?assignee=all&search=13") {
                    tokenHeader(TEACHER_TOKEN)
                }
            assertEquals(HttpStatusCode.OK, searchedByStudentId.status)
            assertTrue(
                """"studentId":13""" in searchedByStudentId.bodyAsText(),
                "numeric student IDs are independent global search values",
            )

            val gradingOverview =
                client.get("/internal/frontend/courses/1/grading/overview") {
                    tokenHeader(TEACHER_TOKEN)
                }
            assertEquals(HttpStatusCode.OK, gradingOverview.status)
            val gradingOverviewBody = gradingOverview.bodyAsText()
            assertTrue(
                """"exerciseId":100,"assigned":1,"notStarted":1,"draft":0,"ready":0,"sent":0,"graders":1""" in
                    gradingOverviewBody,
                "overview returns compact per-exercise counts: $gradingOverviewBody",
            )
            assertTrue(
                """"userId":11,"exerciseId":100,"count":1,"notStarted":1,"draft":0,"ready":0,"sent":0""" in
                    gradingOverviewBody,
                "overview returns complete flat per-grader exercise workloads: $gradingOverviewBody",
            )
            assertEquals(
                HttpStatusCode.Forbidden,
                client
                    .get("/internal/frontend/courses/1/grading/overview") {
                        tokenHeader(ASSISTANT_TOKEN)
                    }.status,
            )
        }

    @Test
    fun `queue falls back to the student list for noSubmission exercises`() =
        withGrading { _ ->
            client.put("/internal/frontend/courses/1/rubrics/200") {
                tokenHeader(TEACHER_TOKEN)
                header(HttpHeaders.IfNoneMatch, "*")
                contentType(ContentType.Application.Json)
                setBody(
                    rubricJson.replace("\"maxPoints\": 6", "\"maxPoints\": 46"),
                )
            }
            val response = client.get("/internal/frontend/courses/1/grading/200/queue") { tokenHeader(ASSISTANT_TOKEN) }
            val body = response.bodyAsText()
            assertTrue(""""studentId":12""" in body)
            assertTrue(""""submissionId":null""" in body)
        }

    @Test
    fun `read-only queue remains available without a current rubric`() =
        withGrading { _ ->
            val response = client.get("/internal/frontend/courses/1/grading/100/queue") { tokenHeader(ASSISTANT_TOKEN) }
            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals(
                HttpStatusCode.OK,
                client
                    .get("/internal/frontend/courses/1/grading/100/queue/12") {
                        tokenHeader(ASSISTANT_TOKEN)
                    }.status,
            )
        }

    @Test
    fun `queue exposes a sent assessment after its current rubric is deleted`() =
        withGrading { _ ->
            val rubricResponse = putRubric()
            assertEquals(HttpStatusCode.NoContent, rubricResponse.status)
            assertEquals(HttpStatusCode.NoContent, putAssessment().status)
            val sent =
                client.post("/internal/frontend/courses/1/grading/100/assessments/12/send") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(feedbackBody(assessmentRevision()))
                }
            assertEquals(HttpStatusCode.OK, sent.status)
            val deleted =
                client.delete("/internal/frontend/courses/1/rubrics/100") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.IfMatch, requireNotNull(rubricResponse.headers[HttpHeaders.ETag]))
                }
            assertEquals(HttpStatusCode.NoContent, deleted.status)

            val response =
                client.get("/internal/frontend/courses/1/grading/100/queue/12") {
                    tokenHeader(ASSISTANT_TOKEN)
                }
            assertEquals(HttpStatusCode.OK, response.status)
            assertTrue(""""assessmentStatus":"SENT"""" in response.bodyAsText(), response.bodyAsText())
        }
}
