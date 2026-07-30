package fi.aalto.cs.hanami

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.assertEquals

open class RouteTestSupport {
    protected fun withApp(block: suspend ApplicationTestBuilder.() -> Unit) =
        testApplication {
            application { mainModule(testServices(options = TestServiceOptions(seedFrontendSessions = true))) }
            block()
        }

    protected fun HttpRequestBuilder.tokenHeader(token: String) {
        frontendSessionHeader(token)
    }

    protected suspend fun ApplicationTestBuilder.createDocument(
        studentId: Long,
        doc: String,
    ): String {
        val created =
            client.post("/internal/frontend/courses/1/students/$studentId/documents") {
                tokenHeader(ASSISTANT_TOKEN)
                contentType(ContentType.Application.Json)
                setBody(doc)
            }
        assertEquals(HttpStatusCode.OK, created.status)
        return Json
            .parseToJsonElement(created.bodyAsText())
            .jsonObject["id"]!!
            .jsonPrimitive.content
    }

    protected suspend fun ApplicationTestBuilder.documentRevision(documentId: String): Long {
        val response = client.get("/internal/frontend/courses/1/documents/$documentId") { tokenHeader(TEACHER_TOKEN) }
        return Json
            .parseToJsonElement(response.bodyAsText())
            .jsonObject
            .getValue("updatedAtMillis")
            .jsonPrimitive.content
            .toLong()
    }

    protected fun storedAnnotation(
        id: String,
        text: String,
        line: Int = 1,
        staffOnly: Boolean = false,
    ): String = """{"id":"$id","region":{"startLine":$line},"markdown":"$text","tone":"note","staffOnly":$staffOnly}"""
}
