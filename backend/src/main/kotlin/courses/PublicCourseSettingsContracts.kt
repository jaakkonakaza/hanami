package fi.aalto.cs.hanami.courses

import io.ktor.openapi.JsonSchema
import kotlinx.serialization.Serializable

@Serializable
data class ApiIssueV1(
    val path: String,
    val code: String,
    val message: String,
)

@Serializable
data class ApiErrorV1(
    val code: String,
    val message: String,
    val requestId: String,
    val issues: List<ApiIssueV1> = emptyList(),
)

@Serializable
data class ApiErrorEnvelopeV1(
    val error: ApiErrorV1,
)

@Serializable
data class CourseSettingsUpdateV1(
    @JsonSchema.Enum("1")
    val schemaVersion: Int,
    val slug: String,
    val name: String,
    val languages: List<String>,
    val highlightLanguages: List<String>,
    val courseConfigUrl: String? = null,
    val templates: CourseTemplateSettings,
    val listed: Boolean,
    val visibleTagSlugs: List<String>,
    val graders: List<CourseGrader>,
    val manualGradingExercises: List<Long>,
)

@Serializable
data class CourseSettingsDocumentV1(
    val revision: Long,
    @JsonSchema.Enum("1")
    val schemaVersion: Int,
    val courseId: Long,
    val slug: String,
    val name: String,
    val languages: List<String>,
    val highlightLanguages: List<String>,
    val courseConfigUrl: String? = null,
    val templates: CourseTemplateSettings,
    val listed: Boolean,
    val visibleTagSlugs: List<String>,
    val graders: List<CourseGrader>,
    val manualGradingExercises: List<Long>,
    val tags: List<CourseTag>,
    val ltiLoginUrl: String? = null,
)

internal fun CourseEntry.publicSettings() =
    CourseSettingsDocumentV1(
        revision = revision,
        schemaVersion = configuration.schemaVersion,
        courseId = id,
        slug = slug,
        name = name,
        languages = languages,
        highlightLanguages = highlightLanguages,
        courseConfigUrl = courseConfigUrl,
        templates = templates,
        listed = listed,
        visibleTagSlugs = visibleTagSlugs,
        graders = graders,
        manualGradingExercises = manualGradingExercises,
        tags = tags,
        ltiLoginUrl = ltiLoginUrl,
    )

internal fun CourseSettingsUpdateV1.configuration(current: CourseEntry) =
    CourseConfiguration(
        schemaVersion = schemaVersion,
        id = current.id,
        slug = slug,
        name = name,
        languages = languages,
        highlightLanguages = highlightLanguages,
        courseConfigUrl = courseConfigUrl,
        templates = templates,
        ltiLoginUrl = current.ltiLoginUrl,
        listed = listed,
        tags = current.tags,
        visibleTagSlugs = visibleTagSlugs,
        graders = graders,
        manualGradingExercises = manualGradingExercises,
    )
