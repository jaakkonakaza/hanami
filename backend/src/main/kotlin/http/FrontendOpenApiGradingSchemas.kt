package fi.aalto.cs.hanami.http

import fi.aalto.cs.hanami.aplus.AplusSubmissionLimits
import fi.aalto.cs.hanami.courses.CourseConfigurationValidator
import fi.aalto.cs.hanami.courses.CourseStructureLimits
import fi.aalto.cs.hanami.courses.StudentRosterLimits
import fi.aalto.cs.hanami.grading.MAX_GRADING_CURSOR_CHARS
import fi.aalto.cs.hanami.grading.MAX_GRADING_OVERVIEW_EXERCISES
import fi.aalto.cs.hanami.grading.MAX_GRADING_OVERVIEW_WORKLOADS
import fi.aalto.cs.hanami.grading.MAX_GRADING_PAGE_SIZE
import fi.aalto.cs.hanami.grading.MAX_GRADING_POINTS
import fi.aalto.cs.hanami.grading.MAX_GRADING_QUERY_ENTRIES
import fi.aalto.cs.hanami.grading.MAX_RUBRIC_TITLE_CHARS
import fi.aalto.cs.hanami.validation.JAVASCRIPT_MAX_SAFE_INTEGER
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

private const val OPEN_API_SCHEMA_REFERENCE = $$"$ref"

internal fun refineFrontendGradingSchemas(schemas: MutableMap<String, JsonElement>) {
    listOf(
        "AssignmentOverviewEntry",
        "AssignmentOverviewPage",
        "GradingQueueEntry",
        "GradingQueueEntry.Member",
        "GradingQueue",
    ).forEach { schemas.requireAllProperties(it) }

    schemas.replaceProperties(
        "AssignmentOverviewEntry",
        mapOf(
            "exerciseId" to positiveSafeIntegerSchema(),
            "exerciseTitle" to stringSchema(minLength = 1, maxLength = MAX_RUBRIC_TITLE_CHARS),
            "studentId" to positiveSafeIntegerSchema(),
            "fullName" to nullableStringSchema(maxLength = StudentRosterLimits.MAX_FULL_NAME_CHARS),
            "languageTags" to languageTagsSchema(),
            "assigneeUserId" to positiveSafeIntegerSchema(),
            "assessmentStatus" to nullableStringEnumSchema("DRAFT", "READY", "SENT"),
        ),
    )
    schemas.replaceProperties(
        "AssignmentOverviewPage",
        mapOf(
            "items" to referenceArraySchema("AssignmentOverviewEntry", MAX_GRADING_PAGE_SIZE),
            "total" to boundedCountSchema(),
            "previousCursor" to nullableStringSchema(maxLength = MAX_GRADING_CURSOR_CHARS),
            "nextCursor" to nullableStringSchema(maxLength = MAX_GRADING_CURSOR_CHARS),
        ),
    )
    schemas.replaceProperties(
        "GradingQueueEntry",
        mapOf(
            "studentId" to positiveSafeIntegerSchema(),
            "submissionId" to nullablePositiveSafeIntegerSchema(),
            "submissionTime" to
                nullableStringSchema(maxLength = CourseStructureLimits.MAX_SUBMISSION_TIMESTAMP_CHARS),
            "autoGrade" to nullablePointsSchema(),
            "submissionTags" to tagSlugsSchema(),
            "languageTags" to languageTagsSchema(),
            "claimedTagSlugs" to tagSlugsSchema(),
            "assessmentStatus" to nullableStringEnumSchema("DRAFT", "READY", "SENT"),
            "assessmentPoints" to nullablePointsSchema(),
            "graderUserId" to nullablePositiveSafeIntegerSchema(),
            "members" to
                referenceArraySchema(
                    "GradingQueueEntry.Member",
                    AplusSubmissionLimits.MAX_SUBMITTERS,
                    minItems = 1,
                ),
            "assigneeUserId" to nullablePositiveSafeIntegerSchema(),
        ),
    )
    schemas.replaceProperties(
        "GradingQueueEntry.Member",
        mapOf(
            "id" to positiveSafeIntegerSchema(),
            "fullName" to nullableStringSchema(maxLength = StudentRosterLimits.MAX_FULL_NAME_CHARS),
        ),
    )
    schemas.replaceProperties(
        "GradingQueue",
        mapOf(
            "exerciseId" to positiveSafeIntegerSchema(),
            "exerciseName" to
                stringSchema(
                    minLength = 1,
                    maxLength = CourseStructureLimits.MAX_EXERCISE_NAME_CHARS,
                ),
            "exerciseMaxPoints" to pointsSchema(),
            "entries" to referenceArraySchema("GradingQueueEntry", MAX_GRADING_PAGE_SIZE),
            "filteredTotal" to boundedCountSchema(),
            "graderUserIds" to
                arraySchema(
                    positiveSafeIntegerSchema(),
                    maxItems = MAX_GRADING_QUERY_ENTRIES,
                    uniqueItems = true,
                ),
            "previousCursor" to nullableStringSchema(maxLength = MAX_GRADING_CURSOR_CHARS),
            "nextCursor" to nullableStringSchema(maxLength = MAX_GRADING_CURSOR_CHARS),
        ),
    )
    schemas.replaceProperties(
        "GradingQueueSummary",
        listOf("total", "unassigned", "draft", "ready", "sent").associateWith {
            boundedCountSchema()
        },
    )
    schemas.replaceProperties(
        "GradingExerciseSummary",
        listOf("assigned", "notStarted", "draft", "ready", "sent", "graders")
            .associateWith { boundedCountSchema() } +
            ("exerciseId" to positiveSafeIntegerSchema()),
    )
    schemas.replaceProperties(
        "GraderExerciseWorkload",
        listOf("count", "notStarted", "draft", "ready", "sent")
            .associateWith { boundedCountSchema() } +
            mapOf(
                "userId" to positiveSafeIntegerSchema(),
                "exerciseId" to positiveSafeIntegerSchema(),
            ),
    )
    schemas.replaceProperties(
        "GradingOverviewSummary",
        listOf("assigned", "notStarted", "draft", "ready", "sent").associateWith {
            boundedCountSchema()
        },
    )
    schemas.replaceProperties(
        "GradingOverviewSnapshot",
        mapOf(
            "exercises" to
                referenceArraySchema(
                    "GradingExerciseSummary",
                    MAX_GRADING_OVERVIEW_EXERCISES,
                ),
            "workloads" to
                referenceArraySchema(
                    "GraderExerciseWorkload",
                    MAX_GRADING_OVERVIEW_WORKLOADS,
                ),
        ),
    )
}

private fun MutableMap<String, JsonElement>.requireAllProperties(schemaName: String) {
    val schema = getValue(schemaName).jsonObject
    val fields = schema.getValue("properties").jsonObject.keys
    this[schemaName] = JsonObject(schema + ("required" to JsonArray(fields.map(::JsonPrimitive))))
}

private fun MutableMap<String, JsonElement>.replaceProperties(
    schemaName: String,
    changes: Map<String, JsonObject>,
) {
    val schema = getValue(schemaName).jsonObject
    val properties = schema.getValue("properties").jsonObject.toMutableMap()
    properties.putAll(changes)
    this[schemaName] = JsonObject(schema + ("properties" to JsonObject(properties)))
}

private fun positiveSafeIntegerSchema(): JsonObject = integerSchema(minimum = 1, maximum = JAVASCRIPT_MAX_SAFE_INTEGER)

private fun nullablePositiveSafeIntegerSchema(): JsonObject = nullableIntegerSchema(minimum = 1, maximum = JAVASCRIPT_MAX_SAFE_INTEGER)

private fun pointsSchema(): JsonObject = integerSchema(minimum = 0, maximum = MAX_GRADING_POINTS.toLong())

private fun nullablePointsSchema(): JsonObject = nullableIntegerSchema(minimum = 0, maximum = MAX_GRADING_POINTS.toLong())

private fun boundedCountSchema(): JsonObject = integerSchema(minimum = 0, maximum = MAX_GRADING_QUERY_ENTRIES.toLong())

private fun languageTagsSchema(): JsonObject =
    arraySchema(
        stringSchema(pattern = CourseConfigurationValidator.LANGUAGE_SLUG.pattern),
        maxItems = CourseConfigurationValidator.MAX_LANGUAGES,
        uniqueItems = true,
    )

private fun tagSlugsSchema(): JsonObject =
    arraySchema(
        stringSchema(
            pattern = CourseConfigurationValidator.TAG_SLUG.pattern,
            maxLength = CourseConfigurationValidator.MAX_TAG_SLUG_CHARS,
        ),
        maxItems = CourseConfigurationValidator.MAX_TAGS,
        uniqueItems = true,
    )

private fun referenceArraySchema(
    schemaName: String,
    maxItems: Int,
    minItems: Int? = null,
): JsonObject =
    arraySchema(
        JsonObject(
            mapOf(
                OPEN_API_SCHEMA_REFERENCE to JsonPrimitive("#/components/schemas/$schemaName"),
            ),
        ),
        maxItems = maxItems,
        minItems = minItems,
    )

private fun arraySchema(
    items: JsonObject,
    maxItems: Int,
    minItems: Int? = null,
    uniqueItems: Boolean = false,
): JsonObject =
    JsonObject(
        buildMap {
            put("type", JsonPrimitive("array"))
            put("items", items)
            put("maxItems", JsonPrimitive(maxItems))
            minItems?.let { put("minItems", JsonPrimitive(it)) }
            if (uniqueItems) put("uniqueItems", JsonPrimitive(true))
        },
    )

private fun stringSchema(
    minLength: Int? = null,
    maxLength: Int? = null,
    pattern: String? = null,
): JsonObject =
    JsonObject(
        buildMap {
            put("type", JsonPrimitive("string"))
            minLength?.let { put("minLength", JsonPrimitive(it)) }
            maxLength?.let { put("maxLength", JsonPrimitive(it)) }
            pattern?.let { put("pattern", JsonPrimitive(it)) }
        },
    )

private fun nullableStringSchema(maxLength: Int): JsonObject =
    JsonObject(
        stringSchema(maxLength = maxLength) +
            ("type" to JsonArray(listOf(JsonPrimitive("string"), JsonPrimitive("null")))),
    )

private fun nullableStringEnumSchema(vararg values: String): JsonObject =
    JsonObject(
        mapOf(
            "type" to JsonArray(listOf(JsonPrimitive("string"), JsonPrimitive("null"))),
            "enum" to JsonArray(values.map(::JsonPrimitive) + JsonNull),
        ),
    )

private fun integerSchema(
    minimum: Long,
    maximum: Long,
): JsonObject =
    JsonObject(
        mapOf(
            "type" to JsonPrimitive("integer"),
            "format" to JsonPrimitive("int64"),
            "minimum" to JsonPrimitive(minimum),
            "maximum" to JsonPrimitive(maximum),
        ),
    )

private fun nullableIntegerSchema(
    minimum: Long,
    maximum: Long,
): JsonObject =
    JsonObject(
        integerSchema(minimum, maximum) +
            ("type" to JsonArray(listOf(JsonPrimitive("integer"), JsonPrimitive("null")))),
    )
