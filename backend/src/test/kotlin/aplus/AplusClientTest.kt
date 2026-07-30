package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.hanami.aplus.internal.AplusCoursesApi
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.*
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.*
import io.ktor.utils.io.*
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

            val students = AplusCoursesApi.Course.Students(AplusCoursesApi.Course(42)).get(client, "token")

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
                AplusCoursesApi.Course
                    .Students(
                        parent = AplusCoursesApi.Course(42),
                        field = "id",
                        values = "12,14",
                    ).get(client, "token", maxResults = 2)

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
            assertEquals("file", client.readBodyAsText(client.get(publicUrl, "token"), 16))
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

            val students = AplusCoursesApi.Course.Students(AplusCoursesApi.Course(42)).get(client, "token")

            assertEquals(listOf(1L, 2L), students.map { it.id })
            assertEquals(listOf("plus", "plus"), engine.requestHistory.map { it.url.host })
        }

    @Test
    fun `malformed response bodies are typed A plus failures`() {
        runBlocking {
            val headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            val resourceClient = AplusClient("https://aplus.test/api/v2/", MockEngine { respond("{", headers = headers) })
            assertFailsWith<AplusException> {
                AplusCoursesApi.Course(42).get(resourceClient, "token")
            }

            val pagedClient = AplusClient("https://aplus.test/api/v2/", MockEngine { respond("{", headers = headers) })
            assertFailsWith<AplusException> {
                AplusCoursesApi.Course.Students(AplusCoursesApi.Course(42)).get(pagedClient, "token")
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
                    AplusCoursesApi.Course(42).get(client, "token")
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
                    AplusCoursesApi.Course.Students(AplusCoursesApi.Course(42)).get(client, "token")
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
                AplusCoursesApi.Course.Students(AplusCoursesApi.Course(42)).get(client, "token")
            }
            assertEquals(1, engine.requestHistory.size)
        }

    @Test
    fun `sequential cursor pagination rejects repeated next urls`() =
        runBlocking {
            val next = "https://aplus.test/api/v2/courses/42/students?cursor=repeat"
            val engine =
                MockEngine {
                    respond(
                        pageJson(next, if (it.url.parameters["cursor"] == null) 1 else 2),
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
            val client = AplusClient("https://aplus.test/api/v2/", engine)

            assertFailsWith<AplusException> {
                AplusCoursesApi.Course.Students(AplusCoursesApi.Course(42)).get(client, "token")
            }
            assertEquals(2, engine.requestHistory.size)
            assertEquals("/api/v2/courses/42/students", engine.requestHistory[1].url.encodedPath)
        }

    @Test
    fun `sequential pagination rejects a next url that cycles to the first page before fetching`() =
        runBlocking {
            val firstUrl = "https://aplus.test/api/v2/courses/42/students?page=1"
            val engine =
                MockEngine {
                    respond(
                        pageJson(firstUrl, 1),
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
            val client = AplusClient("https://aplus.test/api/v2/", engine)

            assertFailsWith<AplusException> {
                AplusCoursesApi.Course.Students(AplusCoursesApi.Course(42)).get(client, "token")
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
                    AplusCoursesApi.Course.Students(AplusCoursesApi.Course(42)).get(client, "token")
                }

            assertEquals("A+ pagination returned an incomplete result set", error.message)
            assertEquals(2, engine.requestHistory.size)
        }

    @Test
    fun `a non-second numbered next url stays sequential without inventing pages`() =
        runBlocking {
            val engine =
                MockEngine { request ->
                    val page = request.url.parameters["page"]?.toIntOrNull() ?: 1
                    respond(
                        pagedJson(
                            count = 3,
                            next = if (page < 4) "?page=${if (page == 1) 3 else 4}" else null,
                            studentId = page.toLong(),
                        ),
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
            val client = AplusClient("https://aplus.test/api/v2/", engine)

            val students = AplusCoursesApi.Course.Students(AplusCoursesApi.Course(42)).get(client, "token")

            assertEquals(listOf(1L, 3L, 4L), students.map { it.id })
            assertEquals(listOf("1", "3", "4"), engine.requestHistory.map { it.url.parameters["page"] })
        }

    @Test
    fun `sequential cursor pagination enforces its page limit`() =
        runBlocking {
            val engine =
                MockEngine { request ->
                    val cursor = request.url.parameters["cursor"]?.toLongOrNull() ?: 0
                    respond(
                        pageJson("https://aplus.test/api/v2/courses/42/students?cursor=${cursor + 1}", cursor),
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
            val client =
                AplusClient(
                    "https://aplus.test/api/v2/",
                    engine,
                    settings = AplusClientSettings(maxPaginationPages = 2),
                )

            assertFailsWith<AplusException> {
                AplusCoursesApi.Course.Students(AplusCoursesApi.Course(42)).get(client, "token")
            }
            assertEquals(2, engine.requestHistory.size)
        }

    @Test
    fun `sequential cursor pagination enforces its reported result limit before fetching`() =
        runBlocking {
            var requests = 0
            val engine =
                MockEngine {
                    val second = ++requests > 1
                    respond(
                        pageJson(if (second) null else "?cursor=next", if (second) 2 else 1),
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
            val client =
                AplusClient(
                    "https://aplus.test/api/v2/",
                    engine,
                    settings = AplusClientSettings(maxPaginationResults = 1),
                )

            assertFailsWith<AplusException> {
                AplusCoursesApi.Course.Students(AplusCoursesApi.Course(42)).get(client, "token")
            }
            assertEquals(1, engine.requestHistory.size)
            assertEquals(
                "/api/v2/courses/42/students",
                engine.requestHistory
                    .single()
                    .url.encodedPath,
            )
        }

    @Test
    fun `page-number pagination fetches remaining pages concurrently`() =
        runBlocking {
            val engine =
                MockEngine { request ->
                    val page = request.url.parameters["page"]?.toIntOrNull() ?: 1
                    respond(
                        pagedJson(
                            count = 5,
                            next = if (page < 5) "https://aplus.test/api/v2/courses/42/students?page=${page + 1}" else null,
                            studentId = page.toLong(),
                        ),
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
            val client = AplusClient("https://aplus.test/api/v2/", engine)

            val students = AplusCoursesApi.Course.Students(AplusCoursesApi.Course(42)).get(client, "token")

            assertEquals(listOf(1L, 2L, 3L, 4L, 5L), students.map { it.id })
            assertEquals(5, engine.requestHistory.size)
            assertEquals(
                setOf("1", "2", "3", "4", "5"),
                engine.requestHistory.mapNotNull { it.url.parameters["page"] }.toSet(),
            )
        }

    @Test
    fun `page-number pagination enforces its page limit before fetching`() =
        runBlocking {
            val engine =
                MockEngine {
                    respond(
                        pagedJson(count = 500, next = "https://aplus.test/api/v2/courses/42/students?page=2", studentId = 1),
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
            val client =
                AplusClient(
                    "https://aplus.test/api/v2/",
                    engine,
                    settings = AplusClientSettings(maxPaginationPages = 3),
                )

            assertFailsWith<AplusException> {
                AplusCoursesApi.Course.Students(AplusCoursesApi.Course(42)).get(client, "token")
            }
            assertEquals(1, engine.requestHistory.size)
        }

    @Test
    fun `page-number pagination enforces its result limit before fetching`() =
        runBlocking {
            val engine =
                MockEngine {
                    respond(
                        pagedJson(count = 5, next = "https://aplus.test/api/v2/courses/42/students?page=2", studentId = 1),
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
            val client =
                AplusClient(
                    "https://aplus.test/api/v2/",
                    engine,
                    settings = AplusClientSettings(maxPaginationResults = 3),
                )

            assertFailsWith<AplusException> {
                AplusCoursesApi.Course.Students(AplusCoursesApi.Course(42)).get(client, "token")
            }
            assertEquals(1, engine.requestHistory.size)
        }

    @Test
    fun `page-number pagination rejects a short intermediate page`() =
        runBlocking {
            val engine =
                MockEngine { request ->
                    val page = request.url.parameters["page"]?.toIntOrNull() ?: 1
                    val ids =
                        when (page) {
                            1 -> listOf(1L, 2L)
                            2 -> listOf(3L)
                            else -> listOf(4L)
                        }
                    respond(
                        pagedJson(
                            count = 5,
                            next = if (page < 3) "?page=${page + 1}" else null,
                            studentIds = ids,
                        ),
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
            val client = AplusClient("https://aplus.test/api/v2/", engine)

            assertFailsWith<AplusException> {
                AplusCoursesApi.Course.Students(AplusCoursesApi.Course(42)).get(client, "token")
            }
        }

    @Test
    fun `per-call pagination result limit rejects the reported count before fetching more pages`() =
        runBlocking {
            val engine =
                MockEngine {
                    respond(
                        """
                        {
                          "count": 257,
                          "next": "https://aplus.test/api/v2/courses/42/usertags?page=2",
                          "previous": null,
                          "results": [
                            {
                              "slug": "tag",
                              "name": "Tag",
                              "description": "",
                              "color": "#fff",
                              "font_white": false
                            }
                          ]
                        }
                        """.trimIndent(),
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
            val client = AplusClient("https://aplus.test/api/v2/", engine)

            assertFailsWith<AplusException> {
                AplusCoursesApi.Course.UserTags(AplusCoursesApi.Course(42)).get(client, "token", maxResults = 256)
            }
            assertEquals(1, engine.requestHistory.size)
        }

    @Test
    fun `page-number pagination rejects a trailing page that disappeared`() =
        runBlocking {
            val engine =
                MockEngine { request ->
                    val page = request.url.parameters["page"]?.toIntOrNull() ?: 1
                    if (page >= 3) {
                        respond("not found", HttpStatusCode.NotFound)
                    } else {
                        respond(
                            pagedJson(
                                count = 5,
                                next = "https://aplus.test/api/v2/courses/42/students?page=${page + 1}",
                                studentId = page.toLong(),
                            ),
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                        )
                    }
                }
            val client = AplusClient("https://aplus.test/api/v2/", engine)

            assertFailsWith<AplusNotFoundException> {
                AplusCoursesApi.Course.Students(AplusCoursesApi.Course(42)).get(client, "token")
            }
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
                AplusCoursesApi.Course.Students(AplusCoursesApi.Course(42)).get(client, "token")
            }
        }

    @Test
    fun `pagination path checks use segment boundaries and normalized paths`() {
        val base = AplusClient.parseBaseUrl("https://aplus.test/api/v2/")
        val urls = AplusUrlPolicy(base, base.webUrl)

        assertFailsWith<AplusException> {
            urls.resolvePageUrl("https://aplus.test/api/v20/courses/42/students")
        }
        assertFailsWith<AplusException> {
            urls.resolvePageUrl("https://aplus.test/api/v2/../admin")
        }
        assertFailsWith<AplusException> {
            urls.resolvePageUrl("https://aplus.test/api/v2/courses/%2e%2e/admin")
        }
    }

    @Test
    fun `pagination accepts an explicit default port on the configured origin`() {
        val base = AplusClient.parseBaseUrl("https://aplus.test/api/v2/")
        val urls = AplusUrlPolicy(base, base.webUrl)

        assertEquals(
            "https://aplus.test:443/api/v2/courses/42/students?page=2",
            urls.resolvePageUrl("https://aplus.test:443/api/v2/courses/42/students?page=2"),
        )
    }

    @Test
    fun `authenticated absolute URLs must use the configured origin`() =
        runBlocking {
            val engine = MockEngine { error("cross-origin request must not reach the engine") }
            val client = AplusClient("https://aplus.test/api/v2/", engine)

            assertFailsWith<AplusException> {
                client.get("https://attacker.test/files/submission.zip", "secret-token")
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

            assertFailsWith<AplusException> { client.get("https://aplus.test/course/one") }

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

            assertEquals("ok", client.get("https://aplus.test/files/start", "secret-token").bodyAsText())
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
                client.get("https://aplus.test/files/evil", "secret-token")
            }
            assertEquals(1, engine.requestHistory.size)
        }

    @Test
    fun `write error diagnostics are read with a hard byte bound`() =
        runBlocking {
            val body = ByteReadChannel("x".repeat(10_000))
            val client = HttpClient(MockEngine { respond(body, HttpStatusCode.BadRequest) })
            val response = client.get("https://aplus.test/write")

            val error =
                assertFailsWith<AplusWriteException> {
                    AplusResponseDecoder(256) {}.verifyWrite(response)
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
            val client = HttpClient(MockEngine { respond(body, HttpStatusCode.BadGateway) })
            val response = client.get("https://aplus.test/write")

            val error =
                assertFailsWith<AplusWriteException> {
                    AplusResponseDecoder(256) {}.verifyWrite(response)
                }

            assertEquals("delayed diagnostic", error.detail)
            producer.join()
            client.close()
        }

    @Test
    fun `request duration is recorded after the response body is consumed`() =
        runBlocking {
            val body = ByteChannel(autoFlush = true)
            val durations = mutableListOf<Long>()
            val producer =
                launch {
                    delay(20.milliseconds)
                    body.writeStringUtf8("complete")
                    body.close()
                }
            val client =
                AplusClient(
                    "https://aplus.test/api/v2/",
                    MockEngine { respond(body) },
                    settings = AplusClientSettings(onRequestDurationMillis = durations::add),
                )

            val response = client.get("https://aplus.test/file")
            assertTrue(durations.isEmpty())

            assertEquals("complete", client.readBodyAsText(response, 32))
            assertEquals(1, durations.size)
            producer.join()
        }

    @Test
    fun `request concurrency is held until the response body is completed`() =
        runBlocking {
            var requests = 0
            val client =
                AplusClient(
                    "https://aplus.test/api/v2/",
                    MockEngine {
                        requests++
                        respond("ok")
                    },
                    settings = AplusClientSettings(maxConcurrentRequests = 1),
                )

            val first = client.get("https://aplus.test/first")
            val second = async { client.get("https://aplus.test/second") }
            delay(20.milliseconds)

            assertEquals(1, requests)
            client.complete(first)
            val response = second.await()
            assertEquals(2, requests)
            client.complete(response)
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
