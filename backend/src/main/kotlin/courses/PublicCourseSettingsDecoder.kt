package fi.aalto.cs.hanami.courses

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.callid.callId
import io.ktor.server.request.contentType
import io.ktor.server.request.path
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.MissingFieldException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

private val publicApiJson = Json { ignoreUnknownKeys = false }

internal fun ApplicationCall.isPublicApiV1(): Boolean = request.path().startsWith("/api/v1/")

internal suspend fun ApplicationCall.respondApiV1Error(
    status: HttpStatusCode,
    code: String,
    message: String,
    issues: List<ApiIssueV1> = emptyList(),
) {
    respond(status, ApiErrorEnvelopeV1(ApiErrorV1(code, message, requireNotNull(callId), issues)))
}

private val rootFields =
    setOf(
        "schemaVersion",
        "slug",
        "name",
        "languages",
        "highlightLanguages",
        "courseConfigUrl",
        "templates",
        "listed",
        "visibleTagSlugs",
        "graders",
        "manualGradingExercises",
    )
private val templateFields = setOf("automaticExtensions", "extensions", "excludedPathSegments")
private val graderFields = setOf("userId", "languages", "feedbackTags", "gradingTags", "username", "fullName", "email", "role")

private fun unknownFieldIssues(element: JsonElement): List<ApiIssueV1> {
    val root = element as? JsonObject ?: return emptyList()
    val issues = mutableListOf<ApiIssueV1>()

    fun inspect(
        value: JsonObject,
        allowed: Set<String>,
        path: String,
    ) {
        for (field in value.keys - allowed) issues += ApiIssueV1("$path.$field", "unknown_field", "Unknown field")
    }
    inspect(root, rootFields, "$")
    (root["templates"] as? JsonObject)?.let { inspect(it, templateFields, "$.templates") }
    (root["graders"] as? JsonArray)?.forEachIndexed { index, grader ->
        (grader as? JsonObject)?.let { inspect(it, graderFields, "$.graders[$index]") }
    }
    return issues
}

private val decodingPath = Regex("(?:at path|path): (\\$[^\\r\\n]*)")

@OptIn(ExperimentalSerializationApi::class)
private fun decodingIssue(error: SerializationException): ApiIssueV1 {
    val missingField = (error as? MissingFieldException)?.missingFields?.firstOrNull()
    val path =
        missingField?.let { "$.$it" }
            ?: decodingPath
                .find(error.message.orEmpty())
                ?.groupValues
                ?.get(1)
                ?.trim()
                ?.trimEnd('.') ?: "$"
    val code = if ("missing" in error.message.orEmpty().lowercase()) "missing_field" else "invalid_type"
    val message = if (code == "missing_field") "Required field is missing" else "Value has the wrong type"
    return ApiIssueV1(path, code, message)
}

internal suspend fun ApplicationCall.receiveSettingsUpdate(): CourseSettingsUpdateV1? {
    if (!request.contentType().withoutParameters().match(ContentType.Application.Json)) {
        respondApiV1Error(
            HttpStatusCode.UnsupportedMediaType,
            "unsupported_media_type",
            "Content-Type must be application/json",
        )
        return null
    }
    val element =
        try {
            publicApiJson.parseToJsonElement(receiveText())
        } catch (_: SerializationException) {
            respondApiV1Error(
                HttpStatusCode.BadRequest,
                "invalid_json",
                "Request body is not valid JSON",
                listOf(ApiIssueV1("$", "invalid_json", "Malformed JSON")),
            )
            return null
        }
    val unknown = unknownFieldIssues(element)
    if (unknown.isNotEmpty()) {
        respondApiV1Error(HttpStatusCode.BadRequest, "validation_failed", "Request validation failed", unknown)
        return null
    }
    return try {
        publicApiJson.decodeFromJsonElement<CourseSettingsUpdateV1>(element)
    } catch (error: SerializationException) {
        respondApiV1Error(
            HttpStatusCode.BadRequest,
            "validation_failed",
            "Request validation failed",
            listOf(decodingIssue(error)),
        )
        null
    }
}
