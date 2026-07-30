package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.courses.AuthorizedCourseRequest
import fi.aalto.cs.hanami.validation.InputValidationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

internal class AssessmentPublicationCoordinator(
    private val rubrics: RubricStore,
    private val assessments: AssessmentStore,
    private val publication: GradePublicationService,
    private val databaseDispatcher: CoroutineDispatcher,
) {
    suspend fun send(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        studentId: Long,
        command: SendAssessmentCommand,
    ): AssessmentSendOutcome {
        if (rubric(request.entry.id, exerciseId) == null) return AssessmentSendOutcome.MissingRubric
        val row = assessment(request.entry.id, exerciseId, studentId) ?: return AssessmentSendOutcome.MissingAssessment
        if (row.status == AssessmentStatus.SENT) return AssessmentSendOutcome.AlreadySent
        if (row.status != AssessmentStatus.READY) return AssessmentSendOutcome.NotReady
        if (row.revision != command.assessmentRevision) {
            return AssessmentSendOutcome.StaleAssessment
        }
        if (exerciseId in request.entry.manualGradingExercises && row.assessment.submissionId == null) {
            return AssessmentSendOutcome.MissingManualSubmission
        }
        val publishedRubric = requireNotNull(row.assessment.rubricSnapshot)
        try {
            row.assessment.validatedFor(publishedRubric, requireComplete = true)
        } catch (_: InputValidationException) {
            return AssessmentSendOutcome.IncompleteAssessment
        }
        return when (val result = publication.send(request, exerciseId, row, publishedRubric, command)) {
            is AssessmentPublicationResult.Published -> AssessmentSendOutcome.Sent(result.response)
            AssessmentPublicationResult.ClaimRejected -> rejectedSendOutcome(request.entry.id, exerciseId, studentId)
            AssessmentPublicationResult.CourseChanged -> AssessmentSendOutcome.StaleCourse
            AssessmentPublicationResult.ExerciseMaximumChanged -> AssessmentSendOutcome.ExerciseMaximumChanged
            AssessmentPublicationResult.RubricChanged -> AssessmentSendOutcome.StaleRubric
            AssessmentPublicationResult.SubmissionChanged -> AssessmentSendOutcome.StaleSubmission
        }
    }

    private suspend fun rubric(
        courseId: Long,
        exerciseId: Long,
    ): VersionedRubric? = withContext(databaseDispatcher) { rubrics.get(courseId, exerciseId) }

    private suspend fun assessment(
        courseId: Long,
        exerciseId: Long,
        studentId: Long,
    ): AssessmentRow? = withContext(databaseDispatcher) { assessments.get(courseId, exerciseId, studentId) }

    private suspend fun rejectedSendOutcome(
        courseId: Long,
        exerciseId: Long,
        studentId: Long,
    ): AssessmentSendOutcome =
        when (val current = assessment(courseId, exerciseId, studentId)) {
            null -> {
                AssessmentSendOutcome.MissingAssessment
            }

            else -> {
                when {
                    current.status == AssessmentStatus.SENT -> AssessmentSendOutcome.AlreadySent
                    current.status != AssessmentStatus.READY -> AssessmentSendOutcome.NotReady
                    current.sending -> AssessmentSendOutcome.Sending
                    else -> AssessmentSendOutcome.StaleAssessment
                }
            }
        }
}
