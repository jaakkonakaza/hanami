package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.http.MAX_WRITE_BODY_BYTES
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.http.content.OutgoingContent
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.writeFully
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FeedbackDocumentSummaryTest : RouteTestSupport() {
    @Test
    fun `commentCount counts comment blocks`() =
        withApp {
            val annotation = storedAnnotation("Annot0000001", "x")
            val doc = """{"encoding":"hanami-markdown","studentId":"12","title":"","blocks":[{"type":"comment","id":"Comment00001","content":"<p>a</p>"},{"type":"comment","id":"Comment00002","content":"<p>b</p>","staffOnly":true},{"type":"file","id":"File00000001","ref":{"weekId":1,"module":"m","filename":"hello.py","exerciseId":100,"submissionId":1}}],"fileAnnotations":{"1/m/hello.py@100:1":[$annotation]}}"""
            val documentId = createDocument(12, doc)

            val list = client.get("/internal/frontend/courses/1/documents?studentId=12") { tokenHeader(ASSISTANT_TOKEN) }
            assertEquals(HttpStatusCode.OK, list.status)
            val listBody = list.bodyAsText()
            assertTrue(""""id":"$documentId"""" in listBody)
            assertTrue(""""commentCount":3""" in listBody, "1 annotation + 2 comment blocks, got: $listBody")
        }

    @Test
    fun `hasContent filter includes a document with only file blocks`() =
        withApp {
            val doc = """{"encoding":"hanami-markdown","studentId":"12","title":"","blocks":[{"type":"file","id":"File00000001","ref":{"weekId":1,"module":"m","filename":"hello.py","exerciseId":100,"submissionId":1}}],"fileAnnotations":{}}"""
            val documentId = createDocument(12, doc)

            val listBody =
                client
                    .get("/internal/frontend/courses/1/documents?studentId=12&hasContent=true") { tokenHeader(ASSISTANT_TOKEN) }
                    .bodyAsText()
            assertTrue(""""id":"$documentId"""" in listBody)
            assertTrue(""""commentCount":0""" in listBody)
            val emptyBody =
                client
                    .get("/internal/frontend/courses/1/documents?studentId=12&hasContent=false") {
                        tokenHeader(ASSISTANT_TOKEN)
                    }.bodyAsText()
            assertTrue(""""id":"$documentId"""" !in emptyBody)
        }

    @Test
    fun `staff summary is bounded and does not embed document blocks`() =
        withApp {
            val doc = """{"encoding":"hanami-markdown","studentId":"12","title":"","blocks":[{"type":"comment","id":"Comment00000","content":"<p>hi</p>"},{"type":"file","id":"File00000001","ref":{"weekId":1,"module":"m","filename":"hello.py","exerciseId":100,"submissionId":1}},{"type":"comment","id":"Comment00001","content":"<p>a</p>"},{"type":"file","id":"File00000002","ref":{"weekId":1,"module":"m","filename":"world.py","exerciseId":100,"submissionId":2}}],"fileAnnotations":{}}"""
            createDocument(12, doc)

            val body =
                client
                    .get("/internal/frontend/courses/1/documents?studentId=12") { tokenHeader(ASSISTANT_TOKEN) }
                    .bodyAsText()
            assertTrue(""""commentCount":2""" in body)
            assertTrue("blocks" !in body)
            assertTrue("blockTypes" !in body)
            assertTrue("<p>hi</p>" !in body)
        }

    @Test
    fun `annotations count toward commentCount without comment blocks`() =
        withApp {
            val first = storedAnnotation("Annot0000001", "x")
            val second = storedAnnotation("Annot0000002", "y", line = 2)
            val doc = """{"encoding":"hanami-markdown","studentId":"12","title":"Week 1","blocks":[],"fileAnnotations":{"1/m/hello.py@100:1":[$first,$second]}}"""
            createDocument(12, doc)

            val listBody =
                client
                    .get("/internal/frontend/courses/1/documents?studentId=12") { tokenHeader(ASSISTANT_TOKEN) }
                    .bodyAsText()
            assertTrue(""""commentCount":2""" in listBody, "annotations count without any comment blocks")
        }

    @Test
    fun `a student can have several documents`() =
        withApp {
            createDocument(12, """{"encoding":"hanami-markdown","studentId":"12","title":"Week 1","blocks":[],"fileAnnotations":{}}""")
            createDocument(12, """{"encoding":"hanami-markdown","studentId":"12","title":"Week 2","blocks":[],"fileAnnotations":{}}""")

            val list = client.get("/internal/frontend/courses/1/documents?studentId=12") { tokenHeader(ASSISTANT_TOKEN) }
            assertEquals(HttpStatusCode.OK, list.status)
            val listBody = list.bodyAsText()
            assertTrue(""""title":"Week 1"""" in listBody)
            assertTrue(""""title":"Week 2"""" in listBody)
        }

    @Test
    fun `staff document query rejects malformed repeated and unsupported parameters`() =
        withApp {
            listOf(
                "studentId=0",
                "studentId=not-a-number",
                "hasContent=yes",
                "sort=author",
                "direction=sideways",
                "limit=0",
                "limit=101",
                "limit=not-a-number",
                "cursor=not-base64",
                "unknown=true",
                "limit=1&limit=2",
            ).forEach { query ->
                val response =
                    client.get("/internal/frontend/courses/1/documents?$query") {
                        tokenHeader(ASSISTANT_TOKEN)
                    }
                assertEquals(HttpStatusCode.BadRequest, response.status, query)
            }
        }

    @Test
    fun `per-student document collection has one canonical GET route`() =
        withApp {
            val response =
                client.get("/internal/frontend/courses/1/students/12/documents") {
                    tokenHeader(ASSISTANT_TOKEN)
                }
            assertEquals(HttpStatusCode.NotFound, response.status)
        }

    @Test
    fun `document create rejects invalid or noncanonical documents`() =
        withApp {
            val response =
                client.post("/internal/frontend/courses/1/students/12/documents") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody("{not json")
                }
            assertEquals(HttpStatusCode.BadRequest, response.status)
            assertTrue(""""code":"invalid_document"""" in response.bodyAsText())

            val inMemory =
                client.post("/internal/frontend/courses/1/students/12/documents") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody("""{"studentId":"12","title":"HTML","blocks":[],"fileAnnotations":{}}""")
                }
            assertEquals(HttpStatusCode.BadRequest, inMemory.status)
            assertTrue(""""code":"invalid_document"""" in inMemory.bodyAsText())
        }

    @Test
    fun `streamed write bodies over two megabytes are rejected`() =
        withApp {
            val response =
                client.post("/internal/frontend/courses/1/students/12/documents") {
                    tokenHeader(ASSISTANT_TOKEN)
                    setBody(
                        object : OutgoingContent.WriteChannelContent() {
                            override val contentType = ContentType.Application.Json

                            override suspend fun writeTo(channel: ByteWriteChannel) {
                                channel.writeFully(ByteArray(MAX_WRITE_BODY_BYTES + 1) { 'x'.code.toByte() })
                            }
                        },
                    )
                }
            assertEquals(HttpStatusCode.PayloadTooLarge, response.status)
            assertEquals(
                "payload_too_large",
                Json
                    .parseToJsonElement(response.bodyAsText())
                    .jsonObject["code"]
                    ?.jsonPrimitive
                    ?.content,
            )
        }

    @Test
    fun `missing document is 404`() =
        withApp {
            val response = client.get("/internal/frontend/courses/1/students/999/documents/12345") { tokenHeader(ASSISTANT_TOKEN) }
            assertEquals(HttpStatusCode.NotFound, response.status)
        }

    @Test
    fun `document update under the wrong student is 404`() =
        withApp {
            val documentId = createDocument(12, """{"encoding":"hanami-markdown","studentId":"12","title":"Week 1","blocks":[],"fileAnnotations":{}}""")
            val revision = documentRevision(documentId)

            val response =
                client.put("/internal/frontend/courses/1/students/999/documents/$documentId") {
                    tokenHeader(ASSISTANT_TOKEN)
                    header(HttpHeaders.IfMatch, "\"$revision\"")
                    contentType(ContentType.Application.Json)
                    setBody("""{"title":"hijack"}""")
                }
            assertEquals(HttpStatusCode.NotFound, response.status)
        }
}
