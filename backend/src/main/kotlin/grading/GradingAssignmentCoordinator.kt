package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.courses.AuthorizedCourseRequest
import fi.aalto.cs.hanami.courses.CourseService
import fi.aalto.cs.hanami.submissions.SubmissionContentService
import fi.aalto.cs.hanami.validation.isJavaScriptSafePositiveInteger
import fi.aalto.cs.hanami.validation.validateInput
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

sealed interface SetAssignmentsOutcome {
    data object Applied : SetAssignmentsOutcome

    data object StaleCourse : SetAssignmentsOutcome
}

internal class GradingAssignmentCoordinator(
    private val assessments: AssessmentStore,
    private val assignments: GradingAssignmentStore,
    private val courses: CourseService,
    private val submissions: SubmissionContentService,
    private val databaseDispatcher: CoroutineDispatcher,
) {
    private val autoAssignments =
        AutoAssignmentCoordinator(assessments, assignments, courses, submissions, databaseDispatcher)

    suspend fun list(
        courseId: Long,
        exerciseId: Long,
        limit: Int,
        cursor: String?,
    ): GradingAssignmentPage =
        withContext(databaseDispatcher) {
            assignments.listPage(courseId, exerciseId, limit, cursor)
        }

    suspend fun assignment(
        courseId: Long,
        exerciseId: Long,
        studentId: Long,
    ): GradingAssignment? =
        withContext(databaseDispatcher) {
            assignments.get(courseId, exerciseId, studentId)
        }

    suspend fun set(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        changes: List<AssignmentPutEntry>,
    ): SetAssignmentsOutcome {
        validateInput(changes.size <= MAX_GRADING_PAGE_SIZE) {
            "at most $MAX_GRADING_PAGE_SIZE assignments may be changed at once"
        }
        validateInput(changes.distinctBy { it.studentId }.size == changes.size) { "student ids must be unique" }
        validateInput(changes.all { it.studentId.isJavaScriptSafePositiveInteger() }) {
            "student ids must be positive safe integers"
        }
        val graderIds = request.entry.graders.mapTo(mutableSetOf()) { it.userId }
        validateInput(changes.all { it.assigneeUserId == null || it.assigneeUserId in graderIds }) {
            "assignees must be configured graders"
        }
        return when (
            persist(
                request.entry.id,
                exerciseId,
                changes.map { it.studentId to it.assigneeUserId },
                request.identity.userId,
                request.entry.revision,
            )
        ) {
            AssignmentWriteOutcome.Applied -> SetAssignmentsOutcome.Applied
            AssignmentWriteOutcome.StaleCourse -> SetAssignmentsOutcome.StaleCourse
            is AssignmentWriteOutcome.Conflict -> error("unconditional assignment write cannot conflict")
        }
    }

    suspend fun queue(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        query: GradingQueueQuery,
    ): GradingQueueReadOutcome =
        buildGradingQueueQuery(
            queueContext(request, exerciseId),
            submissions,
            query,
        )

    suspend fun queueEntry(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        studentId: Long,
    ): GradingQueueEntry? =
        buildGradingQueueEntry(
            queueContext(request, exerciseId),
            submissions,
            studentId,
        )

    private fun queueContext(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
    ) = GradingQueueContext(
        request = request,
        exerciseId = exerciseId,
        assessments = assessments,
        assignments = assignments,
        courses = courses,
        databaseDispatcher = databaseDispatcher,
    )

    suspend fun autoAssign(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        replaceExisting: Boolean,
    ): AutoAssignOutcome = autoAssignments.assign(request, exerciseId, replaceExisting)

    private suspend fun persist(
        courseId: Long,
        exerciseId: Long,
        changes: List<Pair<Long, Long?>>,
        authorUserId: Long,
        expectedCourseRevision: Long,
    ): AssignmentWriteOutcome =
        withContext(databaseDispatcher) {
            assignments.bulkSet(courseId, exerciseId, changes, authorUserId, expectedCourseRevision)
        }
}
