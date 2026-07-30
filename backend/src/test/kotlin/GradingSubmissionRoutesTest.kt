package fi.aalto.cs.hanami

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GradingSubmissionRoutesTest : GradingRouteTestSupport() {
    @Test
    fun `submission content is exercise scoped and cached by upstream file`() {
        val requestedPaths = AplusRequestLog()
        withGrading(GradingRouteFixture(requestedPaths = requestedPaths)) { _ ->
            putRubric()
            assertEquals(
                HttpStatusCode.OK,
                client.get("/internal/frontend/courses/1/grading/100/queue") { tokenHeader(ASSISTANT_TOKEN) }.status,
            )
            val path = "/internal/frontend/courses/1/grading/100/submissions/501/content"
            val response = client.get(path) { tokenHeader(ASSISTANT_TOKEN) }

            assertEquals(HttpStatusCode.OK, response.status)
            val body = response.bodyAsText()
            assertTrue(""""id":501""" in body)
            assertTrue(""""exerciseId":100""" in body)
            assertTrue(""""tags":["needs-review","suspicious"]""" in body)
            assertTrue("autograder output for 501" in body)
            assertTrue(""""submitterIds":[12]""" in body)
            assertTrue(""""filename":"hello.py""" in body)
            assertTrue(""""contentBase64":"cHJpbnQoJ2hlbGxvJyk=""" in body)
            assertTrue(""""downloadUrl":"http://aplus.test/files/501/hello.py""" in body)

            assertEquals(HttpStatusCode.OK, client.get(path) { tokenHeader(ASSISTANT_TOKEN) }.status)
            assertEquals(1, requestedPaths.count { it.endsWith("/submissions/501") })
            assertEquals(1, requestedPaths.count { it.endsWith("/files/501/hello.py") })
            assertEquals(1, requestedPaths.count { it.endsWith("/courses/1/submissiondata") })

            requestedPaths.clear()
            val wrongExercise =
                client.get(
                    "/internal/frontend/courses/1/grading/200/submissions/501/content",
                ) { tokenHeader(ASSISTANT_TOKEN) }
            assertEquals(HttpStatusCode.NotFound, wrongExercise.status)
            assertTrue(requestedPaths.none { it.endsWith("/submissions/501") })
        }
    }

    @Test
    fun `assistant can download an exercise scoped submission archive`() {
        withGrading { _ ->
            val response =
                client.get("/internal/frontend/courses/1/grading/100/submissions/501/archive") {
                    tokenHeader(ASSISTANT_TOKEN)
                }

            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals(ContentType.Application.Zip, response.contentType())
            assertTrue(response.headers[HttpHeaders.ContentDisposition].orEmpty().contains("submission-501.zip"))
            val entries = mutableListOf<Pair<String, String>>()
            ZipInputStream(ByteArrayInputStream(response.readRawBytes())).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    entries += entry.name to zip.readBytes().decodeToString()
                }
            }
            assertEquals(listOf("hello.py" to "print('hello')"), entries)

            val wrongExercise =
                client.get("/internal/frontend/courses/1/grading/200/submissions/501/archive") {
                    tokenHeader(ASSISTANT_TOKEN)
                }
            assertEquals(HttpStatusCode.NotFound, wrongExercise.status)
        }
    }

    @Test
    fun `grading queue reuses the remote submission snapshot`() {
        val requestedPaths = AplusRequestLog()
        withGrading(GradingRouteFixture(requestedPaths = requestedPaths)) { _ ->
            putRubric()
            requestedPaths.clear()
            val queuePath = "/internal/frontend/courses/1/grading/100/queue"
            assertEquals(
                HttpStatusCode.OK,
                client.get(queuePath) { tokenHeader(ASSISTANT_TOKEN) }.status,
            )
            val exerciseRequestsAfterFirstQueue =
                requestedPaths.count { it.endsWith("/exercises/100") }
            assertEquals(
                HttpStatusCode.OK,
                client.get(queuePath) { tokenHeader(ASSISTANT_TOKEN) }.status,
            )

            assertEquals(2, exerciseRequestsAfterFirstQueue)
            assertEquals(
                exerciseRequestsAfterFirstQueue,
                requestedPaths.count { it.endsWith("/exercises/100") },
            )
            assertEquals(0, requestedPaths.count { it.endsWith("/exercises/100/submissions") })
            assertEquals(1, requestedPaths.count { it.endsWith("/courses/1/submissiondata") })
            for (submissionId in listOf(500, 501, 502, 505)) {
                assertEquals(0, requestedPaths.count { it.endsWith("/submissions/$submissionId") })
            }
        }
    }
}
