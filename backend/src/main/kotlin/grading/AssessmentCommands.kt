package fi.aalto.cs.hanami.grading

/**
 * Assessment content and optimistic revision supplied by an editor.
 *
 * [expectedRevision] is null for a new assessment and must match the stored revision for an
 * existing assessment.
 */
data class SaveAssessmentCommand(
    val draft: AssessmentDraft,
    val status: AssessmentStatus,
    val expectedRevision: String?,
    val acknowledgeRubricRevision: Boolean = false,
)

internal data class AssessmentWriteRequest(
    val courseId: Long,
    val exerciseId: Long,
    val studentId: Long,
    val assessment: Assessment,
    val status: AssessmentStatus,
    val creatorUserId: Long,
    val overwriteExisting: Boolean,
    val expectedRevision: String?,
    val expectedRubricRevision: Long = requireNotNull(assessment.rubricRevision),
    val expectedCourseRevision: Long,
)

internal data class AssessmentSendClaimRequest(
    val courseId: Long,
    val exerciseId: Long,
    val studentId: Long,
    val expectedRevision: String,
    val owner: String,
    val allowExpiredTakeover: Boolean,
    val manualSubmissionId: Long?,
    val expectedCourseRevision: Long,
)

/**
 * Result of an assessment save after ownership, send state, and revision checks.
 *
 * Only [Saved] writes the assessment. Every conflict leaves the stored assessment unchanged.
 */
sealed interface AssessmentSaveOutcome {
    data class Saved(
        val revision: String,
        /** The rubric revision the save stamped on the row, so the client's next save claims it. */
        val rubricRevision: Long,
    ) : AssessmentSaveOutcome

    data object AlreadySent : AssessmentSaveOutcome

    data object Sending : AssessmentSaveOutcome

    data object Stale : AssessmentSaveOutcome

    data object StaleRubric : AssessmentSaveOutcome

    data object StaleCourse : AssessmentSaveOutcome

    data object AnotherGrader : AssessmentSaveOutcome
}

/** Result of loading an assessment under the current grader ownership rules. */
sealed interface AssessmentAccessOutcome {
    data class Found(
        val assessment: AssessmentRow,
    ) : AssessmentAccessOutcome

    data object Missing : AssessmentAccessOutcome

    data object AnotherGrader : AssessmentAccessOutcome
}

/**
 * Finalized feedback and the assessment revision selected by the grader.
 *
 * Publication proceeds only while the assessment revision matches and its rubric snapshot remains
 * structurally compatible with the current rubric.
 */
data class SendAssessmentCommand(
    val feedbackHtml: String,
    val assessmentRevision: String,
)

/**
 * Result of publication preflight and delivery.
 *
 * [Sending] also covers an ambiguous earlier attempt that must be confirmed before another payload
 * can be published.
 */
sealed interface AssessmentSendOutcome {
    data class Sent(
        val result: AssessmentPublicationResponse,
    ) : AssessmentSendOutcome

    data object MissingRubric : AssessmentSendOutcome

    data object StaleRubric : AssessmentSendOutcome

    data object StaleCourse : AssessmentSendOutcome

    data object ExerciseMaximumChanged : AssessmentSendOutcome

    data object StaleSubmission : AssessmentSendOutcome

    data object MissingAssessment : AssessmentSendOutcome

    data object AlreadySent : AssessmentSendOutcome

    data object Sending : AssessmentSendOutcome

    data object MissingManualSubmission : AssessmentSendOutcome

    data object NotReady : AssessmentSendOutcome

    data object IncompleteAssessment : AssessmentSendOutcome

    data object StaleAssessment : AssessmentSendOutcome
}
