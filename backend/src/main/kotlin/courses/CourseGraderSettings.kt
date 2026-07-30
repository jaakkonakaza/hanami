package fi.aalto.cs.hanami.courses

import fi.aalto.cs.hanami.auth.IdentitySource
import fi.aalto.cs.hanami.concurrency.mapConcurrent
import fi.aalto.cs.hanami.validation.InputValidationException
import fi.aalto.cs.hanami.validation.isJavaScriptSafePositiveInteger
import fi.aalto.cs.hanami.validation.validateInput

/** Resolves, validates, imports, and exports the grader portion of course settings. */
internal class CourseGraderSettings(
    private val identities: IdentitySource,
) {
    suspend fun configuredByEmail(
        courseId: Long,
        email: String,
        token: String,
    ): ConfiguredGraderView {
        validateInput(email.length <= CourseConfigurationValidator.MAX_GRADER_EMAIL_CHARS) {
            "email is too long"
        }
        val profile = identities.profileByExactEmail(email, token)
        validateInput(profile.isStaffOn(courseId)) { "email does not belong to target course staff" }
        return configuredGraderView(profile, courseId)
    }

    suspend fun configuredProfiles(
        courseId: Long,
        userIds: List<Long>,
        token: String,
    ): List<ConfiguredGraderView> {
        validateProfileIds(userIds)
        return mapConcurrent(userIds) { userId ->
            identities
                .profile(userId, token)
                .takeIf { it.isStaffOn(courseId) }
                ?.let { configuredGraderView(it, courseId) }
        }.filterNotNull()
    }

    fun exportCsv(request: AuthorizedCourseRequest): String {
        val rows =
            request.entry.graders.sortedBy { it.userId }.map { grader ->
                listOf(
                    requireNotNull(grader.email) {
                        "A+ user ${grader.userId} has no email and cannot be exported as CSV"
                    },
                    grader.languages.sorted().joinToString(","),
                    grader.feedbackTags.sorted().joinToString(","),
                    grader.gradingTags.sorted().joinToString(","),
                ).joinToString(";") { csvCell(it) }
            }
        return (listOf("email;languages;feedbackTags;gradingTags") + rows).joinToString("\n", postfix = "\n")
    }

    suspend fun verified(
        courseId: Long,
        token: String,
        graders: List<CourseGrader>,
    ): List<CourseGrader> {
        validateProfileIds(graders.map(CourseGrader::userId))
        return mapConcurrent(graders) { grader ->
            val profile = identities.profile(grader.userId, token)
            if (!profile.isStaffOn(courseId)) {
                throw CourseGraderValidationException("grader ${grader.userId} is not course staff")
            }
            if (profile.email.isNullOrBlank()) {
                throw CourseGraderValidationException("grader ${grader.userId} has no A+ email")
            }
            profile.courseGrader(courseId, grader)
        }
    }

    suspend fun imported(
        request: AuthorizedCourseRequest,
        rows: List<List<String>>,
    ): List<CourseGrader> {
        val parsedRows = parseRows(request.entry, rows)
        return parsedRows.map { row ->
            val profile = identities.profileByExactEmail(row.email, request.token)
            validateInput(profile.isStaffOn(request.entry.id)) { "${row.email} is not course staff" }
            CourseGrader(
                userId = profile.id,
                languages = row.languages,
                feedbackTags = row.feedbackTags,
                gradingTags = row.gradingTags,
            ).let { profile.courseGrader(request.entry.id, it) }
        }
    }

    private fun parseRows(
        course: CourseEntry,
        rows: List<List<String>>,
    ): List<ParsedGraderCsvRow> {
        validateInput(rows.size <= CourseConfigurationValidator.MAX_GRADERS) { "too many graders" }
        val configuredLanguages = course.languages.toSet()
        val knownTags = course.tags.mapTo(mutableSetOf()) { it.slug }
        val visibleTags = course.visibleTagSlugs.toSet()
        val parsed =
            rows.map { columns ->
                validateInput(columns.size == CSV_COLUMN_COUNT) { "every CSV row must have four columns" }
                val email = columns[0].trim()
                validateInput(email.isNotEmpty()) { "grader email must not be blank" }
                validateInput(email.length <= CourseConfigurationValidator.MAX_GRADER_EMAIL_CHARS) {
                    "grader email is too long"
                }
                val languages =
                    columns[1].boundedCsvValues(
                        CourseConfigurationValidator.MAX_LANGUAGES,
                        "grader languages",
                    )
                val feedbackTags =
                    columns[2].boundedCsvValues(
                        CourseConfigurationValidator.MAX_TAGS,
                        "grader feedback tags",
                    )
                val gradingTags =
                    columns[3].boundedCsvValues(
                        CourseConfigurationValidator.MAX_TAGS,
                        "grader grading tags",
                    )
                validateInput(languages.distinct().size == languages.size) {
                    "grader languages must be unique"
                }
                validateInput(languages.all(CourseConfigurationValidator.LANGUAGE_SLUG::matches)) {
                    "grader language is invalid"
                }
                validateInput(languages.all(configuredLanguages::contains)) {
                    "grader language is not configured"
                }
                validateTags(feedbackTags, "feedback", knownTags, visibleTags)
                validateTags(gradingTags, "grading", knownTags, visibleTags)
                ParsedGraderCsvRow(email, languages, feedbackTags, gradingTags)
            }
        validateInput(
            parsed.map { it.email.lowercase() }.distinct().size == parsed.size,
        ) {
            "grader emails must be unique"
        }
        return parsed
    }

    private fun validateTags(
        tags: List<String>,
        label: String,
        knownTags: Set<String>,
        visibleTags: Set<String>,
    ) {
        validateInput(tags.distinct().size == tags.size) { "grader $label tags must be unique" }
        validateInput(tags.all(CourseConfigurationValidator.TAG_SLUG::matches)) {
            "grader $label tag is invalid"
        }
        validateInput(tags.all { it in knownTags && it in visibleTags }) {
            "grader $label tag must be known and visible to assistants"
        }
    }

    private companion object {
        const val CSV_COLUMN_COUNT = 4
    }
}

private fun validateProfileIds(userIds: List<Long>) {
    validateInput(userIds.size <= CourseConfigurationValidator.MAX_GRADERS) {
        "too many grader profiles requested"
    }
    validateInput(userIds.all(Long::isJavaScriptSafePositiveInteger)) {
        "grader profile user ids must be positive safe integers"
    }
    validateInput(userIds.distinct().size == userIds.size) {
        "grader profile user ids must be unique"
    }
}

internal class CourseGraderValidationException(
    message: String,
) : InputValidationException(message)

private data class ParsedGraderCsvRow(
    val email: String,
    val languages: List<String>,
    val feedbackTags: List<String>,
    val gradingTags: List<String>,
)

private fun String.boundedCsvValues(
    maxItems: Int,
    label: String,
): List<String> {
    val values =
        splitToSequence(',')
            .map(String::trim)
            .filter(String::isNotEmpty)
            .take(maxItems + 1)
            .toList()
    validateInput(values.size <= maxItems) { "$label contains too many values" }
    return values
}
