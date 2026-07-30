package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.courses.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ConfiguredGradersTest {
    private fun withApp(block: suspend ApplicationTestBuilder.() -> Unit) =
        testApplication {
            application { mainModule(testServices()) }
            block()
        }

    private fun HttpRequestBuilder.tokenHeader(token: String) {
        frontendSessionHeader(token)
    }

    @Test
    fun `configured graders appear in the staff list with stored profiles`() =
        withApp {
            replaceGraders(
                listOf(
                    CourseGrader(11, languages = emptyList()),
                    CourseGrader(10, languages = emptyList()),
                ),
            )

            val response = client.get("/internal/frontend/courses/1/staff") { tokenHeader(TEACHER_TOKEN) }
            assertEquals(HttpStatusCode.OK, response.status)
            val body = response.bodyAsText()
            assertTrue(""""username":"assistant"""" in body, "assistant profile is stored, got: $body")
            assertTrue(""""userId":10""" in body, "teacher grader is listed: $body")
            assertTrue(""""languages":[]""" in body, "languages start empty")
        }

    @Test
    fun `students are never listed as staff`() =
        withApp {
            val studentRequest = client.get("/internal/frontend/courses/1/my/documents") { tokenHeader(STUDENT_TOKEN) }
            assertEquals(HttpStatusCode.OK, studentRequest.status)

            val body = client.get("/internal/frontend/courses/1/staff") { tokenHeader(TEACHER_TOKEN) }.bodyAsText()
            assertTrue(""""userId":12""" !in body, "student must not appear in the staff list")
            assertEquals("[]", body, "unconfigured courses have no graders")
        }

    @Test
    fun `staff list is staff-readable and settings edits are teacher-only`() =
        withApp {
            assertEquals(
                HttpStatusCode.OK,
                client.get("/internal/frontend/courses/1/staff") { tokenHeader(ASSISTANT_TOKEN) }.status,
                "assistants read the configured graders",
            )
            assertEquals(
                HttpStatusCode.Forbidden,
                client.get("/internal/frontend/courses/1/staff") { tokenHeader(STUDENT_TOKEN) }.status,
            )
            assertEquals(
                HttpStatusCode.Forbidden,
                client.get("/internal/frontend/courses/1/settings") { tokenHeader(ASSISTANT_TOKEN) }.status,
            )
        }

    @Test
    fun `teacher configures grader languages via settings`() =
        withApp {
            replaceGraders(listOf(CourseGrader(11, languages = listOf("fi", "en"))))

            val body = client.get("/internal/frontend/courses/1/staff") { tokenHeader(TEACHER_TOKEN) }.bodyAsText()
            assertTrue(""""userId":11""" in body)
            assertTrue(""""languages":["fi","en"]""" in body, "languages persist, got: $body")
            assertTrue(""""username":"assistant"""" in body)
        }

    @Test
    fun `teacher configures grader tag claims via settings`() =
        withApp {
            replaceGraders(
                listOf(CourseGrader(11, languages = emptyList(), feedbackTags = listOf("andy", "group-a"))),
            )

            val body = client.get("/internal/frontend/courses/1/staff") { tokenHeader(TEACHER_TOKEN) }.bodyAsText()
            assertTrue(
                """"feedbackTags":["andy","group-a"]""" in body,
                "feedback tags persist, got: $body",
            )
        }

    @Test
    fun `grader payloads are validated`() =
        withApp {
            val current = client.get("/internal/frontend/courses/1/settings") { tokenHeader(TEACHER_TOKEN) }.bodyAsText()
            val invalidLanguage =
                client.patch("/internal/frontend/courses/1/settings") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        current.replace(
                            """"graders":[]""",
                            """"graders":[{"userId":11,"languages":["xx"],"feedbackTags":[],"gradingTags":[]}]""",
                        ),
                    )
                }
            assertEquals(HttpStatusCode.BadRequest, invalidLanguage.status)

            val invalidTag =
                client.patch("/internal/frontend/courses/1/settings") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        current.replace(
                            """"graders":[]""",
                            """"graders":[{"userId":11,"languages":[],"feedbackTags":["unknown-tag"],"gradingTags":[]}]""",
                        ),
                    )
                }
            assertEquals(HttpStatusCode.BadRequest, invalidTag.status)
        }
}
