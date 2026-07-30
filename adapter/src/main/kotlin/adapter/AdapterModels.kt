package fi.aalto.cs.hanami.adapter

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Registration payload accepted by the Hanami backend.
 *
 * The shape is pinned by `test-fixtures/contracts/manual-grading-registration.json`, which both
 * sides assert against instead of sharing code.
 */
@Serializable
data class ManualGradingRegistrationPayload(
    val registrationKey: String,
    val courseId: Long,
    val courseRevision: Long,
    val exerciseId: Long,
    val submissionId: Long,
    val callbackUrl: String,
    val capability: String,
    val archiveSha256: String,
    val filename: String,
    val submitterIds: List<Long>,
    val origin: String,
    val expiresAtMillis: Long,
) {
    override fun toString(): String =
        "ManualGradingRegistrationPayload(registrationKey=$registrationKey, courseId=$courseId, " +
            "courseRevision=$courseRevision, exerciseId=$exerciseId, submissionId=$submissionId, " +
            "callbackUrl=$callbackUrl, capability=$REDACTED, archiveSha256=$archiveSha256, " +
            "filename=$filename, submitterIds=$submitterIds, origin=$origin, expiresAtMillis=$expiresAtMillis)"

    companion object {
        const val LIVE_ORIGIN = "LIVE"
    }
}

@Serializable
data class ManualGradingCourseResponse(
    val courseId: Long,
    val courseRevision: Long,
)

@Serializable
internal data class AplusGraderView(
    val submission: AplusGraderSubmission,
    val exercise: AplusGraderExercise,
)

@Serializable
internal data class AplusGraderSubmission(
    val id: Long,
    val url: String,
)

@Serializable
internal data class AplusGraderExercise(
    val id: Long,
)

@Serializable
internal data class AplusSubmissionView(
    val files: List<AplusSubmissionFile> = emptyList(),
    val submitters: List<AplusSubmitter> = emptyList(),
)

@Serializable
internal data class AplusSubmissionFile(
    val filename: String,
    @SerialName("param_name") val paramName: String? = null,
)

@Serializable
internal data class AplusSubmitter(
    val id: Long,
)

/** Authoritative submission facts, read from A+ rather than from request parameters. */
data class AplusSubmissionFacts(
    val submissionId: Long,
    val exerciseId: Long,
    val filename: String,
    val submitterIds: List<Long>,
)

/**
 * Signals that the submission cannot be registered for manual grading.
 *
 * The message is written for adapter logs; A+ receives a generic non-accepted page instead.
 */
open class AssessException(
    message: String,
) : RuntimeException(message)

/**
 * Signals that Hanami already holds a capability for the submission that must not be replaced.
 *
 * A+ re-posts stored submissions to the exercise service one by one and in bulk, graded ones
 * included. The answer to a conflict therefore has to leave the submission as it is: a page without
 * the accepted marker would mark an already graded submission errored, which drops its points,
 * while any non-success status makes A+ report a service error and keep the stored state.
 */
class AssessConflictException(
    message: String,
) : AssessException(message)
