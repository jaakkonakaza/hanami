package fi.aalto.cs.hanami.http

import fi.aalto.cs.hanami.courses.PublicCourseSettingsOpenApiExamples
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private val publicOpenApiMethods = setOf("get", "put", "post", "delete", "patch", "head", "options", "trace")
private val publicOpenApiJson = Json { prettyPrint = true }

internal fun finalizePublicOpenApi(document: String): String {
    val root = Json.parseToJsonElement(document).jsonObject
    val paths =
        JsonObject(
            root.getValue("paths").jsonObject.mapValues { (_, pathElement) ->
                JsonObject(
                    pathElement.jsonObject.mapValues { (method, operationElement) ->
                        if (method !in publicOpenApiMethods) return@mapValues operationElement
                        finalizePublicOperation(operationElement.jsonObject)
                    },
                )
            },
        )
    val components = root["components"]?.jsonObject.orEmpty().toMutableMap()
    components["securitySchemes"] =
        JsonObject(
            mapOf(
                "aplusToken" to
                    JsonObject(
                        mapOf(
                            "type" to JsonPrimitive("apiKey"),
                            "in" to JsonPrimitive("header"),
                            "name" to JsonPrimitive("Authorization"),
                            "description" to JsonPrimitive("A+ API token in the form `Token <token>`"),
                        ),
                    ),
            ),
        )
    return publicOpenApiJson.encodeToString(
        JsonObject.serializer(),
        JsonObject(root + ("paths" to paths) + ("components" to JsonObject(components))),
    )
}

private fun finalizePublicOperation(operation: JsonObject): JsonObject {
    val normalized = operation.toMutableMap()
    normalized["summary"] =
        JsonPrimitive(
            when (operation["operationId"]?.jsonPrimitive?.content) {
                "getCourseSettings" -> "Get course settings"
                "replaceCourseSettings" -> "Replace course settings"
                else -> error("Public API operation is missing a summary")
            },
        )
    operation["parameters"]?.jsonArray?.let { parameters ->
        normalized["parameters"] =
            JsonArray(
                parameters.mapNotNull { parameterElement ->
                    val parameter = parameterElement.jsonObject
                    when (parameter["name"]?.jsonPrimitive?.content) {
                        "Authorization" -> {
                            null
                        }

                        "courseId" -> {
                            val schema = parameter.getValue("schema").jsonObject
                            JsonObject(
                                parameter +
                                    ("schema" to JsonObject(schema + ("minimum" to JsonPrimitive(1)))) +
                                    ("example" to PublicCourseSettingsOpenApiExamples.courseId),
                            )
                        }

                        "If-Match" -> {
                            JsonObject(parameter + ("example" to PublicCourseSettingsOpenApiExamples.revision))
                        }

                        else -> {
                            parameterElement
                        }
                    }
                },
            )
    }
    operation["requestBody"]?.jsonObject?.let { requestBody ->
        normalized["requestBody"] = withJsonExample(requestBody, PublicCourseSettingsOpenApiExamples.settingsUpdate)
    }
    operation["responses"]?.jsonObject?.let { responses ->
        normalized["responses"] =
            JsonObject(
                responses.mapValues { (status, responseElement) ->
                    val response = responseElement.jsonObject
                    val headers =
                        if (status == "200") {
                            response["headers"]?.jsonObject.orEmpty().toMutableMap()
                        } else {
                            mutableMapOf()
                        }
                    headers["ETag"]?.jsonObject?.let { etag ->
                        headers["ETag"] = JsonObject(etag + ("example" to PublicCourseSettingsOpenApiExamples.revision))
                    }
                    headers["X-Request-ID"] = requestIdHeader()
                    val normalizedResponse = JsonObject((response - "headers") + ("headers" to JsonObject(headers)))
                    val example =
                        if (status == "200") {
                            PublicCourseSettingsOpenApiExamples.settingsDocument
                        } else {
                            PublicCourseSettingsOpenApiExamples.error(status)
                        }
                    withJsonExample(normalizedResponse, example)
                },
            )
    }
    normalized["security"] =
        JsonArray(
            listOf(
                JsonObject(mapOf("aplusToken" to JsonArray(emptyList()))),
            ),
        )
    return JsonObject(normalized)
}

private fun withJsonExample(
    value: JsonObject,
    example: JsonElement,
): JsonObject {
    val content = value["content"]?.jsonObject ?: return value
    val mediaType = content["application/json"]?.jsonObject ?: return value
    return JsonObject(
        value +
            (
                "content" to
                    JsonObject(
                        content + ("application/json" to JsonObject(mediaType + ("example" to example))),
                    )
            ),
    )
}

private fun requestIdHeader(): JsonObject =
    JsonObject(
        mapOf(
            "description" to JsonPrimitive("Correlation identifier"),
            "required" to JsonPrimitive(true),
            "example" to PublicCourseSettingsOpenApiExamples.requestId,
            "schema" to JsonObject(mapOf("type" to JsonPrimitive("string"))),
        ),
    )
