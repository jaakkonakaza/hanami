package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.hanami.auth.InvalidTokenException
import fi.aalto.cs.hanami.grading.GradePublication
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import io.ktor.utils.io.toByteArray
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AplusGradePublisherTest {
    @Test
    fun `stock A plus feedback round trips the publication marker without grading data`() =
        runBlocking {
            var storedFeedback: String? = null
            val engine =
                MockEngine { request ->
                    when (request.url.encodedPath) {
                        "/api/v2/exercises/100/submissions" -> {
                            val body = (request.body as OutgoingContent.ReadChannelContent).readFrom().toByteArray().decodeToString()
                            val payload = Json.parseToJsonElement(body).jsonObject
                            assertTrue("grading_data" !in payload)
                            storedFeedback = payload.getValue("feedback").jsonPrimitive.content
                            jsonResponse("", HttpStatusCode.Created)
                        }

                        "/api/v2/exercises/100/submissions/12" -> {
                            jsonResponse(
                                """{"count":1,"results":[{"id":900,"grade":8}]}""",
                            )
                        }

                        "/api/v2/submissions/900" -> {
                            val body = Json.parseToJsonElement(submission(900, null, gradingData = "null")).jsonObject
                            jsonResponse(JsonObject(body + ("feedback" to JsonPrimitive(requireNotNull(storedFeedback)))).toString())
                        }

                        else -> {
                            error("Unexpected A+ request: ${request.url}")
                        }
                    }
                }
            val gateway = AplusGateway(AplusClient("https://aplus.test/api/v2/", engine))
            try {
                gateway.publish("token", publication())
                assertTrue(requireNotNull(storedFeedback).startsWith(publication().feedbackHtml))
                assertEquals(900, requireNotNull(gateway.confirmation("token", publication())).submissionId)
            } finally {
                gateway.close()
            }
        }

    @Test
    fun `confirmation finds no match when feedback and grading data are hidden`() =
        runBlocking {
            val engine =
                MockEngine { request ->
                    when (request.url.encodedPath) {
                        "/api/v2/exercises/100/submissions/12" -> {
                            jsonResponse(
                                """{"count":1,"results":[{"id":900,"grade":8}]}""",
                            )
                        }

                        "/api/v2/submissions/900" -> {
                            val body = Json.parseToJsonElement(submission(900, null, gradingData = "null")).jsonObject
                            jsonResponse(JsonObject(body + ("feedback" to JsonNull)).toString())
                        }

                        else -> {
                            error("Unexpected A+ request: ${request.url}")
                        }
                    }
                }
            val gateway = AplusGateway(AplusClient("https://aplus.test/api/v2/", engine))
            try {
                assertNull(gateway.confirmation("token", publication()))
            } finally {
                gateway.close()
            }
        }

    @Test
    fun `empty confirmation scan finds no match`() =
        runBlocking {
            val gateway = gateway(emptyList())
            try {
                assertNull(gateway.confirmation("token", publication()))
            } finally {
                gateway.close()
            }
        }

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
    fun `confirmation raises instead of reporting a non-match when a candidate body is unreadable`() =
        runBlocking {
            listOf(950L, 951L, 952L).forEach { id ->
                val gateway = gateway(listOf(id))

                assertFailsWith<AplusConfirmationAmbiguityException> {
                    gateway.confirmation("token", publication())
                }
            }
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
                        assertTrue(request.url.parameters.isEmpty())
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

                    "/api/v2/submissions/950" -> {
                        jsonResponse(submission(950, "publication-1", exercise = """{"id": 100}"""))
                    }

                    "/api/v2/submissions/951" -> {
                        jsonResponse(submission(951, "publication-1", exercise = null))
                    }

                    "/api/v2/submissions/952" -> {
                        jsonResponse(submission(952, "publication-1", status = null))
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
        status: String? = "ready",
        exercise: String? = """{"id": 100, "max_points": 10}""",
    ): String {
        val fields =
            listOfNotNull(
                """"id": $id""",
                """"feedback": """"",
                """"html_url": "https://aplus.test/submissions/$id"""",
                status?.let { """"status": "$it"""" },
                """"grade": $grade""",
                """"late_penalty_applied": null""",
                exercise?.let { """"exercise": $it""" },
                """"files": []""",
                """"submitters": [{"id": 12, "username": "u12", "is_external": false}]""",
                """"grader": ${if (id == 900L) "{\"id\":10,\"username\":\"u10\",\"is_external\":false}" else "null"}""",
                """"grading_data": $gradingData""",
            )
        return fields.joinToString(prefix = "{", postfix = "}", separator = ",")
    }

    private fun MockRequestHandleScope.jsonResponse(
        body: String,
        status: HttpStatusCode = HttpStatusCode.OK,
    ) = respond(
        content = body,
        status = status,
        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
    )
}
