package fi.aalto.cs.hanami.http

import fi.aalto.cs.hanami.codequestions.CodeQuestionLimits
import fi.aalto.cs.hanami.courses.CourseConfigurationValidator
import fi.aalto.cs.hanami.courses.MAX_COURSE_PAGE_SIZE
import fi.aalto.cs.hanami.courses.MAX_COURSE_SEARCH_CHARS
import fi.aalto.cs.hanami.courses.MAX_STUDENT_SEARCH_PAGE_SIZE
import fi.aalto.cs.hanami.courses.MAX_STUDENT_SEARCH_QUERY_CHARS
import fi.aalto.cs.hanami.courses.MAX_STUDENT_SEARCH_TAGS
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

private const val STUDENT_SEARCH_PATH = "/internal/frontend/courses/{courseId}/students"
private const val POSITIVE_CURSOR_PATTERN = "^[1-9][0-9]{0,15}$"
private const val MAX_POSITIVE_CURSOR_CHARS = 16
private const val DEFAULT_PAGE_LIMIT = 1_000
private const val CODE_QUESTION_PAGE_LIMIT = 100

private val hiddenParameters = setOf("Authorization", "Content-Type", FRONTEND_SERVICE_HEADER)
private val positiveLongPathParameters = setOf("courseId", "exerciseId", "studentId", "submissionId", "week")
private val codeQuestionSortFields = listOf("question", "files", "questions", "expires")
private val sortDirections = listOf("asc", "desc")
private val courseDiscoveryPaths =
    setOf(
        "/internal/frontend/courses",
        "/internal/frontend/courses/all",
        "/internal/frontend/course-configurations",
    )

internal fun normalizeParameters(
    path: String,
    operation: MutableMap<String, JsonElement>,
) {
    val parameters = operation["parameters"]?.jsonArray ?: return
    val normalized = parameters.mapNotNull { normalizeParameter(path, it) }
    if (normalized.isEmpty()) {
        operation.remove("parameters")
    } else {
        operation["parameters"] = JsonArray(normalized)
    }
}

private fun normalizeParameter(
    path: String,
    parameterElement: JsonElement,
): JsonElement? {
    val parameter = parameterElement.jsonObject
    val name = (parameter["name"] as? JsonPrimitive)?.content
    if (name in hiddenParameters) return null
    return normalizeGradingQueryParameter(path, name, parameter)
        ?: normalizePositiveLongPathParameter(name, parameter)
        ?: normalizePageLimitParameter(path, name, parameter)
        ?: normalizeCourseDiscoveryParameter(path, name, parameter)
        ?: normalizeStudentSearchParameter(path, name, parameter)
        ?: normalizeCodeQuestionParameter(path, name, parameter)
        ?: normalizeGeneratedIdPathParameter(path, name, parameter)
        ?: parameterElement
}

private fun normalizePositiveLongPathParameter(
    name: String?,
    parameter: JsonObject,
): JsonObject? {
    if (!parameter.isIn("path") || name !in positiveLongPathParameters) return null
    return parameter.withSchema(
        JsonObject(
            mapOf(
                "type" to JsonPrimitive("integer"),
                "format" to JsonPrimitive("int64"),
                "minimum" to JsonPrimitive(1),
            ),
        ),
    )
}

private fun normalizePageLimitParameter(
    path: String,
    name: String?,
    parameter: JsonObject,
): JsonObject? {
    if (!parameter.isIn("query") || name != "limit") return null
    val maximum =
        when {
            path == STUDENT_SEARCH_PATH -> MAX_STUDENT_SEARCH_PAGE_SIZE
            path in courseDiscoveryPaths -> MAX_COURSE_PAGE_SIZE
            path.endsWith("/code-questions") -> CODE_QUESTION_PAGE_LIMIT
            else -> DEFAULT_PAGE_LIMIT
        }
    return parameter.withSchema(
        JsonObject(
            mapOf(
                "type" to JsonPrimitive("integer"),
                "minimum" to JsonPrimitive(1),
                "maximum" to JsonPrimitive(maximum),
            ),
        ),
    )
}

private fun normalizeCourseDiscoveryParameter(
    path: String,
    name: String?,
    parameter: JsonObject,
): JsonObject? {
    if (path !in courseDiscoveryPaths || !parameter.isIn("query")) return null
    val schema =
        when (name) {
            "cursor" -> positiveCursorSchema()
            "q" -> stringSchema(maxLength = MAX_COURSE_SEARCH_CHARS)
            else -> null
        }
    return schema?.let(parameter::withSchema)
}

private fun normalizeStudentSearchParameter(
    path: String,
    name: String?,
    parameter: JsonObject,
): JsonObject? {
    if (path != STUDENT_SEARCH_PATH || !parameter.isIn("query")) return null
    val schema =
        when (name) {
            "cursor" -> positiveCursorSchema()
            "q" -> stringSchema(maxLength = MAX_STUDENT_SEARCH_QUERY_CHARS)
            "tag" -> studentTagSchema()
            else -> null
        }
    return schema?.let(parameter::withSchema)
}

private fun normalizeCodeQuestionParameter(
    path: String,
    name: String?,
    parameter: JsonObject,
): JsonObject? {
    if (!path.contains("/code-questions") || !parameter.isIn("query")) return null
    val schema =
        when {
            name == "cursor" -> {
                stringSchema(maxLength = CodeQuestionLimits.MAX_CURSOR_CHARS)
            }

            path.endsWith("/code-questions") && name == "search" -> {
                stringSchema(maxLength = CodeQuestionLimits.MAX_SEARCH_CHARS)
            }

            path.endsWith("/code-questions") && name == "sort" -> {
                stringEnumSchema(codeQuestionSortFields)
            }

            path.endsWith("/code-questions") && name == "direction" -> {
                stringEnumSchema(sortDirections)
            }

            else -> {
                null
            }
        }
    return schema?.let(parameter::withSchema)
}

private fun normalizeGeneratedIdPathParameter(
    path: String,
    name: String?,
    parameter: JsonObject,
): JsonObject? {
    if (!parameter.isIn("path")) return null
    val generatedId =
        name == "documentId" ||
            (path.contains("/code-questions") && name in setOf("requestId", "fileId"))
    return if (generatedId) parameter.withSchema(generatedIdSchema()) else null
}

private fun positiveCursorSchema(): JsonObject =
    stringSchema(
        pattern = POSITIVE_CURSOR_PATTERN,
        maxLength = MAX_POSITIVE_CURSOR_CHARS,
    )

private fun studentTagSchema(): JsonObject =
    JsonObject(
        mapOf(
            "type" to JsonPrimitive("array"),
            "maxItems" to JsonPrimitive(MAX_STUDENT_SEARCH_TAGS),
            "uniqueItems" to JsonPrimitive(true),
            "items" to stringSchema(pattern = CourseConfigurationValidator.TAG_SLUG.pattern),
        ),
    )

private fun stringEnumSchema(values: List<String>): JsonObject =
    JsonObject(
        mapOf(
            "type" to JsonPrimitive("string"),
            "enum" to JsonArray(values.map(::JsonPrimitive)),
        ),
    )

private fun stringSchema(
    pattern: String? = null,
    maxLength: Int? = null,
): JsonObject =
    JsonObject(
        buildMap {
            put("type", JsonPrimitive("string"))
            pattern?.let { put("pattern", JsonPrimitive(it)) }
            maxLength?.let { put("maxLength", JsonPrimitive(it)) }
        },
    )

private fun JsonObject.isIn(location: String): Boolean = this["in"] == JsonPrimitive(location)

private fun JsonObject.withSchema(schema: JsonObject): JsonObject = JsonObject(this + ("schema" to schema))
