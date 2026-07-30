package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.feedback.DisabledMailer
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EmailRouteTest {
    private fun HttpRequestBuilder.tokenHeader(token: String) {
        frontendSessionHeader(token)
    }

    private fun emailBody(
        subject: String = "Weekly feedback",
        documentId: String? = null,
        expectedUpdatedAtMillis: Long? = null,
    ) = """{"subject": "$subject", "html": "<p>Great progress this week!</p>"${
        documentId?.let {
            """, "documentId": "$it", "expectedUpdatedAtMillis": $expectedUpdatedAtMillis"""
        }.orEmpty()
    }}"""

    private suspend fun ApplicationTestBuilder.createDocument(): Pair<String, Long> {
        val created =
            client.post("/internal/frontend/courses/1/students/12/documents") {
                tokenHeader(ASSISTANT_TOKEN)
                contentType(ContentType.Application.Json)
                setBody("""{"encoding":"hanami-markdown","studentId":"12","title":"T","blocks":[],"fileAnnotations":{}}""")
            }
        val body = Json.parseToJsonElement(created.bodyAsText()).jsonObject
        return body.getValue("id").jsonPrimitive.content to
            body
                .getValue("updatedAtMillis")
                .jsonPrimitive.content
                .toLong()
    }

    @Test
    fun `assistant sends the email to the student and themselves`() {
        val mailer = RecordingMailer()
        testApplication {
            application { mainModule(testServices(mailer = mailer)) }
            val (documentId, revision) = createDocument()
            val response =
                client.post("/internal/frontend/courses/1/students/12/email") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(emailBody(documentId = documentId, expectedUpdatedAtMillis = revision))
                }
            assertEquals(HttpStatusCode.OK, response.status)
            assertTrue(""""sent":true""" in response.bodyAsText())

            assertEquals(1, mailer.sent.size)
            val sent = mailer.sent[0]
            assertEquals(listOf("student@example.invalid", "assistant@example.invalid"), sent.to)
            assertEquals("Weekly feedback", sent.subject)
            assertTrue("Great progress" in sent.html)
            assertEquals("assistant@example.invalid", sent.replyTo)
        }
    }

    @Test
    fun `email delivery validates the document before resolving the student`() =
        testApplication {
            val requestedUrls = AplusRequestLog()
            application {
                mainModule(
                    testServices(
                        aplus = fakeAplus(requestedUrls = requestedUrls),
                    ),
                )
            }

            val response =
                client.post("/internal/frontend/courses/1/students/12/email") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        emailBody(
                            documentId = "Document0001",
                            expectedUpdatedAtMillis = 1,
                        ),
                    )
                }

            assertEquals(HttpStatusCode.NotFound, response.status)
            assertTrue(requestedUrls.none { "/courses/1/students" in it })
        }

    @Test
    fun `email delivery resolves one student through the bounded endpoint`() =
        testApplication {
            val requestedUrls = AplusRequestLog()
            application {
                mainModule(
                    testServices(
                        aplus = fakeAplus(requestedUrls = requestedUrls),
                    ),
                )
            }
            val (documentId, revision) = createDocument()
            requestedUrls.clear()

            val response =
                client.post("/internal/frontend/courses/1/students/12/email") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(emailBody(documentId = documentId, expectedUpdatedAtMillis = revision))
                }

            assertEquals(HttpStatusCode.OK, response.status)
            val studentRequests = requestedUrls.filter { "/courses/1/students" in it }
            assertEquals(1, studentRequests.size)
            assertTrue("field=id" in studentRequests.single(), studentRequests.single())
            assertTrue("values=12" in studentRequests.single(), studentRequests.single())
        }

    @Test
    fun `email requires a stored document id and revision`() {
        val mailer = RecordingMailer()
        testApplication {
            application { mainModule(testServices(mailer = mailer)) }
            listOf(
                """{"subject":"Feedback","html":"<p>x</p>"}""",
                """{"subject":"Feedback","html":"<p>x</p>","documentId":"Document0001"}""",
                """{"subject":"Feedback","html":"<p>x</p>","expectedUpdatedAtMillis":1}""",
            ).forEach { body ->
                val response =
                    client.post("/internal/frontend/courses/1/students/12/email") {
                        tokenHeader(ASSISTANT_TOKEN)
                        contentType(ContentType.Application.Json)
                        setBody(body)
                    }
                assertEquals(HttpStatusCode.BadRequest, response.status)
            }
            assertTrue(mailer.sent.isEmpty())
        }
    }

    @Test
    fun `sending shares the emailed document with the student`() {
        val mailer = RecordingMailer()
        testApplication {
            application { mainModule(testServices(mailer = mailer)) }
            val created =
                client.post("/internal/frontend/courses/1/students/12/documents") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        """{"encoding":"hanami-markdown","studentId":"12","title":"T","blocks":[{"type":"comment","id":"Comment00001","content":"<p>c</p>"}],"fileAnnotations":{}}""",
                    )
                }
            val createdDocument = Json.parseToJsonElement(created.bodyAsText()).jsonObject
            val documentId = createdDocument.getValue("id").jsonPrimitive.content
            val updatedAtMillis =
                createdDocument
                    .getValue("updatedAtMillis")
                    .jsonPrimitive.content
                    .toLong()

            val before = client.get("/internal/frontend/courses/1/my/documents") { tokenHeader(STUDENT_TOKEN) }
            assertEquals("""{"items":[],"nextCursor":null}""", before.bodyAsText())

            client.post("/internal/frontend/courses/1/students/12/email") {
                tokenHeader(ASSISTANT_TOKEN)
                contentType(ContentType.Application.Json)
                setBody(emailBody(documentId = documentId, expectedUpdatedAtMillis = updatedAtMillis))
            }

            val after = client.get("/internal/frontend/courses/1/my/documents") { tokenHeader(STUDENT_TOKEN) }
            assertEquals(HttpStatusCode.OK, after.status)
            assertTrue(""""id":"$documentId"""" in after.bodyAsText())
        }
    }

    @Test
    fun `stale document revisions are rejected before sending`() {
        val mailer = RecordingMailer()
        testApplication {
            application { mainModule(testServices(mailer = mailer)) }
            val document = """{"encoding":"hanami-markdown","studentId":"12","title":"First","blocks":[],"fileAnnotations":{}}"""
            val created =
                client.post("/internal/frontend/courses/1/students/12/documents") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(document)
                }
            val createdDocument = Json.parseToJsonElement(created.bodyAsText()).jsonObject
            val documentId = createdDocument.getValue("id").jsonPrimitive.content
            val revision =
                createdDocument
                    .getValue("updatedAtMillis")
                    .jsonPrimitive.content
                    .toLong()
            val saved =
                client.put("/internal/frontend/courses/1/students/12/documents/$documentId") {
                    tokenHeader(ASSISTANT_TOKEN)
                    header(HttpHeaders.IfMatch, "\"$revision\"")
                    contentType(ContentType.Application.Json)
                    setBody(document.replace("First", "Newer"))
                }
            assertEquals(HttpStatusCode.NoContent, saved.status)

            val response =
                client.post("/internal/frontend/courses/1/students/12/email") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(emailBody(documentId = documentId, expectedUpdatedAtMillis = revision))
                }

            assertEquals(HttpStatusCode.Conflict, response.status)
            assertTrue(mailer.sent.isEmpty())
        }
    }

    @Test
    fun `students cannot send emails`() {
        val mailer = RecordingMailer()
        testApplication {
            application { mainModule(testServices(mailer = mailer)) }
            val response =
                client.post("/internal/frontend/courses/1/students/12/email") {
                    tokenHeader(STUDENT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(emailBody())
                }
            assertEquals(HttpStatusCode.Forbidden, response.status)
            assertEquals(0, mailer.sent.size)
        }
    }

    @Test
    fun `blank subject is rejected`() =
        testApplication {
            application { mainModule(testServices()) }
            val response =
                client.post("/internal/frontend/courses/1/students/12/email") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(emailBody(subject = " ", documentId = "Document0001", expectedUpdatedAtMillis = 1))
                }
            assertEquals(HttpStatusCode.BadRequest, response.status)
        }

    @Test
    fun `malformed document id is rejected`() =
        testApplication {
            val mailer = RecordingMailer()
            application { mainModule(testServices(mailer = mailer)) }
            val response =
                client.post("/internal/frontend/courses/1/students/12/email") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(emailBody(documentId = "../document", expectedUpdatedAtMillis = 1))
                }
            assertEquals(HttpStatusCode.BadRequest, response.status)
            assertTrue(mailer.sent.isEmpty())
        }

    @Test
    fun `subject line breaks and excessive length are rejected`() =
        testApplication {
            val mailer = RecordingMailer()
            application { mainModule(testServices(mailer = mailer)) }

            listOf("Header\\nInjection", "x".repeat(201)).forEach { subject ->
                val response =
                    client.post("/internal/frontend/courses/1/students/12/email") {
                        tokenHeader(ASSISTANT_TOKEN)
                        contentType(ContentType.Application.Json)
                        setBody(emailBody(subject = subject, documentId = "Document0001", expectedUpdatedAtMillis = 1))
                    }
                assertEquals(HttpStatusCode.BadRequest, response.status)
            }
            assertTrue(mailer.sent.isEmpty())
        }

    @Test
    fun `unconfigured smtp maps to 503`() =
        testApplication {
            application { mainModule(testServices(mailer = DisabledMailer)) }
            val (documentId, revision) = createDocument()
            val response =
                client.post("/internal/frontend/courses/1/students/12/email") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(emailBody(documentId = documentId, expectedUpdatedAtMillis = revision))
                }
            assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
        }

    @Test
    fun `mail that never left keeps the document unshared`() =
        testApplication {
            application { mainModule(testServices(mailer = DisabledMailer)) }
            val created =
                client.post("/internal/frontend/courses/1/students/12/documents") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody("""{"encoding":"hanami-markdown","studentId":"12","title":"First","blocks":[],"fileAnnotations":{}}""")
                }
            val createdDocument = Json.parseToJsonElement(created.bodyAsText()).jsonObject
            val documentId = createdDocument.getValue("id").jsonPrimitive.content
            val revision =
                createdDocument
                    .getValue("updatedAtMillis")
                    .jsonPrimitive.content
                    .toLong()

            val response =
                client.post("/internal/frontend/courses/1/students/12/email") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(emailBody(documentId = documentId, expectedUpdatedAtMillis = revision))
                }

            assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
            val shared = client.get("/internal/frontend/courses/1/my/documents") { tokenHeader(STUDENT_TOKEN) }
            assertEquals("""{"items":[],"nextCursor":null}""", shared.bodyAsText())
        }
}
