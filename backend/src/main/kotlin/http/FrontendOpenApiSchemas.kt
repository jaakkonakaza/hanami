package fi.aalto.cs.hanami.http

import fi.aalto.cs.hanami.codequestions.CodeQuestionLimits
import fi.aalto.cs.hanami.content.MAX_FEEDBACK_HTML_LENGTH
import fi.aalto.cs.hanami.feedback.MAX_DOCUMENT_TITLE_CHARS
import fi.aalto.cs.hanami.grading.ANNOTATION_TONES
import fi.aalto.cs.hanami.grading.SourceExcerpt
import fi.aalto.cs.hanami.ids.HanamiIds
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private const val OPEN_API_REFERENCE = $$"$ref"

internal fun frontendSchemas(value: JsonElement?): JsonObject {
    val schemas = value?.jsonObject.orEmpty().toMutableMap()
    schemas.remove("JsonElement")
    val versionedCourseConfiguration = schemas.getValue("VersionedCourseConfiguration").jsonObject
    val required =
        versionedCourseConfiguration["required"]?.jsonArray.orEmpty().mapTo(linkedSetOf()) {
            it.jsonPrimitive.content
        }
    required += setOf("courseConfigUrl", "ltiLoginUrl")
    schemas["VersionedCourseConfiguration"] =
        JsonObject(versionedCourseConfiguration + ("required" to JsonArray(required.map(::JsonPrimitive))))
    refineFrontendSchemas(schemas)
    return JsonObject(schemas)
}

private fun refineFrontendSchemas(schemas: MutableMap<String, JsonElement>) {
    fun requireFields(
        schemaName: String,
        vararg fields: String,
    ) {
        val schema = schemas.getValue(schemaName).jsonObject
        val required = schema["required"]?.jsonArray.orEmpty().mapTo(linkedSetOf()) { it.jsonPrimitive.content }
        required += fields
        schemas[schemaName] = JsonObject(schema + ("required" to JsonArray(required.map(::JsonPrimitive))))
    }

    fun replaceProperties(
        schemaName: String,
        changes: Map<String, JsonObject>,
    ) {
        val schema = schemas.getValue(schemaName).jsonObject
        val properties = schema.getValue("properties").jsonObject.toMutableMap()
        properties.putAll(changes)
        schemas[schemaName] = JsonObject(schema + ("properties" to JsonObject(properties)))
    }

    requireFields("CodeQuestionSummary", "studentUsername", "studentName", "participantPageUrl")
    requireFields("CodeQuestionListResponse", "nextCursor")
    requireFields("RubricExerciseCatalogEntry", "rubric")
    requireFields("StaffDocumentSummary", "student")
    requireFields("StaffDocumentStudent", "username", "fullName", "participantPageUrl")
    listOf(
        "StaffDocumentPage",
        "StudentDocumentPage",
        "GradingAssignmentPage",
        "AssignmentOverviewPage",
        "GradingQueue",
    ).forEach { requireFields(it, "nextCursor") }
    mapOf(
        "StaffDocumentSummary" to listOf("id"),
        "StoredCommentBlock" to listOf("id"),
        "StoredFileBlock" to listOf("id"),
        "StoredCommentBlockDraft" to listOf("id"),
        "StoredFileBlockDraft" to listOf("id"),
        "StudentStoredCommentBlock" to listOf("id"),
        "StudentStoredFileBlock" to listOf("id"),
        "FileAnnotation" to listOf("id"),
        "FileAnnotationDraft" to listOf("id"),
        "StudentAnnotationView" to listOf("id"),
        "CreatedDocument" to listOf("id"),
        "StudentDocumentSummary" to listOf("id"),
        "StaffDocumentResponse" to listOf("id"),
        "StudentDocumentResponse" to listOf("id"),
        "Rubric.Category" to listOf("id"),
        "Rubric.Phrase" to listOf("id"),
        "StudentAssessmentView.CategoryView" to listOf("id"),
        "StudentAssessmentView.ItemView" to listOf("id"),
        "CreatedCodeQuestion" to listOf("id"),
        "CodeQuestionSummary" to listOf("id"),
        "CodeQuestionFileManifest" to listOf("id"),
        "CodeQuestionFileResponse" to listOf("id"),
    ).forEach { (schemaName, fields) ->
        replaceProperties(schemaName, fields.associateWith { generatedIdSchema() })
    }
    replaceProperties(
        "SendEmailBody",
        mapOf("documentId" to generatedIdSchema()),
    )
    replaceProperties(
        "FeedbackHtmlBody",
        mapOf(
            "feedbackHtml" to
                JsonObject(
                    mapOf(
                        "type" to JsonPrimitive("string"),
                        "maxLength" to JsonPrimitive(MAX_FEEDBACK_HTML_LENGTH),
                    ),
                ),
        ),
    )
    replaceProperties(
        "Assessment.GeneralItem",
        mapOf(
            "id" to generatedIdSchema(),
            "phraseId" to nullableGeneratedIdSchema(),
        ),
    )
    replaceProperties(
        "AssessmentItemDraft",
        mapOf(
            "id" to generatedIdSchema(),
            "phraseId" to nullableGeneratedIdSchema(),
        ),
    )
    val assessmentSelections =
        schemas
            .getValue("Assessment")
            .jsonObject
            .getValue("properties")
            .jsonObject
            .getValue("selections")
            .jsonObject
    replaceProperties(
        "Assessment",
        mapOf(
            "selections" to
                JsonObject(
                    assessmentSelections +
                        ("propertyNames" to generatedIdSchema()),
                ),
        ),
    )
    val assessmentDraftSelections =
        schemas
            .getValue("AssessmentDraft")
            .jsonObject
            .getValue("properties")
            .jsonObject
            .getValue("selections")
            .jsonObject
    replaceProperties(
        "AssessmentDraft",
        mapOf(
            "selections" to
                JsonObject(
                    assessmentDraftSelections +
                        ("propertyNames" to generatedIdSchema()),
                ),
        ),
    )
    refineAnnotationSchemas(schemas)
    replaceProperties(
        "CodeQuestionRegion",
        mapOf(
            "startLine" to integerSchema(1, CodeQuestionLimits.MAX_LINES_PER_FILE),
            "startColumn" to nullableIntegerSchema(1, CodeQuestionLimits.MAX_LINE_CHARS + 1),
            "endLine" to nullableIntegerSchema(1, CodeQuestionLimits.MAX_LINES_PER_FILE),
            "endColumn" to nullableIntegerSchema(1, CodeQuestionLimits.MAX_LINE_CHARS + 1),
        ),
    )
    replaceProperties(
        "CodeQuestionAnnotation",
        mapOf(
            "id" to generatedIdSchema(),
            "fileId" to generatedIdSchema(),
            "markdown" to
                JsonObject(
                    mapOf(
                        "type" to JsonPrimitive("string"),
                        "minLength" to JsonPrimitive(1),
                        "maxLength" to JsonPrimitive(CodeQuestionLimits.MAX_QUESTION_CHARS),
                    ),
                ),
        ),
    )
    replaceProperties(
        "UpdateCodeQuestionRequest",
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
                        "enum" to JsonArray(CodeQuestionLimits.retentionDays.sorted().map(::JsonPrimitive)),
                    ),
                ),
            "questions" to
                JsonObject(
                    mapOf(
                        "type" to JsonPrimitive("array"),
                        "maxItems" to JsonPrimitive(CodeQuestionLimits.MAX_QUESTIONS_PER_REQUEST),
                        "items" to
                            JsonObject(
                                mapOf(
                                    OPEN_API_REFERENCE to
                                        JsonPrimitive("#/components/schemas/CodeQuestionAnnotation"),
                                ),
                            ),
                    ),
                ),
        ),
    )
    refineFrontendGradingSchemas(schemas)
}

private fun refineAnnotationSchemas(schemas: MutableMap<String, JsonElement>) {
    listOf("FileAnnotation", "FileAnnotationDraft", "StudentAnnotationView").forEach { schemaName ->
        replaceSchemaProperties(
            schemas,
            schemaName,
            annotationProperties(schemas.getValue(schemaName).jsonObject),
        )
    }
    listOf(
        "StoredDocumentContract",
        "StoredDocumentDraft",
        "StudentStoredDocumentContract",
    ).forEach { schemaName ->
        replaceSchemaProperties(
            schemas,
            schemaName,
            mapOf(
                "title" to
                    JsonObject(
                        mapOf(
                            "type" to JsonPrimitive("string"),
                            "maxLength" to JsonPrimitive(MAX_DOCUMENT_TITLE_CHARS),
                        ),
                    ),
            ),
        )
    }
    replaceSchemaProperties(
        schemas,
        "AnnotationRegion",
        mapOf(
            "startLine" to integerSchema(1, Int.MAX_VALUE),
            "startColumn" to nullableIntegerSchema(1, Int.MAX_VALUE),
            "endLine" to nullableIntegerSchema(1, Int.MAX_VALUE),
            "endColumn" to nullableIntegerSchema(1, Int.MAX_VALUE),
        ),
    )
    replaceSchemaProperties(
        schemas,
        "SourceExcerpt",
        mapOf(
            "firstLine" to integerSchema(1, Int.MAX_VALUE),
            "text" to
                JsonObject(
                    mapOf(
                        "type" to JsonPrimitive("string"),
                        "minLength" to JsonPrimitive(1),
                        "maxLength" to JsonPrimitive(SourceExcerpt.MAX_STORED_CHARS),
                    ),
                ),
            "sourceLanguage" to
                JsonObject(
                    mapOf(
                        "type" to JsonArray(listOf(JsonPrimitive("string"), JsonPrimitive("null"))),
                        "maxLength" to JsonPrimitive(SourceExcerpt.MAX_SOURCE_LANGUAGE_CHARS),
                        "pattern" to JsonPrimitive(SourceExcerpt.SOURCE_LANGUAGE_PATTERN),
                    ),
                ),
        ),
    )
    listOf("Assessment", "AssessmentDraft", "StudentAssessmentView").forEach { schemaName ->
        val sourceExcerpts =
            schemas
                .getValue(schemaName)
                .jsonObject
                .getValue("properties")
                .jsonObject
                .getValue("sourceExcerpts")
                .jsonObject
        replaceSchemaProperties(
            schemas,
            schemaName,
            mapOf(
                "sourceExcerpts" to
                    JsonObject(
                        sourceExcerpts +
                            ("propertyNames" to generatedIdSchema()),
                    ),
            ),
        )
    }
}

private fun replaceSchemaProperties(
    schemas: MutableMap<String, JsonElement>,
    schemaName: String,
    changes: Map<String, JsonObject>,
) {
    val schema = schemas.getValue(schemaName).jsonObject
    val properties = schema.getValue("properties").jsonObject.toMutableMap()
    properties.putAll(changes)
    schemas[schemaName] = JsonObject(schema + ("properties" to JsonObject(properties)))
}

private fun annotationProperties(schema: JsonObject): Map<String, JsonObject> {
    val properties = schema.getValue("properties").jsonObject
    return mapOf(
        "id" to generatedIdSchema(),
        "categoryId" to nullableGeneratedIdSchema(),
        "phraseId" to nullableGeneratedIdSchema(),
        "tone" to
            JsonObject(
                properties.getValue("tone").jsonObject +
                    ("enum" to JsonArray(ANNOTATION_TONES.sorted().map(::JsonPrimitive))),
            ),
    )
}

internal fun generatedIdSchema(): JsonObject =
    JsonObject(
        mapOf(
            "type" to JsonPrimitive("string"),
            "minLength" to JsonPrimitive(HanamiIds.LENGTH),
            "maxLength" to JsonPrimitive(HanamiIds.LENGTH),
            "pattern" to JsonPrimitive(HanamiIds.PATTERN),
        ),
    )

private fun nullableGeneratedIdSchema(): JsonObject =
    JsonObject(
        generatedIdSchema() +
            ("type" to JsonArray(listOf(JsonPrimitive("string"), JsonPrimitive("null")))),
    )

private fun integerSchema(
    minimum: Int,
    maximum: Int? = null,
): JsonObject =
    JsonObject(
        buildMap {
            put("type", JsonPrimitive("integer"))
            put("minimum", JsonPrimitive(minimum))
            maximum?.let { put("maximum", JsonPrimitive(it)) }
        },
    )

private fun nullableIntegerSchema(
    minimum: Int,
    maximum: Int? = null,
): JsonObject =
    JsonObject(
        integerSchema(minimum, maximum) +
            ("type" to JsonArray(listOf(JsonPrimitive("integer"), JsonPrimitive("null")))),
    )
