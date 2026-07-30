package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.courses.ApiErrorEnvelopeV1
import fi.aalto.cs.hanami.courses.CourseSettingsDocumentV1
import fi.aalto.cs.hanami.courses.CourseSettingsUpdateV1
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import io.swagger.v3.parser.OpenAPIV3Parser
import io.swagger.v3.parser.core.models.ParseOptions
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PublicOpenApiGenerationTest {
    @Test
    fun `public specification exactly describes the Ktor v1 API`() =
        testApplication {
            application { mainModule(testServices()) }

            val response = client.get("/api/v1/openapi.json")
            assertEquals(HttpStatusCode.OK, response.status)
            val body = response.bodyAsText()
            validateSemantics(body)

            val document = Json.parseToJsonElement(body).jsonObject
            val paths = document.getValue("paths").jsonObject
            assertEquals(setOf("/api/v1/courses/{courseId}/settings"), paths.keys)
            val operations = paths.getValue("/api/v1/courses/{courseId}/settings").jsonObject
            assertEquals(setOf("get", "put"), operations.keys)

            val get = operations.getValue("get").jsonObject
            val put = operations.getValue("put").jsonObject
            assertOperation(get, "getCourseSettings", GET_STATUSES)
            assertOperation(put, "replaceCourseSettings", PUT_STATUSES)
            assertSchemaReference(responseMediaType(successResponse(get)), "CourseSettingsDocumentV1")
            assertSchemaReference(responseMediaType(successResponse(put)), "CourseSettingsDocumentV1")
            assertEtag(successResponse(get))
            assertEtag(successResponse(put))
            assertRequestBody(put)
            assertIfMatch(put)
            assertErrorSchemas(get)
            assertErrorSchemas(put)
            assertExamples(get, put)

            val securitySchemes =
                document
                    .getValue("components")
                    .jsonObject
                    .getValue("securitySchemes")
                    .jsonObject
            val token = securitySchemes.getValue("aplusToken").jsonObject
            assertEquals("apiKey", token.getValue("type").jsonPrimitive.content)
            assertEquals("header", token.getValue("in").jsonPrimitive.content)
            assertEquals("Authorization", token.getValue("name").jsonPrimitive.content)
            assertEquals("A+ API token in the form `Token <token>`", token.getValue("description").jsonPrimitive.content)
            val schemas =
                document
                    .getValue("components")
                    .jsonObject
                    .getValue("schemas")
                    .jsonObject
            listOf("CourseSettingsDocumentV1", "CourseSettingsUpdateV1").forEach { schemaName ->
                val schemaVersion =
                    schemas
                        .getValue(schemaName)
                        .jsonObject
                        .getValue("properties")
                        .jsonObject
                        .getValue("schemaVersion")
                        .jsonObject
                assertEquals(
                    listOf(1),
                    schemaVersion
                        .getValue("enum")
                        .jsonArray
                        .map { it.jsonPrimitive.content.toInt() },
                )
            }
            val publicError =
                schemas
                    .getValue("ApiErrorV1")
                    .jsonObject
            assertTrue("requestId" in publicError.getValue("required").jsonArray.map { it.jsonPrimitive.content })

            System.getProperty("publicOpenApiOutput")?.let { output ->
                val path = Path.of(output)
                Files.createDirectories(path.parent)
                Files.writeString(path, canonicalOpenApiJson(document) + "\n")
            }
        }

    private fun validateSemantics(document: String) {
        val options =
            ParseOptions().apply {
                isResolve = true
                isResolveFully = false
            }
        val result = OpenAPIV3Parser().readContents(document, null, options)
        assertNotNull(result.openAPI, result.messages.orEmpty().joinToString("\n"))
        assertTrue(result.messages.orEmpty().isEmpty(), result.messages.orEmpty().joinToString("\n"))
    }

    private fun assertOperation(
        operation: JsonObject,
        operationId: String,
        statuses: Set<String>,
    ) {
        assertEquals(operationId, operation.getValue("operationId").jsonPrimitive.content)
        assertTrue(
            operation
                .getValue("summary")
                .jsonPrimitive.content
                .isNotBlank(),
        )
        assertEquals(listOf("courses"), operation.getValue("tags").jsonArray.map { it.jsonPrimitive.content })
        val parameters = operation.getValue("parameters").jsonArray.map { it.jsonObject }
        assertTrue(parameters.none { it.getValue("name").jsonPrimitive.content == "Authorization" })
        val courseId = parameters.single { it.getValue("name").jsonPrimitive.content == "courseId" }
        assertEquals(
            1,
            courseId
                .getValue("schema")
                .jsonObject
                .getValue("minimum")
                .jsonPrimitive.content
                .toInt(),
        )
        val security = operation.getValue("security").jsonArray
        assertEquals(1, security.size)
        assertEquals(setOf("aplusToken"), security.single().jsonObject.keys)
        val responses = operation.getValue("responses").jsonObject
        assertEquals(statuses, responses.keys)
        responses.values.forEach { response ->
            val requestId =
                response.jsonObject
                    .getValue("headers")
                    .jsonObject
                    .getValue("X-Request-ID")
                    .jsonObject
            assertTrue(
                requestId
                    .getValue("required")
                    .jsonPrimitive.content
                    .toBoolean(),
            )
            assertEquals(
                "string",
                requestId
                    .getValue("schema")
                    .jsonObject
                    .getValue("type")
                    .jsonPrimitive.content,
            )
        }
    }

    private fun successResponse(operation: JsonObject): JsonObject =
        operation
            .getValue("responses")
            .jsonObject
            .getValue("200")
            .jsonObject

    private fun responseMediaType(response: JsonObject): JsonObject =
        response
            .getValue("content")
            .jsonObject
            .getValue("application/json")
            .jsonObject

    private fun assertEtag(response: JsonObject) {
        val header =
            response
                .getValue("headers")
                .jsonObject
                .getValue("ETag")
                .jsonObject
        assertTrue(
            header
                .getValue("required")
                .jsonPrimitive.content
                .toBoolean(),
        )
        assertEquals(
            "string",
            header
                .getValue("schema")
                .jsonObject
                .getValue("type")
                .jsonPrimitive.content,
        )
    }

    private fun assertRequestBody(operation: JsonObject) {
        val requestBody = operation.getValue("requestBody").jsonObject
        assertTrue(
            requestBody
                .getValue("required")
                .jsonPrimitive.content
                .toBoolean(),
        )
        val mediaType = requestBody.getValue("content").jsonObject
        assertEquals(setOf("application/json"), mediaType.keys)
        assertSchemaReference(mediaType.getValue("application/json").jsonObject, "CourseSettingsUpdateV1")
    }

    private fun assertIfMatch(operation: JsonObject) {
        val header =
            operation
                .getValue("parameters")
                .jsonArray
                .map { it.jsonObject }
                .single { it.getValue("name").jsonPrimitive.content == "If-Match" }
        assertEquals("header", header.getValue("in").jsonPrimitive.content)
        assertTrue(
            header
                .getValue("required")
                .jsonPrimitive.content
                .toBoolean(),
        )
        assertEquals(
            "string",
            header
                .getValue("schema")
                .jsonObject
                .getValue("type")
                .jsonPrimitive.content,
        )
    }

    private fun assertErrorSchemas(operation: JsonObject) {
        operation
            .getValue("responses")
            .jsonObject
            .filterKeys { it != "200" }
            .values
            .forEach { response ->
                assertEquals(
                    setOf("X-Request-ID"),
                    response.jsonObject
                        .getValue("headers")
                        .jsonObject.keys,
                )
                assertSchemaReference(
                    response
                        .jsonObject
                        .getValue("content")
                        .jsonObject
                        .getValue("application/json")
                        .jsonObject,
                    "ApiErrorEnvelopeV1",
                )
            }
    }

    private fun assertExamples(
        get: JsonObject,
        put: JsonObject,
    ) {
        listOf(get, put).forEach { operation ->
            val courseId =
                operation
                    .getValue("parameters")
                    .jsonArray
                    .map { it.jsonObject }
                    .single { it.getValue("name").jsonPrimitive.content == "courseId" }
            assertEquals(
                123,
                courseId
                    .getValue("example")
                    .jsonPrimitive.content
                    .toInt(),
            )

            val document =
                Json.decodeFromJsonElement<CourseSettingsDocumentV1>(
                    responseMediaType(successResponse(operation)).getValue("example"),
                )
            assertEquals(4, document.revision)
            assertEquals(123, document.courseId)
            assertEquals("programming-1", document.slug)
            assertEquals(listOf("english"), document.visibleTagSlugs)

            val successHeaders = successResponse(operation).getValue("headers").jsonObject
            assertEquals(
                "\"4\"",
                successHeaders
                    .getValue("ETag")
                    .jsonObject
                    .getValue("example")
                    .jsonPrimitive.content,
            )
            assertEquals(
                EXAMPLE_REQUEST_ID,
                successHeaders
                    .getValue("X-Request-ID")
                    .jsonObject
                    .getValue("example")
                    .jsonPrimitive.content,
            )

            operation
                .getValue("responses")
                .jsonObject
                .filterKeys { it != "200" }
                .forEach { (status, response) ->
                    val example =
                        Json.decodeFromJsonElement<ApiErrorEnvelopeV1>(
                            responseMediaType(response.jsonObject).getValue("example"),
                        )
                    assertEquals(EXAMPLE_ERROR_CODES.getValue(status), example.error.code)
                    assertEquals(EXAMPLE_REQUEST_ID, example.error.requestId)
                }
        }

        val update =
            Json.decodeFromJsonElement<CourseSettingsUpdateV1>(
                put
                    .getValue("requestBody")
                    .jsonObject
                    .getValue("content")
                    .jsonObject
                    .getValue("application/json")
                    .jsonObject
                    .getValue("example"),
            )
        assertEquals("programming-1", update.slug)
        assertEquals(listOf("en", "fi"), update.languages)
        assertEquals(listOf(10001L), update.manualGradingExercises)

        val ifMatch =
            put
                .getValue("parameters")
                .jsonArray
                .map { it.jsonObject }
                .single { it.getValue("name").jsonPrimitive.content == "If-Match" }
        assertEquals("\"4\"", ifMatch.getValue("example").jsonPrimitive.content)
    }

    private fun assertSchemaReference(
        mediaType: JsonObject,
        component: String,
    ) {
        assertEquals(
            "#/components/schemas/$component",
            mediaType
                .getValue("schema")
                .jsonObject
                .getValue($$"$ref")
                .jsonPrimitive.content,
        )
    }

    private companion object {
        const val EXAMPLE_REQUEST_ID = "9cb32531-bab4-4e8e-8887-30dd0d170945"
        val GET_STATUSES = setOf("200", "400", "401", "403", "404", "500", "502")
        val PUT_STATUSES = GET_STATUSES + setOf("409", "412", "413", "415", "428")
        val EXAMPLE_ERROR_CODES =
            mapOf(
                "400" to "validation_failed",
                "401" to "invalid_token",
                "403" to "forbidden",
                "404" to "not_found",
                "409" to "manual_grading_exercise_conflict",
                "412" to "revision_conflict",
                "413" to "payload_too_large",
                "415" to "unsupported_media_type",
                "428" to "precondition_required",
                "500" to "internal",
                "502" to "aplus_unavailable",
            )
    }
}
