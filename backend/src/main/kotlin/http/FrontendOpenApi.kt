package fi.aalto.cs.hanami.http

import fi.aalto.cs.hanami.codequestions.CodeQuestionLimits
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

private val methods = setOf("get", "put", "post", "delete", "patch", "head", "options", "trace")
private val json = Json { prettyPrint = true }
private const val OPEN_API_REFERENCE = $$"$ref"

internal fun finalizeFrontendOpenApi(document: String): String {
    val root = Json.parseToJsonElement(document).jsonObject
    val paths = root.getValue("paths").jsonObject
    val finalizedPaths =
        JsonObject(
            paths.mapValues { (path, pathElement) ->
                val pathItem = pathElement.jsonObject
                JsonObject(
                    pathItem.mapValues { (method, operationElement) ->
                        if (method !in methods) return@mapValues operationElement
                        val operation = operationElement.jsonObject.toMutableMap()
                        val operationId = operationId(method, path)
                        val metadata = codeQuestionOperations[method to path]
                        operation["operationId"] = JsonPrimitive(operationId)
                        operation["summary"] =
                            JsonPrimitive(metadata?.summary ?: operationSummary(operationId))
                        operation["tags"] = JsonArray(listOf(JsonPrimitive(featureTag(path))))
                        operation["security"] = security(method, path)
                        normalizeParameters(path, operation)
                        requireCodeQuestionRevision(metadata, operation)
                        addCodeQuestionUploadBody(metadata?.upload, operation)
                        requireRequestBody(operation)
                        operation["responses"] = responses(method, path, operation["requestBody"] != null, operation["responses"])
                        JsonObject(operation)
                    },
                )
            },
        )
    val components = root["components"]?.jsonObject.orEmpty().toMutableMap()
    components["schemas"] = frontendSchemas(components["schemas"])
    components["securitySchemes"] =
        JsonObject(
            mapOf(
                "frontendService" to frontendServiceSecurity(),
                "frontendSession" to
                    JsonObject(
                        mapOf(
                            "type" to JsonPrimitive("http"),
                            "scheme" to JsonPrimitive("bearer"),
                        ),
                    ),
            ),
        )
    val finalized =
        replaceJsonElementReferences(
            JsonObject(root + ("paths" to finalizedPaths) + ("components" to JsonObject(components))),
        ).jsonObject
    return json.encodeToString(
        JsonObject.serializer(),
        finalized,
    )
}

private fun requireCodeQuestionRevision(
    metadata: CodeQuestionOperation?,
    operation: MutableMap<String, JsonElement>,
) {
    if (metadata?.revisioned != true) return
    val parameters = operation["parameters"]?.jsonArray.orEmpty().toMutableList()
    val index =
        parameters.indexOfFirst {
            it.jsonObject["name"] == JsonPrimitive("If-Match")
        }
    if (index >= 0) {
        parameters[index] =
            JsonObject(
                parameters[index].jsonObject +
                    ("required" to JsonPrimitive(true)),
            )
    } else {
        parameters +=
            JsonObject(
                mapOf(
                    "name" to JsonPrimitive("If-Match"),
                    "in" to JsonPrimitive("header"),
                    "required" to JsonPrimitive(true),
                    "schema" to JsonObject(mapOf("type" to JsonPrimitive("string"))),
                ),
            )
    }
    operation["parameters"] =
        JsonArray(
            parameters,
        )
}

private fun addCodeQuestionUploadBody(
    upload: CodeQuestionUpload?,
    operation: MutableMap<String, JsonElement>,
) {
    if (upload == null) return
    val filesProperty =
        JsonObject(
            mapOf(
                "type" to JsonPrimitive("array"),
                "minItems" to JsonPrimitive(1),
                "maxItems" to JsonPrimitive(CodeQuestionLimits.MAX_FILES_PER_REQUEST),
                "items" to
                    JsonObject(
                        mapOf(
                            "type" to JsonPrimitive("string"),
                            "format" to JsonPrimitive("binary"),
                        ),
                    ),
            ),
        )
    val properties =
        when (upload) {
            CodeQuestionUpload.CREATE -> {
                mapOf(
                    "title" to
                        JsonObject(
                            mapOf(
                                "type" to JsonPrimitive("string"),
                                "minLength" to JsonPrimitive(1),
                                "maxLength" to JsonPrimitive(CodeQuestionLimits.MAX_TITLE_CHARS),
                            ),
                        ),
                    "retentionDays" to
                        JsonObject(
                            mapOf(
                                "type" to JsonPrimitive("integer"),
                                "enum" to
                                    JsonArray(
                                        CodeQuestionLimits.retentionDays.sorted().map(::JsonPrimitive),
                                    ),
                            ),
                        ),
                    "files" to filesProperty,
                )
            }

            CodeQuestionUpload.FILES -> {
                mapOf("files" to filesProperty)
            }
        }
    val required =
        if (upload == CodeQuestionUpload.FILES) {
            listOf("files")
        } else {
            listOf("title", "retentionDays", "files")
        }
    operation["requestBody"] =
        JsonObject(
            mapOf(
                "content" to
                    JsonObject(
                        mapOf(
                            "multipart/form-data" to
                                JsonObject(
                                    mapOf(
                                        "schema" to
                                            JsonObject(
                                                mapOf(
                                                    "type" to JsonPrimitive("object"),
                                                    "required" to
                                                        JsonArray(
                                                            required.map(::JsonPrimitive),
                                                        ),
                                                    "properties" to JsonObject(properties),
                                                ),
                                            ),
                                    ),
                                ),
                        ),
                    ),
            ),
        )
}

private fun replaceJsonElementReferences(element: JsonElement): JsonElement =
    when (element) {
        is JsonObject -> {
            if (element[OPEN_API_REFERENCE] == JsonPrimitive("#/components/schemas/JsonElement")) {
                JsonPrimitive(true)
            } else {
                JsonObject(element.mapValues { (_, value) -> replaceJsonElementReferences(value) })
            }
        }

        is JsonArray -> {
            JsonArray(element.map(::replaceJsonElementReferences))
        }

        else -> {
            element
        }
    }

private fun errorSchemaReference(): JsonObject = JsonObject(mapOf(OPEN_API_REFERENCE to JsonPrimitive("#/components/schemas/ErrorBody")))

private fun requireRequestBody(operation: MutableMap<String, JsonElement>) {
    val requestBody = operation["requestBody"]?.jsonObject ?: return
    operation["requestBody"] = JsonObject(requestBody + ("required" to JsonPrimitive(true)))
}

private fun operationId(
    method: String,
    path: String,
): String {
    val words =
        path
            .removePrefix("/internal/frontend/")
            .split('/')
            .filter(String::isNotBlank)
            .flatMap { segment ->
                segment
                    .removePrefix("{")
                    .removeSuffix("}")
                    .split('-', '_')
            }
    return method + words.joinToString("") { word -> word.replaceFirstChar(Char::uppercase) }
}

private fun operationSummary(operationId: String): String =
    operationId
        .replace(Regex("([a-z0-9])([A-Z])")) { match ->
            "${match.groupValues[1]} ${match.groupValues[2]}"
        }.lowercase()
        .replace("courses course id", "course")
        .replace("course configurations course id", "course configuration")
        .replace("course id", "course")
        .replace("exercise id", "exercise")
        .replace("student id", "student")
        .replace("submission id", "submission")
        .replace("document id", "document")
        .replaceFirstChar(Char::uppercase)

private fun featureTag(path: String): String =
    when {
        path == "/internal/frontend/sessions" ||
            path == "/internal/frontend/session" ||
            path == "/internal/frontend/lti/nonces" -> "session"

        path.startsWith("/internal/frontend/preferences") -> "preferences"

        path.contains("/code-questions") -> "code-questions"

        path.startsWith("/internal/frontend/course-configurations") ||
            path.startsWith("/internal/frontend/courses/{courseId}/settings") -> "settings"

        path.contains("/submissions/") -> "submissions"

        path.contains("/grading/") || path.contains("/rubric") || path.contains("/assessments") -> "grading"

        path.contains("/documents") ||
            path.endsWith("/staff") ||
            path.endsWith("/email") -> "feedback"

        else -> "courses"
    }

private fun security(
    method: String,
    path: String,
): JsonArray {
    val schemes = mutableMapOf<String, JsonElement>("frontendService" to JsonArray(emptyList()))
    if (!isFrontendServiceOnly(method, path)) {
        schemes["frontendSession"] = JsonArray(emptyList())
    }
    return JsonArray(listOf(JsonObject(schemes)))
}

private fun responses(
    method: String,
    path: String,
    hasRequestBody: Boolean,
    value: JsonElement?,
): JsonObject {
    val responses = value?.jsonObject.orEmpty().toMutableMap()
    responses.putIfAbsent("401", errorResponse("Authentication failed"))
    responses.putIfAbsent("500", errorResponse("Internal server error"))
    if (hasRequestBody) {
        responses.putIfAbsent("400", errorResponse("Invalid request"))
        responses.putIfAbsent("413", errorResponse("Request body is too large"))
        responses.putIfAbsent("415", errorResponse("Unsupported media type"))
    }
    if (path == "/internal/frontend/lti/nonces") {
        responses.putIfAbsent("400", errorResponse("Invalid nonce or timestamp"))
        responses.putIfAbsent("409", errorResponse("Nonce has already been used"))
    }
    additionalResponseStatuses(method, path).forEach { status ->
        responses.putIfAbsent(status.toString(), errorResponse(statusDescription(status)))
    }
    return JsonObject(
        responses.mapValues { (status, response) ->
            normalizeResponse(status, response)
        },
    )
}

private fun additionalResponseStatuses(
    method: String,
    path: String,
): Set<Int> = pathResponseStatuses(path) + operationResponseStatuses(method, path)

private fun pathResponseStatuses(path: String): Set<Int> =
    buildSet {
        if (path.startsWith("/internal/frontend/courses/{courseId}")) {
            add(400)
            add(403)
            add(404)
        }
        if (
            path == "/internal/frontend/courses/by-slug/{slug}" ||
            path == "/internal/frontend/courses/all/{slug}"
        ) {
            add(400)
            add(404)
        }
        if (path.startsWith("/internal/frontend/course-configurations/{courseId}")) add(400)
        if (path in upstreamOperationPaths) add(502)
        if (path in submissionOperationPaths) add(503)
        if (path == "/internal/frontend/courses/{courseId}/grading/{exerciseId}/queue") add(422)
        if (path == "/internal/frontend/sessions") add(503)
        if (path == "/internal/frontend/courses/{courseId}/students/{studentId}/email") {
            add(409)
            add(503)
        }
    }

private fun operationResponseStatuses(
    method: String,
    path: String,
): Set<Int> =
    buildSet {
        if (method == "put" && path == ASSESSMENT_PATH) add(409)
        if (
            method == "post" &&
            path == "/internal/frontend/courses/{courseId}/grading/{exerciseId}/assignments/auto"
        ) {
            add(409)
        }
        if (method == "post" && path == ASSESSMENT_SEND_PATH) {
            add(409)
            add(503)
        }
        if (method == "patch" && path == "/internal/frontend/courses/{courseId}/settings") add(409)
        if (isCodeQuestionRevisionedWrite(method, path)) {
            add(412)
            add(428)
        }
        if (method == "post" && path in revisionedSettingsWrites) add(409)
        if (
            method == "post" &&
            path in
            setOf(
                "/internal/frontend/courses/{courseId}/settings/refresh",
                "/internal/frontend/courses/{courseId}/settings/templates/refresh",
            )
        ) {
            add(503)
        }
        if (method in setOf("put", "delete") && path == RUBRIC_PATH) {
            add(412)
            add(428)
        }
    }

private fun isCodeQuestionRevisionedWrite(
    method: String,
    path: String,
): Boolean = codeQuestionOperations[method to path]?.revisioned == true

private fun normalizeResponse(
    status: String,
    responseElement: JsonElement,
): JsonObject {
    val response = responseElement.jsonObject
    val numericStatus = status.toIntOrNull()
    val successful = numericStatus != null && numericStatus in 200..299
    val normalized =
        if (successful) {
            response.toMutableMap()
        } else {
            errorResponse(statusDescription(numericStatus ?: 500)).toMutableMap()
        }
    val headers =
        if (successful) {
            response["headers"]?.jsonObject.orEmpty().toMutableMap()
        } else {
            mutableMapOf()
        }
    headers["X-Request-ID"] = requestIdHeader()
    normalized["headers"] =
        JsonObject(
            headers.mapValues { (name, header) ->
                if (successful && name in stringResponseHeaders) typedStringHeader(header) else header
            },
        )
    return JsonObject(normalized)
}

private fun typedStringHeader(value: JsonElement): JsonObject =
    JsonObject(
        value.jsonObject - "content" +
            mapOf(
                "required" to JsonPrimitive(true),
                "schema" to JsonObject(mapOf("type" to JsonPrimitive("string"))),
            ),
    )

private fun requestIdHeader(): JsonObject =
    JsonObject(
        mapOf(
            "description" to JsonPrimitive("Correlation identifier"),
            "required" to JsonPrimitive(true),
            "schema" to JsonObject(mapOf("type" to JsonPrimitive("string"))),
        ),
    )

private fun statusDescription(status: Int): String =
    when (status) {
        400 -> "Invalid request"
        401 -> "Authentication failed"
        403 -> "Access denied"
        404 -> "Resource not found"
        409 -> "State conflict"
        412 -> "Precondition failed"
        413 -> "Request body is too large"
        415 -> "Unsupported media type"
        422 -> "Request could not be processed"
        428 -> "Precondition required"
        500 -> "Internal server error"
        502 -> "Upstream service failed"
        503 -> "Service unavailable"
        else -> "Request failed"
    }

private fun errorResponse(description: String): JsonObject =
    JsonObject(
        mapOf(
            "description" to JsonPrimitive(description),
            "content" to
                JsonObject(
                    mapOf(
                        "application/json" to
                            JsonObject(
                                mapOf(
                                    "schema" to errorSchemaReference(),
                                ),
                            ),
                    ),
                ),
        ),
    )

private fun frontendServiceSecurity(): JsonObject =
    JsonObject(
        mapOf(
            "type" to JsonPrimitive("apiKey"),
            "in" to JsonPrimitive("header"),
            "name" to JsonPrimitive(FRONTEND_SERVICE_HEADER),
        ),
    )

private val stringResponseHeaders =
    setOf(
        "ETag",
        "X-Assessment-Revision",
        "X-Assessment-Rubric-Revision",
        "Content-Disposition",
        "X-Request-ID",
        "Cache-Status",
        "Cache-Control",
        "Location",
    )

private val revisionedSettingsWrites =
    setOf(
        "/internal/frontend/courses/{courseId}/settings/refresh",
        "/internal/frontend/courses/{courseId}/settings/import",
    )

private const val ASSESSMENT_PATH =
    "/internal/frontend/courses/{courseId}/grading/{exerciseId}/assessments/{studentId}"

private const val ASSESSMENT_SEND_PATH =
    "/internal/frontend/courses/{courseId}/grading/{exerciseId}/assessments/{studentId}/send"

private const val RUBRIC_PATH = "/internal/frontend/courses/{courseId}/rubrics/{exerciseId}"

private enum class CodeQuestionUpload {
    CREATE,
    FILES,
}

private data class CodeQuestionOperation(
    val summary: String,
    val revisioned: Boolean = false,
    val upload: CodeQuestionUpload? = null,
)

private val codeQuestionOperations =
    mapOf(
        ("post" to "/internal/frontend/courses/{courseId}/code-questions") to
            CodeQuestionOperation("Create a code question", upload = CodeQuestionUpload.CREATE),
        ("get" to "/internal/frontend/courses/{courseId}/code-questions") to
            CodeQuestionOperation("List course code questions"),
        ("get" to "/internal/frontend/courses/{courseId}/code-questions/mine") to
            CodeQuestionOperation("List the current student's code questions"),
        ("get" to "/internal/frontend/courses/{courseId}/code-questions/{requestId}") to
            CodeQuestionOperation("Get a code question"),
        ("put" to "/internal/frontend/courses/{courseId}/code-questions/{requestId}") to
            CodeQuestionOperation("Update a code question", revisioned = true),
        ("delete" to "/internal/frontend/courses/{courseId}/code-questions/{requestId}") to
            CodeQuestionOperation("Delete a code question", revisioned = true),
        ("get" to "/internal/frontend/courses/{courseId}/code-questions/{requestId}/files/{fileId}") to
            CodeQuestionOperation("Get a code question file"),
        ("post" to "/internal/frontend/courses/{courseId}/code-questions/{requestId}/files") to
            CodeQuestionOperation(
                "Add code question files",
                revisioned = true,
                upload = CodeQuestionUpload.FILES,
            ),
        ("delete" to "/internal/frontend/courses/{courseId}/code-questions/{requestId}/files/{fileId}") to
            CodeQuestionOperation("Delete a code question file", revisioned = true),
    )

private val submissionOperationPaths =
    setOf(
        "/internal/frontend/courses/{courseId}/grading/{exerciseId}/submissions/{submissionId}/content",
        "/internal/frontend/courses/{courseId}/grading/{exerciseId}/submissions/{submissionId}/archive",
        "/internal/frontend/courses/{courseId}/my/submissions/{submissionId}",
    )

private val upstreamOperationPaths =
    setOf(
        "/internal/frontend/sessions",
        "/internal/frontend/courses",
        "/internal/frontend/course-configurations",
        "/internal/frontend/course-configurations/{courseId}/draft-context",
        "/internal/frontend/course-configurations/{courseId}/grader-profile",
        "/internal/frontend/course-configurations/{courseId}/grader-profiles",
        "/internal/frontend/courses/{courseId}/settings",
        "/internal/frontend/courses/{courseId}/settings/refresh",
        "/internal/frontend/courses/{courseId}/settings/templates/refresh",
        "/internal/frontend/courses/{courseId}/settings/import",
        "/internal/frontend/courses/{courseId}/students",
        "/internal/frontend/courses/{courseId}/students/{studentId}",
        "/internal/frontend/courses/{courseId}/students/{studentId}/points",
        "/internal/frontend/courses/{courseId}/students/{studentId}/email",
        "/internal/frontend/courses/{courseId}/usertags",
        "/internal/frontend/courses/{courseId}/{lang}/snapshot",
        "/internal/frontend/courses/{courseId}/rubric-exercises",
        "/internal/frontend/courses/{courseId}/{lang}/students/{studentId}/best",
        "/internal/frontend/courses/{courseId}/staff",
        "/internal/frontend/courses/{courseId}/grading/assignments",
        "/internal/frontend/courses/{courseId}/grading/{exerciseId}/queue",
        "/internal/frontend/courses/{courseId}/grading/{exerciseId}/assignments/auto",
        "/internal/frontend/courses/{courseId}/grading/{exerciseId}/assessments/{studentId}/send",
        "/internal/frontend/courses/{courseId}/grading/{exerciseId}/submissions/{submissionId}/content",
        "/internal/frontend/courses/{courseId}/grading/{exerciseId}/submissions/{submissionId}/archive",
        "/internal/frontend/courses/{courseId}/my/submissions/{submissionId}",
    )
