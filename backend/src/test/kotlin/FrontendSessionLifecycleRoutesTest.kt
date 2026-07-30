package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.aplus.AplusClient
import fi.aalto.cs.hanami.auth.FrontendSessionRepository
import fi.aalto.cs.hanami.auth.FrontendSessionsTable
import fi.aalto.cs.hanami.http.FRONTEND_SERVICE_HEADER
import fi.aalto.cs.hanami.persistence.Persistence
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class FrontendSessionLifecycleRoutesTest {
    @Test
    fun `touch writes are throttled under concurrent session reads`() {
        Persistence.connectInMemoryHandle("frontend-session-touch-${UUID.randomUUID()}").use { handle ->
            val database = handle.database
            var now = 1_000L
            val settings =
                testFrontendSessionSettings().copy(
                    lastUseWriteIntervalMillis = 50,
                )
            testApplication {
                application {
                    mainModule(
                        testServices(
                            options =
                                TestServiceOptions(
                                    database = database,
                                    externalDatabaseDispatcher = handle.dispatcher,
                                    frontendSessionSettings = settings,
                                    frontendSessionClock = { now },
                                    seedFrontendSessions = false,
                                ),
                        ),
                    )
                }

                val sessionId = createSession()
                now = 1_049
                assertEquals(HttpStatusCode.OK, client.get("/internal/frontend/session") { frontendHeaders(sessionId) }.status)
                assertEquals(1_000, storedSessions(database).single()[FrontendSessionsTable.lastUsedAtMillis])

                now = 1_050
                coroutineScope {
                    List(8) {
                        async { client.get("/internal/frontend/session") { frontendHeaders(sessionId) }.status }
                    }.awaitAll()
                }.forEach { assertEquals(HttpStatusCode.OK, it) }
                assertEquals(1_050, storedSessions(database).single()[FrontendSessionsTable.lastUsedAtMillis])
            }
        }
    }

    @Test
    fun `idle expiry rejects a session`() {
        Persistence.connectInMemoryHandle("frontend-session-idle-expiry-${UUID.randomUUID()}").use { handle ->
            var now = 1_000L
            testApplication {
                application {
                    mainModule(
                        testServices(
                            options =
                                TestServiceOptions(
                                    database = handle.database,
                                    externalDatabaseDispatcher = handle.dispatcher,
                                    frontendSessionSettings = testFrontendSessionSettings().copy(staffIdleTimeoutMillis = 100),
                                    frontendSessionClock = { now },
                                    seedFrontendSessions = false,
                                ),
                        ),
                    )
                }
                val sessionId = createSession()
                now = 1_151
                assertEquals(
                    HttpStatusCode.Unauthorized,
                    client.get("/internal/frontend/session") { frontendHeaders(sessionId) }.status,
                )
            }
        }
    }

    @Test
    fun `absolute expiry rejects a session`() {
        Persistence.connectInMemoryHandle("frontend-session-absolute-expiry-${UUID.randomUUID()}").use { handle ->
            var now = 2_000L
            testApplication {
                application {
                    mainModule(
                        testServices(
                            options =
                                TestServiceOptions(
                                    database = handle.database,
                                    externalDatabaseDispatcher = handle.dispatcher,
                                    frontendSessionSettings =
                                        testFrontendSessionSettings().copy(staffAbsoluteTimeoutMillis = 500),
                                    frontendSessionClock = { now },
                                    seedFrontendSessions = false,
                                ),
                        ),
                    )
                }
                val sessionId = createSession()
                now = 2_500
                assertEquals(
                    HttpStatusCode.Unauthorized,
                    client.get("/internal/frontend/session") { frontendHeaders(sessionId) }.status,
                )
            }
        }
    }

    @Test
    fun `new session evicts the previous session at the active limit`() {
        Persistence.connectInMemoryHandle("frontend-session-limit-${UUID.randomUUID()}").use { handle ->
            var now = 1_000L
            testApplication {
                application {
                    mainModule(
                        testServices(
                            options =
                                TestServiceOptions(
                                    database = handle.database,
                                    externalDatabaseDispatcher = handle.dispatcher,
                                    frontendSessionSettings = testFrontendSessionSettings().copy(maxActiveSessionsPerUser = 1),
                                    frontendSessionClock = { now },
                                    seedFrontendSessions = false,
                                ),
                        ),
                    )
                }

                val first = createSession()
                now++
                val second = createSession()
                assertEquals(
                    HttpStatusCode.Unauthorized,
                    client.get("/internal/frontend/session") { frontendHeaders(first) }.status,
                )
                assertEquals(HttpStatusCode.OK, client.get("/internal/frontend/session") { frontendHeaders(second) }.status)
            }
        }
    }

    @Test
    fun `all-session revocation rejects every active session`() {
        Persistence.connectInMemoryHandle("frontend-session-revoke-all-${UUID.randomUUID()}").use { handle ->
            val services =
                testServices(
                    options =
                        TestServiceOptions(
                            database = handle.database,
                            externalDatabaseDispatcher = handle.dispatcher,
                            seedFrontendSessions = false,
                        ),
                )
            testApplication {
                application { mainModule(services) }
                val first = createSession()
                val second = createSession()
                val userId = storedSessions(handle.database).first()[FrontendSessionsTable.userId]
                services.frontendSessions.revokeAllForUser(userId)
                assertEquals(
                    HttpStatusCode.Unauthorized,
                    client.get("/internal/frontend/session") { frontendHeaders(first) }.status,
                )
                assertEquals(
                    HttpStatusCode.Unauthorized,
                    client.get("/internal/frontend/session") { frontendHeaders(second) }.status,
                )
            }
        }
    }

    @Test
    fun `expired session cleanup obeys its deletion bound`() {
        Persistence.connectInMemoryHandle("frontend-session-cleanup-${UUID.randomUUID()}").use { handle ->
            val database = handle.database
            testApplication {
                application {
                    mainModule(
                        testServices(
                            options =
                                TestServiceOptions(
                                    database = database,
                                    externalDatabaseDispatcher = handle.dispatcher,
                                    frontendSessionClock = { 1_000 },
                                    seedFrontendSessions = false,
                                ),
                        ),
                    )
                }
                createSession()
                createSession()
                val repository = FrontendSessionRepository(database, handle.dispatcher)
                assertEquals(1, repository.deleteExpired(100_000_000, 1))
                assertEquals(1, storedSessions(database).size)
                assertEquals(1, repository.deleteExpired(100_000_000, 1))
                assertTrue(storedSessions(database).isEmpty())
            }
        }
    }

    @Test
    fun `scheduled cleanup removes expired sessions in bounded batches`() {
        Persistence.connectInMemoryHandle("frontend-session-scheduled-cleanup-${UUID.randomUUID()}").use { handle ->
            var now = 1_000L
            testApplication {
                application {
                    mainModule(
                        testServices(
                            options =
                                TestServiceOptions(
                                    database = handle.database,
                                    externalDatabaseDispatcher = handle.dispatcher,
                                    frontendSessionSettings =
                                        testFrontendSessionSettings().copy(
                                            staffIdleTimeoutMillis = 100,
                                            cleanupIntervalMillis = 10,
                                            cleanupBatchSize = 1,
                                        ),
                                    frontendSessionClock = { now },
                                    seedFrontendSessions = false,
                                ),
                        ),
                    )
                }
                createSession()
                createSession()
                assertEquals(2, storedSessions(handle.database).size)

                now = 1_101
                withTimeout(2.seconds) {
                    while (storedSessions(handle.database).isNotEmpty()) delay(10.milliseconds)
                }
            }
        }
    }

    @Test
    fun `one cleanup run drains multiple bounded batches`() {
        Persistence.connectInMemoryHandle("frontend-session-cleanup-drain-${UUID.randomUUID()}").use { handle ->
            var now = 1_000L
            val services =
                testServices(
                    options =
                        TestServiceOptions(
                            database = handle.database,
                            externalDatabaseDispatcher = handle.dispatcher,
                            frontendSessionSettings =
                                testFrontendSessionSettings().copy(staffIdleTimeoutMillis = 100, cleanupBatchSize = 1),
                            frontendSessionClock = { now },
                            seedFrontendSessions = false,
                        ),
                )
            testApplication {
                application { mainModule(services) }
                createSession()
                createSession()
                now = 1_101

                assertEquals(2, services.frontendSessions.cleanupExpiredSessions())
                assertTrue(storedSessions(handle.database).isEmpty())
            }
        }
    }

    @Test
    fun `signing in again atomically replaces the current session`() =
        testApplication {
            application { mainModule(testServices(options = TestServiceOptions(seedFrontendSessions = false))) }
            val first = createSession()
            val replacement = createSession(existingSessionId = first)

            assertEquals(
                HttpStatusCode.Unauthorized,
                client.get("/internal/frontend/session") { frontendHeaders(first) }.status,
            )
            assertEquals(
                HttpStatusCode.OK,
                client.get("/internal/frontend/session") { frontendHeaders(replacement) }.status,
            )
        }

    @Test
    fun `session replacement cannot revoke another user's session`() =
        testApplication {
            application { mainModule(testServices(options = TestServiceOptions(seedFrontendSessions = false))) }
            val teacher = createSession(TEACHER_TOKEN)
            val student = createSession(STUDENT_TOKEN, teacher)

            assertEquals(
                HttpStatusCode.OK,
                client.get("/internal/frontend/session") { frontendHeaders(teacher) }.status,
            )
            assertEquals(
                HttpStatusCode.OK,
                client.get("/internal/frontend/session") { frontendHeaders(student) }.status,
            )
        }

    @Test
    fun `session creation can be disabled without affecting error safety`() =
        testApplication {
            application {
                mainModule(
                    testServices(
                        options =
                            TestServiceOptions(
                                frontendSessionSettings = testFrontendSessionSettings().copy(creationEnabled = false),
                                seedFrontendSessions = false,
                            ),
                    ),
                )
            }

            val response =
                client.post("/internal/frontend/sessions") {
                    header(FRONTEND_SERVICE_HEADER, TEST_FRONTEND_SERVICE_SECRET)
                    contentType(ContentType.Application.Json)
                    setBody("""{"token":"$TEACHER_TOKEN"}""")
                }
            assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
            assertEquals(
                "session_creation_disabled",
                Json
                    .parseToJsonElement(response.bodyAsText())
                    .jsonObject["code"]
                    ?.jsonPrimitive
                    ?.content,
            )
            assertTrue(response.bodyAsText().contains("requestId"))
        }

    @Test
    fun `session creation rejects oversized upstream tokens before contacting A plus`() =
        testApplication {
            val aplus = AplusClient("http://aplus.test/api/v2/", MockEngine { error("A+ must not be contacted") })
            application {
                mainModule(testServices(aplus = aplus, options = TestServiceOptions(seedFrontendSessions = false)))
            }

            val response =
                client.post("/internal/frontend/sessions") {
                    header(FRONTEND_SERVICE_HEADER, TEST_FRONTEND_SERVICE_SECRET)
                    contentType(ContentType.Application.Json)
                    setBody("""{"token":"${"x".repeat(4_097)}"}""")
                }

            assertEquals(HttpStatusCode.Unauthorized, response.status)
            assertTrue("invalid_token" in response.bodyAsText())
        }

    @Test
    fun `logout revokes server state without contacting A plus`() =
        testApplication {
            val aplus = AplusClient("http://aplus.test/api/v2/", MockEngine { error("A+ must not be contacted") })
            application { mainModule(testServices(aplus = aplus)) }
            val sessionId = testFrontendSessionId(TEACHER_TOKEN)

            assertEquals(
                HttpStatusCode.NoContent,
                client.delete("/internal/frontend/session") { frontendHeaders(sessionId) }.status,
            )
            assertEquals(
                HttpStatusCode.Unauthorized,
                client.get("/internal/frontend/session") { frontendHeaders(sessionId) }.status,
            )
        }

    @Test
    fun `an upstream unauthorized response revokes the current frontend session`() {
        Persistence.connectInMemoryHandle("frontend-session-upstream-unauthorized-${UUID.randomUUID()}").use { handle ->
            val aplus =
                AplusClient(
                    "http://aplus.test/api/v2/",
                    MockEngine { request ->
                        if (request.url.encodedPath.endsWith("/users/me")) {
                            jsonResponse(usersMeBody(10, "teacher", teacher = listOf(1)))
                        } else {
                            jsonResponse("""{"detail":"Invalid token."}""", HttpStatusCode.Unauthorized)
                        }
                    },
                )
            testApplication {
                application {
                    mainModule(
                        testServices(
                            aplus = aplus,
                            options =
                                TestServiceOptions(
                                    database = handle.database,
                                    externalDatabaseDispatcher = handle.dispatcher,
                                ),
                        ),
                    )
                }
                val sessionId = testFrontendSessionId(TEACHER_TOKEN)

                assertEquals(
                    HttpStatusCode.Unauthorized,
                    client.get("/internal/frontend/courses/1/students") { frontendHeaders(sessionId) }.status,
                )
                assertTrue(
                    storedSessions(handle.database)
                        .single { it[FrontendSessionsTable.userId] == 10L }[FrontendSessionsTable.revokedAtMillis] != null,
                )
                assertEquals(
                    HttpStatusCode.Unauthorized,
                    client.get("/internal/frontend/session") { frontendHeaders(sessionId) }.status,
                )
            }
        }
    }

    @Test
    fun `an unauthorized availability probe revokes the current frontend session`() {
        Persistence.connectInMemoryHandle("frontend-session-availability-unauthorized-${UUID.randomUUID()}").use { handle ->
            val aplus =
                AplusClient(
                    "http://aplus.test/api/v2/",
                    MockEngine { request ->
                        if (request.url.encodedPath.endsWith("/users/me")) {
                            jsonResponse(usersMeBody(10, "teacher", teacher = listOf(1)))
                        } else {
                            jsonResponse("""{"detail":"Invalid token."}""", HttpStatusCode.Unauthorized)
                        }
                    },
                )
            testApplication {
                application {
                    mainModule(
                        testServices(
                            aplus = aplus,
                            options =
                                TestServiceOptions(
                                    database = handle.database,
                                    externalDatabaseDispatcher = handle.dispatcher,
                                ),
                        ),
                    )
                }
                val sessionId = testFrontendSessionId(TEACHER_TOKEN)

                val courses = client.get("/internal/frontend/courses") { frontendHeaders(sessionId) }

                assertEquals(HttpStatusCode.OK, courses.status)
                withTimeout(2_000) {
                    while (
                        client.get("/internal/frontend/session") { frontendHeaders(sessionId) }.status !=
                        HttpStatusCode.Unauthorized
                    ) {
                        delay(10)
                    }
                }
                assertTrue(
                    storedSessions(handle.database)
                        .single { it[FrontendSessionsTable.userId] == 10L }[FrontendSessionsTable.revokedAtMillis] != null,
                )
            }
        }
    }

    @Test
    fun `staff role changes immediately apply the shorter session lifetime`() =
        testApplication {
            var now = 1_000L
            var staff = false
            val aplus =
                AplusClient(
                    "http://aplus.test/api/v2/",
                    MockEngine { request ->
                        if (request.url.encodedPath.endsWith("/users/me")) {
                            jsonResponse(
                                usersMeBody(
                                    userId = 12,
                                    username = "student",
                                    assistant = if (staff) listOf(1) else emptyList(),
                                    enrolled = if (staff) emptyList() else listOf(1),
                                ),
                            )
                        } else {
                            jsonResponse("""{"detail":"Not found."}""", HttpStatusCode.NotFound)
                        }
                    },
                )
            application {
                mainModule(
                    testServices(
                        aplus = aplus,
                        options = TestServiceOptions(frontendSessionClock = { now }, seedFrontendSessions = false),
                    ),
                )
            }
            val sessionId = createSession(STUDENT_TOKEN)

            staff = true
            now += 2 * 86_400_000L

            assertEquals(
                HttpStatusCode.Unauthorized,
                client.get("/internal/frontend/session") { frontendHeaders(sessionId) }.status,
            )
        }

    @Test
    fun `a staff session does not gain a longer lifetime after becoming a student`() =
        testApplication {
            var now = 1_000L
            var staff = true
            val aplus =
                AplusClient(
                    "http://aplus.test/api/v2/",
                    MockEngine { request ->
                        if (request.url.encodedPath.endsWith("/users/me")) {
                            jsonResponse(
                                usersMeBody(
                                    userId = 12,
                                    username = "user",
                                    assistant = if (staff) listOf(1) else emptyList(),
                                    enrolled = if (staff) emptyList() else listOf(1),
                                ),
                            )
                        } else {
                            jsonResponse("""{"detail":"Not found."}""", HttpStatusCode.NotFound)
                        }
                    },
                )
            application {
                mainModule(
                    testServices(
                        aplus = aplus,
                        options = TestServiceOptions(frontendSessionClock = { now }, seedFrontendSessions = false),
                    ),
                )
            }
            val sessionId = createSession(STUDENT_TOKEN)

            staff = false
            now += 2 * 86_400_000L

            assertEquals(
                HttpStatusCode.Unauthorized,
                client.get("/internal/frontend/session") { frontendHeaders(sessionId) }.status,
            )
        }

    private suspend fun io.ktor.server.testing.ApplicationTestBuilder.createSession(
        token: String = TEACHER_TOKEN,
        existingSessionId: String? = null,
    ): String {
        val response =
            client.post("/internal/frontend/sessions") {
                header(FRONTEND_SERVICE_HEADER, TEST_FRONTEND_SERVICE_SECRET)
                contentType(ContentType.Application.Json)
                setBody(
                    if (existingSessionId == null) {
                        """{"token":"$token"}"""
                    } else {
                        """{"token":"$token","replacedSessionId":"$existingSessionId"}"""
                    },
                )
            }
        assertEquals(HttpStatusCode.Created, response.status)
        return requireNotNull(Json.parseToJsonElement(response.bodyAsText()).jsonObject["sessionId"]).jsonPrimitive.content
    }

    private fun storedSessions(database: org.jetbrains.exposed.v1.jdbc.Database) = transaction(database) { FrontendSessionsTable.selectAll().toList() }

    private fun io.ktor.client.request.HttpRequestBuilder.frontendHeaders(sessionId: String) {
        header(FRONTEND_SERVICE_HEADER, TEST_FRONTEND_SERVICE_SECRET)
        header(HttpHeaders.Authorization, "Bearer $sessionId")
    }
}
