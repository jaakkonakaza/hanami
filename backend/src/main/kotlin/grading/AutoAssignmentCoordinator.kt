package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.courses.AuthorizedCourseRequest
import fi.aalto.cs.hanami.courses.CourseService
import fi.aalto.cs.hanami.submissions.GradingSubmissionSnapshot
import fi.aalto.cs.hanami.submissions.SubmissionContentService
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Result of an automatic assignment run.
 *
 * [Conflict] means an assignment changed after the run read the current assignees, so nothing was
 * written and the caller has to start from the current state.
 */
sealed interface AutoAssignOutcome {
    data class Assigned(
        val assignmentCount: Int,
    ) : AutoAssignOutcome

    data object MissingRubric : AutoAssignOutcome

    data object Conflict : AutoAssignOutcome

    data object StaleCourse : AutoAssignOutcome
}

private data class AutoAssignmentBalance(
    val retainedAssignmentCount: Int,
    val assignmentCounts: MutableMap<Long, Int>,
)

private data class AutoAssignmentRun(
    val id: String,
    val request: AuthorizedCourseRequest,
    val exerciseId: Long,
    val replaceExisting: Boolean,
    val assistants: List<AssignableAssistant>,
) {
    val assistantIds = assistants.mapTo(mutableSetOf(), AssignableAssistant::userId)
}

internal class AutoAssignmentCoordinator(
    private val assessments: AssessmentStore,
    private val assignments: GradingAssignmentStore,
    private val courses: CourseService,
    private val submissions: SubmissionContentService,
    private val databaseDispatcher: CoroutineDispatcher,
) {
    suspend fun assign(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        replaceExisting: Boolean,
    ): AutoAssignOutcome {
        val assistants =
            request.entry.graders.map {
                AssignableAssistant(it.userId, it.languages, it.gradingTags)
            }
        val queueSnapshot = requireNotNull(submissions.gradingSubmissions(request, exerciseId))
        val run = AutoAssignmentRun(UUID.randomUUID().toString(), request, exerciseId, replaceExisting, assistants)
        try {
            withContext(databaseDispatcher) {
                assignments.beginAutoAssignmentPlan(run.id, request.entry.id, exerciseId)
            }
            val balance = stageObservedAssignments(run)
            val plannedAssignmentCount =
                if (assistants.isEmpty()) {
                    0
                } else {
                    stageQueueCandidates(run, queueSnapshot)
                    resolveCandidates(
                        run.id,
                        request.entry.id,
                        exerciseId,
                        balance.assignmentCounts,
                    )
                }
            return applyPlan(
                run.id,
                request,
                exerciseId,
                balance.retainedAssignmentCount + plannedAssignmentCount,
            )
        } finally {
            withContext(NonCancellable + databaseDispatcher) {
                assignments.discardAutoAssignmentPlan(run.id)
            }
        }
    }

    private suspend fun stageObservedAssignments(run: AutoAssignmentRun): AutoAssignmentBalance {
        val assignmentCounts = mutableMapOf<Long, Int>()
        var retainedAssignmentCount = 0
        var observedAfter: Long? = null
        do {
            val page =
                withContext(databaseDispatcher) {
                    assignments.listObservedPage(run.request.entry.id, run.exerciseId, observedAfter)
                }
            val staged =
                page.items.map { observed ->
                    val retain =
                        !run.replaceExisting &&
                            (run.assistants.isEmpty() || observed.assigneeUserId in run.assistantIds)
                    if (retain) {
                        retainedAssignmentCount += 1
                        if (run.assistants.isNotEmpty()) {
                            assignmentCounts.merge(observed.assigneeUserId, 1, Int::plus)
                        }
                    }
                    AutoAssignmentPlanRow(
                        studentId = observed.studentId,
                        expectedRevision = observed.revision,
                        eligibleAssigneeUserIds = null,
                        assigneeUserId = observed.assigneeUserId.takeIf { retain },
                        writeRequired = !retain,
                    )
                }
            withContext(databaseDispatcher) {
                assignments.stageAutoAssignmentPlanRows(run.id, run.request.entry.id, run.exerciseId, staged)
            }
            requireGradingCursorProgress(observedAfter, page.nextStudentId, "automatic assignment observation")
            observedAfter = page.nextStudentId
        } while (observedAfter != null)
        return AutoAssignmentBalance(retainedAssignmentCount, assignmentCounts)
    }

    private suspend fun stageQueueCandidates(
        run: AutoAssignmentRun,
        queueSnapshot: GradingSubmissionSnapshot,
    ) {
        var queueCursor: String? = null
        var queueAfterStudentId: Long? = null
        do {
            val queue =
                buildGradingQueuePageFromSnapshot(
                    GradingQueueContext(
                        request = run.request,
                        exerciseId = run.exerciseId,
                        assessments = assessments,
                        assignments = assignments,
                        courses = courses,
                        databaseDispatcher = databaseDispatcher,
                    ),
                    queueSnapshot,
                    MAX_GRADING_PAGE_SIZE,
                    queueCursor,
                )
            val observed =
                withContext(databaseDispatcher) {
                    assignments.getObservedMany(
                        run.request.entry.id,
                        run.exerciseId,
                        queue.entries.map(GradingQueueEntry::studentId),
                    )
                }
            val candidates =
                queue.entries.mapNotNull { queued ->
                    val current = observed[queued.studentId]
                    if (!run.replaceExisting && current?.assigneeUserId in run.assistantIds) return@mapNotNull null
                    val student =
                        AssignableStudent(
                            queued.studentId,
                            queued.languageTags + queued.claimedTagSlugs,
                        )
                    eligibleAssistants(student, run.assistants, run.request.entry.languages)
                        .map(AssignableAssistant::userId)
                        .distinct()
                        .takeIf { it.isNotEmpty() }
                        ?.let {
                            AutoAssignmentPlanRow(
                                studentId = queued.studentId,
                                expectedRevision = current?.revision,
                                eligibleAssigneeUserIds = it,
                                assigneeUserId = null,
                            )
                        }
                }
            withContext(databaseDispatcher) {
                assignments.stageAutoAssignmentPlanRows(
                    run.id,
                    run.request.entry.id,
                    run.exerciseId,
                    candidates,
                )
            }
            val lastStudentId = queue.entries.lastOrNull()?.studentId
            check(
                queue.nextCursor == null ||
                    (
                        lastStudentId != null &&
                            (queueAfterStudentId == null || lastStudentId > queueAfterStudentId)
                    ),
            ) {
                "automatic assignment queue returned a non-advancing cursor"
            }
            queueAfterStudentId = lastStudentId ?: queueAfterStudentId
            queueCursor = queue.nextCursor
        } while (queueCursor != null)
    }

    private suspend fun resolveCandidates(
        runId: String,
        courseId: Long,
        exerciseId: Long,
        assignmentCounts: MutableMap<Long, Int>,
    ): Int {
        var plannedAssignmentCount = 0
        var candidateAfter: GradingPageCursor? = null
        do {
            val page =
                withContext(databaseDispatcher) {
                    assignments.listAutoAssignmentCandidatesPage(
                        runId,
                        courseId,
                        exerciseId,
                        candidateAfter,
                    )
                }
            val resolutions =
                page.items.map { candidate ->
                    val assigneeUserId =
                        candidate.eligibleAssigneeUserIds.minWith(
                            compareBy({ assignmentCounts[it] ?: 0 }, { it }),
                        )
                    assignmentCounts.merge(assigneeUserId, 1, Int::plus)
                    candidate.studentId to assigneeUserId
                }
            plannedAssignmentCount += resolutions.size
            withContext(databaseDispatcher) {
                assignments.resolveAutoAssignmentCandidates(
                    runId,
                    courseId,
                    exerciseId,
                    resolutions,
                )
            }
            checkCandidateCursorProgress(candidateAfter, page.nextCursor)
            candidateAfter = page.nextCursor
        } while (candidateAfter != null)
        return plannedAssignmentCount
    }

    private suspend fun applyPlan(
        runId: String,
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        assignmentCount: Int,
    ): AutoAssignOutcome =
        when (
            withContext(databaseDispatcher) {
                assignments.applyAutoAssignmentPlan(
                    runId,
                    request.entry.id,
                    exerciseId,
                    request.identity.userId,
                    request.entry.revision,
                )
            }
        ) {
            is AssignmentWriteOutcome.Conflict -> AutoAssignOutcome.Conflict
            AssignmentWriteOutcome.StaleCourse -> AutoAssignOutcome.StaleCourse
            AssignmentWriteOutcome.Applied -> AutoAssignOutcome.Assigned(assignmentCount)
        }
}

private fun checkCandidateCursorProgress(
    previous: GradingPageCursor?,
    next: GradingPageCursor?,
) {
    check(
        next == null ||
            previous == null ||
            next.primary > previous.primary ||
            (next.primary == previous.primary && next.secondary > previous.secondary),
    ) {
        "automatic assignment candidates returned a non-advancing cursor"
    }
}
