package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.auth.FrontendSessionsTable
import fi.aalto.cs.hanami.http.FRONTEND_SERVICE_HEADER
import fi.aalto.cs.hanami.persistence.Persistence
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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class FrontendSessionExchangeRoutesTest {
    @Test
    fun `session exchange stores no browser credential or plaintext token`() {
        Persistence.connectInMemoryHandle("frontend-session-${UUID.randomUUID()}").use { handle ->
            val database = handle.database
            testApplication {
                application {
                    mainModule(
                        testServices(
                            options =
                                TestServiceOptions(
                                    database = database,
                                    externalDatabaseDispatcher = handle.dispatcher,
                                    seedFrontendSessions = false,
                                ),
                        ),
                    )
                }

                val created =
                    client.post("/internal/frontend/sessions") {
                        header(FRONTEND_SERVICE_HEADER, TEST_FRONTEND_SERVICE_SECRET)
                        contentType(ContentType.Application.Json)
                        setBody("""{"token":"$TEACHER_TOKEN"}""")
                    }
                assertEquals(HttpStatusCode.Created, created.status)
                val body = Json.parseToJsonElement(created.bodyAsText()).jsonObject
                val sessionId = requireNotNull(body["sessionId"]).jsonPrimitive.content
                assertEquals(43, sessionId.length)
                assertFalse(created.bodyAsText().contains(TEACHER_TOKEN))

                val stored = transaction(database) { FrontendSessionsTable.selectAll().single() }
                assertNotEquals(sessionId, stored[FrontendSessionsTable.digest])
                assertEquals(64, stored[FrontendSessionsTable.digest].length)
                assertFalse(stored[FrontendSessionsTable.encryptedToken].contains(TEACHER_TOKEN))
                assertEquals("test", stored[FrontendSessionsTable.encryptionKeyVersion])
                assertEquals(
                    30 * 86_400_000L,
                    stored[FrontendSessionsTable.absoluteExpiresAtMillis] - stored[FrontendSessionsTable.createdAtMillis],
                )

                val session = client.get("/internal/frontend/session") { frontendHeaders(sessionId) }
                assertEquals(HttpStatusCode.OK, session.status)
                assertTrue(session.bodyAsText().contains("\"username\":\"teacher\""))
                assertEquals(
                    HttpStatusCode.NoContent,
                    client.delete("/internal/frontend/session") { frontendHeaders(sessionId) }.status,
                )
                assertEquals(
                    HttpStatusCode.Unauthorized,
                    client.get("/internal/frontend/session") { frontendHeaders(sessionId) }.status,
                )
            }
        }
    }

    @Test
    fun `internal routes reject raw tokens and invalid service credentials`() =
        testApplication {
            application { mainModule(testServices(options = TestServiceOptions(seedFrontendSessions = false))) }

            assertEquals(
                HttpStatusCode.Unauthorized,
                client
                    .get("/internal/frontend/session") {
                        header(FRONTEND_SERVICE_HEADER, TEST_FRONTEND_SERVICE_SECRET)
                        header(HttpHeaders.Authorization, "Token $TEACHER_TOKEN")
                    }.status,
            )
            assertEquals(
                HttpStatusCode.Unauthorized,
                client
                    .post("/internal/frontend/sessions") {
                        header(FRONTEND_SERVICE_HEADER, "wrong-frontend-service-secret-123")
                        contentType(ContentType.Application.Json)
                        setBody("""{"token":"$TEACHER_TOKEN"}""")
                    }.status,
            )
            assertEquals(
                HttpStatusCode.Unauthorized,
                client
                    .post("/internal/frontend/sessions") {
                        header(FRONTEND_SERVICE_HEADER, TEST_FRONTEND_SERVICE_SECRET)
                        header(HttpHeaders.Authorization, "Token $TEACHER_TOKEN")
                        contentType(ContentType.Application.Json)
                        setBody("""{"token":"$TEACHER_TOKEN"}""")
                    }.status,
            )
        }

    @Test
    fun `session exchange identifies rejected A plus credentials`() =
        testApplication {
            application { mainModule(testServices(options = TestServiceOptions(seedFrontendSessions = false))) }

            val response =
                client.post("/internal/frontend/sessions") {
                    header(FRONTEND_SERVICE_HEADER, TEST_FRONTEND_SERVICE_SECRET)
                    contentType(ContentType.Application.Json)
                    setBody("""{"token":"rejected-token"}""")
                }

            assertEquals(HttpStatusCode.Unauthorized, response.status)
            assertEquals(
                "invalid_token",
                Json
                    .parseToJsonElement(response.bodyAsText())
                    .jsonObject
                    .getValue("code")
                    .jsonPrimitive.content,
            )
            assertTrue(response.bodyAsText().contains("requestId"))
        }

    @Test
    fun `protected routes require the service credential and session independently`() =
        testApplication {
            application { mainModule(testServices()) }
            val sessionId = testFrontendSessionId(TEACHER_TOKEN)

            val sessionOnly =
                client.get("/internal/frontend/session") {
                    header(HttpHeaders.Authorization, "Bearer $sessionId")
                }
            assertEquals(HttpStatusCode.Unauthorized, sessionOnly.status)
            assertTrue("invalid_frontend_service" in sessionOnly.bodyAsText())

            val serviceOnly =
                client.get("/internal/frontend/session") {
                    header(FRONTEND_SERVICE_HEADER, TEST_FRONTEND_SERVICE_SECRET)
                }
            assertEquals(HttpStatusCode.Unauthorized, serviceOnly.status)
            assertTrue("invalid_session" in serviceOnly.bodyAsText())

            assertEquals(
                HttpStatusCode.OK,
                client.get("/internal/frontend/session") { frontendHeaders(sessionId) }.status,
            )
        }

    private fun io.ktor.client.request.HttpRequestBuilder.frontendHeaders(sessionId: String) {
        header(FRONTEND_SERVICE_HEADER, TEST_FRONTEND_SERVICE_SECRET)
        header(HttpHeaders.Authorization, "Bearer $sessionId")
    }
}
