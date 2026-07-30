package fi.aalto.cs.hanami

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StudentViewTest {
    private val rubricJson =
        """
        {
          "title": "Adventure",
          "type": "points",
          "aggregation": "sum",
          "categories": [
            {"id": "Category0001", "title": {"en": "Basic requirements"}, "maxPoints": 10,
             "phrases": [{"id": "Phrase000001", "points": -2, "text": {"en": "Missing quit command"}}]}
          ]
        }
        """.trimIndent()

    private fun withApp(block: suspend ApplicationTestBuilder.() -> Unit) =
        testApplication {
            application { mainModule(testServices()) }
            block()
        }

    private fun HttpRequestBuilder.tokenHeader(token: String) {
        frontendSessionHeader(token)
    }

    private suspend fun ApplicationTestBuilder.putAssessment(
        studentId: Long,
        status: String,
        staffNotes: String = "internal staff remark",
    ) {
        val rubricRevision =
            requireNotNull(
                client
                    .put("/internal/frontend/courses/1/rubrics/100") {
                        tokenHeader(TEACHER_TOKEN)
                        header(HttpHeaders.IfNoneMatch, "*")
                        contentType(ContentType.Application.Json)
                        setBody(rubricJson)
                    }.headers[HttpHeaders.ETag],
            ).trim('"')
        client.put("/internal/frontend/courses/1/grading/100/assessments/$studentId") {
            tokenHeader(ASSISTANT_TOKEN)
            contentType(ContentType.Application.Json)
            setBody(
                """
                {"assessment": {"rubricRevision": $rubricRevision, "submissionId": 501, "selections": {"Category0001": {"items": [{"id": "Item00000001", "phraseId": "Phrase000001", "content": "Missing quit command"}], "pointsOverride": null, "comment": ""}},
                 "fileAnnotations": {"18/Hello/hello.py@100:501": [
                   {"id":"Stud00000001",
                    "region":{"startLine":4,"startColumn":1,"endLine":4,"endColumn":8},
                    "markdown":"guard this",
                    "tone":"note",
                    "staffOnly":false,
                    "categoryId":"Category0001"}
                 ]},
                 "generalFeedback": "Well done", "staffNotes": "$staffNotes", "feedbackLanguage": "en"},
                 "status": "$status"}
                """.trimIndent(),
            )
        }
    }

    private suspend fun ApplicationTestBuilder.sendAssessment(studentId: Long) {
        val row =
            client.get("/internal/frontend/courses/1/grading/100/assessments/$studentId") {
                tokenHeader(TEACHER_TOKEN)
            }
        val revision =
            Json
                .parseToJsonElement(row.bodyAsText())
                .jsonObject
                .getValue("revision")
                .jsonPrimitive.content
        client.post("/internal/frontend/courses/1/grading/100/assessments/$studentId/send") {
            tokenHeader(TEACHER_TOKEN)
            contentType(ContentType.Application.Json)
            setBody(
                """{"feedbackHtml":"<div>Rendered feedback</div>","assessmentRevision":"$revision"}""",
            )
        }
    }

    @Test
    fun `students see their enrolled courses in the course list`() =
        withApp {
            val response = client.get("/internal/frontend/courses") { tokenHeader(STUDENT_TOKEN) }
            assertEquals(HttpStatusCode.OK, response.status)
            val body = response.bodyAsText()
            assertTrue(""""id":1""" in body)
            assertTrue(""""role":"STUDENT"""" in body)
        }

    private suspend fun ApplicationTestBuilder.createDocument(
        studentId: Long,
        doc: String,
    ): String {
        val created =
            client.post("/internal/frontend/courses/1/students/$studentId/documents") {
                tokenHeader(ASSISTANT_TOKEN)
                contentType(ContentType.Application.Json)
                setBody(doc)
            }
        assertEquals(HttpStatusCode.OK, created.status)
        return Json
            .parseToJsonElement(created.bodyAsText())
            .jsonObject["id"]!!
            .jsonPrimitive.content
    }

    @Test
    fun `own documents are visible only when shared`() =
        withApp {
            createDocument(12, """{"encoding":"hanami-markdown","studentId":"12","title":"Unshared","blocks":[],"fileAnnotations":{}}""")
            createDocument(
                12,
                """{"encoding":"hanami-markdown","studentId":"12","title":"Shared","blocks":[],"fileAnnotations":{},"sharedWithStudent":true}""",
            )

            val response = client.get("/internal/frontend/courses/1/my/documents") { tokenHeader(STUDENT_TOKEN) }
            assertEquals(HttpStatusCode.OK, response.status)
            val body = response.bodyAsText()
            assertTrue(""""title":"Shared"""" in body)
            assertFalse(""""title":"Unshared"""" in body)
        }

    @Test
    fun `staff-only annotations are stripped from the student's documents`() =
        withApp {
            val doc =
                """
                {"encoding":"hanami-markdown","studentId":"12","title":"T","blocks":[],"sharedWithStudent":true,
                 "fileAnnotations":{"18/Hello/functions.py@100:1":[
                   {"id":"Visible00001","region":{"startLine":1},"markdown":"for the student","tone":"note","staffOnly":false},
                   {"id":"Private00001","region":{"startLine":2},"markdown":"internal coordination","tone":"note","staffOnly":true}
                 ]}}
                """.trimIndent()
            val documentId = createDocument(12, doc)

            val summary = client.get("/internal/frontend/courses/1/my/documents") { tokenHeader(STUDENT_TOKEN) }.bodyAsText()
            assertFalse("for the student" in summary, "the bounded list must not embed document content")
            val student =
                client
                    .get("/internal/frontend/courses/1/my/documents/$documentId") {
                        tokenHeader(STUDENT_TOKEN)
                    }.bodyAsText()
            assertTrue("for the student" in student)
            assertFalse("internal coordination" in student, "staff-only annotation leaked: $student")

            val staff =
                client
                    .get("/internal/frontend/courses/1/documents/$documentId") {
                        tokenHeader(ASSISTANT_TOKEN)
                    }.bodyAsText()
            assertTrue("internal coordination" in staff, "staff must still see staff-only annotations")
        }

    @Test
    fun `a student never sees another student's documents`() =
        withApp {
            val otherStudentId = 13L
            val documentId =
                createDocument(
                    otherStudentId,
                    """{"encoding":"hanami-markdown","studentId":"$otherStudentId","title":"Other","blocks":[],"fileAnnotations":{},"sharedWithStudent":true}""",
                )
            assertEquals(
                """{"items":[],"nextCursor":null}""",
                client.get("/internal/frontend/courses/1/my/documents") { tokenHeader(STUDENT_TOKEN) }.bodyAsText(),
            )
            assertEquals(
                HttpStatusCode.Forbidden,
                client
                    .get("/internal/frontend/courses/1/students/$otherStudentId/documents/$documentId") {
                        tokenHeader(STUDENT_TOKEN)
                    }.status,
            )
        }

    @Test
    fun `draft and ready assessments are invisible to the student`() =
        withApp {
            putAssessment(studentId = 12, status = "READY")
            val response = client.get("/internal/frontend/courses/1/my/assessments") { tokenHeader(STUDENT_TOKEN) }
            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals("""{"items":[],"nextCursor":null}""", response.bodyAsText())
            assertEquals(
                HttpStatusCode.NotFound,
                client
                    .get("/internal/frontend/courses/1/my/assessments/1:100:12") {
                        tokenHeader(STUDENT_TOKEN)
                    }.status,
            )
        }

    @Test
    fun `sent assessments are visible without staff notes`() =
        withApp {
            putAssessment(studentId = 12, status = "READY")
            sendAssessment(12)

            val response = client.get("/internal/frontend/courses/1/my/assessments") { tokenHeader(STUDENT_TOKEN) }
            val body = response.bodyAsText()
            assertTrue(""""totalPoints":8""" in body)
            assertTrue(""""rubricTitle":"Adventure"""" in body)
            assertFalse("Missing quit command" in body, "the list must not embed grading details: $body")
            assertFalse("guard this" in body, "the list must not embed source annotations: $body")
            val assessmentRef =
                Json
                    .parseToJsonElement(body)
                    .jsonObject
                    .getValue("items")
                    .jsonArray
                    .single()
                    .jsonObject
                    .getValue("assessmentRef")
                    .jsonPrimitive.content

            val detail =
                client.get("/internal/frontend/courses/1/my/assessments/$assessmentRef") {
                    tokenHeader(STUDENT_TOKEN)
                }
            assertEquals(HttpStatusCode.OK, detail.status)
            val detailBody = detail.bodyAsText()
            assertTrue(""""unroundedTotal":8.0""" in detailBody)
            assertTrue("Missing quit command" in detailBody)
            assertTrue("Well done" in detailBody)
            assertTrue("guard this" in detailBody, "annotations reach the student view: $detailBody")
            assertTrue(""""id":"Stud00000001"""" in detailBody)
            assertFalse("authorUserId" in detailBody, "annotation authors must never reach students: $detailBody")
            assertFalse("internal staff remark" in detailBody, "staff notes must never reach students: $detailBody")
        }

    @Test
    fun `final override remains visible when a scale category is unrated`() =
        withApp {
            val rubric =
                client.put("/internal/frontend/courses/1/rubrics/100") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.IfNoneMatch, "*")
                    contentType(ContentType.Application.Json)
                    setBody(
                        """
                        {
                          "title": "Scale",
                          "type": "scale",
                          "aggregation": "average",
                          "outputMaxPoints": 10,
                          "categories": [
                            {
                              "id": "Category0001",
                              "title": {"en": "Quality"},
                              "maxPoints": 0,
                              "gradeScale": {"max": 10, "step": 1},
                              "phrases": []
                            }
                          ]
                        }
                        """.trimIndent(),
                    )
                }
            assertEquals(HttpStatusCode.NoContent, rubric.status)
            val saved =
                client.put("/internal/frontend/courses/1/grading/100/assessments/12") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        """
                        {
                          "assessment": {
                            "rubricRevision": ${requireNotNull(rubric.headers[HttpHeaders.ETag]).trim('"')},
                            "feedbackLanguage": "en",
                            "selections": {},
                            "finalGrade": 7
                          },
                          "status": "READY"
                        }
                        """.trimIndent(),
                    )
                }
            assertEquals(HttpStatusCode.NoContent, saved.status)
            sendAssessment(12)

            val response =
                client.get("/internal/frontend/courses/1/my/assessments") {
                    tokenHeader(STUDENT_TOKEN)
                }
            assertEquals(HttpStatusCode.OK, response.status)
            val summary =
                Json
                    .parseToJsonElement(response.bodyAsText())
                    .jsonObject
                    .getValue("items")
                    .jsonArray
                    .single()
                    .jsonObject
            assertEquals(
                7,
                summary
                    .getValue("totalPoints")
                    .jsonPrimitive.content
                    .toInt(),
            )
            val detail =
                client
                    .get(
                        "/internal/frontend/courses/1/my/assessments/" +
                            summary.getValue("assessmentRef").jsonPrimitive.content,
                    ) {
                        tokenHeader(STUDENT_TOKEN)
                    }.bodyAsText()
            assertTrue(""""id":"Category0001","title":{"en":"Quality"},"points":null""" in detail, detail)
        }

    @Test
    fun `sent assessments remain visible after rubric deletion`() =
        withApp {
            putAssessment(studentId = 12, status = "READY")
            sendAssessment(12)
            val rubric =
                client.get("/internal/frontend/courses/1/rubrics/100") {
                    tokenHeader(TEACHER_TOKEN)
                }
            val deleted =
                client.delete("/internal/frontend/courses/1/rubrics/100") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.IfMatch, requireNotNull(rubric.headers[HttpHeaders.ETag]))
                }
            assertEquals(HttpStatusCode.NoContent, deleted.status)

            val response = client.get("/internal/frontend/courses/1/my/assessments") { tokenHeader(STUDENT_TOKEN) }
            assertEquals(HttpStatusCode.OK, response.status)
            assertTrue(""""rubricTitle":"Adventure"""" in response.bodyAsText())
        }

    @Test
    fun `group members see the group assessment`() =
        withApp {
            val rubricRevision =
                requireNotNull(
                    client
                        .put("/internal/frontend/courses/1/rubrics/100") {
                            tokenHeader(TEACHER_TOKEN)
                            header(HttpHeaders.IfNoneMatch, "*")
                            contentType(ContentType.Application.Json)
                            setBody(rubricJson)
                        }.headers[HttpHeaders.ETag],
                ).trim('"')
            client.put("/internal/frontend/courses/1/grading/100/assessments/13") {
                tokenHeader(ASSISTANT_TOKEN)
                contentType(ContentType.Application.Json)
                setBody(
                    """
                    {"assessment": {"rubricRevision":$rubricRevision,"submissionId":503,"feedbackLanguage":"en","selections":{"Category0001":{"reviewed":true}},"generalFeedback":"<p>Group</p>","staffNotes":""},
                     "status": "READY"}
                    """.trimIndent(),
                )
            }
            sendAssessment(13)

            val response = client.get("/internal/frontend/courses/1/my/assessments") { tokenHeader(STUDENT_TOKEN) }
            val assessmentRef =
                Json
                    .parseToJsonElement(response.bodyAsText())
                    .jsonObject
                    .getValue("items")
                    .jsonArray
                    .single()
                    .jsonObject
                    .getValue("assessmentRef")
                    .jsonPrimitive.content
            val detail =
                client
                    .get("/internal/frontend/courses/1/my/assessments/$assessmentRef") {
                        tokenHeader(STUDENT_TOKEN)
                    }.bodyAsText()
            assertTrue("Group" in detail, "student 12 is a member of the group assessment")
        }

    @Test
    fun `assessment references distinguish multiple rows for one exercise`() =
        withApp {
            putAssessment(studentId = 12, status = "READY")
            sendAssessment(12)
            val rubricRevision =
                requireNotNull(
                    client
                        .get("/internal/frontend/courses/1/rubrics/100") {
                            tokenHeader(TEACHER_TOKEN)
                        }.headers[HttpHeaders.ETag],
                ).trim('"')
            client.put("/internal/frontend/courses/1/grading/100/assessments/13") {
                tokenHeader(ASSISTANT_TOKEN)
                contentType(ContentType.Application.Json)
                setBody(
                    """
                    {"assessment": {"rubricRevision":$rubricRevision,"submissionId":503,"feedbackLanguage":"en","selections":{"Category0001":{"reviewed":true}},"generalFeedback":"Group","staffNotes":""},
                     "status": "READY"}
                    """.trimIndent(),
                )
            }
            sendAssessment(13)

            val items =
                Json
                    .parseToJsonElement(
                        client
                            .get("/internal/frontend/courses/1/my/assessments") {
                                tokenHeader(STUDENT_TOKEN)
                            }.bodyAsText(),
                    ).jsonObject
                    .getValue("items")
                    .jsonArray
                    .map { it.jsonObject }
            assertEquals(2, items.size)
            val refs = items.map { it.getValue("assessmentRef").jsonPrimitive.content }
            assertEquals(2, refs.toSet().size)
            val details =
                refs.map { ref ->
                    client
                        .get("/internal/frontend/courses/1/my/assessments/$ref") {
                            tokenHeader(STUDENT_TOKEN)
                        }.bodyAsText()
                }
            assertTrue(details.any { "Well done" in it })
            assertTrue(details.any { "Group" in it })
        }

    @Test
    fun `own submission content is allowed, foreign submission is rejected`() =
        withApp {
            val own = client.get("/internal/frontend/courses/1/my/submissions/500") { tokenHeader(STUDENT_TOKEN) }
            assertEquals(HttpStatusCode.OK, own.status)
            assertTrue("\"id\":500" in own.bodyAsText())

            val foreign = client.get("/internal/frontend/courses/1/my/submissions/502") { tokenHeader(STUDENT_TOKEN) }
            assertEquals(HttpStatusCode.Forbidden, foreign.status)
        }

    @Test
    fun `own archive submissions expand into enriched per-file entries`() =
        withApp {
            val response = client.get("/internal/frontend/courses/1/my/submissions/504") { tokenHeader(STUDENT_TOKEN) }
            assertEquals(HttpStatusCode.OK, response.status)

            val files =
                Json
                    .parseToJsonElement(response.bodyAsText())
                    .jsonObject
                    .getValue("files")
                    .jsonArray
                    .map { it.jsonObject }
            assertEquals(
                listOf("src/main.py", "README.md"),
                files.map { it.getValue("filename").jsonPrimitive.content },
                "archive entries drop the shared root folder and replace the archive itself",
            )
            for (file in files) {
                assertEquals(0, file.getValue("unchangedLines").jsonArray.size)
                assertFalse(file.getValue("matchesTemplate").jsonPrimitive.boolean)
            }
        }

    @Test
    fun `staff endpoints remain closed to students`() =
        withApp {
            for (path in listOf(
                "/internal/frontend/courses/1/students",
                "/internal/frontend/courses/1/grading/100/queue",
                "/internal/frontend/courses/1/documents",
            )) {
                assertEquals(
                    HttpStatusCode.Forbidden,
                    client.get(path) { tokenHeader(STUDENT_TOKEN) }.status,
                    "expected 403 for $path",
                )
            }
        }
}
