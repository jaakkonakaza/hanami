package fi.aalto.cs.hanami

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.serialization.json.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PublicCourseSettingsApiTest {
    private fun withApp(block: suspend ApplicationTestBuilder.() -> Unit) =
        testApplication {
            application { mainModule(testServices()) }
            block()
        }

    private fun HttpRequestBuilder.authenticate(token: String = TEACHER_TOKEN) {
        header(HttpHeaders.Authorization, "Token $token")
    }

    private suspend fun ApplicationTestBuilder.getSettings(): HttpResponse = client.get("/api/v1/courses/1/settings") { authenticate() }

    private fun JsonObject.updateJson(vararg replacements: Pair<String, JsonElement>): String =
        JsonObject(
            filterKeys { it !in setOf("revision", "courseId", "tags", "ltiLoginUrl") } + replacements,
        ).toString()

    @Test
    fun `GET returns the stable settings document and ETag`() =
        withApp {
            val response =
                client.get("/api/v1/courses/1/settings") {
                    authenticate()
                    header(HttpHeaders.XRequestId, "public-settings-request")
                }

            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals("\"1\"", response.headers[HttpHeaders.ETag])
            assertEquals(listOf("public-settings-request"), response.headers.getAll(HttpHeaders.XRequestId))
            val body = Json.parseToJsonElement(response.bodyAsText()).jsonObject
            assertEquals(1, body.getValue("revision").jsonPrimitive.long)
            assertEquals(1, body.getValue("courseId").jsonPrimitive.long)
            assertTrue("tags" in body)
            assertTrue("ltiLoginUrl" in body)
        }

    @Test
    fun `GET authenticates before revealing whether a course is configured`() =
        withApp {
            for (courseId in listOf(1, 999)) {
                val unauthorized = client.get("/api/v1/courses/$courseId/settings")
                assertEquals(HttpStatusCode.Unauthorized, unauthorized.status)
                assertEquals(1, unauthorized.headers.getAll(HttpHeaders.XRequestId)?.size)
                assertEquals(
                    HttpStatusCode.Forbidden,
                    client.get("/api/v1/courses/$courseId/settings") { authenticate(ASSISTANT_TOKEN) }.status,
                )
            }
        }

    @Test
    fun `GET hides courses outside the teacher's scope`() =
        withApp {
            assertEquals(
                HttpStatusCode.NotFound,
                client.get("/api/v1/courses/2/settings") { authenticate() }.status,
            )
            assertEquals(
                HttpStatusCode.Forbidden,
                client.get("/api/v1/courses/999/settings") { authenticate() }.status,
            )
        }

    @Test
    fun `PUT replaces writable settings and preserves server-owned fields`() =
        withApp {
            val before = getSettings()
            val document = Json.parseToJsonElement(before.bodyAsText()).jsonObject
            val response =
                client.put("/api/v1/courses/1/settings") {
                    authenticate()
                    header(HttpHeaders.IfMatch, requireNotNull(before.headers[HttpHeaders.ETag]))
                    contentType(ContentType.Application.Json)
                    setBody(
                        document.updateJson(
                            "name" to JsonPrimitive("Updated course"),
                            "listed" to JsonPrimitive(false),
                        ),
                    )
                }

            assertEquals(HttpStatusCode.OK, response.status, response.bodyAsText())
            assertEquals("\"2\"", response.headers[HttpHeaders.ETag])
            val updated = Json.parseToJsonElement(response.bodyAsText()).jsonObject
            assertEquals("Updated course", updated.getValue("name").jsonPrimitive.content)
            assertFalse(updated.getValue("listed").jsonPrimitive.boolean)
            assertEquals(document["tags"], updated["tags"])
            assertEquals(document["ltiLoginUrl"], updated["ltiLoginUrl"])
        }

    @Test
    fun `PUT reports malformed JSON wrong types and unknown fields consistently`() =
        withApp {
            suspend fun request(body: String): HttpResponse =
                client.put("/api/v1/courses/1/settings") {
                    authenticate()
                    header(HttpHeaders.IfMatch, "\"1\"")
                    contentType(ContentType.Application.Json)
                    setBody(body)
                }

            val malformed = request("{")
            assertEquals(HttpStatusCode.BadRequest, malformed.status)
            assertTrue(""""code":"invalid_json""" in malformed.bodyAsText())

            val document = Json.parseToJsonElement(getSettings().bodyAsText()).jsonObject
            val wrongType = request(document.updateJson("name" to JsonPrimitive(42)))
            assertEquals(HttpStatusCode.BadRequest, wrongType.status)
            assertTrue(""""code":"invalid_type""" in wrongType.bodyAsText())
            assertTrue(""""path":"$.name""" in wrongType.bodyAsText(), wrongType.bodyAsText())

            val unknown = request(document.updateJson("surprise" to JsonPrimitive(true)))
            assertEquals(HttpStatusCode.BadRequest, unknown.status)
            assertTrue(""""code":"unknown_field""" in unknown.bodyAsText())
            assertTrue(""""path":"$.surprise""" in unknown.bodyAsText())
        }

    @Test
    fun `PUT validates cross-field references instead of pruning them`() =
        withApp {
            val before = getSettings()
            val document = Json.parseToJsonElement(before.bodyAsText()).jsonObject
            val response =
                client.put("/api/v1/courses/1/settings") {
                    authenticate()
                    header(HttpHeaders.IfMatch, "\"1\"")
                    contentType(ContentType.Application.Json)
                    setBody(
                        document.updateJson(
                            "visibleTagSlugs" to JsonArray(listOf(JsonPrimitive("missing-tag"))),
                        ),
                    )
                }

            assertEquals(HttpStatusCode.BadRequest, response.status)
            assertTrue(""""path":"$.visibleTagSlugs""" in response.bodyAsText(), response.bodyAsText())
            assertEquals("\"1\"", getSettings().headers[HttpHeaders.ETag])

            val invalidGrader =
                buildJsonObject {
                    put("userId", 11)
                    put("languages", JsonArray(listOf(JsonPrimitive("missing-language"))))
                    put("feedbackTags", JsonArray(emptyList()))
                    put("gradingTags", JsonArray(emptyList()))
                }
            val graderResponse =
                client.put("/api/v1/courses/1/settings") {
                    authenticate()
                    header(HttpHeaders.IfMatch, "\"1\"")
                    contentType(ContentType.Application.Json)
                    setBody(document.updateJson("graders" to JsonArray(listOf(invalidGrader))))
                }
            assertEquals(HttpStatusCode.BadRequest, graderResponse.status)
            assertTrue(
                "\"path\":\"$.graders[0].languages\"" in graderResponse.bodyAsText(),
                graderResponse.bodyAsText(),
            )
        }

    @Test
    fun `PUT rejects slug changes with the v1 validation envelope`() =
        withApp {
            val document = Json.parseToJsonElement(getSettings().bodyAsText()).jsonObject
            val response =
                client.put("/api/v1/courses/1/settings") {
                    authenticate()
                    header(HttpHeaders.IfMatch, "\"1\"")
                    contentType(ContentType.Application.Json)
                    setBody(document.updateJson("slug" to JsonPrimitive("changed")))
                }

            assertEquals(HttpStatusCode.BadRequest, response.status)
            assertTrue("\"code\":\"validation_failed\"" in response.bodyAsText())
            assertTrue("\"path\":\"$.slug\"" in response.bodyAsText())
            assertTrue("\"code\":\"immutable_field\"" in response.bodyAsText())
        }

    @Test
    fun `PUT reports the path of a missing required field`() =
        withApp {
            val document = Json.parseToJsonElement(getSettings().bodyAsText()).jsonObject
            val writable = Json.parseToJsonElement(document.updateJson()).jsonObject
            val response =
                client.put("/api/v1/courses/1/settings") {
                    authenticate()
                    header(HttpHeaders.IfMatch, "\"1\"")
                    contentType(ContentType.Application.Json)
                    setBody(JsonObject(writable - "name").toString())
                }

            assertEquals(HttpStatusCode.BadRequest, response.status)
            assertTrue("\"path\":\"$.name\"" in response.bodyAsText(), response.bodyAsText())
            assertTrue("\"code\":\"missing_field\"" in response.bodyAsText())
        }

    @Test
    fun `PUT enforces media type role and revision preconditions`() =
        withApp {
            val document = Json.parseToJsonElement(getSettings().bodyAsText()).jsonObject.updateJson()

            val missingRevision =
                client.put("/api/v1/courses/1/settings") {
                    authenticate()
                    contentType(ContentType.Application.Json)
                    setBody(document)
                }
            assertEquals(428, missingRevision.status.value)
            assertTrue(""""code":"precondition_required""" in missingRevision.bodyAsText())

            for (invalidRevision in listOf("1", "W/\"1\"", "*", "\"1\", \"2\"")) {
                val invalid =
                    client.put("/api/v1/courses/1/settings") {
                        authenticate()
                        header(HttpHeaders.IfMatch, invalidRevision)
                        contentType(ContentType.Application.Json)
                        setBody(document)
                    }
                assertEquals(HttpStatusCode.BadRequest, invalid.status, invalidRevision)
                assertTrue(""""code":"invalid_revision""" in invalid.bodyAsText())
            }

            val stale =
                client.put("/api/v1/courses/1/settings") {
                    authenticate()
                    header(HttpHeaders.IfMatch, "\"2\"")
                    contentType(ContentType.Application.Json)
                    setBody(document)
                }
            assertEquals(HttpStatusCode.PreconditionFailed, stale.status)
            assertTrue(""""code":"revision_conflict""" in stale.bodyAsText())

            val unsupported =
                client.put("/api/v1/courses/1/settings") {
                    authenticate()
                    header(HttpHeaders.IfMatch, "\"1\"")
                    contentType(ContentType.Text.Plain)
                    setBody(document)
                }
            assertEquals(HttpStatusCode.UnsupportedMediaType, unsupported.status)
            assertTrue(""""code":"unsupported_media_type""" in unsupported.bodyAsText())

            val forbidden =
                client.put("/api/v1/courses/1/settings") {
                    authenticate(ASSISTANT_TOKEN)
                    header(HttpHeaders.IfMatch, "\"1\"")
                    contentType(ContentType.Application.Json)
                    setBody(document)
                }
            assertEquals(HttpStatusCode.Forbidden, forbidden.status)
            assertTrue(""""code":"forbidden""" in forbidden.bodyAsText())
            assertTrue(""""message":"Teacher access is required""" in forbidden.bodyAsText())
        }
}
