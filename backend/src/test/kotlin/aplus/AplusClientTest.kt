package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.aplus.client.dto.GradeSubmissionRequest
import fi.aalto.cs.aplus.client.dto.StudentField
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import io.ktor.utils.io.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class AplusClientTest {
    @Test
    fun `same-origin pagination outside the API is mapped as an upstream failure`() =
        runBlocking {
            var requests = 0
            val engine =
                MockEngine {
                    requests++
                    respond(
                        pageJson("https://aplus.test/admin", 1),
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
            AplusClient("https://aplus.test/api/v2/", engine).use { client ->
                val failure =
                    assertFailsWith<AplusException> {
                        client.read("token") { it.students(42) }
                    }
                assertTrue(failure.cause is fi.aalto.cs.aplus.client.AplusUrlException)
                assertEquals(1, requests)
                assertFailsWith<IllegalArgumentException> {
                    client.read("token") { it.students(42, maxResults = 0) }
                }
            }
        }

    @Test
    fun `parses production style https url`() {
        val parsed = AplusClient.parseBaseUrl("https://plus.cs.aalto.fi/api/v2/")
        assertEquals(URLProtocol.HTTPS, parsed.protocol)
        assertEquals("plus.cs.aalto.fi", parsed.host)
        assertEquals(0, parsed.port)
        assertEquals("api/v2/", parsed.apiPath)
        assertEquals("https://plus.cs.aalto.fi", parsed.webUrl)
    }

    @Test
    fun `parses local instance url with explicit port`() {
        val parsed = AplusClient.parseBaseUrl("http://plus:8000/api/v2/")
        assertEquals(URLProtocol.HTTP, parsed.protocol)
        assertEquals("plus", parsed.host)
        assertEquals(8000, parsed.port)
        assertEquals("api/v2/", parsed.apiPath)
        assertEquals("http://plus:8000", parsed.webUrl)
    }

    @Test
    fun `defaults api path when url has no path`() {
        val parsed = AplusClient.parseBaseUrl("https://aplus.example.org")
        assertEquals("api/v2/", parsed.apiPath)
        assertEquals("api/v2/", AplusClient.parseBaseUrl("https://aplus.example.org/").apiPath)
    }

    @Test
    fun `rejects invalid configured ports`() {
        assertFailsWith<IllegalArgumentException> {
            AplusClient.parseBaseUrl("https://aplus.test:99999/api/v2/")
        }
        assertFailsWith<IllegalArgumentException> {
            AplusClient.parseBaseUrl("https://aplus.test/api/v2/%2e%2e/admin")
        }
    }

    @Test
    fun `rejects non-positive pagination limits`() {
        assertFailsWith<IllegalArgumentException> {
            AplusClient(
                "https://aplus.test/api/v2/",
                MockEngine { error("unexpected request") },
                settings = AplusClientSettings(maxPaginationResults = 0),
            )
        }
    }

    @Test
    fun `webUrl omits default ports`() {
        assertEquals("https://x.org", AplusClient.parseBaseUrl("https://x.org:443/api/v2/").webUrl)
        assertEquals("http://x.org", AplusClient.parseBaseUrl("http://x.org:80/api/v2/").webUrl)
    }

    @Test
    fun `pagination follows next url and decodes gzip responses`() =
        runBlocking {
            val requests = mutableListOf<Url>()
            val engine =
                MockEngine { request ->
                    requests += request.url
                    assertContains(request.headers[HttpHeaders.AcceptEncoding].orEmpty(), "gzip")
                    val body =
                        if (request.url.parameters["cursor"] == null) {
                            pageJson(
                                next = "https://aplus.test/api/v2/courses/42/students?cursor=second&ordering=-id",
                                studentId = 1,
                            )
                        } else {
                            pageJson(next = null, studentId = 2)
                        }
                    val headers =
                        Headers.build {
                            append(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                            append(HttpHeaders.ContentEncoding, "gzip")
                        }
                    respond(ByteReadChannel(gzip(body)), headers = headers)
                }
            val client = AplusClient("https://aplus.test/api/v2/", engine)

            val students = client.read("token") { it.students(42) }

            assertEquals(listOf(1L, 2L), students.map { it.id })
            assertEquals(2, requests.size)
            assertEquals("second", requests[1].parameters["cursor"])
            assertEquals("-id", requests[1].parameters["ordering"])
        }

    @Test
    fun `student lookup sends one bounded field-values query`() =
        runBlocking {
            val requests = mutableListOf<Url>()
            val engine =
                MockEngine { request ->
                    requests += request.url
                    respond(
                        pagedJson(count = 1, next = null, studentId = 12),
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
            val client = AplusClient("https://aplus.test/api/v2/", engine)

            val students =
                client.read("token") { it.students(42, StudentField.ID, listOf("12", "14"), maxResults = 2) }

            assertEquals(listOf(12L), students.map { it.id })
            assertEquals(1, requests.size)
            assertEquals("id", requests.single().parameters["field"])
            assertEquals("12,14", requests.single().parameters["values"])
        }

    @Test
    fun `public A plus urls are exposed while authenticated requests use the internal origin`() =
        runBlocking {
            val engine =
                MockEngine { request ->
                    assertEquals("plus", request.url.host)
                    assertEquals(8000, request.url.port)
                    assertEquals("/api/v2/submissions/42/files/7", request.url.encodedPath)
                    respond("file")
                }
            val client =
                AplusClient(
                    baseUrl = "http://plus:8000/api/v2/",
                    engine = engine,
                    webUrl = "http://localhost:8100",
                )
            val publicUrl = "http://localhost:8100/api/v2/submissions/42/files/7"

            assertEquals(publicUrl, client.validateAplusUrl(publicUrl))
            assertEquals("file", client.downloadFile(publicUrl, "token", 16).decodeToString())
        }

    @Test
    fun `pagination maps the configured public origin to the internal origin`() =
        runBlocking {
            var requests = 0
            val engine =
                MockEngine {
                    val body =
                        if (++requests == 1) {
                            pageJson("http://localhost:8100/api/v2/courses/42/students?page=2", 1)
                        } else {
                            pageJson(null, 2)
                        }
                    respond(body, headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
                }
            val client =
                AplusClient(
                    baseUrl = "http://plus:8000/api/v2/",
                    engine = engine,
                    webUrl = "http://localhost:8100",
                )

            val students = client.read("token") { it.students(42) }

            assertEquals(listOf(1L, 2L), students.map { it.id })
            assertEquals(listOf("plus", "plus"), engine.requestHistory.map { it.url.host })
        }

    @Test
    fun `malformed response bodies are typed A plus failures`() {
        runBlocking {
            val headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            val resourceClient = AplusClient("https://aplus.test/api/v2/", MockEngine { respond("{", headers = headers) })
            assertFailsWith<AplusException> {
                resourceClient.read("token") { it.course(42) }
            }

            val pagedClient = AplusClient("https://aplus.test/api/v2/", MockEngine { respond("{", headers = headers) })
            assertFailsWith<AplusException> {
                pagedClient.read("token") { it.students(42) }
            }
        }
    }

    @Test
    fun `single resource responses enforce the decoded body limit`() =
        runBlocking {
            val body = ByteReadChannel(" ".repeat(1_000))
            val client =
                AplusClient(
                    "https://aplus.test/api/v2/",
                    MockEngine {
                        respond(body, headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
                    },
                    settings = AplusClientSettings(maxResponseBodyBytes = 64),
                )

            val error =
                assertFailsWith<AplusException> {
                    client.read("token") { it.course(42) }
                }

            assertEquals("A+ response body is too large", error.message)
            assertTrue(body.isClosedForRead)
        }

    @Test
    fun `pagination enforces its aggregate decoded body limit`() =
        runBlocking {
            val first = pageJson("?page=2", 1)
            val second = pageJson(null, 2)
            val aggregateLimit = first.toByteArray().size + second.toByteArray().size - 1L
            val engine =
                MockEngine { request ->
                    val body = if (request.url.parameters["page"] == "2") second else first
                    respond(body, headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
                }
            val client =
                AplusClient(
                    "https://aplus.test/api/v2/",
                    engine,
                    settings =
                        AplusClientSettings(
                            maxResponseBodyBytes = maxOf(first.length, second.length),
                            maxPaginationBodyBytes = aggregateLimit,
                        ),
                )

            val error =
                assertFailsWith<AplusException> {
                    client.read("token") { it.students(42) }
                }

            assertEquals("A+ pagination response is too large", error.message)
            assertEquals(2, engine.requestHistory.size)
        }

    @Test
    fun `pagination rejects next urls outside the configured api`() =
        runBlocking {
            val engine =
                MockEngine {
                    respond(
                        pageJson("https://attacker.test/api/v2/courses/42/students?page=2", 1),
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
            val client = AplusClient("https://aplus.test/api/v2/", engine)

            assertFailsWith<AplusException> {
                client.read("token") { it.students(42) }
            }
            assertEquals(1, engine.requestHistory.size)
        }

    @Test
    fun `sequential pagination rejects an early final page`() =
        runBlocking {
            val engine =
                MockEngine { request ->
                    val second = request.url.parameters["cursor"] == "second"
                    respond(
                        pagedJson(
                            count = 3,
                            next = if (second) null else "?cursor=second",
                            studentId = if (second) 2 else 1,
                        ),
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
            val client = AplusClient("https://aplus.test/api/v2/", engine)

            val error =
                assertFailsWith<AplusException> {
                    client.read("token") { it.students(42) }
                }

            assertEquals("A+ pagination returned an incomplete result set", error.message)
            assertEquals(2, engine.requestHistory.size)
        }

    @Test
    fun `page-number pagination rejects a missing middle page`() =
        runBlocking {
            val engine =
                MockEngine { request ->
                    val page = request.url.parameters["page"]?.toIntOrNull() ?: 1
                    if (page == 3) {
                        respond("not found", HttpStatusCode.NotFound)
                    } else {
                        respond(
                            pagedJson(
                                count = 5,
                                next = if (page < 5) "?page=${page + 1}" else null,
                                studentId = page.toLong(),
                            ),
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                        )
                    }
                }
            val client = AplusClient("https://aplus.test/api/v2/", engine)

            assertFailsWith<AplusNotFoundException> {
                client.read("token") { it.students(42) }
            }
        }

    @Test
    fun `authenticated absolute URLs must use the configured origin`() =
        runBlocking {
            val engine = MockEngine { error("cross-origin request must not reach the engine") }
            val client = AplusClient("https://aplus.test/api/v2/", engine)

            assertFailsWith<AplusException> {
                client.downloadFile("https://attacker.test/files/submission.zip", "secret-token", 32)
            }
            assertEquals(0, engine.requestHistory.size)
        }

    @Test
    fun `public requests cannot follow redirects outside the configured origin`() =
        runBlocking {
            val engine =
                MockEngine {
                    respond(
                        "",
                        HttpStatusCode.Found,
                        headersOf(HttpHeaders.Location, "https://attacker.test/collect"),
                    )
                }
            val client = AplusClient("https://aplus.test/api/v2/", engine)

            assertFailsWith<AplusException> { client.readText("https://aplus.test/course/one", 256) }

            assertEquals(1, engine.requestHistory.size)
        }

    @Test
    fun `same-origin redirects preserve authentication`() =
        runBlocking {
            val engine =
                MockEngine { request ->
                    when (request.url.encodedPath) {
                        "/files/start" -> {
                            respond(
                                "",
                                HttpStatusCode.Found,
                                headersOf(HttpHeaders.Location, "https://aplus.test/files/final"),
                            )
                        }

                        "/files/final" -> {
                            assertEquals("Token secret-token", request.headers[HttpHeaders.Authorization])
                            respond("ok")
                        }

                        else -> {
                            error("unexpected request ${request.url}")
                        }
                    }
                }
            val client = AplusClient("https://aplus.test/api/v2/", engine)

            assertEquals("ok", client.downloadFile("https://aplus.test/files/start", "secret-token", 32).decodeToString())
            assertEquals(2, engine.requestHistory.size)
        }

    @Test
    fun `cross-origin redirects are rejected before forwarding authentication`() =
        runBlocking {
            val engine =
                MockEngine { request ->
                    assertEquals("Token secret-token", request.headers[HttpHeaders.Authorization])
                    respond(
                        "",
                        HttpStatusCode.Found,
                        headersOf(HttpHeaders.Location, "https://attacker.test/steal"),
                    )
                }
            val client = AplusClient("https://aplus.test/api/v2/", engine)

            assertFailsWith<AplusException> {
                client.downloadFile("https://aplus.test/files/evil", "secret-token", 32)
            }
            assertEquals(1, engine.requestHistory.size)
        }

    @Test
    fun `write error diagnostics are read with a hard byte bound`() =
        runBlocking {
            val body = ByteReadChannel("x".repeat(10_000))
            val client =
                AplusClient(
                    "https://aplus.test/api/v2/",
                    MockEngine { respond(body, HttpStatusCode.BadRequest) },
                    settings = AplusClientSettings(maxErrorBodyBytes = 256),
                )

            val error =
                assertFailsWith<AplusWriteException> {
                    client.write("token") { it.createGradedSubmission(42, GradeSubmissionRequest(listOf(1), 1)) }
                }

            assertEquals(256, error.detail.length)
            assertTrue(error.detail.all { it == 'x' })
            assertTrue(body.isClosedForRead)
            client.close()
        }

    @Test
    fun `write error diagnostics wait for delayed response chunks`() =
        runBlocking {
            val body = ByteChannel(autoFlush = true)
            val producer =
                launch {
                    delay(10.milliseconds)
                    body.writeStringUtf8("delayed ")
                    delay(10.milliseconds)
                    body.writeStringUtf8("diagnostic")
                    body.close()
                }
            val client =
                AplusClient(
                    "https://aplus.test/api/v2/",
                    MockEngine { respond(body, HttpStatusCode.BadGateway) },
                    settings = AplusClientSettings(maxErrorBodyBytes = 256),
                )

            val error =
                assertFailsWith<AplusWriteException> {
                    client.write("token") { it.createGradedSubmission(42, GradeSubmissionRequest(listOf(1), 1)) }
                }

            assertEquals("delayed diagnostic", error.detail)
            producer.join()
            client.close()
        }

    @Test
    fun `request duration is recorded after the response body is consumed`() =
        runBlocking {
            val body = ByteChannel(autoFlush = true)
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val durations = mutableListOf<Long>()
            val producer =
                launch {
                    release.await()
                    body.writeStringUtf8("complete")
                    body.close()
                }
            val client =
                AplusClient(
                    "https://aplus.test/api/v2/",
                    MockEngine {
                        entered.complete(Unit)
                        respond(body)
                    },
                    settings = AplusClientSettings(onRequestDurationMillis = durations::add),
                )

            val response = async { client.readText("https://aplus.test/file", 32) }
            entered.await()
            assertTrue(durations.isEmpty())
            release.complete(Unit)
            assertEquals("complete", response.await().value)
            assertEquals(1, durations.size)
            producer.join()
            client.close()
        }

    @Test
    fun `every page of a listing is admitted and timed on its own`() =
        runBlocking {
            val durations = mutableListOf<Long>()
            val engine =
                MockEngine { request ->
                    val page = request.url.parameters["page"]?.toIntOrNull() ?: 1
                    respond(
                        pagedJson(count = 3, next = if (page < 3) "?page=${page + 1}" else null, studentId = page.toLong()),
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
            val settings = AplusClientSettings(maxConcurrentRequests = 1, onRequestDurationMillis = { synchronized(durations) { durations += it } })
            val client = AplusClient("https://aplus.test/api/v2/", engine, settings = settings)

            assertEquals(listOf(1L, 2L, 3L), client.read("token") { it.students(42) }.map { it.id })
            assertEquals(3, durations.size)
        }

    @Test
    fun `request concurrency is held until the response body is completed`() =
        runBlocking {
            var requests = 0
            val firstBody = ByteChannel(autoFlush = true)
            val entered = CompletableDeferred<Unit>()
            val client =
                AplusClient(
                    "https://aplus.test/api/v2/",
                    MockEngine {
                        requests++
                        if (requests == 1) {
                            entered.complete(Unit)
                            respond(firstBody)
                        } else {
                            respond("second")
                        }
                    },
                    settings = AplusClientSettings(maxConcurrentRequests = 1),
                )

            val first = async { client.readText("https://aplus.test/first", 32) }
            entered.await()
            val second = async(start = CoroutineStart.UNDISPATCHED) { client.readText("https://aplus.test/second", 32) }
            assertEquals(1, requests)
            firstBody.writeStringUtf8("first")
            firstBody.close()
            assertEquals("first", first.await().value)
            assertEquals("second", second.await().value)
            assertEquals(2, requests)
            client.close()
        }

    private fun pageJson(
        next: String?,
        studentId: Long,
    ): String = pagedJson(count = 2, next = next, studentId = studentId)

    private fun pagedJson(
        count: Int,
        next: String?,
        studentId: Long,
    ): String = pagedJson(count, next, listOf(studentId))

    private fun pagedJson(
        count: Int,
        next: String?,
        studentIds: List<Long>,
    ): String =
        """
        {
          "count": $count,
          "next": ${next?.let { "\"$it\"" } ?: "null"},
          "previous": null,
          "results": [
            ${
            studentIds.joinToString(",") { studentId ->
                """
                {
                  "id": $studentId,
                  "url": "https://aplus.test/api/v2/users/$studentId",
                  "username": "student$studentId",
                  "full_name": "Student $studentId",
                  "student_id": "$studentId",
                  "email": "student$studentId@example.test",
                  "is_external": false,
                  "tag_slugs": [],
                  "points": "0"
                }
                """.trimIndent()
            }
        }
          ]
        }
        """.trimIndent()

    private fun gzip(value: String): ByteArray {
        val output = ByteArrayOutputStream()
        GZIPOutputStream(output).use { it.write(value.toByteArray()) }
        return output.toByteArray()
    }
}
