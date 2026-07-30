package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.courses.AuthorizedCourseRequest
import fi.aalto.cs.hanami.courses.CourseService
import fi.aalto.cs.hanami.manualgrading.ManualGradingService
import fi.aalto.cs.hanami.submissions.SubmissionContentService
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

internal data class GradingRepositories(
    val rubrics: RubricStore,
    val assessments: AssessmentStore,
    val assignments: GradingAssignmentStore,
)

internal data class GradingCollaborators(
    val courses: CourseService,
    val submissionContent: SubmissionContentService,
    val manualGrading: ManualGradingService?,
)

internal data class GradingRuntime(
    val databaseDispatcher: CoroutineDispatcher,
    val onPublicationReconciliationRequired: () -> Unit = {},
)

/**
 * Coordinates rubrics, assignments, assessment editing, queues, and grade publication.
 *
 * Exercise-scoped operations verify that the exercise belongs to the authorized course. Save and
 * send methods return typed outcomes for ownership, revision, and delivery conflicts.
 */
class GradingService internal constructor(
    repositories: GradingRepositories,
    collaborators: GradingCollaborators,
    publicationDependencies: GradePublicationDependencies,
    runtime: GradingRuntime,
) {
    private val rubrics = repositories.rubrics
    private val assessments = repositories.assessments
    private val courses = collaborators.courses
    private val databaseDispatcher = runtime.databaseDispatcher
    private val assignmentCoordinator =
        GradingAssignmentCoordinator(
            assessments,
            repositories.assignments,
            courses,
            collaborators.submissionContent,
            databaseDispatcher,
        )
    private val overviewQueries =
        GradingOverviewQueryService(repositories.assignments, rubrics, courses, databaseDispatcher)
    private val assessmentEditing =
        AssessmentEditingService(
            assessments,
            rubrics,
            collaborators.submissionContent,
            collaborators.manualGrading,
            databaseDispatcher,
        )
    private val gradePublication =
        GradePublicationService(
            assessments,
            publicationDependencies,
            GradePublicationRuntime(
                databaseDispatcher = databaseDispatcher,
                invalidateStudentProgress = courses::invalidateStudentProgress,
                onReconciliationRequired = runtime.onPublicationReconciliationRequired,
            ),
        )
    private val publication =
        AssessmentPublicationCoordinator(
            rubrics,
            assessments,
            gradePublication,
            databaseDispatcher,
        )

    suspend fun rubricExerciseCatalog(
        request: AuthorizedCourseRequest,
        lang: String,
    ): RubricExerciseCatalog {
        val snapshot = courses.snapshot(request, lang)
        val exercises =
            snapshot.weeks.flatMap { week ->
                week.modules.flatMap { module ->
                    module.assignments.map { exercise ->
                        RubricExerciseCatalogEntry(
                            exerciseId = exercise.id,
                            name = exercise.name,
                            weekName = week.name,
                            maxPoints = exercise.maxPoints,
                            rubric = null,
                        )
                    }
                }
            }
        val exerciseIds = exercises.mapTo(linkedSetOf(), RubricExerciseCatalogEntry::exerciseId)
        val rubricByExercise =
            withContext(databaseDispatcher) {
                rubrics.infoByExerciseIds(request.entry.id, exerciseIds)
            }
        return RubricExerciseCatalog(
            exercises.map { exercise ->
                exercise.copy(rubric = rubricByExercise[exercise.exerciseId])
            },
        )
    }

    suspend fun rubric(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
    ): VersionedRubric? {
        courses.requireExercise(request, exerciseId)
        return withContext(databaseDispatcher) { rubrics.get(request.entry.id, exerciseId) }
    }

    suspend fun putRubric(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        rubric: Rubric,
        expectedRevision: Long?,
    ): RubricWriteOutcome {
        val exercise = courses.requireExercise(request, exerciseId)
        rubric.validate(exercise.maxPoints)
        return withContext(databaseDispatcher) {
            rubrics.put(
                request.entry.id,
                exerciseId,
                rubric,
                request.identity.userId,
                expectedRevision,
                request.entry.revision,
            )
        }
    }

    suspend fun deleteRubric(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        expectedRevision: Long,
    ): RubricDeleteOutcome {
        courses.requireExercise(request, exerciseId)
        return withContext(databaseDispatcher) {
            rubrics.delete(request.entry.id, exerciseId, expectedRevision, request.entry.revision)
        }
    }

    suspend fun studentAssessments(
        courseId: Long,
        studentId: Long,
        cursor: String?,
    ): StudentAssessmentSummaryPage =
        withContext(databaseDispatcher) {
            val page =
                assessments.listSentForStudentSummaryPage(
                    courseId,
                    studentId,
                    StudentAssessmentRef.parseCursor(cursor),
                )
            StudentAssessmentSummaryPage(
                items = page.items,
                nextCursor = page.nextCursor,
            )
        }

    suspend fun studentAssessment(
        courseId: Long,
        studentId: Long,
        assessmentRef: String?,
    ): StudentAssessmentView? =
        withContext(databaseDispatcher) {
            val ref = StudentAssessmentRef.parse(assessmentRef)
            assessments
                .getSentForStudent(courseId, studentId, ref)
                ?.let { row -> studentAssessmentView(row.exerciseId, row) }
        }

    suspend fun assignmentOverview(
        request: AuthorizedCourseRequest,
        query: AssignmentOverviewQuery,
    ): AssignmentOverviewReadOutcome = overviewQueries.assignments(request, query)

    suspend fun gradingOverview(courseId: Long): GradingOverviewReadOutcome = overviewQueries.overview(courseId)

    suspend fun assignments(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        limit: Int,
        cursor: String?,
    ): GradingAssignmentPage {
        courses.requireExercise(request, exerciseId)
        return assignmentCoordinator.list(request.entry.id, exerciseId, limit, cursor)
    }

    suspend fun assignment(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        studentId: Long,
    ): GradingAssignment? {
        courses.requireExercise(request, exerciseId)
        return assignmentCoordinator.assignment(request.entry.id, exerciseId, studentId)
    }

    suspend fun setAssignments(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        changes: List<AssignmentPutEntry>,
    ): SetAssignmentsOutcome {
        courses.requireExercise(request, exerciseId)
        return assignmentCoordinator.set(request, exerciseId, changes)
    }

    suspend fun queue(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        query: GradingQueueQuery,
    ): GradingQueueReadOutcome {
        courses.requireExercise(request, exerciseId)
        return assignmentCoordinator.queue(request, exerciseId, query)
    }

    suspend fun queueEntry(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        studentId: Long,
    ): GradingQueueEntry? {
        courses.requireExercise(request, exerciseId)
        return assignmentCoordinator.queueEntry(request, exerciseId, studentId)
    }

    suspend fun autoAssign(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        replaceExisting: Boolean,
    ): AutoAssignOutcome {
        courses.requireExercise(request, exerciseId)
        withContext(databaseDispatcher) { rubrics.get(request.entry.id, exerciseId) } ?: return AutoAssignOutcome.MissingRubric
        return assignmentCoordinator.autoAssign(request, exerciseId, replaceExisting)
    }

    suspend fun assessment(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        studentId: Long,
    ): AssessmentAccessOutcome {
        courses.requireExercise(request, exerciseId)
        return assessmentEditing.access(request, exerciseId, studentId)
    }

    suspend fun saveAssessment(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        studentId: Long,
        command: SaveAssessmentCommand,
    ): AssessmentSaveOutcome {
        courses.requireExercise(request, exerciseId)
        return assessmentEditing.save(request, exerciseId, studentId, command)
    }

    suspend fun readyAssessments(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        afterStudentId: Long?,
    ): ReadyAssessmentPage {
        courses.requireExercise(request, exerciseId)
        return assessmentEditing.ready(request.entry.id, exerciseId, afterStudentId)
    }

    suspend fun deleteInternalAssessments(
        courseId: Long,
        exerciseId: Long,
        studentId: Long?,
    ): Int = assessmentEditing.deleteInternal(courseId, exerciseId, studentId)

    suspend fun send(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        studentId: Long,
        command: SendAssessmentCommand,
    ): AssessmentSendOutcome {
        courses.requireExercise(request, exerciseId)
        return publication.send(request, exerciseId, studentId, command)
    }
}
