package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.courses.MAX_STUDENT_SEARCH_PAGE_SIZE
import fi.aalto.cs.hanami.courses.MAX_STUDENT_SEARCH_QUERY_CHARS
import fi.aalto.cs.hanami.courses.MAX_STUDENT_SEARCH_TAGS
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CourseQueryRoutesTest : RouteTestSupport() {
    @Test
    fun `assistant can list students`() =
        withApp {
            val response = client.get("/internal/frontend/courses/1/students") { tokenHeader(ASSISTANT_TOKEN) }
            assertEquals(HttpStatusCode.OK, response.status)
            val body = response.bodyAsText()
            assertTrue("Stacy Student" in body)
            assertTrue(""""total":3""" in body)
            assertTrue(""""tagSlugs":["en"]""" in body, "language tags flow through, got: $body")
        }

    @Test
    fun `student list carries the A+ participant page url`() =
        withApp {
            val body = client.get("/internal/frontend/courses/1/students") { tokenHeader(ASSISTANT_TOKEN) }.bodyAsText()
            assertTrue(""""participantPageUrl":"http://aplus.test/def/current/teachers/participants/12"""" in body, body)
        }

    @Test
    fun `assistant can read usertag metadata`() =
        withApp {
            val response = client.get("/internal/frontend/courses/1/usertags") { tokenHeader(ASSISTANT_TOKEN) }
            assertEquals(HttpStatusCode.OK, response.status)
            val body = response.bodyAsText()
            assertTrue(""""slug":"en"""" in body, body)
            assertTrue(""""name":"English"""" in body, body)
            assertTrue(""""description":"Grading in English"""" in body, body)
            assertTrue(""""color":"#1e88e5"""" in body, body)
            assertTrue(""""fontWhite":true""" in body, body)

            val student = client.get("/internal/frontend/courses/1/usertags") { tokenHeader(STUDENT_TOKEN) }
            assertEquals(HttpStatusCode.Forbidden, student.status)
        }

    @Test
    fun `assistant can read a student's points summary`() =
        withApp {
            val response = client.get("/internal/frontend/courses/1/students/12/points") { tokenHeader(ASSISTANT_TOKEN) }
            assertEquals(HttpStatusCode.OK, response.status)
            val body = response.bodyAsText()
            assertTrue(""""points":4""" in body, body)
            assertTrue(""""maxPoints":10""" in body, body)
            assertTrue(""""difficulty":"A"""" in body, body)
            assertTrue(""""points":3,"maxPoints":5""" in body, body)
            assertTrue(""""difficulty":""""" !in body, "the blank difficulty bucket is dropped: $body")

            val student = client.get("/internal/frontend/courses/1/students/12/points") { tokenHeader(STUDENT_TOKEN) }
            assertEquals(HttpStatusCode.Forbidden, student.status)
        }

    @Test
    fun `student list narrows to one tag`() =
        withApp {
            val response = client.get("/internal/frontend/courses/1/students?tag=extra-tag") { tokenHeader(ASSISTANT_TOKEN) }
            assertEquals(HttpStatusCode.OK, response.status)
            val body = response.bodyAsText()
            assertTrue("Sven Swedish" in body, "the tagged student stays: $body")
            assertTrue("Stacy Student" !in body, "untagged students are filtered out")
            assertTrue(""""total":1""" in body, "the total reflects the narrowed pool: $body")

            val searched =
                client
                    .get("/internal/frontend/courses/1/students?tag=extra-tag&q=stacy") {
                        tokenHeader(ASSISTANT_TOKEN)
                    }.bodyAsText()
            assertTrue("Stacy" !in searched, "search stays inside the tag pool")
        }

    @Test
    fun `student list intersects repeated tags before applying the limit and total`() =
        withApp {
            val response =
                client.get(
                    "/internal/frontend/courses/1/students?tag=sv&tag=extra-tag&limit=1",
                ) {
                    tokenHeader(ASSISTANT_TOKEN)
                }
            assertEquals(HttpStatusCode.OK, response.status)
            val body = response.bodyAsText()
            assertTrue("Sven Swedish" in body, body)
            assertTrue("Stacy Student" !in body, body)
            assertTrue(""""total":1""" in body, body)

            val empty =
                client.get(
                    "/internal/frontend/courses/1/students?tag=en&tag=extra-tag",
                ) {
                    tokenHeader(ASSISTANT_TOKEN)
                }
            assertEquals(HttpStatusCode.OK, empty.status)
            assertTrue(""""students":[]""" in empty.bodyAsText(), empty.bodyAsText())
            assertTrue(""""total":0""" in empty.bodyAsText(), empty.bodyAsText())
        }

    @Test
    fun `student list enforces its documented result limit`() =
        withApp {
            val limited =
                client.get("/internal/frontend/courses/1/students?limit=2") {
                    tokenHeader(ASSISTANT_TOKEN)
                }
            assertEquals(HttpStatusCode.OK, limited.status)
            assertEquals(
                2,
                Json
                    .parseToJsonElement(limited.bodyAsText())
                    .jsonObject
                    .getValue("students")
                    .jsonArray.size,
            )

            for (limit in listOf("0", (MAX_STUDENT_SEARCH_PAGE_SIZE + 1).toString(), "invalid")) {
                val response =
                    client.get("/internal/frontend/courses/1/students?limit=$limit") {
                        tokenHeader(ASSISTANT_TOKEN)
                    }
                assertEquals(HttpStatusCode.BadRequest, response.status, "limit=$limit")
            }
        }

    @Test
    fun `student list uses a stable ascending id cursor`() =
        withApp {
            val first =
                client.get("/internal/frontend/courses/1/students?limit=1") {
                    tokenHeader(ASSISTANT_TOKEN)
                }
            assertEquals(HttpStatusCode.OK, first.status)
            val firstBody = Json.parseToJsonElement(first.bodyAsText()).jsonObject
            val firstId =
                firstBody
                    .getValue("students")
                    .jsonArray
                    .single()
                    .jsonObject
                    .getValue("id")
                    .toString()
                    .toLong()
            val cursor = firstBody.getValue("nextCursor").toString().trim('"')
            assertEquals(firstId.toString(), cursor)

            val second =
                client.get("/internal/frontend/courses/1/students?limit=1&cursor=$cursor") {
                    tokenHeader(ASSISTANT_TOKEN)
                }
            assertEquals(HttpStatusCode.OK, second.status)
            val secondBody = Json.parseToJsonElement(second.bodyAsText()).jsonObject
            val secondId =
                secondBody
                    .getValue("students")
                    .jsonArray
                    .single()
                    .jsonObject
                    .getValue("id")
                    .toString()
                    .toLong()
            assertTrue(secondId > firstId)
            assertEquals(firstBody.getValue("total"), secondBody.getValue("total"))
        }

    @Test
    fun `student list rejects malformed or unsafe cursors`() =
        withApp {
            listOf("0", "-1", "invalid", "9007199254740992").forEach { cursor ->
                val response =
                    client.get("/internal/frontend/courses/1/students?cursor=$cursor") {
                        tokenHeader(ASSISTANT_TOKEN)
                    }
                assertEquals(HttpStatusCode.BadRequest, response.status, "cursor=$cursor")
            }
        }

    @Test
    fun `student list rejects malformed or unbounded tag filters`() =
        withApp {
            val invalidQueries =
                listOf(
                    "tag=",
                    "tag=not_valid",
                    "tag=en&tag=en",
                    List(MAX_STUDENT_SEARCH_TAGS + 1) { "tag=en" }.joinToString("&"),
                )

            invalidQueries.forEach { query ->
                val response =
                    client.get("/internal/frontend/courses/1/students?$query") {
                        tokenHeader(ASSISTANT_TOKEN)
                    }
                assertEquals(HttpStatusCode.BadRequest, response.status, query)
            }
        }

    @Test
    fun `student list accepts only tags visible to the caller`() =
        testApplication {
            application {
                mainModule(
                    testServices(
                        configuration =
                            testCourseConfiguration().copy(
                                visibleTagSlugs = listOf("en"),
                            ),
                    ),
                )
            }

            val hidden =
                client.get("/internal/frontend/courses/1/students?tag=extra-tag") {
                    tokenHeader(ASSISTANT_TOKEN)
                }
            val unknown =
                client.get("/internal/frontend/courses/1/students?tag=unknown-tag") {
                    tokenHeader(TEACHER_TOKEN)
                }
            val teacher =
                client.get("/internal/frontend/courses/1/students?tag=extra-tag") {
                    tokenHeader(TEACHER_TOKEN)
                }

            assertEquals(HttpStatusCode.BadRequest, hidden.status)
            assertTrue("extra-tag" !in hidden.bodyAsText())
            assertEquals(HttpStatusCode.BadRequest, unknown.status)
            assertTrue("unknown-tag" !in unknown.bodyAsText())
            assertEquals(HttpStatusCode.OK, teacher.status, teacher.bodyAsText())
            assertTrue("Sven Swedish" in teacher.bodyAsText())
        }

    @Test
    fun `student list enforces the text query boundary`() =
        withApp {
            val maximum =
                client.get(
                    "/internal/frontend/courses/1/students?q=${"x".repeat(MAX_STUDENT_SEARCH_QUERY_CHARS)}",
                ) {
                    tokenHeader(ASSISTANT_TOKEN)
                }
            val oversized =
                client.get(
                    "/internal/frontend/courses/1/students?q=${"x".repeat(MAX_STUDENT_SEARCH_QUERY_CHARS + 1)}",
                ) {
                    tokenHeader(ASSISTANT_TOKEN)
                }

            assertEquals(HttpStatusCode.OK, maximum.status)
            assertEquals(HttpStatusCode.BadRequest, oversized.status)
        }

    @Test
    fun `snapshot builds from A+ and filters non-submittable exercises`() =
        withApp {
            val response = client.get("/internal/frontend/courses/1/en/snapshot") { tokenHeader(TEACHER_TOKEN) }
            assertEquals(HttpStatusCode.OK, response.status)
            val body = response.bodyAsText()
            assertTrue(""""id":100""" in body)
            assertTrue("Quiz" !in body, "exercise with has_submittable_files=[] must be filtered out")
        }

    @Test
    fun `unsupported lang falls back to a configured language`() =
        withApp {
            val response = client.get("/internal/frontend/courses/1/xx/snapshot") { tokenHeader(TEACHER_TOKEN) }
            assertEquals(HttpStatusCode.OK, response.status)
            assertTrue(""""lang":"en"""" in response.bodyAsText())
        }

    @Test
    fun `cache populated by a teacher is not served to a student`() =
        withApp {
            val teacher = client.get("/internal/frontend/courses/1/en/snapshot") { tokenHeader(TEACHER_TOKEN) }
            assertEquals(HttpStatusCode.OK, teacher.status)

            val student = client.get("/internal/frontend/courses/1/en/snapshot") { tokenHeader(STUDENT_TOKEN) }
            assertEquals(HttpStatusCode.Forbidden, student.status)
        }

    @Test
    fun `session reports identity and preferences`() =
        withApp {
            val response = client.get("/internal/frontend/session") { tokenHeader(TEACHER_TOKEN) }
            assertEquals(HttpStatusCode.OK, response.status)
            val body = response.bodyAsText()
            assertTrue(""""userId":10""" in body)
            assertTrue(""""email":"teacher@example.invalid"""" in body)
            assertTrue(""""preferences""" in body)
        }

    @Test
    fun `course list reports the caller's role per course`() =
        withApp {
            val teacher = client.get("/internal/frontend/courses") { tokenHeader(TEACHER_TOKEN) }
            assertTrue(""""id":1""" in teacher.bodyAsText())
            assertTrue(""""slug":"test-course"""" in teacher.bodyAsText())
            assertTrue(""""role":"TEACHER"""" in teacher.bodyAsText())

            val student = client.get("/internal/frontend/courses") { tokenHeader(STUDENT_TOKEN) }
            assertEquals(HttpStatusCode.OK, student.status)
            assertTrue(""""role":"STUDENT"""" in student.bodyAsText())
        }
}
