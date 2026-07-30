package fi.aalto.cs.hanami.http

import fi.aalto.cs.hanami.grading.MAX_GRADING_CURSOR_CHARS
import fi.aalto.cs.hanami.grading.MAX_GRADING_PAGE_SIZE
import fi.aalto.cs.hanami.grading.MAX_GRADING_SEARCH_CHARS
import fi.aalto.cs.hanami.validation.JAVASCRIPT_MAX_SAFE_INTEGER
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private const val GRADING_PATH_PREFIX = "/internal/frontend/courses/{courseId}/grading"
private const val GRADING_ASSIGNMENTS_PATH = "$GRADING_PATH_PREFIX/assignments"
private const val GRADING_QUEUE_PATH = "$GRADING_PATH_PREFIX/{exerciseId}/queue"

internal fun normalizeGradingQueryParameter(
    path: String,
    name: String?,
    parameter: JsonObject,
): JsonObject? {
    if (parameter["in"] != JsonPrimitive("query")) return null
    val schema =
        when {
            name == "limit" && path.startsWith(GRADING_PATH_PREFIX) -> gradingPageLimitSchema()
            path == GRADING_QUEUE_PATH -> gradingQueueParameterSchema(name)
            path == GRADING_ASSIGNMENTS_PATH -> assignmentOverviewParameterSchema(name)
            else -> null
        }
    return schema?.let { JsonObject(parameter + ("schema" to it)) }
}

private fun gradingQueueParameterSchema(name: String?): JsonObject? =
    when (name) {
        "cursor" -> {
            stringSchema(maxLength = MAX_GRADING_CURSOR_CHARS)
        }

        "search" -> {
            stringSchema(maxLength = MAX_GRADING_SEARCH_CHARS)
        }

        "assignee" -> {
            stringSchema(
                pattern = "^(?:all|unassigned|[1-9][0-9]{0,15})$",
                maxLength = 16,
            )
        }

        "status" -> {
            stringEnumSchema("ALL", "NOT_STARTED", "DRAFT", "READY", "SENT")
        }

        "sort" -> {
            stringEnumSchema(
                "students",
                "submission",
                "points",
                "assignee",
                "status",
                "student-id",
            )
        }

        "direction" -> {
            stringEnumSchema("asc", "desc")
        }

        "anchorStudentId" -> {
            JsonObject(
                mapOf(
                    "type" to JsonPrimitive("integer"),
                    "format" to JsonPrimitive("int64"),
                    "minimum" to JsonPrimitive(1),
                    "maximum" to JsonPrimitive(JAVASCRIPT_MAX_SAFE_INTEGER),
                ),
            )
        }

        "scope" -> {
            stringEnumSchema("all", "workspace")
        }

        else -> {
            null
        }
    }

private fun assignmentOverviewParameterSchema(name: String?): JsonObject? =
    when (name) {
        "assignee" -> stringEnumSchema("me", "all")
        "search" -> stringSchema(maxLength = MAX_GRADING_SEARCH_CHARS)
        "status" -> stringEnumSchema("ALL", "NOT_STARTED", "DRAFT", "READY", "SENT")
        "cursor" -> stringSchema(maxLength = MAX_GRADING_CURSOR_CHARS)
        else -> null
    }

private fun gradingPageLimitSchema(): JsonObject =
    JsonObject(
        mapOf(
            "type" to JsonPrimitive("integer"),
            "minimum" to JsonPrimitive(1),
            "maximum" to JsonPrimitive(MAX_GRADING_PAGE_SIZE),
        ),
    )

private fun stringEnumSchema(vararg values: String): JsonObject =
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
