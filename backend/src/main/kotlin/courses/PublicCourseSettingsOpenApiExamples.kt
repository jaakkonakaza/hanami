package fi.aalto.cs.hanami.courses

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToJsonElement

internal object PublicCourseSettingsOpenApiExamples {
    val courseId = JsonPrimitive(123)
    val revision = JsonPrimitive("\"4\"")
    val requestId = JsonPrimitive("9cb32531-bab4-4e8e-8887-30dd0d170945")

    private val json = Json { encodeDefaults = true }
    private val templates =
        CourseTemplateSettings(
            automaticExtensions = true,
            extensions = emptyList(),
            excludedPathSegments = listOf(".git", "build", "node_modules"),
        )
    private val graders =
        listOf(
            CourseGrader(
                userId = 456,
                languages = listOf("en"),
                feedbackTags = listOf("english"),
                gradingTags = listOf("group-a"),
            ),
        )

    val settingsUpdate: JsonElement =
        json.encodeToJsonElement(
            CourseSettingsUpdateV1(
                schemaVersion = 1,
                slug = "programming-1",
                name = "Programming 1",
                languages = listOf("en", "fi"),
                highlightLanguages = listOf("kotlin", "python"),
                courseConfigUrl = "https://plus.example.edu/courses/123/configure/",
                templates = templates,
                listed = true,
                visibleTagSlugs = listOf("english"),
                graders = graders,
                manualGradingExercises = listOf(10001),
            ),
        )

    val settingsDocument: JsonElement =
        json.encodeToJsonElement(
            CourseSettingsDocumentV1(
                revision = 4,
                schemaVersion = 1,
                courseId = 123,
                slug = "programming-1",
                name = "Programming 1",
                languages = listOf("en", "fi"),
                highlightLanguages = listOf("kotlin", "python"),
                courseConfigUrl = "https://plus.example.edu/courses/123/configure/",
                templates = templates,
                listed = true,
                visibleTagSlugs = listOf("english"),
                graders = graders,
                manualGradingExercises = listOf(10001),
                tags =
                    listOf(
                        CourseTag("english", "English", "Feedback in English", "#2563eb", true),
                        CourseTag("group-a", "Group A", "Assigned to group A", "#f59e0b", false),
                    ),
                ltiLoginUrl = "https://hanami.example.edu/lti/launch/123",
            ),
        )

    fun error(status: String): JsonElement {
        val example: ApiErrorEnvelopeV1 =
            when (status) {
                "400" -> {
                    envelope(
                        "validation_failed",
                        "Request validation failed",
                        listOf(ApiIssueV1("$.visibleTagSlugs", "invalid_value", "visible tag is unknown")),
                    )
                }

                "401" -> {
                    envelope("invalid_token", "Authentication failed")
                }

                "403" -> {
                    envelope("forbidden", "Teacher access is required")
                }

                "404" -> {
                    envelope("not_found", "Course was not found")
                }

                "409" -> {
                    envelope(
                        "manual_grading_exercise_conflict",
                        "Manual grading exercise is already assigned to another course",
                    )
                }

                "412" -> {
                    envelope("revision_conflict", "Course settings changed since they were read")
                }

                "413" -> {
                    envelope("payload_too_large", "Request body exceeds 2 MB")
                }

                "415" -> {
                    envelope("unsupported_media_type", "Content-Type must be application/json")
                }

                "428" -> {
                    envelope("precondition_required", "If-Match is required")
                }

                "500" -> {
                    envelope("internal", "Internal server error")
                }

                "502" -> {
                    envelope("aplus_unavailable", "A+ is unavailable")
                }

                else -> {
                    kotlin.error("Public API response $status has no example")
                }
            }
        return json.encodeToJsonElement(example)
    }

    private fun envelope(
        code: String,
        message: String,
        issues: List<ApiIssueV1> = emptyList(),
    ) = ApiErrorEnvelopeV1(ApiErrorV1(code, message, requestId.content, issues))
}
