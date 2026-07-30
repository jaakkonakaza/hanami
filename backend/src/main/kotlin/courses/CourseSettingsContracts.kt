package fi.aalto.cs.hanami.courses

import fi.aalto.cs.hanami.auth.CourseReference
import fi.aalto.cs.hanami.auth.Role
import fi.aalto.cs.hanami.auth.UserProfile
import fi.aalto.cs.hanami.validation.InputValidationException
import fi.aalto.cs.hanami.validation.validateInput
import io.ktor.http.ContentType
import kotlinx.serialization.Serializable

@Serializable
data class ConfiguredGraderView(
    val userId: Long,
    val username: String,
    val fullName: String?,
    val role: Role,
    val languages: List<String>,
    val feedbackTags: List<String>,
    val gradingTags: List<String>,
)

@Serializable
data class CourseConfigurationCreateBody(
    val courseId: Long,
    val copyFromCourseId: Long? = null,
    val slug: String? = null,
    val name: String? = null,
    val languages: List<String>? = null,
    val highlightLanguages: List<String>,
    val listed: Boolean? = null,
    val courseConfigUrl: String? = null,
    val visibleTagSlugs: List<String>? = null,
    val graders: List<CourseGrader>? = null,
    val manualGradingExercises: List<Long>? = null,
)

@Serializable
data class CourseConfigurationDiscovery(
    val id: Long,
    val name: String,
    val code: String? = null,
    val htmlUrl: String? = null,
    val configured: Boolean,
)

@Serializable
data class CourseConfigurationDiscoveryResponse(
    val courses: List<CourseConfigurationDiscovery>,
    val nextCursor: String? = null,
)

@Serializable
data class CourseDraftContext(
    val tags: List<CourseTag>,
    val ltiLoginUrl: String?,
    val templateStatus: TemplateCatalogStatus? = null,
)

@Serializable
data class EmailBody(
    val email: String,
)

@Serializable
data class GraderIdsBody(
    val userIds: List<Long>,
)

@Serializable
data class RevisionBody(
    val revision: Long,
)

internal val COURSE_SETTINGS_CSV = ContentType.parse("text/csv")

internal fun defaultCourseSlug(
    name: String,
    courseId: Long,
): String {
    val candidate =
        name
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(100)
    return candidate.takeIf { CourseConfigurationValidator.SLUG_PATTERN.matches(it) } ?: "course-$courseId"
}

internal fun courseRefName(ref: CourseReference): String = ref.instanceName ?: ref.name ?: ref.code ?: "Course ${ref.id}"

internal fun csvCell(value: String): String =
    if (value.any { it == ';' || it == '"' || it == '\n' || it == '\r' }) {
        "\"${value.replace("\"", "\"\"")}\""
    } else {
        value
    }

internal fun parseSemicolonCsv(raw: String): List<List<String>> {
    val rows = mutableListOf<List<String>>()
    val row = mutableListOf<String>()
    val cell = StringBuilder()
    var quoted = false
    var closedQuote = false
    var fieldStarted = false
    var i = 0
    while (i < raw.length) {
        val ch = raw[i]
        when {
            quoted && ch == '"' && i + 1 < raw.length && raw[i + 1] == '"' -> {
                cell.append('"')
                i++
            }

            quoted && ch == '"' -> {
                quoted = false
                closedQuote = true
            }

            !fieldStarted && ch == '"' -> {
                quoted = true
                fieldStarted = true
            }

            closedQuote && ch != ';' && ch != '\n' && ch != '\r' -> {
                throw InputValidationException("unexpected character after closing quote")
            }

            !quoted && ch == '"' -> {
                throw InputValidationException("quote must begin a field")
            }

            !quoted && ch == ';' -> {
                row.add(cell.toString())
                cell.clear()
                fieldStarted = false
                closedQuote = false
            }

            !quoted && (ch == '\n' || ch == '\r') -> {
                if (ch == '\r' && i + 1 < raw.length && raw[i + 1] == '\n') i++
                row.add(cell.toString())
                cell.clear()
                if (row.any(String::isNotEmpty)) rows.add(row.toList())
                row.clear()
                fieldStarted = false
                closedQuote = false
            }

            else -> {
                cell.append(ch)
                fieldStarted = true
            }
        }
        i++
    }
    validateInput(!quoted) { "unterminated quoted CSV field" }
    row.add(cell.toString())
    if (row.any(String::isNotEmpty)) rows.add(row)
    return rows
}

internal fun configuredGraderView(
    profile: UserProfile,
    courseId: Long,
    grader: CourseGrader = CourseGrader(profile.id, emptyList()),
) = ConfiguredGraderView(
    userId = profile.id,
    username = profile.username,
    fullName = profile.fullName,
    role = if (courseId in profile.teacherCourseIds) Role.TEACHER else Role.ASSISTANT,
    languages = grader.languages,
    feedbackTags = grader.feedbackTags,
    gradingTags = grader.gradingTags,
)

internal fun CourseGrader.configuredView() =
    ConfiguredGraderView(
        userId = userId,
        username = username,
        fullName = fullName,
        role = role,
        languages = languages,
        feedbackTags = feedbackTags,
        gradingTags = gradingTags,
    )

internal fun UserProfile.courseGrader(
    courseId: Long,
    grader: CourseGrader,
) = grader.copy(
    username = username,
    fullName = fullName,
    email = email,
    role = if (courseId in teacherCourseIds) Role.TEACHER else Role.ASSISTANT,
)
