package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.hanami.auth.InvalidTokenException
import fi.aalto.cs.hanami.grading.GradePublication
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AplusGradePublisherTest {
    @Test
    fun `confirmation ignores an old student submission with matching points`() =
        runBlocking {
            val gateway = gateway(listOf(501L))

            assertNull(gateway.confirmation("token", publication()))
        }

    @Test
    fun `confirmation identifies the teacher submission by publication id`() =
        runBlocking {
            val gateway = gateway(listOf(900L, 501L))

            val confirmation = requireNotNull(gateway.confirmation("token", publication()))

            assertEquals(900, confirmation.submissionId)
            assertEquals("ready", confirmation.status)
            assertEquals(8, confirmation.points)
        }

    @Test
    fun `confirmation inspects only the newest bounded first page`() =
        runBlocking {
            val requests = mutableListOf<String>()
            val ids = listOf(900L) + (1_000L..1_098L)
            val gateway =
                gateway(
                    ids = ids,
                    count = 101,
                    next = "https://aplus.test/api/v2/exercises/100/submissions/12?page=2",
                    requests = requests,
                )

            assertEquals(900, requireNotNull(gateway.confirmation("token", publication())).submissionId)
            assertEquals(2, requests.size)
            assertTrue(requests.none { "page=2" in it })
        }

    @Test
    fun `confirmation skips a sibling with malformed grading data and still confirms the match`() =
        runBlocking {
            val gateway = gateway(listOf(700L, 900L))

            assertEquals(900, requireNotNull(gateway.confirmation("token", publication())).submissionId)
        }

    @Test
    fun `confirmation treats JSON null grading data as a non-match`() =
        runBlocking {
            val gateway = gateway(listOf(600L, 900L))

            assertEquals(900, requireNotNull(gateway.confirmation("token", publication())).submissionId)
        }

    @Test
    fun `confirmation skips a concurrently regraded submission instead of failing`() =
        runBlocking {
            val gateway = gateway(listOf(800L, 900L))

            assertEquals(900, requireNotNull(gateway.confirmation("token", publication())).submissionId)
        }

    @Test
    fun `confirmation preserves invalid credentials as an authentication failure`() =
        runBlocking {
            val gateway =
                AplusGateway(
                    AplusClient(
                        "https://aplus.test/api/v2/",
                        MockEngine { jsonResponse("{}", HttpStatusCode.Unauthorized) },
                    ),
                )

            assertFailsWith<InvalidTokenException> {
                gateway.confirmation("expired-token", publication())
            }
        }

    private fun gateway(
        ids: List<Long>,
        count: Int = ids.size,
        next: String? = null,
        requests: MutableList<String>? = null,
    ): AplusGateway {
        val engine =
            MockEngine { request ->
                requests?.add(request.url.toString())
                when (request.url.encodedPath) {
                    "/api/v2/exercises/100/submissions/12" -> {
                        assertEquals("-id", request.url.parameters["ordering"])
                        assertEquals("1", request.url.parameters["page"])
                        assertEquals("100", request.url.parameters["page_size"])
                        jsonResponse(
                            """
                            {
                              "count": $count,
                              "next": ${next?.let { "\"$it\"" } ?: "null"},
                              "previous": null,
                              "results": [${ids.joinToString(",") { "{\"id\":$it,\"grade\":8}" }}]
                            }
                            """.trimIndent(),
                        )
                    }

                    "/api/v2/submissions/501" -> {
                        jsonResponse(submission(501, "student-upload"))
                    }

                    "/api/v2/submissions/900" -> {
                        jsonResponse(submission(900, "publication-1"))
                    }

                    "/api/v2/submissions/700" -> {
                        jsonResponse(submission(700, null))
                    }

                    "/api/v2/submissions/600" -> {
                        jsonResponse(submission(600, null, gradingData = "null"))
                    }

                    "/api/v2/submissions/800" -> {
                        jsonResponse(submission(800, "publication-1", grade = 5))
                    }

                    else -> {
                        error("Unexpected A+ request: ${request.url}")
                    }
                }
            }
        return AplusGateway(AplusClient("https://aplus.test/api/v2/", engine))
    }

    private fun publication() =
        GradePublication(
            publicationId = "publication-1",
            exerciseId = 100,
            submitterIds = listOf(12),
            points = 8,
            feedbackHtml = "<p>Feedback</p>",
            gradingData = "{}",
        )

    private fun submission(
        id: Long,
        publicationId: String?,
        grade: Int = 8,
        gradingData: String = """{"publicationId": ${publicationId?.let { "\"$it\"" } ?: "{}"}}""",
    ): String =
        """
        {
          "id": $id,
          "feedback": "",
          "html_url": "https://aplus.test/submissions/$id",
          "status": "ready",
          "grade": $grade,
          "late_penalty_applied": null,
          "exercise": {"id": 100, "max_points": 10},
          "files": [],
          "submitters": [{"id": 12}],
          "grader": ${if (id == 900L) "{\"id\":10}" else "null"},
          "grading_data": $gradingData
        }
        """.trimIndent()

    private fun MockRequestHandleScope.jsonResponse(
        body: String,
        status: HttpStatusCode = HttpStatusCode.OK,
    ) = respond(
        content = body,
        status = status,
        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
    )
}
