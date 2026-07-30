package fi.aalto.cs.hanami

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

class HttpAuthorizationRoutesTest : RouteTestSupport() {
    @Test
    fun `requests without a token get 401`() =
        testApplication {
            val requestedPaths = AplusRequestLog()
            val aplus = fakeAplus(requestedPaths = requestedPaths)
            application { mainModule(testServices(aplus = aplus)) }

            assertEquals(HttpStatusCode.Unauthorized, client.get("/internal/frontend/courses").status)
            assertEquals(HttpStatusCode.Unauthorized, client.get("/internal/frontend/session").status)
            assertEquals(HttpStatusCode.Unauthorized, client.get("/internal/frontend/courses/1/students").status)
            assertTrue(requestedPaths.isEmpty(), "missing credentials must be rejected before any A+ request")
        }

    @Test
    fun `unknown sessions get 401 without reaching A plus`() =
        testApplication {
            val requestedPaths = AplusRequestLog()
            val aplus = fakeAplus(requestedPaths = requestedPaths)
            application { mainModule(testServices(aplus = aplus)) }

            val response = client.get("/internal/frontend/courses/1/students") { tokenHeader("bogus") }
            assertEquals(HttpStatusCode.Unauthorized, response.status)
            assertTrue(requestedPaths.isEmpty(), "unknown sessions must not reach A+ or course feature sources")
        }

    @Test
    fun `authentication happens before configured course lookup`() =
        testApplication {
            val requestedPaths = AplusRequestLog()
            val aplus = fakeAplus(requestedPaths = requestedPaths)
            application { mainModule(testServices(aplus = aplus)) }

            val response = client.get("/internal/frontend/courses/999/students") { tokenHeader("bogus") }

            assertEquals(HttpStatusCode.Unauthorized, response.status)
            assertTrue(requestedPaths.isEmpty())
        }

    @Test
    fun `frontend authentication resolves identity once per request`() =
        testApplication {
            val requestedPaths = AplusRequestLog()
            application { mainModule(testServices(aplus = fakeAplus(requestedPaths = requestedPaths))) }

            val response =
                client.get("/internal/frontend/courses/1/students") {
                    tokenHeader(TEACHER_TOKEN)
                }

            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals(1, requestedPaths.count { it.endsWith("/users/me") })
        }

    @Test
    fun `numeric route parameters must be positive longs`() =
        withApp {
            for (path in listOf(
                "/internal/frontend/courses/0/students",
                "/internal/frontend/courses/-1/students",
                "/internal/frontend/courses/not-a-number/students",
                "/internal/frontend/courses/9223372036854775808/students",
                "/internal/frontend/courses/1/students/0",
                "/api/internal/manual-grading/capabilities?courseId=0",
                "/api/internal/manual-grading/capabilities?courseId=1&exerciseId=-1",
            )) {
                val response = client.get(path) { tokenHeader(TEACHER_TOKEN) }
                assertEquals(HttpStatusCode.BadRequest, response.status, path)
            }
            val invalidSubmission =
                client.delete("/api/internal/manual-grading/capabilities/0?courseId=1&exerciseId=2")
            assertEquals(HttpStatusCode.BadRequest, invalidSubmission.status)
        }

    @Test
    fun `request ids are validated echoed and generated`() =
        withApp {
            val supplied =
                client.get("/internal/frontend/courses") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.XRequestId, "test-request-42")
                }
            assertEquals(listOf("test-request-42"), supplied.headers.getAll(HttpHeaders.XRequestId))

            val generated = client.get("/internal/frontend/courses") { tokenHeader(TEACHER_TOKEN) }
            assertEquals(1, generated.headers.getAll(HttpHeaders.XRequestId)?.size)
            assertTrue(!generated.headers[HttpHeaders.XRequestId].isNullOrBlank())

            val invalid =
                client.get("/internal/frontend/courses") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.XRequestId, "contains spaces")
                }
            assertTrue(invalid.headers[HttpHeaders.XRequestId] != "contains spaces")
            assertEquals(1, invalid.headers.getAll(HttpHeaders.XRequestId)?.size)

            val unauthorized = client.get("/internal/frontend/session")
            assertEquals(HttpStatusCode.Unauthorized, unauthorized.status)
            assertEquals(1, unauthorized.headers.getAll(HttpHeaders.XRequestId)?.size)
        }

    @Test
    fun `undeserializable request bodies get 400`() =
        withApp {
            val response =
                client.patch("/internal/frontend/preferences") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody("""{"theme":""")
                }
            assertEquals(HttpStatusCode.BadRequest, response.status)
            assertTrue("bad_request" in response.bodyAsText(), response.bodyAsText())
        }

    @Test
    fun `students get 403 on staff endpoints`() =
        withApp {
            for (path in listOf(
                "/internal/frontend/courses/1/students",
                "/internal/frontend/courses/1/en/snapshot",
                "/internal/frontend/courses/1/en/students/12/best",
                "/internal/frontend/courses/1/documents",
            )) {
                val response = client.get(path) { tokenHeader(STUDENT_TOKEN) }
                assertEquals(HttpStatusCode.Forbidden, response.status, "expected 403 for $path")
            }
        }

    @Test
    fun `rejected students do not reach course feature sources`() =
        testApplication {
            val requestedPaths = AplusRequestLog()
            val aplus = fakeAplus(requestedPaths = requestedPaths)
            application { mainModule(testServices(aplus = aplus)) }

            val response =
                client.get("/internal/frontend/courses/1/students") {
                    tokenHeader(STUDENT_TOKEN)
                }

            assertEquals(HttpStatusCode.Forbidden, response.status)
            assertEquals(
                listOf("/api/v2/users/me"),
                requestedPaths,
                "authorization may resolve identity but must reject before course data is loaded",
            )
        }

    @Test
    fun `student course response contains no tag configuration`() =
        withApp {
            val response = client.get("/internal/frontend/courses") { tokenHeader(STUDENT_TOKEN) }
            assertEquals(HttpStatusCode.OK, response.status)
            val course =
                Json
                    .parseToJsonElement(response.bodyAsText())
                    .jsonObject
                    .getValue("courses")
                    .jsonArray
                    .single()
                    .jsonObject
            assertTrue("tags" !in course)
            assertTrue("visibleTagSlugs" !in course)
            assertEquals(
                listOf("python"),
                course.getValue("highlightLanguages").jsonArray.map { it.jsonPrimitive.content },
            )
        }

    @Test
    fun `course ids outside the caller identity are not disclosed`() =
        withApp {
            val response = client.get("/internal/frontend/courses/999/students") { tokenHeader(TEACHER_TOKEN) }
            assertEquals(HttpStatusCode.Forbidden, response.status)
        }
}
