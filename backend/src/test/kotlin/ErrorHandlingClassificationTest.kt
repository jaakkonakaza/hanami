package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.aplus.AplusException
import fi.aalto.cs.hanami.aplus.AplusProjectionException
import fi.aalto.cs.hanami.aplus.AplusUpstreamException
import fi.aalto.cs.hanami.aplus.AplusWriteException
import fi.aalto.cs.hanami.courses.UnknownCourseException
import fi.aalto.cs.hanami.feedback.MailSendException
import fi.aalto.cs.hanami.http.configureErrorHandling
import fi.aalto.cs.hanami.manualgrading.ManualGradingExerciseNotFoundException
import fi.aalto.cs.hanami.outbound.OutboundResourceException
import fi.aalto.cs.hanami.submissions.GradingSubmissionLimitExceededException
import fi.aalto.cs.hanami.submissions.InvalidSubmissionContentException
import fi.aalto.cs.hanami.submissions.SubmissionLoadOverloadedException
import fi.aalto.cs.hanami.validation.InputValidationException
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.plugins.callid.CallId
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import java.io.IOException
import java.sql.SQLException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ErrorHandlingClassificationTest {
    @Test
    fun `only explicit input and upstream failures get non-500 responses`() =
        testApplication {
            application {
                install(ContentNegotiation) { json() }
                install(CallId) { generate { "classification-request" } }
                configureErrorHandling()
                routing {
                    get("/validation") { throw InputValidationException("invalid input") }
                    get("/api/v1/validation") { throw InputValidationException("invalid input") }
                    get("/invariant") { throw IllegalArgumentException("broken invariant") }
                    get("/aplus") { throw AplusUpstreamException(HttpStatusCode.BadGateway) }
                    get("/aplus-projection") { throw AplusProjectionException("INVALID_FIXTURE") }
                    get("/io") { throw IOException("disk failed") }
                    get("/outbound") { throw OutboundResourceException("resource failed") }
                    get("/manual-exercise") { throw ManualGradingExerciseNotFoundException(42) }
                    get("/submission") { throw InvalidSubmissionContentException("malformed upstream content") }
                    get("/submission-overload") { throw SubmissionLoadOverloadedException() }
                    get("/grading-submission-limit") { throw GradingSubmissionLimitExceededException(100) }
                }
            }

            assertResponse("/validation", HttpStatusCode.BadRequest, "bad_request")
            assertResponse("/api/v1/validation", HttpStatusCode.BadRequest, "validation_failed")
            assertResponse("/invariant", HttpStatusCode.InternalServerError, "internal")
            assertResponse("/aplus", HttpStatusCode.BadGateway, "aplus_unavailable")
            assertResponse("/aplus-projection", HttpStatusCode.BadGateway, "aplus_unavailable")
            assertResponse("/io", HttpStatusCode.InternalServerError, "internal")
            assertResponse("/outbound", HttpStatusCode.BadGateway, "outbound_resource_unavailable")
            assertResponse("/manual-exercise", HttpStatusCode.NotFound, "manual_grading_exercise_not_found")
            assertResponse("/submission", HttpStatusCode.BadGateway, "submission_unavailable")
            assertResponse("/submission-overload", HttpStatusCode.ServiceUnavailable, "submission_overloaded")
            assertResponse("/grading-submission-limit", HttpStatusCode.UnprocessableEntity, "grading_queue_too_large")
        }

    @Test
    fun `internal errors never expose operational diagnostics`() =
        testApplication {
            application {
                install(ContentNegotiation) { json() }
                install(CallId) { generate { "safe-error-request" } }
                configureErrorHandling()
                routing {
                    get("/internal/frontend/aplus") {
                        throw AplusException("https://plus.example/api?token=raw-aplus-token")
                    }
                    get("/internal/frontend/aplus-write") {
                        throw AplusWriteException(HttpStatusCode.BadRequest, "upstream-body-with-secret")
                    }
                    get("/internal/frontend/mail") {
                        throw MailSendException(IllegalStateException("smtp password=mail-secret"))
                    }
                    get("/internal/frontend/database") {
                        throw SQLException("select encrypted_token from frontend_sessions password=db-secret")
                    }
                }
            }

            val forbiddenDiagnostics =
                setOf(
                    "plus.example",
                    "raw-aplus-token",
                    "upstream-body-with-secret",
                    "mail-secret",
                    "encrypted_token",
                    "db-secret",
                )
            for (path in listOf("aplus", "aplus-write", "mail", "database")) {
                val body = client.get("/internal/frontend/$path").bodyAsText()
                assertTrue(forbiddenDiagnostics.none(body::contains), "$path exposed an operational diagnostic: $body")
                assertTrue("\"requestId\":\"safe-error-request\"" in body, path)
            }
        }

    @Test
    fun `internal errors include their stable safe detail`() =
        testApplication {
            application {
                install(ContentNegotiation) { json() }
                install(CallId) { generate { "detail-request" } }
                configureErrorHandling()
                routing {
                    get("/internal/frontend/course") { throw UnknownCourseException(42) }
                }
            }

            val body = client.get("/internal/frontend/course").bodyAsText()
            assertTrue("\"code\":\"not_found\"" in body)
            assertTrue("\"detail\":\"Course was not found\"" in body)
            assertTrue("\"requestId\":\"detail-request\"" in body)
        }

    private suspend fun io.ktor.server.testing.ApplicationTestBuilder.assertResponse(
        path: String,
        expectedStatus: HttpStatusCode,
        expectedError: String,
    ) {
        val response = client.get(path)
        assertEquals(expectedStatus, response.status, path)
        assertTrue(expectedError in response.bodyAsText(), path)
        assertTrue("\"requestId\":\"classification-request\"" in response.bodyAsText(), path)
    }
}
