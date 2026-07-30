package fi.aalto.cs.hanami.grading

import org.jetbrains.exposed.v1.core.IColumnType
import org.jetbrains.exposed.v1.core.LongColumnType
import org.jetbrains.exposed.v1.core.statements.StatementType
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.sql.ResultSet

internal data class EffectiveAssignmentRow(
    val exerciseId: Long,
    val studentId: Long,
    val assigneeUserId: Long,
    val assessmentStatus: AssessmentStatus?,
)

internal data class EffectiveAssignmentSlice(
    val items: List<EffectiveAssignmentRow>,
    val exceededLimit: Boolean,
)

internal data class GradingOverviewSnapshotSlice(
    val snapshot: GradingOverviewSnapshot,
    val exceededExerciseLimit: Boolean,
    val exceededWorkloadLimit: Boolean,
)

internal const val MAX_GRADING_OVERVIEW_EXERCISES = 2_000
internal const val MAX_GRADING_OVERVIEW_WORKLOADS = 10_000

/**
 * Read model shared by the staff assignment query and complete grading overview.
 *
 * Explicit assignments override assessment grader claims for the same exercise/student key.
 * Implementations must apply that rule before filtering or aggregating.
 */
internal interface GradingOverviewReadStore {
    fun effectiveAssignments(
        courseId: Long,
        assigneeUserId: Long?,
        limit: Int,
    ): EffectiveAssignmentSlice

    fun overviewSnapshot(
        courseId: Long,
        exerciseLimit: Int = MAX_GRADING_OVERVIEW_EXERCISES,
        workloadLimit: Int = MAX_GRADING_OVERVIEW_WORKLOADS,
    ): GradingOverviewSnapshotSlice
}

/** Deterministic implementation used by store contract tests. */
internal class InMemoryGradingOverviewReadStore(
    assignments: List<CourseAssignmentRow>,
    assessments: List<GradingOverviewAssessmentRow>,
) : GradingOverviewReadStore {
    private val effective =
        run {
            val assessmentByKey = assessments.associateBy { it.exerciseId to it.studentId }
            val assignedKeys = assignments.mapTo(mutableSetOf()) { it.exerciseId to it.studentId }
            (
                assignments.map { assignment ->
                    EffectiveAssignmentRow(
                        assignment.exerciseId,
                        assignment.studentId,
                        assignment.assigneeUserId,
                        assessmentByKey[assignment.exerciseId to assignment.studentId]?.status,
                    )
                } +
                    assessments
                        .asSequence()
                        .filter { (it.exerciseId to it.studentId) !in assignedKeys }
                        .map {
                            EffectiveAssignmentRow(
                                it.exerciseId,
                                it.studentId,
                                it.graderUserId,
                                it.status,
                            )
                        }.toList()
            ).sortedWith(compareBy(EffectiveAssignmentRow::exerciseId, EffectiveAssignmentRow::studentId))
        }

    override fun effectiveAssignments(
        courseId: Long,
        assigneeUserId: Long?,
        limit: Int,
    ): EffectiveAssignmentSlice {
        require(limit in 1..MAX_GRADING_QUERY_ENTRIES) { "invalid effective assignment query size" }
        val rows =
            effective
                .asSequence()
                .filter { assigneeUserId == null || it.assigneeUserId == assigneeUserId }
                .take(limit + 1)
                .toList()
        return EffectiveAssignmentSlice(rows.take(limit), rows.size > limit)
    }

    override fun overviewSnapshot(
        courseId: Long,
        exerciseLimit: Int,
        workloadLimit: Int,
    ): GradingOverviewSnapshotSlice {
        require(exerciseLimit in 1..MAX_GRADING_OVERVIEW_EXERCISES)
        require(workloadLimit in 1..MAX_GRADING_OVERVIEW_WORKLOADS)
        val snapshot = buildGradingOverviewSnapshot(effective)
        return GradingOverviewSnapshotSlice(
            snapshot =
                snapshot.copy(
                    exercises = snapshot.exercises.take(exerciseLimit),
                    workloads = snapshot.workloads.take(workloadLimit),
                ),
            exceededExerciseLimit = snapshot.exercises.size > exerciseLimit,
            exceededWorkloadLimit = snapshot.workloads.size > workloadLimit,
        )
    }
}

/** Database projection that aggregates the overview without materializing assignment rows. */
internal class SqlGradingOverviewReadStore(
    private val db: Database,
) : GradingOverviewReadStore {
    override fun effectiveAssignments(
        courseId: Long,
        assigneeUserId: Long?,
        limit: Int,
    ): EffectiveAssignmentSlice =
        transaction(db) {
            require(limit in 1..MAX_GRADING_QUERY_ENTRIES) { "invalid effective assignment query size" }
            val arguments = effectiveAssignmentArguments(courseId)
            val where =
                assigneeUserId
                    ?.let {
                        arguments += LongColumnType() to it
                        "WHERE assignee_user_id = ?"
                    }.orEmpty()
            val rows =
                exec(
                    """
                    $EFFECTIVE_ASSIGNMENTS_CTE
                    SELECT exercise_id, student_id, assignee_user_id, assessment_status
                    FROM effective_assignments
                    $where
                    ORDER BY exercise_id, student_id
                    LIMIT ${limit + 1}
                    """.trimIndent(),
                    arguments,
                    StatementType.SELECT,
                ) { result ->
                    buildList {
                        while (result.next()) {
                            add(result.effectiveAssignmentRow())
                        }
                    }
                }.orEmpty()
            EffectiveAssignmentSlice(rows.take(limit), rows.size > limit)
        }

    override fun overviewSnapshot(
        courseId: Long,
        exerciseLimit: Int,
        workloadLimit: Int,
    ): GradingOverviewSnapshotSlice =
        transaction(db) {
            require(exerciseLimit in 1..MAX_GRADING_OVERVIEW_EXERCISES)
            require(workloadLimit in 1..MAX_GRADING_OVERVIEW_WORKLOADS)
            val summary =
                exec(
                    """
                    $EFFECTIVE_ASSIGNMENTS_CTE
                    SELECT COUNT(*) AS assigned_count,
                           SUM(CASE WHEN assessment_status IS NULL THEN 1 ELSE 0 END) AS not_started_count,
                           SUM(CASE WHEN assessment_status = 'DRAFT' THEN 1 ELSE 0 END) AS draft_count,
                           SUM(CASE WHEN assessment_status = 'READY' THEN 1 ELSE 0 END) AS ready_count,
                           SUM(CASE WHEN assessment_status = 'SENT' THEN 1 ELSE 0 END) AS sent_count
                    FROM effective_assignments
                    """.trimIndent(),
                    effectiveAssignmentArguments(courseId),
                    StatementType.SELECT,
                ) { result ->
                    if (!result.next()) {
                        emptyOverviewSummary()
                    } else {
                        GradingOverviewSummary(
                            assigned = result.count("assigned_count"),
                            notStarted = result.count("not_started_count"),
                            draft = result.count("draft_count"),
                            ready = result.count("ready_count"),
                            sent = result.count("sent_count"),
                        )
                    }
                } ?: emptyOverviewSummary()
            val exercises =
                exec(
                    """
                    $EFFECTIVE_ASSIGNMENTS_CTE
                    SELECT exercise_id,
                           COUNT(*) AS assigned_count,
                           SUM(CASE WHEN assessment_status IS NULL THEN 1 ELSE 0 END) AS not_started_count,
                           SUM(CASE WHEN assessment_status = 'DRAFT' THEN 1 ELSE 0 END) AS draft_count,
                           SUM(CASE WHEN assessment_status = 'READY' THEN 1 ELSE 0 END) AS ready_count,
                           SUM(CASE WHEN assessment_status = 'SENT' THEN 1 ELSE 0 END) AS sent_count,
                           COUNT(DISTINCT assignee_user_id) AS grader_count
                    FROM effective_assignments
                    GROUP BY exercise_id
                    ORDER BY exercise_id
                    LIMIT ${exerciseLimit + 1}
                    """.trimIndent(),
                    effectiveAssignmentArguments(courseId),
                    StatementType.SELECT,
                ) { result ->
                    buildList {
                        while (result.next()) {
                            add(
                                GradingExerciseSummary(
                                    exerciseId = result.getLong("exercise_id"),
                                    assigned = result.count("assigned_count"),
                                    notStarted = result.count("not_started_count"),
                                    draft = result.count("draft_count"),
                                    ready = result.count("ready_count"),
                                    sent = result.count("sent_count"),
                                    graders = result.count("grader_count"),
                                ),
                            )
                        }
                    }
                }.orEmpty()
            val workloads =
                exec(
                    """
                    $EFFECTIVE_ASSIGNMENTS_CTE
                    SELECT assignee_user_id, exercise_id,
                           COUNT(*) AS assignment_count,
                           SUM(CASE WHEN assessment_status IS NULL THEN 1 ELSE 0 END) AS not_started_count,
                           SUM(CASE WHEN assessment_status = 'DRAFT' THEN 1 ELSE 0 END) AS draft_count,
                           SUM(CASE WHEN assessment_status = 'READY' THEN 1 ELSE 0 END) AS ready_count,
                           SUM(CASE WHEN assessment_status = 'SENT' THEN 1 ELSE 0 END) AS sent_count
                    FROM effective_assignments
                    GROUP BY assignee_user_id, exercise_id
                    ORDER BY assignee_user_id, exercise_id
                    LIMIT ${workloadLimit + 1}
                    """.trimIndent(),
                    effectiveAssignmentArguments(courseId),
                    StatementType.SELECT,
                ) { result ->
                    buildList {
                        while (result.next()) {
                            add(
                                GraderExerciseWorkload(
                                    userId = result.getLong("assignee_user_id"),
                                    exerciseId = result.getLong("exercise_id"),
                                    count = result.count("assignment_count"),
                                    notStarted = result.count("not_started_count"),
                                    draft = result.count("draft_count"),
                                    ready = result.count("ready_count"),
                                    sent = result.count("sent_count"),
                                ),
                            )
                        }
                    }
                }.orEmpty()
            GradingOverviewSnapshotSlice(
                snapshot =
                    GradingOverviewSnapshot(
                        summary = summary,
                        exercises = exercises.take(exerciseLimit),
                        workloads = workloads.take(workloadLimit),
                    ),
                exceededExerciseLimit = exercises.size > exerciseLimit,
                exceededWorkloadLimit = workloads.size > workloadLimit,
            )
        }

    private fun effectiveAssignmentArguments(courseId: Long): MutableList<Pair<IColumnType<*>, Any?>> =
        mutableListOf(
            LongColumnType() to courseId,
            LongColumnType() to courseId,
        )

    private fun ResultSet.count(column: String): Int = Math.toIntExact(getLong(column))

    private fun ResultSet.effectiveAssignmentRow() =
        EffectiveAssignmentRow(
            exerciseId = getLong("exercise_id"),
            studentId = getLong("student_id"),
            assigneeUserId = getLong("assignee_user_id"),
            assessmentStatus = getString("assessment_status")?.let(AssessmentStatus::valueOf),
        )

    private fun emptyOverviewSummary() = GradingOverviewSummary(0, 0, 0, 0, 0)

    private companion object {
        val EFFECTIVE_ASSIGNMENTS_CTE =
            """
            WITH effective_assignments AS (
                SELECT assignment.exercise_id,
                       assignment.student_id,
                       assignment.assignee_user_id,
                       assessment.status AS assessment_status
                FROM grading_assignments assignment
                LEFT JOIN assessments assessment
                  ON assessment.course_id = assignment.course_id
                 AND assessment.exercise_id = assignment.exercise_id
                 AND assessment.student_id = assignment.student_id
                WHERE assignment.course_id = ?
                UNION ALL
                SELECT assessment.exercise_id,
                       assessment.student_id,
                       assessment.grader_user_id AS assignee_user_id,
                       assessment.status AS assessment_status
                FROM assessments assessment
                LEFT JOIN grading_assignments assignment
                  ON assignment.course_id = assessment.course_id
                 AND assignment.exercise_id = assessment.exercise_id
                 AND assignment.student_id = assessment.student_id
                WHERE assessment.course_id = ?
                  AND assignment.course_id IS NULL
            )
            """.trimIndent()
    }
}
