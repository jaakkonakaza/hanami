package fi.aalto.cs.hanami.manualgrading

import fi.aalto.cs.hanami.courses.ManualGradingCourseReference

/**
 * Authenticates manual-grading administration requests and exposes capability maintenance.
 *
 * This service manages registrations and internal assessment cleanup. Grade delivery remains in
 * [ManualGradingService].
 */
class ManualGradingAdminService internal constructor(
    private val manualGrading: ManualGradingService?,
    private val courseForExercise: suspend (Long) -> ManualGradingCourseReference?,
    private val deleteInternalAssessments: suspend (Long, Long, Long?) -> Int,
) {
    internal suspend fun list(
        secret: String?,
        courseId: Long,
        exerciseId: Long?,
        cursor: ManualGradingCursor?,
        limit: Int,
    ): ManualGradingCapabilityPage = requireEnabled().list(secret, courseId, exerciseId, cursor, limit)

    suspend fun register(
        secret: String?,
        registration: ManualGradingCapabilityRegistration,
    ): ManualGradingCapabilityView = requireEnabled().register(secret, registration)

    suspend fun delete(
        secret: String?,
        courseId: Long,
        exerciseId: Long,
    ): ManualGradingDeletionOutcome = requireEnabled().delete(secret, courseId, exerciseId)

    suspend fun delete(
        secret: String?,
        courseId: Long,
        exerciseId: Long,
        submissionId: Long,
    ): ManualGradingDeletionOutcome = requireEnabled().delete(secret, courseId, exerciseId, submissionId)

    suspend fun deleteAssessments(
        secret: String?,
        courseId: Long,
        exerciseId: Long,
        studentId: Long?,
    ): Int {
        requireEnabled().authenticateRegistration(secret)
        return deleteInternalAssessments(courseId, exerciseId, studentId)
    }

    internal suspend fun courseForExercise(
        secret: String?,
        exerciseId: Long,
    ): ManualGradingCourseReference {
        requireEnabled().authenticateRegistration(secret)
        return courseForExercise(exerciseId) ?: throw ManualGradingExerciseNotFoundException(exerciseId)
    }

    private fun requireEnabled(): ManualGradingService = manualGrading ?: throw ManualGradingDisabledException()
}

/** Indicates that no configured course owns the requested manual-grading exercise. */
class ManualGradingExerciseNotFoundException(
    exerciseId: Long,
) : RuntimeException("Manual grading exercise $exerciseId is not configured")
