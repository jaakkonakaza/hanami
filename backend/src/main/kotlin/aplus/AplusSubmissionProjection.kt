package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.aplus.client.dto.ExerciseDto
import fi.aalto.cs.aplus.client.dto.SubmissionBriefDto
import fi.aalto.cs.aplus.client.dto.SubmissionDataRowDto
import fi.aalto.cs.aplus.client.dto.SubmissionDto
import fi.aalto.cs.aplus.client.dto.SubmissionStatusDto
import fi.aalto.cs.aplus.client.dto.groupedBySubmission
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

/**
 * An unreadable confirmation leaves delivery unknown.
 * This exception bypasses the scan's [AplusSubmissionValidationException] catch
 * so the caller retains the send claim and avoids publishing the grade twice.
 */
internal class AplusConfirmationAmbiguityException(
    field: String,
) : AplusException("A+ grade confirmation is missing $field")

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
    body: SubmissionDto,
    expectedSubmissionId: Long,
    validateUrl: (String) -> String,
): SubmissionRecord {
    val exercise = body.exercise.orInvalid(AplusSubmissionValidationError.INVALID_SUBMISSION)
    val status = body.status.orEmpty()
    val htmlUrl = body.htmlUrl.orEmpty()
    requireValidSubmission(
        body.id == expectedSubmissionId &&
            body.id.isJavaScriptSafePositiveInteger() &&
            SubmissionStatusDto.isKnown(status) &&
            body.grade in 0..MAX_GRADING_POINTS &&
            exercise.id.isJavaScriptSafePositiveInteger() &&
            exercise.maxPoints in 0..MAX_GRADING_POINTS &&
            body.feedback.orEmpty().isValidUpstreamContent(AplusSubmissionLimits.MAX_FEEDBACK_UTF8_BYTES) &&
            htmlUrl.isValidUpstreamText(AplusSubmissionLimits.MAX_URL_CHARS) &&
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
            val url = file.url.orEmpty()
            val paramName = file.paramName.orEmpty()
            requireValidSubmission(
                file.id.isJavaScriptSafePositiveInteger() &&
                    url.isValidUpstreamText(AplusSubmissionLimits.MAX_URL_CHARS) &&
                    file.filename.isValidSubmissionPath() &&
                    paramName.isValidUpstreamText(AplusSubmissionLimits.MAX_PARAMETER_NAME_CHARS),
                AplusSubmissionValidationError.INVALID_FILE,
            )
            requireValidSubmission(
                fileIds.add(file.id) &&
                    parameterNames.add(paramName) &&
                    filenames.add(file.filename),
                AplusSubmissionValidationError.DUPLICATE_FILE,
            )
            SubmissionFileReference(
                id = file.id,
                url = validateUrl(url),
                filename = file.filename,
                parameterName = paramName,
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
    // A missing max_points decodes as zero. Clamping to that value would erase a real grade.
    requireValidSubmission(
        exercise.maxPoints > 0 || body.grade == 0,
        AplusSubmissionValidationError.INVALID_SUBMISSION,
    )
    return SubmissionRecord(
        id = body.id,
        feedbackHtml = body.feedback.orEmpty(),
        htmlUrl = validateUrl(htmlUrl),
        status = status,
        // A+ keeps a stored grade when a teacher lowers max_points, so the projection clamps it.
        grade = body.grade.coerceAtMost(exercise.maxPoints),
        latePenaltyApplied = body.latePenaltyApplied,
        exerciseId = exercise.id,
        maxPoints = exercise.maxPoints,
        files = files,
        submitterIds = submitterIds.sorted(),
        submittedAt = body.submissionTime,
        graderId = body.grader?.id,
    )
}

/**
 * Zero [ExerciseDto.maxPoints] is legal in A+ and is also the decoder default.
 * `GradePublicationPreparer` rejects non-positive maxima before publishing.
 */
internal fun projectExerciseSummary(
    exerciseId: Long,
    body: ExerciseDto,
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
    rows: List<SubmissionDataRowDto>,
    maxSubmissions: Int = AplusSubmissionLimits.MAX_GRADING_SUBMISSIONS,
): ProjectedSubmissionData {
    require(maxSubmissions > 0) { "submission projection limit must be positive" }
    requireValidSubmission(
        rows.size <= AplusSubmissionLimits.MAX_SUBMISSION_DATA_ROWS,
        AplusSubmissionValidationError.TOO_MANY_SUBMISSION_ROWS,
    )
    rows.forEach { row ->
        requireValidSubmission(
            row.submissionId.isJavaScriptSafePositiveInteger() &&
                row.userId.isJavaScriptSafePositiveInteger() &&
                row.grade in 0..MAX_GRADING_POINTS &&
                row.time.isNullOrValidUpstreamText(AplusSubmissionLimits.MAX_TIMESTAMP_CHARS) &&
                row.graderEmail.isNullOrBlankOrValidUpstreamText(AplusSubmissionLimits.MAX_GRADER_EMAIL_CHARS) &&
                row.tagText.length <= AplusSubmissionLimits.MAX_TAG_TEXT_CHARS &&
                row.tagText.hasOnlySupportedControls(),
            AplusSubmissionValidationError.INVALID_SUBMISSION,
        )
    }
    val grouped = rows.groupedBySubmission()
    requireValidSubmission(
        grouped.size <= maxSubmissions,
        AplusSubmissionValidationError.TOO_MANY_SUBMISSIONS,
    )
    val submitterIds = grouped.mapValues { (_, submissionRows) -> submissionRows.map { it.userId } }
    val projected =
        grouped.entries
            .sortedBy(Map.Entry<Long, *>::key)
            .map { (submissionId, submissionRows) ->
                projectSubmissionRows(submissionId, submissionRows, submitterIds.getValue(submissionId))
            }
    return ProjectedSubmissionData(projected)
}

internal fun projectGradeConfirmation(
    body: SubmissionDto,
    expectedSubmissionId: Long,
    expectedExerciseId: Long,
): ProjectedGradeConfirmation {
    // Missing publication fields or a non-positive maximum make delivery unknown.
    val exercise = body.exercise ?: throw AplusConfirmationAmbiguityException("exercise")
    if (exercise.maxPoints <= 0) throw AplusConfirmationAmbiguityException("exercise.max_points")
    val status = body.status ?: throw AplusConfirmationAmbiguityException("status")
    requireValidSubmission(
        body.id == expectedSubmissionId &&
            body.id.isJavaScriptSafePositiveInteger() &&
            exercise.id == expectedExerciseId &&
            exercise.id.isJavaScriptSafePositiveInteger() &&
            exercise.maxPoints <= MAX_GRADING_POINTS &&
            body.grade in 0..exercise.maxPoints &&
            SubmissionStatusDto.isKnown(status) &&
            body.gradingData.encodedUtf8Bytes() <= AplusSubmissionLimits.MAX_GRADING_DATA_UTF8_BYTES,
        AplusSubmissionValidationError.INVALID_CONFIRMATION,
    )
    val publicationId = body.gradingData.publicationId()
    requireValidSubmission(
        publicationId == null ||
            publicationId.isValidUpstreamText(AplusSubmissionLimits.MAX_PUBLICATION_ID_CHARS),
        AplusSubmissionValidationError.INVALID_CONFIRMATION,
    )
    return ProjectedGradeConfirmation(body.id, exercise.id, status, body.grade, publicationId)
}

internal fun projectConfirmationBriefs(
    briefs: List<SubmissionBriefDto>,
): List<SubmissionBriefDto> {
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

/**
 * A+ repeats submission columns for each submitter row.
 * Rows in a group must agree on grade, timestamp, and graded state.
 */
private fun projectSubmissionRows(
    submissionId: Long,
    rows: List<SubmissionDataRowDto>,
    submitterIds: List<Long>,
): GradingSubmissionSummary {
    requireValidSubmission(
        rows.size in 1..AplusSubmissionLimits.MAX_SUBMITTERS,
        AplusSubmissionValidationError.TOO_MANY_SUBMITTERS,
    )
    requireValidSubmission(
        submitterIds.distinct().size == submitterIds.size,
        AplusSubmissionValidationError.DUPLICATE_SUBMITTER,
    )
    val grades = HashSet<Int>()
    val timestamps = HashSet<String?>()
    val gradedStates = HashSet<Boolean>()
    val tags = linkedSetOf<String>()
    rows.forEach { row ->
        grades += row.grade
        timestamps += row.time
        gradedStates += !row.graderEmail.isNullOrBlank()
        row.tagText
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
        submitterIds = submitterIds.sorted(),
        submittedAt = timestamps.single(),
        graded = gradedStates.single(),
        tags = tags.sorted(),
    )
}

/**
 * A+ omits `Tags` for students with no tags. An absent or empty column means no tags.
 */
private val SubmissionDataRowDto.tagText: String get() = tags.orEmpty()

private fun <T : Any> T?.orInvalid(error: AplusSubmissionValidationError): T = this ?: throw AplusSubmissionValidationException(error)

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
