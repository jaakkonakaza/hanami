package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.courses.AuthorizedCourseRequest
import fi.aalto.cs.hanami.manualgrading.ManualGradeDeliveryCommand
import fi.aalto.cs.hanami.manualgrading.ManualGradePayload
import fi.aalto.cs.hanami.manualgrading.ManualGradeTarget
import fi.aalto.cs.hanami.manualgrading.ManualGradingConfirmationPendingException
import fi.aalto.cs.hanami.manualgrading.ManualGradingDisabledException
import fi.aalto.cs.hanami.manualgrading.ManualGradingService
import fi.aalto.cs.hanami.submissions.SubmissionContentService
import fi.aalto.cs.hanami.submissions.SubmissionSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

@Serializable
data class AssessmentPublicationResponse(
    val studentId: Long,
    val points: Int,
    val state: AssessmentPublicationState,
)

@Serializable
enum class AssessmentPublicationState { RECORDED, RECONCILIATION_REQUIRED }

/**
 * Durable result of a grade publication attempt.
 *
 * A published result may require reconciliation when the grade may already be in A+ but the
 * matching local assessment revision is not marked as sent: recording failed, the send claim was
 * lost after delivery started, or a manual callback was accepted without A+ confirming the grade.
 * [RubricChanged] means the attempt published nothing and released its send claim.
 */
sealed interface AssessmentPublicationResult {
    data class Published(
        val response: AssessmentPublicationResponse,
    ) : AssessmentPublicationResult

    data object ClaimRejected : AssessmentPublicationResult

    data object CourseChanged : AssessmentPublicationResult

    data object ExerciseMaximumChanged : AssessmentPublicationResult

    data object RubricChanged : AssessmentPublicationResult

    data object SubmissionChanged : AssessmentPublicationResult
}

private sealed interface PublicationClaimAttempt {
    data class Acquired(
        val owner: String,
    ) : PublicationClaimAttempt

    data class Refused(
        val result: AssessmentPublicationResult,
    ) : PublicationClaimAttempt
}

internal data class GradePublicationDependencies(
    val gradePublisher: GradePublisher,
    val submissionSource: SubmissionSource,
    val submissionContent: SubmissionContentService,
    val manualGrading: ManualGradingService?,
    val publicationRecorder: AssessmentPublicationRecorder,
)

internal data class GradePublicationRuntime(
    val databaseDispatcher: CoroutineDispatcher,
    val invalidateStudentProgress: (Long, Collection<Long>) -> Unit = { _, _ -> },
    val awaitSendClaimHeartbeat: suspend () -> Unit = {
        delay(SEND_CLAIM_LEASE_MILLIS / SEND_CLAIM_HEARTBEATS_PER_LEASE)
    },
    val onReconciliationRequired: () -> Unit = {},
)

internal class GradePublicationService(
    private val assessments: AssessmentStore,
    dependencies: GradePublicationDependencies,
    runtime: GradePublicationRuntime,
) {
    private val gradePublisher = dependencies.gradePublisher
    private val submissionSource = dependencies.submissionSource
    private val submissionContent = dependencies.submissionContent
    private val manualGrading = dependencies.manualGrading
    private val databaseDispatcher = runtime.databaseDispatcher
    private val invalidateStudentProgress = runtime.invalidateStudentProgress
    private val awaitSendClaimHeartbeat = runtime.awaitSendClaimHeartbeat
    private val preparer = GradePublicationPreparer(gradePublisher, submissionSource, manualGrading)
    private val resultRecorder =
        GradePublicationResultRecorder(
            assessments,
            dependencies.publicationRecorder,
            databaseDispatcher,
            runtime.onReconciliationRequired,
        )

    /** Publishes [row] and records the result. */
    suspend fun send(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        row: AssessmentRow,
        rubric: Rubric,
        command: SendAssessmentCommand,
    ): AssessmentPublicationResult {
        val prepared =
            when (val preparation = preparer.prepare(request, exerciseId, row, rubric, command)) {
                PublicationPreparation.ExerciseMaximumChanged -> {
                    return AssessmentPublicationResult.ExerciseMaximumChanged
                }

                PublicationPreparation.SubmissionChanged -> {
                    return AssessmentPublicationResult.SubmissionChanged
                }

                is PublicationPreparation.Ready -> {
                    preparation
                }
            }
        val claim =
            when (val attempt = acquirePublicationClaim(request, exerciseId, row, prepared)) {
                is PublicationClaimAttempt.Acquired -> attempt
                is PublicationClaimAttempt.Refused -> return attempt.result
            }
        try {
            deliverPublication(request, exerciseId, row, prepared, claim.owner)
        } catch (lost: AssessmentSendClaimLostException) {
            return if (lost.deliveryStarted) {
                resultRecorder.reconciliationRequired(exerciseId, row.studentId, prepared.points)
            } else {
                AssessmentPublicationResult.ClaimRejected
            }
        } catch (_: ManualGradingConfirmationPendingException) {
            return resultRecorder.reconciliationRequired(exerciseId, row.studentId, prepared.points)
        }
        if (!renewSendClaim(request.entry.id, exerciseId, row, claim.owner)) {
            return resultRecorder.recordWithLostClaim(request, exerciseId, row, prepared)
        }
        return resultRecorder.record(request, exerciseId, row, prepared, claim.owner)
    }

    private suspend fun acquirePublicationClaim(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        row: AssessmentRow,
        prepared: PublicationPreparation.Ready,
    ): PublicationClaimAttempt {
        val entry = request.entry
        val claimOwner =
            if (prepared.resumed) {
                row.claimOwner ?: return PublicationClaimAttempt.Refused(AssessmentPublicationResult.ClaimRejected)
            } else {
                UUID.randomUUID().toString()
            }
        val outcome =
            try {
                if (prepared.resumed) {
                    if (renewSendClaim(entry.id, exerciseId, row, claimOwner)) {
                        AssessmentSendClaimOutcome.CLAIMED
                    } else {
                        AssessmentSendClaimOutcome.REJECTED
                    }
                } else {
                    withContext(databaseDispatcher) {
                        assessments.claimForSend(
                            AssessmentSendClaimRequest(
                                courseId = entry.id,
                                exerciseId = exerciseId,
                                studentId = row.studentId,
                                expectedRevision = row.revision,
                                owner = claimOwner,
                                allowExpiredTakeover = row.sending,
                                manualSubmissionId = row.assessment.submissionId.takeIf { prepared.manualExercise },
                                expectedCourseRevision = entry.revision,
                            ),
                        )
                    }
                }
            } catch (error: CancellationException) {
                if (!prepared.resumed) {
                    releaseClaimAfterCancellation(entry.id, exerciseId, row, claimOwner)
                }
                throw error
            }
        val refused =
            when (outcome) {
                AssessmentSendClaimOutcome.CLAIMED -> null
                AssessmentSendClaimOutcome.REJECTED -> AssessmentPublicationResult.ClaimRejected
                AssessmentSendClaimOutcome.COURSE_CHANGED -> AssessmentPublicationResult.CourseChanged
                AssessmentSendClaimOutcome.RUBRIC_CHANGED -> AssessmentPublicationResult.RubricChanged
            }
        if (refused != null) return PublicationClaimAttempt.Refused(refused)
        return PublicationClaimAttempt.Acquired(claimOwner)
    }

    private suspend fun releaseClaimAfterCancellation(
        courseId: Long,
        exerciseId: Long,
        row: AssessmentRow,
        owner: String,
    ) {
        withContext(NonCancellable) {
            releaseSendClaim(courseId, exerciseId, row.studentId, row.revision, owner)
        }
    }

    private suspend fun deliverPublication(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        row: AssessmentRow,
        prepared: PublicationPreparation.Ready,
        claimOwner: String,
    ) {
        if (prepared.manualExercise) {
            deliverManualPublication(request, exerciseId, row, prepared, claimOwner)
        } else if (!prepared.resumablePublishedSend) {
            val deliveryStarted = AtomicBoolean(false)
            try {
                try {
                    withSendClaimHeartbeat(request.entry.id, exerciseId, row, claimOwner, deliveryStarted::get) {
                        deliveryStarted.set(true)
                        publishGrade(request, prepared.publication, prepared.points)
                    }
                } catch (failure: DefiniteGradePublicationFailure) {
                    withContext(NonCancellable) {
                        releaseSendClaim(
                            request.entry.id,
                            exerciseId,
                            row.studentId,
                            row.revision,
                            claimOwner,
                        )
                    }
                    throw failure.rejection
                } catch (cancellation: CancellationException) {
                    releaseSendClaimIfPublicationNotLanded(request, exerciseId, row, prepared, claimOwner)
                    throw cancellation
                }
            } finally {
                invalidatePublishedData(request.entry.id, exerciseId, prepared.members)
            }
        } else {
            invalidatePublishedData(request.entry.id, exerciseId, prepared.members)
        }
    }

    /**
     * Probes A+ after a cancelled publish and releases the claim only when the publication
     * demonstrably never arrived. A failed probe keeps the claim so an ambiguous delivery stays
     * fenced.
     */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun releaseSendClaimIfPublicationNotLanded(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        row: AssessmentRow,
        prepared: PublicationPreparation.Ready,
        claimOwner: String,
    ) {
        withContext(NonCancellable) {
            val landed =
                try {
                    gradePublisher.confirmation(request.token, prepared.publication) != null
                } catch (_: Exception) {
                    return@withContext
                }
            if (!landed) {
                releaseSendClaim(request.entry.id, exerciseId, row.studentId, row.revision, claimOwner)
            }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun deliverManualPublication(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        row: AssessmentRow,
        prepared: PublicationPreparation.Ready,
        claimOwner: String,
    ) {
        val entry = request.entry
        val submissionId = requireNotNull(row.assessment.submissionId)
        var deliveryStarted = false
        try {
            val service = manualGrading ?: throw ManualGradingDisabledException()
            deliveryStarted = true
            service.send(
                ManualGradeDeliveryCommand(
                    submissions = submissionSource,
                    token = request.token,
                    courseRevision = entry.revision,
                    target = ManualGradeTarget(entry.id, exerciseId, submissionId),
                    payload =
                        ManualGradePayload(
                            points = prepared.points,
                            maxPoints = prepared.maxPoints,
                            feedbackHtml = prepared.publication.feedbackHtml,
                            gradingData = prepared.gradingData.toString(),
                        ),
                ),
            ) {
                renewSendClaim(entry.id, exerciseId, row, claimOwner)
            }
        } catch (error: CancellationException) {
            releaseManualClaimUnlessDeliveryInFlight(entry.id, exerciseId, row, submissionId, claimOwner)
            throw error
        } catch (error: Exception) {
            releaseManualClaimUnlessDeliveryInFlight(entry.id, exerciseId, row, submissionId, claimOwner)
            throw error
        } finally {
            if (deliveryStarted) invalidatePublishedData(entry.id, exerciseId, prepared.members)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun publishGrade(
        request: AuthorizedCourseRequest,
        publication: GradePublication,
        points: Int,
    ) {
        try {
            gradePublisher.publish(request.token, publication)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (error.definitelyRejected()) throw DefiniteGradePublicationFailure(error)
            val confirmed =
                try {
                    gradePublisher.confirmed(request.token, publication, points)
                } catch (confirmationError: CancellationException) {
                    throw confirmationError
                } catch (confirmationError: Exception) {
                    error.addSuppressed(confirmationError)
                    false
                }
            if (!confirmed) throw error
        }
    }

    private suspend fun <T> withSendClaimHeartbeat(
        courseId: Long,
        exerciseId: Long,
        row: AssessmentRow,
        claimOwner: String,
        deliveryStarted: () -> Boolean,
        block: suspend () -> T,
    ): T =
        coroutineScope {
            val heartbeat =
                launch {
                    while (true) {
                        awaitSendClaimHeartbeat()
                        if (!renewSendClaim(courseId, exerciseId, row, claimOwner)) {
                            throw AssessmentSendClaimLostException(deliveryStarted())
                        }
                    }
                }
            try {
                block()
            } finally {
                heartbeat.cancel()
            }
        }

    private suspend fun renewSendClaim(
        courseId: Long,
        exerciseId: Long,
        row: AssessmentRow,
        owner: String,
    ): Boolean =
        withContext(databaseDispatcher) {
            assessments.renewSendClaim(
                courseId,
                exerciseId,
                row.studentId,
                row.revision,
                owner,
            )
        }

    private suspend fun releaseSendClaim(
        courseId: Long,
        exerciseId: Long,
        studentId: Long,
        expectedRevision: String,
        owner: String,
    ) {
        withContext(databaseDispatcher) {
            assessments.releaseSendClaim(courseId, exerciseId, studentId, expectedRevision, owner)
        }
    }

    /**
     * Releases the send claim unless a callback POST may still be outstanding.
     *
     * A CONFIRMING capability releases the claim: the callback durably accepted the grade, a
     * retry deterministically re-enters confirm-only polling, and holding the claim would block
     * rubric and course-configuration writes without bound.
     */
    private suspend fun releaseManualClaimUnlessDeliveryInFlight(
        courseId: Long,
        exerciseId: Long,
        row: AssessmentRow,
        submissionId: Long,
        claimOwner: String,
    ) {
        withContext(NonCancellable) {
            val callbackMayBeOutstanding = manualGrading?.isDeliveryInFlight(courseId, exerciseId, submissionId) == true
            if (!callbackMayBeOutstanding) {
                releaseSendClaim(courseId, exerciseId, row.studentId, row.revision, claimOwner)
            }
        }
    }

    private fun invalidatePublishedData(
        courseId: Long,
        exerciseId: Long,
        studentIds: Collection<Long>,
    ) {
        submissionContent.invalidateGradingSubmissions(courseId, exerciseId)
        invalidateStudentProgress(courseId, studentIds)
    }
}

private const val SEND_CLAIM_HEARTBEATS_PER_LEASE = 3

private class AssessmentSendClaimLostException(
    val deliveryStarted: Boolean,
) : RuntimeException(null, null, false, false)

private class DefiniteGradePublicationFailure(
    val rejection: Exception,
) : RuntimeException(rejection.message, rejection, false, false)

private fun Exception.definitelyRejected(): Boolean = this is DefiniteGradePublicationRejection
