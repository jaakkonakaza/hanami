package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.courses.AuthorizedCourseRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory

private val logger = LoggerFactory.getLogger("fi.aalto.cs.hanami.Grading")

internal class GradePublicationResultRecorder(
    private val assessments: AssessmentStore,
    private val publicationRecorder: AssessmentPublicationRecorder,
    private val databaseDispatcher: CoroutineDispatcher,
    private val onReconciliationRequired: () -> Unit,
) {
    @Suppress("TooGenericExceptionCaught")
    suspend fun record(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        row: AssessmentRow,
        prepared: PublicationPreparation.Ready,
        claimOwner: String,
    ): AssessmentPublicationResult {
        val entry = request.entry
        try {
            val recorded =
                publicationRecorder.record(
                    AssessmentPublicationRecord(
                        courseId = entry.id,
                        exerciseId = exerciseId,
                        studentId = row.studentId,
                        expectedRevision = row.revision,
                        claimOwner = claimOwner,
                        sentByUserId = request.identity.userId,
                        manualSubmissionId = row.assessment.submissionId.takeIf { prepared.manualExercise },
                    ),
                )
            if (!recorded) {
                logger.error(
                    "Grade for student {} on exercise {} was posted to A+ but the assessment changed before it was recorded",
                    row.studentId,
                    exerciseId,
                )
                return publicationResult(
                    row.studentId,
                    prepared.points,
                    recordingState(entry.id, exerciseId, row.studentId),
                )
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            logger.error(
                "Grade for student {} on exercise {} was posted to A+ but marking it sent failed; " +
                    "do not resend before reconciling",
                row.studentId,
                exerciseId,
                error,
            )
            return publicationResult(
                row.studentId,
                prepared.points,
                recordingState(entry.id, exerciseId, row.studentId),
            )
        }
        return AssessmentPublicationResult.Published(
            AssessmentPublicationResponse(
                studentId = row.studentId,
                points = prepared.points,
                state = AssessmentPublicationState.RECORDED,
            ),
        )
    }

    fun reconciliationRequired(
        exerciseId: Long,
        studentId: Long,
        points: Int,
    ): AssessmentPublicationResult.Published {
        logger.error(
            "Grade for student {} on exercise {} may already be in A+ but is not confirmed; " +
                "resend the unchanged assessment to reconcile",
            studentId,
            exerciseId,
        )
        return publicationResult(studentId, points, AssessmentPublicationState.RECONCILIATION_REQUIRED)
    }

    suspend fun recordWithLostClaim(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        row: AssessmentRow,
        prepared: PublicationPreparation.Ready,
    ): AssessmentPublicationResult.Published {
        logger.error(
            "Grade for student {} on exercise {} was posted to A+ but its send claim was lost before recording",
            row.studentId,
            exerciseId,
        )
        return publicationResult(
            row.studentId,
            prepared.points,
            recordingState(request.entry.id, exerciseId, row.studentId),
        )
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun recordingState(
        courseId: Long,
        exerciseId: Long,
        studentId: Long,
    ): AssessmentPublicationState =
        try {
            val assessment = withContext(databaseDispatcher) { assessments.get(courseId, exerciseId, studentId) }
            if (assessment?.status == AssessmentStatus.SENT) {
                AssessmentPublicationState.RECORDED
            } else {
                AssessmentPublicationState.RECONCILIATION_REQUIRED
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            logger.error(
                "Could not verify whether the published grade for student {} on exercise {} was recorded",
                studentId,
                exerciseId,
                error,
            )
            AssessmentPublicationState.RECONCILIATION_REQUIRED
        }

    private fun publicationResult(
        studentId: Long,
        points: Int,
        state: AssessmentPublicationState,
    ): AssessmentPublicationResult.Published {
        if (state == AssessmentPublicationState.RECONCILIATION_REQUIRED) notifyReconciliationRequired()
        return AssessmentPublicationResult.Published(
            AssessmentPublicationResponse(
                studentId = studentId,
                points = points,
                state = state,
            ),
        )
    }

    @Suppress("TooGenericExceptionCaught")
    private fun notifyReconciliationRequired() {
        try {
            onReconciliationRequired()
        } catch (error: Exception) {
            logger.error("Grade publication reconciliation observer failed", error)
        }
    }
}
