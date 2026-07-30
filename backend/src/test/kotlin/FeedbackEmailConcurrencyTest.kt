package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.feedback.Mailer
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val DOCUMENT = """{"encoding":"hanami-markdown","studentId":"12","title":"Original","blocks":[],"fileAnnotations":{}}"""

class FeedbackEmailConcurrencyTest : RouteTestSupport() {
    /** Holds the first delivery inside the mailer so a second request can race it. */
    private class BlockingFirstSendMailer : Mailer {
        val entered = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val sends = AtomicInteger()

        override fun send(
            to: List<String>,
            subject: String,
            html: String,
            replyTo: String?,
        ) {
            if (sends.incrementAndGet() > 1) return
            entered.complete(Unit)
            check(release.await(5, TimeUnit.SECONDS))
        }

        suspend fun awaitFirstSend() = withTimeout(5_000) { entered.await() }
    }

    @Test
    fun `a save racing a slow email cannot leave the sent document unshared`() =
        testApplication {
            val mailer = BlockingFirstSendMailer()
            application { mainModule(testServices(mailer = mailer)) }
            val documentId = createDocument(12, DOCUMENT)
            val revision = documentRevision(documentId)

            val delivered =
                coroutineScope {
                    val sending = async { sendEmail(documentId, revision) }
                    mailer.awaitFirstSend()

                    val saved =
                        client.put("/internal/frontend/courses/1/students/12/documents/$documentId") {
                            tokenHeader(ASSISTANT_TOKEN)
                            header(HttpHeaders.IfMatch, "\"$revision\"")
                            contentType(ContentType.Application.Json)
                            setBody(DOCUMENT.replace("Original", "Newer"))
                        }
                    assertEquals(HttpStatusCode.Conflict, saved.status)
                    mailer.release.countDown()

                    val email = sending.await()
                    assertEquals(HttpStatusCode.OK, email.status)
                    Json.parseToJsonElement(email.bodyAsText()).jsonObject
                }

            val current = storedDocument(documentId)
            assertEquals(
                delivered.getValue("updatedAtMillis").jsonPrimitive.long,
                current.getValue("updatedAtMillis").jsonPrimitive.long,
            )
            assertTrue(current.getValue("sharedWithStudent").jsonPrimitive.boolean)
            assertTrue("Original" in current.getValue("document").toString())

            val mine = client.get("/internal/frontend/courses/1/my/documents") { tokenHeader(STUDENT_TOKEN) }
            assertTrue(""""id":"$documentId"""" in mine.bodyAsText())
        }

    @Test
    fun `concurrent sends mail the student once`() =
        testApplication {
            val mailer = BlockingFirstSendMailer()
            application { mainModule(testServices(mailer = mailer)) }
            val documentId = createDocument(12, DOCUMENT)
            val revision = documentRevision(documentId)

            coroutineScope {
                val first = async { sendEmail(documentId, revision) }
                mailer.awaitFirstSend()

                val second = sendEmail(documentId, revision)
                assertEquals(HttpStatusCode.Conflict, second.status)
                mailer.release.countDown()

                assertEquals(HttpStatusCode.OK, first.await().status)
            }

            assertEquals(1, mailer.sends.get())
            assertTrue(storedDocument(documentId).getValue("sharedWithStudent").jsonPrimitive.boolean)
        }

    private suspend fun ApplicationTestBuilder.sendEmail(
        documentId: String,
        revision: Long,
    ): HttpResponse =
        client.post("/internal/frontend/courses/1/students/12/email") {
            tokenHeader(ASSISTANT_TOKEN)
            contentType(ContentType.Application.Json)
            setBody(
                """{"subject":"Feedback","html":"<p>Feedback</p>","documentId":"$documentId","expectedUpdatedAtMillis":$revision}""",
            )
        }

    private suspend fun ApplicationTestBuilder.storedDocument(documentId: String): JsonObject {
        val response = client.get("/internal/frontend/courses/1/documents/$documentId") { tokenHeader(TEACHER_TOKEN) }
        return Json.parseToJsonElement(response.bodyAsText()).jsonObject
    }
}
