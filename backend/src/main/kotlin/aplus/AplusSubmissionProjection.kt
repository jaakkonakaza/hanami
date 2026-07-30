package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.hanami.aplus.internal.AplusCoursesApi
import fi.aalto.cs.hanami.aplus.internal.AplusExercisesApi
import fi.aalto.cs.hanami.aplus.internal.AplusSubmissionsApi
import fi.aalto.cs.hanami.courses.CourseConfigurationValidator
import fi.aalto.cs.hanami.courses.CourseStructureLimits
import fi.aalto.cs.hanami.grading.MAX_GRADING_POINTS
import fi.aalto.cs.hanami.grading.MAX_PUBLICATION_GRADING_DATA_BYTES
import fi.aalto.cs.hanami.submissions.ExerciseRecord
import fi.aalto.cs.hanami.submissions.GradingSubmissionSummary
import fi.aalto.cs.hanami.submissions.SubmissionFileReference
import fi.aalto.cs.hanami.submissions.SubmissionRecord
import fi.aalto.cs.hanami.validation.isJavaScriptSafePositiveInteger
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

internal object AplusSubmissionLimits {
    const val MAX_FEEDBACK_UTF8_BYTES = 1_750_000
    const val MAX_STATUS_CHARS = 32
    const val MAX_FILES = 500
    const val MAX_FILENAME_CHARS = CourseStructureLimits.MAX_FILENAME_CHARS
    const val MAX_PARAMETER_NAME_CHARS = CourseStructureLimits.MAX_FILE_FIELD_KEY_CHARS
    const val MAX_URL_CHARS = CourseConfigurationValidator.MAX_URL_CHARS
    const val MAX_SUBMITTERS = 100
    const val MAX_TIMESTAMP_CHARS = CourseStructureLimits.MAX_SUBMISSION_TIMESTAMP_CHARS
    const val MAX_EXERCISE_NAME_CHARS = CourseStructureLimits.MAX_EXERCISE_NAME_CHARS
    const val MAX_SUBMISSION_DATA_ROWS = 100_000
    const val MAX_GRADING_SUBMISSIONS = CourseStructureLimits.MAX_SUBMISSIONS_PER_EXERCISE
    const val MAX_TAG_TEXT_CHARS = CourseConfigurationValidator.MAX_TAGS * 51
    const val MAX_GRADER_EMAIL_CHARS = CourseConfigurationValidator.MAX_GRADER_EMAIL_CHARS
    const val MAX_GRADING_DATA_UTF8_BYTES = MAX_PUBLICATION_GRADING_DATA_BYTES
    const val MAX_PUBLICATION_ID_CHARS = 128

    val statuses = setOf("initialized", "waiting", "ready", "error", "rejected", "unofficial")
}

internal enum class AplusSubmissionValidationError(
    val code: String,
) {
    INVALID_SUBMISSION("INVALID_SUBMISSION"),
    INVALID_EXERCISE("INVALID_EXERCISE"),
    INVALID_FILE("INVALID_FILE"),
    DUPLICATE_FILE("DUPLICATE_FILE"),
    TOO_MANY_FILES("TOO_MANY_FILES"),
    INVALID_SUBMITTER("INVALID_SUBMITTER"),
    DUPLICATE_SUBMITTER("DUPLICATE_SUBMITTER"),
    TOO_MANY_SUBMITTERS("TOO_MANY_SUBMITTERS"),
    INVALID_EXERCISE_SUMMARY("INVALID_EXERCISE_SUMMARY"),
    TOO_MANY_SUBMISSION_ROWS("TOO_MANY_SUBMISSION_ROWS"),
    TOO_MANY_SUBMISSIONS("TOO_MANY_SUBMISSIONS"),
    INCONSISTENT_SUBMISSION_ROWS("INCONSISTENT_SUBMISSION_ROWS"),
    INVALID_TAG("INVALID_TAG"),
    TOO_MANY_TAGS("TOO_MANY_TAGS"),
    INVALID_CONFIRMATION("INVALID_CONFIRMATION"),
    RESPONSE_TOO_LARGE("RESPONSE_TOO_LARGE"),
}

internal class AplusSubmissionValidationException(
    val validationError: AplusSubmissionValidationError,
) : AplusException("A+ submission data is invalid: ${validationError.code}")

internal data class ProjectedGradeConfirmation(
    val submissionId: Long,
    val exerciseId: Long,
    val status: String,
    val grade: Int,
    val publicationId: String?,
)

internal data class ProjectedSubmissionData(
    val submissions: List<GradingSubmissionSummary>,
) {
    val tagsBySubmission: Map<Long, List<String>> = submissions.associate { it.id to it.tags }
}

internal fun projectSubmissionDetail(
    body: AplusSubmissionsApi.Submission.DetailBody,
    expectedSubmissionId: Long,
    validateUrl: (String) -> String,
): SubmissionRecord {
    requireValidSubmission(
        body.id == expectedSubmissionId &&
            body.id.isJavaScriptSafePositiveInteger() &&
            body.status in AplusSubmissionLimits.statuses &&
            body.grade in 0..MAX_GRADING_POINTS &&
            body.exercise.id.isJavaScriptSafePositiveInteger() &&
            body.exercise.maxPoints in 0..MAX_GRADING_POINTS &&
            body.feedback.orEmpty().isValidUpstreamContent(AplusSubmissionLimits.MAX_FEEDBACK_UTF8_BYTES) &&
            body.htmlUrl.isValidUpstreamText(AplusSubmissionLimits.MAX_URL_CHARS) &&
            body.submissionTime.isNullOrValidUpstreamText(AplusSubmissionLimits.MAX_TIMESTAMP_CHARS) &&
            body.latePenaltyApplied?.let { it.isFinite() && it in 0.0..1.0 } != false,
        AplusSubmissionValidationError.INVALID_SUBMISSION,
    )
    requireValidSubmission(
        body.files.size <= AplusSubmissionLimits.MAX_FILES,
        AplusSubmissionValidationError.TOO_MANY_FILES,
    )
    val fileIds = HashSet<Long>(body.files.size)
    val parameterNames = HashSet<String>(body.files.size)
    val filenames = HashSet<String>(body.files.size)
    val files =
        body.files.map { file ->
            requireValidSubmission(
                file.id.isJavaScriptSafePositiveInteger() &&
                    file.url.isValidUpstreamText(AplusSubmissionLimits.MAX_URL_CHARS) &&
                    file.filename.isValidSubmissionPath() &&
                    file.paramName.isValidUpstreamText(AplusSubmissionLimits.MAX_PARAMETER_NAME_CHARS),
                AplusSubmissionValidationError.INVALID_FILE,
            )
            requireValidSubmission(
                fileIds.add(file.id) &&
                    parameterNames.add(file.paramName) &&
                    filenames.add(file.filename),
                AplusSubmissionValidationError.DUPLICATE_FILE,
            )
            SubmissionFileReference(
                id = file.id,
                url = validateUrl(file.url),
                filename = file.filename,
                parameterName = file.paramName,
            )
        }
    requireValidSubmission(
        body.submitters.size in 1..AplusSubmissionLimits.MAX_SUBMITTERS,
        AplusSubmissionValidationError.TOO_MANY_SUBMITTERS,
    )
    val submitterIds = HashSet<Long>(body.submitters.size)
    body.submitters.forEach { submitter ->
        requireValidSubmission(
            submitter.id.isJavaScriptSafePositiveInteger(),
            AplusSubmissionValidationError.INVALID_SUBMITTER,
        )
        requireValidSubmission(
            submitterIds.add(submitter.id),
            AplusSubmissionValidationError.DUPLICATE_SUBMITTER,
        )
    }
    requireValidSubmission(
        body.grader?.id?.isJavaScriptSafePositiveInteger() != false,
        AplusSubmissionValidationError.INVALID_SUBMISSION,
    )
    return SubmissionRecord(
        id = body.id,
        feedbackHtml = body.feedback.orEmpty(),
        htmlUrl = validateUrl(body.htmlUrl),
        status = body.status,
        // A+ keeps a stored grade when a teacher lowers max_points, so the projection clamps it.
        grade = body.grade.coerceAtMost(body.exercise.maxPoints),
        latePenaltyApplied = body.latePenaltyApplied,
        exerciseId = body.exercise.id,
        maxPoints = body.exercise.maxPoints,
        files = files,
        submitterIds = submitterIds.sorted(),
        submittedAt = body.submissionTime,
        graderId = body.grader?.id,
    )
}

internal fun projectExerciseSummary(
    exerciseId: Long,
    body: AplusExercisesApi.Exercise.SummaryBody,
): ExerciseRecord {
    requireValidSubmission(
        exerciseId.isJavaScriptSafePositiveInteger() &&
            body.displayName.isValidUpstreamText(AplusSubmissionLimits.MAX_EXERCISE_NAME_CHARS) &&
            body.maxPoints in 0..MAX_GRADING_POINTS,
        AplusSubmissionValidationError.INVALID_EXERCISE_SUMMARY,
    )
    return ExerciseRecord(exerciseId, body.displayName, body.maxPoints)
}

internal fun projectSubmissionData(
    rows: List<AplusCoursesApi.Course.SubmissionData.Row>,
    maxSubmissions: Int = AplusSubmissionLimits.MAX_GRADING_SUBMISSIONS,
): ProjectedSubmissionData {
    require(maxSubmissions > 0) { "submission projection limit must be positive" }
    requireValidSubmission(
        rows.size <= AplusSubmissionLimits.MAX_SUBMISSION_DATA_ROWS,
        AplusSubmissionValidationError.TOO_MANY_SUBMISSION_ROWS,
    )
    val grouped = LinkedHashMap<Long, MutableList<AplusCoursesApi.Course.SubmissionData.Row>>()
    rows.forEach { row ->
        requireValidSubmission(
            row.submissionId.isJavaScriptSafePositiveInteger() &&
                row.submitterId.isJavaScriptSafePositiveInteger() &&
                row.grade in 0..MAX_GRADING_POINTS &&
                row.submittedAt.isNullOrValidUpstreamText(AplusSubmissionLimits.MAX_TIMESTAMP_CHARS) &&
                row.graderEmail.isNullOrBlankOrValidUpstreamText(AplusSubmissionLimits.MAX_GRADER_EMAIL_CHARS) &&
                row.tags.length <= AplusSubmissionLimits.MAX_TAG_TEXT_CHARS &&
                row.tags.hasOnlySupportedControls(),
            AplusSubmissionValidationError.INVALID_SUBMISSION,
        )
        grouped.getOrPut(row.submissionId, ::mutableListOf).add(row)
        requireValidSubmission(
            grouped.size <= maxSubmissions,
            AplusSubmissionValidationError.TOO_MANY_SUBMISSIONS,
        )
    }
    val projected =
        grouped.entries
            .sortedBy(Map.Entry<Long, *>::key)
            .map { (submissionId, submissionRows) ->
                projectSubmissionRows(submissionId, submissionRows)
            }
    return ProjectedSubmissionData(projected)
}

internal fun projectGradeConfirmation(
    body: AplusSubmissionsApi.Submission.ConfirmationBody,
    expectedSubmissionId: Long,
    expectedExerciseId: Long,
): ProjectedGradeConfirmation {
    requireValidSubmission(
        body.id == expectedSubmissionId &&
            body.id.isJavaScriptSafePositiveInteger() &&
            body.exercise.id == expectedExerciseId &&
            body.exercise.id.isJavaScriptSafePositiveInteger() &&
            body.exercise.maxPoints in 0..MAX_GRADING_POINTS &&
            body.grade in 0..body.exercise.maxPoints &&
            body.status in AplusSubmissionLimits.statuses &&
            body.gradingData.encodedUtf8Bytes() <= AplusSubmissionLimits.MAX_GRADING_DATA_UTF8_BYTES,
        AplusSubmissionValidationError.INVALID_CONFIRMATION,
    )
    val publicationId = body.gradingData.publicationId()
    requireValidSubmission(
        publicationId == null ||
            publicationId.isValidUpstreamText(AplusSubmissionLimits.MAX_PUBLICATION_ID_CHARS),
        AplusSubmissionValidationError.INVALID_CONFIRMATION,
    )
    return ProjectedGradeConfirmation(body.id, body.exercise.id, body.status, body.grade, publicationId)
}

internal fun projectConfirmationBriefs(
    briefs: List<AplusExercisesApi.Exercise.Submissions.Brief>,
): List<AplusExercisesApi.Exercise.Submissions.Brief> {
    val ids = HashSet<Long>(briefs.size)
    briefs.forEach { brief ->
        requireValidSubmission(
            brief.id.isJavaScriptSafePositiveInteger() &&
                brief.grade in 0..MAX_GRADING_POINTS &&
                ids.add(brief.id),
            AplusSubmissionValidationError.INVALID_CONFIRMATION,
        )
    }
    return briefs
}

private fun projectSubmissionRows(
    submissionId: Long,
    rows: List<AplusCoursesApi.Course.SubmissionData.Row>,
): GradingSubmissionSummary {
    requireValidSubmission(
        rows.size in 1..AplusSubmissionLimits.MAX_SUBMITTERS,
        AplusSubmissionValidationError.TOO_MANY_SUBMITTERS,
    )
    val submitters = HashSet<Long>(rows.size)
    val grades = HashSet<Int>()
    val timestamps = HashSet<String?>()
    val gradedStates = HashSet<Boolean>()
    val tags = linkedSetOf<String>()
    rows.forEach { row ->
        requireValidSubmission(
            submitters.add(row.submitterId),
            AplusSubmissionValidationError.DUPLICATE_SUBMITTER,
        )
        grades += row.grade
        timestamps += row.submittedAt
        gradedStates += !row.graderEmail.isNullOrBlank()
        row.tags
            .split('|')
            .asSequence()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .forEach { tag ->
                requireValidSubmission(
                    CourseConfigurationValidator.TAG_SLUG.matches(tag),
                    AplusSubmissionValidationError.INVALID_TAG,
                )
                tags += tag
                requireValidSubmission(
                    tags.size <= CourseConfigurationValidator.MAX_TAGS,
                    AplusSubmissionValidationError.TOO_MANY_TAGS,
                )
            }
    }
    requireValidSubmission(
        grades.size == 1 && timestamps.size == 1 && gradedStates.size == 1,
        AplusSubmissionValidationError.INCONSISTENT_SUBMISSION_ROWS,
    )
    return GradingSubmissionSummary(
        id = submissionId,
        grade = grades.single(),
        submitterIds = submitters.sorted(),
        submittedAt = timestamps.single(),
        graded = gradedStates.single(),
        tags = tags.sorted(),
    )
}

private fun String.isValidSubmissionPath(): Boolean {
    if (!isValidUpstreamText(AplusSubmissionLimits.MAX_FILENAME_CHARS) || startsWith('/') || '\\' in this) return false
    return split('/').none { it.isEmpty() || it == "." || it == ".." }
}

private fun String.isValidUpstreamText(maxCharsOrBytes: Int): Boolean =
    isNotBlank() &&
        isValidUpstreamContent(maxCharsOrBytes)

private fun String.isValidUpstreamContent(maxCharsOrBytes: Int): Boolean =
    length <= maxCharsOrBytes &&
        encodeToByteArray().size <= maxCharsOrBytes &&
        hasOnlySupportedControls()

private fun String?.isNullOrValidUpstreamText(maxChars: Int): Boolean = this == null || isValidUpstreamText(maxChars)

private fun String?.isNullOrBlankOrValidUpstreamText(maxChars: Int): Boolean = isNullOrBlank() || isValidUpstreamText(maxChars)

private fun String.hasOnlySupportedControls(): Boolean = none { it.isISOControl() && it != '\n' && it != '\r' && it != '\t' }

private fun JsonElement?.encodedUtf8Bytes(): Int = this?.toString()?.encodeToByteArray()?.size ?: 0

private fun JsonElement?.publicationId(): String? {
    val objectValue =
        when (this) {
            is JsonObject -> {
                this
            }

            is JsonNull -> {
                return null
            }

            is JsonPrimitive -> {
                contentOrNull
                    ?.let { encoded ->
                        runCatching { Json.parseToJsonElement(encoded) as? JsonObject }
                            .getOrNull()
                    }
                    ?: invalidConfirmation()
            }

            null -> {
                return null
            }

            else -> {
                invalidConfirmation()
            }
        }
    val value = objectValue["publicationId"] ?: return null
    return (value as? JsonPrimitive)?.contentOrNull ?: invalidConfirmation()
}

private fun invalidConfirmation(): Nothing = throw AplusSubmissionValidationException(AplusSubmissionValidationError.INVALID_CONFIRMATION)

private fun requireValidSubmission(
    condition: Boolean,
    error: AplusSubmissionValidationError,
) {
    if (!condition) throw AplusSubmissionValidationException(error)
}
