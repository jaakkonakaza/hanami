package fi.aalto.cs.hanami.submissions

import java.io.IOException

class InvalidSubmissionContentException(
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

data class SubmissionFileReference(
    val id: Long,
    val url: String,
    val filename: String,
    val parameterName: String,
)

data class SubmissionRecord(
    val id: Long,
    val feedbackHtml: String,
    val htmlUrl: String,
    val status: String,
    val grade: Int,
    val latePenaltyApplied: Double?,
    val exerciseId: Long,
    val maxPoints: Int,
    val files: List<SubmissionFileReference>,
    val submitterIds: List<Long>,
    val submittedAt: String?,
    val graderId: Long?,
)

data class ExerciseRecord(
    val id: Long,
    val name: String,
    val maxPoints: Int,
)

data class GradingSubmissionSummary(
    val id: Long,
    val grade: Int,
    val submitterIds: List<Long>,
    val submittedAt: String?,
    val graded: Boolean,
    val tags: List<String>,
)

/**
 * Supplies submission metadata and bounded file downloads in Hanami-owned models.
 *
 * Implementations must validate authenticated file URLs before attaching the supplied token and must
 * stop reading once the caller's byte limit is exceeded.
 */
interface SubmissionSource {
    /** Returns metadata for [submissionId] as visible to [token]. */
    suspend fun submission(
        submissionId: Long,
        token: String,
    ): SubmissionRecord

    /** Returns grading metadata for [exerciseId] as visible to [token]. */
    suspend fun exercise(
        exerciseId: Long,
        token: String,
    ): ExerciseRecord

    /**
     * Downloads [file] without buffering more than [maxBytes].
     *
     * @throws InvalidSubmissionContentException when the body exceeds the limit or cannot be read
     */
    suspend fun downloadFile(
        file: SubmissionFileReference,
        token: String,
        maxBytes: Int,
    ): ByteArray

    /** Returns grading summaries for every submission to [exerciseId]. */
    suspend fun gradingSubmissions(
        courseId: Long,
        exerciseId: Long,
        token: String,
    ): List<GradingSubmissionSummary>

    /** Returns normalized tag slugs grouped by submission ID. */
    suspend fun submissionTags(
        courseId: Long,
        exerciseId: Long,
        token: String,
    ): Map<Long, List<String>>
}
