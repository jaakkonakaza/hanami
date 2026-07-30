package fi.aalto.cs.hanami.manualgrading

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.forms.FormDataContent
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.writeStringUtf8
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class ManualGradingCallbackClientTest {
    @Test
    fun `callback sends the capability only through the A plus query contract`() =
        runBlocking {
            val capability = "callback capability +&=?/ä"
            val callback =
                ManualGradingCallbackClient(
                    HttpClient(
                        MockEngine { request ->
                            assertEquals(capability, request.url.parameters["token"])
                            assertNull(request.headers[HttpHeaders.Authorization])
                            assertNull(request.headers["Referer"])
                            val form = (request.body as FormDataContent).formData
                            assertFalse("token" in form)
                            assertEquals("1", form["points"])
                            assertEquals("2", form["max_points"])
                            assertEquals("yes", form["notify"])
                            respond("", HttpStatusCode.NoContent)
                        },
                    ),
                    maxErrorBodyBytes = 256,
                )

            callback.use {
                it.post(registration().copy(capability = capability), payload())
            }
        }

    @Test
    fun `callback errors consume delayed diagnostics without exposing them`() =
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
            val callback =
                ManualGradingCallbackClient(
                    HttpClient(MockEngine { respond(body, HttpStatusCode.BadGateway) }),
                    maxErrorBodyBytes = 256,
                )

            val error =
                callback.use {
                    assertFailsWith<ManualGradingDeliveryException> { it.post(registration(), payload()) }
                }

            assertEquals("manual grading callback returned 502 Bad Gateway", error.message)
            producer.join()
        }

    @Test
    fun `callback error diagnostics are consumed with a hard byte bound`() =
        runBlocking {
            val body = ByteReadChannel("x".repeat(10_000))
            val callback =
                ManualGradingCallbackClient(
                    HttpClient(MockEngine { respond(body, HttpStatusCode.BadGateway) }),
                    maxErrorBodyBytes = 256,
                )

            val error =
                callback.use {
                    assertFailsWith<ManualGradingDeliveryException> { it.post(registration(), payload()) }
                }

            assertEquals("manual grading callback returned 502 Bad Gateway", error.message)
            assertTrue(body.isClosedForRead)
        }

    @Test
    fun `transport failures never expose the capability token`() =
        runBlocking {
            val capability = "secret capability +&=?/ä"
            val callback =
                ManualGradingCallbackClient(
                    HttpClient(
                        MockEngine { request ->
                            throw IllegalStateException("connect failed [url=${request.url}]")
                        },
                    ),
                    maxErrorBodyBytes = 256,
                )

            val error =
                callback.use {
                    assertFailsWith<ManualGradingDeliveryException> {
                        it.post(registration().copy(capability = capability), payload())
                    }
                }

            val message = error.message.orEmpty()
            assertNull(error.cause, "the upstream exception must not travel with the sanitized failure")
            assertEquals(0, error.suppressed.size)
            assertTrue("IllegalStateException" in message, message)
            assertTrue("token=[redacted]" in message, message)
            assertFalse(capability in message, message)
            assertFalse("secret+capability" in message, message)
            assertFalse("secret%20capability" in message, message)
        }

    private fun registration() =
        ManualGradingCapabilityRegistration(
            registrationKey = "registration",
            courseId = 1,
            courseRevision = 1,
            exerciseId = 2,
            submissionId = 3,
            callbackUrl = "https://aplus.test/api/v2/submissions/3/grader/",
            capability = "callback-capability",
            archiveSha256 = "0".repeat(64),
            filename = "submission.zip",
            submitterIds = listOf(4),
            origin = ManualGradingOrigin.LIVE,
            expiresAtMillis = Long.MAX_VALUE,
        )

    private fun payload() =
        ManualGradePayload(
            points = 1,
            maxPoints = 2,
            feedbackHtml = "<p>Feedback</p>",
            gradingData = "{}",
        )
}
