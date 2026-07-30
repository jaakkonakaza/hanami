package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.courses.AuthorizedCourseRequest
import fi.aalto.cs.hanami.courses.CourseService
import fi.aalto.cs.hanami.courses.StudentView
import fi.aalto.cs.hanami.courses.visibleTo
import fi.aalto.cs.hanami.validation.validateInput
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

sealed interface GradingOverviewReadOutcome {
    data class Snapshot(
        val value: GradingOverviewSnapshot,
    ) : GradingOverviewReadOutcome

    data class TooLarge(
        val dimension: String,
        val limit: Int,
    ) : GradingOverviewReadOutcome
}

sealed interface AssignmentOverviewReadOutcome {
    data class Page(
        val value: AssignmentOverviewPage,
    ) : AssignmentOverviewReadOutcome

    data class TooLarge(
        val limit: Int,
    ) : AssignmentOverviewReadOutcome
}

internal class GradingOverviewQueryService(
    private val assignments: GradingAssignmentStore,
    private val rubrics: RubricStore,
    private val courses: CourseService,
    private val databaseDispatcher: CoroutineDispatcher,
) {
    suspend fun assignments(
        request: AuthorizedCourseRequest,
        query: AssignmentOverviewQuery,
    ): AssignmentOverviewReadOutcome {
        val rows =
            withContext(databaseDispatcher) {
                assignments.effectiveAssignments(
                    courseId = request.entry.id,
                    assigneeUserId = request.identity.userId.takeUnless { query.includeAllAssignees },
                    limit = MAX_GRADING_QUERY_ENTRIES,
                )
            }
        if (rows.exceededLimit) {
            return AssignmentOverviewReadOutcome.TooLarge(MAX_GRADING_QUERY_ENTRIES)
        }
        val sources =
            coroutineScope {
                val students = async { courses.students(request).associateBy(StudentView::id) }
                val rubricInfo =
                    async(databaseDispatcher) {
                        rubrics.infoByExerciseIds(
                            request.entry.id,
                            rows.items.mapTo(linkedSetOf(), EffectiveAssignmentRow::exerciseId),
                        )
                    }
                students.await() to rubricInfo.await()
            }
        val normalizedSearch = query.search.trim().lowercase()
        val filtered =
            rows.items
                .asSequence()
                .map { row ->
                    val student = sources.first[row.studentId]?.visibleTo(request.role, request.entry)
                    AssignmentOverviewEntry(
                        exerciseId = row.exerciseId,
                        exerciseTitle = sources.second[row.exerciseId]?.title ?: "#${row.exerciseId}",
                        studentId = row.studentId,
                        fullName = student?.fullName ?: student?.username,
                        languageTags = languageTags(student?.tagSlugs.orEmpty(), request.entry.languages),
                        assigneeUserId = row.assigneeUserId,
                        assessmentStatus = row.assessmentStatus,
                    )
                }.filter { entry ->
                    normalizedSearch.isEmpty() ||
                        normalizedSearch in entry.exerciseTitle.lowercase() ||
                        normalizedSearch in entry.fullName.orEmpty().lowercase() ||
                        normalizedSearch in entry.studentId.toString() ||
                        normalizedSearch in entry.exerciseId.toString()
                }.filter { entry ->
                    when (query.status) {
                        AssignmentOverviewStatusFilter.ALL -> true
                        AssignmentOverviewStatusFilter.NOT_STARTED -> entry.assessmentStatus == null
                        AssignmentOverviewStatusFilter.DRAFT -> entry.assessmentStatus == AssessmentStatus.DRAFT
                        AssignmentOverviewStatusFilter.READY -> entry.assessmentStatus == AssessmentStatus.READY
                        AssignmentOverviewStatusFilter.SENT -> entry.assessmentStatus == AssessmentStatus.SENT
                    }
                }.sortedWith(
                    compareBy<AssignmentOverviewEntry>(
                        { it.exerciseTitle.lowercase() },
                        { (it.fullName ?: it.studentId.toString()).lowercase() },
                        AssignmentOverviewEntry::exerciseId,
                        AssignmentOverviewEntry::studentId,
                    ),
                ).toList()
        val binding =
            GradingPageBinding(
                scope = "assignment-overview-query",
                courseId = request.entry.id,
                filter =
                    gradingQueryFingerprint(
                        query.includeAllAssignees.toString(),
                        request.identity.userId.toString(),
                        query.search.trim(),
                        query.status.name,
                    ),
                limit = query.limit,
            )
        val start = GradingCursorCodec.decode(query.cursor, binding)?.primary?.minus(1) ?: 0
        validateInput(start in 0..filtered.size.toLong()) { "invalid assignment overview cursor" }
        val fromIndex = start.toInt()
        val toIndex = minOf(fromIndex + query.limit, filtered.size)

        fun cursorAt(index: Int): String =
            GradingCursorCodec.encode(
                GradingPageCursor(index.toLong() + 1),
                binding,
            )

        return AssignmentOverviewReadOutcome.Page(
            AssignmentOverviewPage(
                items = filtered.subList(fromIndex, toIndex),
                total = filtered.size,
                previousCursor =
                    fromIndex
                        .takeIf { it > 0 }
                        ?.let { cursorAt(maxOf(0, it - query.limit)) },
                nextCursor = toIndex.takeIf { it < filtered.size }?.let(::cursorAt),
            ),
        )
    }

    suspend fun overview(courseId: Long): GradingOverviewReadOutcome {
        val result =
            withContext(databaseDispatcher) {
                assignments.overviewSnapshot(courseId)
            }
        if (result.exceededExerciseLimit) {
            return GradingOverviewReadOutcome.TooLarge("exercises", MAX_GRADING_OVERVIEW_EXERCISES)
        }
        if (result.exceededWorkloadLimit) {
            return GradingOverviewReadOutcome.TooLarge("workloads", MAX_GRADING_OVERVIEW_WORKLOADS)
        }
        return GradingOverviewReadOutcome.Snapshot(result.snapshot)
    }
}
