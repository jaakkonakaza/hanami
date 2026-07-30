package fi.aalto.cs.hanami.courses

import fi.aalto.cs.hanami.auth.Role
import fi.aalto.cs.hanami.validation.InputValidationException
import kotlinx.serialization.Serializable

class UnknownCourseException(
    val courseId: Long,
) : RuntimeException("No configured course with id $courseId")

@Serializable
data class CourseTag(
    val slug: String,
    val name: String,
    val description: String,
    val color: String,
    val fontWhite: Boolean,
)

@Serializable
data class CourseGrader(
    val userId: Long,
    val languages: List<String>,
    val feedbackTags: List<String> = emptyList(),
    val gradingTags: List<String> = emptyList(),
    val username: String = "",
    val fullName: String? = null,
    val email: String? = null,
    val role: Role = Role.ASSISTANT,
)

@Serializable
data class CourseTemplateSettings(
    val automaticExtensions: Boolean,
    val extensions: List<String>,
    val excludedPathSegments: List<String>,
) {
    companion object {
        fun automatic() =
            CourseTemplateSettings(
                automaticExtensions = true,
                extensions = emptyList(),
                excludedPathSegments =
                    listOf(
                        ".git",
                        ".idea",
                        "node_modules",
                        "lib",
                        "doc",
                        "docs",
                        "target",
                        "build",
                        "dist",
                        "out",
                        "__pycache__",
                    ),
            )
    }
}

data class TemplateExtractionPolicy(
    val extensions: Set<String>,
    val excludedPathSegments: Set<String>,
)

@Serializable
data class CourseConfiguration(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val id: Long,
    val slug: String,
    val name: String,
    val languages: List<String>,
    val highlightLanguages: List<String>,
    val courseConfigUrl: String? = null,
    val templates: CourseTemplateSettings,
    val ltiLoginUrl: String? = null,
    val listed: Boolean = true,
    val tags: List<CourseTag> = emptyList(),
    val visibleTagSlugs: List<String> = emptyList(),
    val graders: List<CourseGrader> = emptyList(),
    val manualGradingExercises: List<Long> = emptyList(),
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

@Serializable
data class VersionedCourseConfiguration(
    val revision: Long,
    val schemaVersion: Int,
    val id: Long,
    val slug: String,
    val name: String,
    val languages: List<String>,
    val highlightLanguages: List<String>,
    val courseConfigUrl: String?,
    val templates: CourseTemplateSettings,
    val ltiLoginUrl: String?,
    val listed: Boolean = true,
    val tags: List<CourseTag> = emptyList(),
    val visibleTagSlugs: List<String> = emptyList(),
    val graders: List<CourseGrader> = emptyList(),
    val manualGradingExercises: List<Long> = emptyList(),
) {
    fun configuration() =
        CourseConfiguration(
            schemaVersion,
            id,
            slug,
            name,
            languages,
            highlightLanguages,
            courseConfigUrl,
            templates,
            ltiLoginUrl,
            listed,
            tags,
            visibleTagSlugs,
            graders,
            manualGradingExercises,
        )
}

data class CourseEntry(
    val configuration: CourseConfiguration,
    val revision: Long,
) {
    val id get() = configuration.id
    val name get() = configuration.name
    val languages get() = configuration.languages
    val highlightLanguages get() = configuration.highlightLanguages
    val courseConfigUrl get() = configuration.courseConfigUrl
    val templates get() = configuration.templates
    val ltiLoginUrl get() = configuration.ltiLoginUrl
    val slug get() = configuration.slug
    val listed get() = configuration.listed
    val tags get() = configuration.tags
    val visibleTagSlugs get() = configuration.visibleTagSlugs
    val graders get() = configuration.graders
    val manualGradingExercises get() = configuration.manualGradingExercises

    fun clampLang(requested: String?): String = if (requested != null && requested in languages) requested else languages.first()

    fun versioned() =
        VersionedCourseConfiguration(
            revision,
            configuration.schemaVersion,
            id,
            slug,
            name,
            languages,
            highlightLanguages,
            courseConfigUrl,
            templates,
            ltiLoginUrl,
            listed,
            tags,
            visibleTagSlugs,
            graders,
            manualGradingExercises,
        )
}

class RevisionConflictException : IllegalStateException("course configuration revision conflict")

class CoursePublicationInProgressException : IllegalStateException("course settings cannot change while an assessment is being published")

class DuplicateCourseException : IllegalStateException("course id or slug is already configured")

class ManualGradingExerciseConflictException(
    claimantCourseId: Long,
) : IllegalStateException("manual grading exercise is already claimed by course $claimantCourseId")

class CourseConfigurationValidationException(
    val path: String,
    message: String,
    cause: Throwable? = null,
) : InputValidationException(message, cause)
