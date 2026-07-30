package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.courses.CourseRevisionInvariant
import fi.aalto.cs.hanami.courses.persistence.CourseConfigsTable
import fi.aalto.cs.hanami.courses.persistence.CourseGradersTable
import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.batchUpsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.util.UUID

internal object GradingAssignmentsTable : Table("grading_assignments") {
    val courseId = reference("course_id", CourseConfigsTable.courseId, onDelete = ReferenceOption.CASCADE)
    val exerciseId = long("exercise_id")
    val studentId = long("student_id")
    val assigneeUserId = long("assignee_user_id")
    val assignedByUserId = long("assigned_by_user_id")
    val updatedAtMillis = long("updated_at_millis")
    val revision = varchar("revision", 36)

    override val primaryKey = PrimaryKey(courseId, exerciseId, studentId)

    init {
        foreignKey(
            courseId,
            assigneeUserId,
            target = CourseGradersTable.primaryKey,
            onDelete = ReferenceOption.CASCADE,
        )
        index(
            "grading_assignments_assignee_page_idx",
            false,
            courseId,
            assigneeUserId,
            exerciseId,
            studentId,
        )
    }
}

/**
 * One assignment row to write together with the immutable revision observed when the change was
 * computed. [expectedRevision] is null when the observation found no row for the student.
 */
internal data class AssignmentChange(
    val studentId: Long,
    val expectedRevision: String?,
    val assigneeUserId: Long?,
)

internal data class ObservedGradingAssignment(
    val studentId: Long,
    val assigneeUserId: Long,
    val revision: String,
)

internal data class ObservedGradingAssignmentPage(
    val items: List<ObservedGradingAssignment>,
    val nextStudentId: Long?,
)

/** Result of a compared bulk write. [Conflict] leaves every row unchanged. */
internal sealed interface AssignmentWriteOutcome {
    data object Applied : AssignmentWriteOutcome

    data class Conflict(
        val studentIds: List<Long>,
    ) : AssignmentWriteOutcome

    data object StaleCourse : AssignmentWriteOutcome
}

internal class GradingAssignmentStore(
    private val db: Database,
    private val newRevision: () -> String = { UUID.randomUUID().toString() },
    private val nowMillis: () -> Long = System::currentTimeMillis,
) : GradingOverviewReadStore {
    private val overview = SqlGradingOverviewReadStore(db)
    private val autoAssignmentPlans =
        AutoAssignmentPlanStore(
            db = db,
            assignmentRevisions = ::assignmentRevisions,
            writeAssignments = ::write,
            nowMillis = nowMillis,
        )

    fun get(
        courseId: Long,
        exerciseId: Long,
        studentId: Long,
    ): GradingAssignment? =
        transaction(db) {
            GradingAssignmentsTable
                .selectAll()
                .where {
                    (GradingAssignmentsTable.courseId eq courseId) and
                        (GradingAssignmentsTable.exerciseId eq exerciseId) and
                        (GradingAssignmentsTable.studentId eq studentId)
                }.firstOrNull()
                ?.let {
                    GradingAssignment(
                        studentId = it[GradingAssignmentsTable.studentId],
                        assigneeUserId = it[GradingAssignmentsTable.assigneeUserId],
                    )
                }
        }

    fun listPage(
        courseId: Long,
        exerciseId: Long,
        limit: Int,
        cursor: String?,
    ): GradingAssignmentPage {
        validateGradingPageLimit(limit)
        val binding =
            GradingPageBinding(
                scope = "exercise-assignments",
                courseId = courseId,
                exerciseId = exerciseId,
                limit = limit,
            )
        val after = GradingCursorCodec.decode(cursor, binding)
        return transaction(db) {
            val rows =
                GradingAssignmentsTable
                    .selectAll()
                    .where {
                        (GradingAssignmentsTable.courseId eq courseId) and
                            (GradingAssignmentsTable.exerciseId eq exerciseId) and
                            (
                                after?.let { GradingAssignmentsTable.studentId greater it.primary }
                                    ?: org.jetbrains.exposed.v1.core.Op.TRUE
                            )
                    }.orderBy(GradingAssignmentsTable.studentId to SortOrder.ASC)
                    .limit(limit + 1)
                    .map {
                        GradingAssignment(
                            studentId = it[GradingAssignmentsTable.studentId],
                            assigneeUserId = it[GradingAssignmentsTable.assigneeUserId],
                        )
                    }
            val page = rows.take(limit)
            GradingAssignmentPage(
                items = page,
                nextCursor =
                    page
                        .lastOrNull()
                        ?.takeIf { rows.size > limit }
                        ?.let { GradingCursorCodec.encode(GradingPageCursor(it.studentId), binding) },
            )
        }
    }

    fun getMany(
        courseId: Long,
        exerciseId: Long,
        studentIds: Collection<Long>,
    ): Map<Long, GradingAssignment> =
        getObservedMany(courseId, exerciseId, studentIds).mapValues { (_, observed) ->
            GradingAssignment(observed.studentId, observed.assigneeUserId)
        }

    fun getObservedMany(
        courseId: Long,
        exerciseId: Long,
        studentIds: Collection<Long>,
    ): Map<Long, ObservedGradingAssignment> =
        transaction(db) {
            require(studentIds.size <= MAX_GRADING_PAGE_SIZE) { "assignment lookup exceeds the bounded page size" }
            if (studentIds.isEmpty()) return@transaction emptyMap()
            GradingAssignmentsTable
                .selectAll()
                .where {
                    (GradingAssignmentsTable.courseId eq courseId) and
                        (GradingAssignmentsTable.exerciseId eq exerciseId) and
                        (GradingAssignmentsTable.studentId inList studentIds.toList())
                }.associate {
                    it[GradingAssignmentsTable.studentId] to
                        ObservedGradingAssignment(
                            studentId = it[GradingAssignmentsTable.studentId],
                            assigneeUserId = it[GradingAssignmentsTable.assigneeUserId],
                            revision = it[GradingAssignmentsTable.revision],
                        )
                }
        }

    fun getManyBatched(
        courseId: Long,
        exerciseId: Long,
        studentIds: Collection<Long>,
    ): Map<Long, GradingAssignment> =
        transaction(db) {
            require(studentIds.size <= MAX_GRADING_QUERY_ENTRIES) {
                "assignment query exceeds the bounded grading query size"
            }
            if (studentIds.isEmpty()) return@transaction emptyMap()
            buildMap {
                studentIds.chunked(ASSIGNMENT_READ_BATCH_SIZE).forEach { batch ->
                    GradingAssignmentsTable
                        .selectAll()
                        .where {
                            (GradingAssignmentsTable.courseId eq courseId) and
                                (GradingAssignmentsTable.exerciseId eq exerciseId) and
                                (GradingAssignmentsTable.studentId inList batch)
                        }.forEach { row ->
                            val studentId = row[GradingAssignmentsTable.studentId]
                            put(
                                studentId,
                                GradingAssignment(
                                    studentId = studentId,
                                    assigneeUserId = row[GradingAssignmentsTable.assigneeUserId],
                                ),
                            )
                        }
                }
            }
        }

    fun listObservedPage(
        courseId: Long,
        exerciseId: Long,
        afterStudentId: Long?,
        limit: Int = MAX_GRADING_PAGE_SIZE,
    ): ObservedGradingAssignmentPage =
        transaction(db) {
            require(limit in 1..MAX_GRADING_PAGE_SIZE) { "invalid observed assignment page size" }
            val rows =
                GradingAssignmentsTable
                    .selectAll()
                    .where {
                        (GradingAssignmentsTable.courseId eq courseId) and
                            (GradingAssignmentsTable.exerciseId eq exerciseId) and
                            (
                                afterStudentId?.let { GradingAssignmentsTable.studentId greater it }
                                    ?: org.jetbrains.exposed.v1.core.Op.TRUE
                            )
                    }.orderBy(GradingAssignmentsTable.studentId to SortOrder.ASC)
                    .limit(limit + 1)
                    .map {
                        ObservedGradingAssignment(
                            studentId = it[GradingAssignmentsTable.studentId],
                            assigneeUserId = it[GradingAssignmentsTable.assigneeUserId],
                            revision = it[GradingAssignmentsTable.revision],
                        )
                    }
            val page = rows.take(limit)
            ObservedGradingAssignmentPage(
                items = page,
                nextStudentId = page.lastOrNull()?.studentId.takeIf { rows.size > limit },
            )
        }

    fun beginAutoAssignmentPlan(
        runId: String,
        courseId: Long,
        exerciseId: Long,
    ) = autoAssignmentPlans.begin(runId, courseId, exerciseId)

    fun stageAutoAssignmentPlanRows(
        runId: String,
        courseId: Long,
        exerciseId: Long,
        rows: List<AutoAssignmentPlanRow>,
    ) = autoAssignmentPlans.stageRows(runId, courseId, exerciseId, rows)

    fun listAutoAssignmentCandidatesPage(
        runId: String,
        courseId: Long,
        exerciseId: Long,
        after: GradingPageCursor?,
        limit: Int = MAX_GRADING_PAGE_SIZE,
    ): AutoAssignmentCandidatePage = autoAssignmentPlans.listCandidatesPage(runId, courseId, exerciseId, after, limit)

    fun resolveAutoAssignmentCandidates(
        runId: String,
        courseId: Long,
        exerciseId: Long,
        resolutions: List<Pair<Long, Long>>,
    ) = autoAssignmentPlans.resolveCandidates(runId, courseId, exerciseId, resolutions)

    fun applyAutoAssignmentPlan(
        runId: String,
        courseId: Long,
        exerciseId: Long,
        byUserId: Long,
        expectedCourseRevision: Long,
    ): AssignmentWriteOutcome = autoAssignmentPlans.apply(runId, courseId, exerciseId, byUserId, expectedCourseRevision)

    fun discardAutoAssignmentPlan(runId: String) = autoAssignmentPlans.discard(runId)

    override fun effectiveAssignments(
        courseId: Long,
        assigneeUserId: Long?,
        limit: Int,
    ): EffectiveAssignmentSlice = overview.effectiveAssignments(courseId, assigneeUserId, limit)

    override fun overviewSnapshot(
        courseId: Long,
        exerciseLimit: Int,
        workloadLimit: Int,
    ): GradingOverviewSnapshotSlice = overview.overviewSnapshot(courseId, exerciseLimit, workloadLimit)

    fun bulkSet(
        courseId: Long,
        exerciseId: Long,
        changes: List<Pair<Long, Long?>>,
        byUserId: Long,
        expectedCourseRevision: Long,
    ): AssignmentWriteOutcome =
        transaction(db) {
            if (!CourseRevisionInvariant.lockAndValidate(courseId, expectedCourseRevision)) {
                return@transaction AssignmentWriteOutcome.StaleCourse
            }
            write(courseId, exerciseId, changes, byUserId)
            AssignmentWriteOutcome.Applied
        }

    /**
     * Writes [changes] only while every row still carries the revision observed when the changes
     * were computed, so an intervening manual change is detected even if it restores the assignee.
     */
    fun compareAndSet(
        courseId: Long,
        exerciseId: Long,
        changes: List<AssignmentChange>,
        byUserId: Long,
        expectedCourseRevision: Long,
    ): AssignmentWriteOutcome =
        transaction(db) {
            if (!CourseRevisionInvariant.lockAndValidate(courseId, expectedCourseRevision)) {
                return@transaction AssignmentWriteOutcome.StaleCourse
            }
            val stored =
                if (changes.isEmpty()) {
                    emptyMap()
                } else {
                    val revisions = mutableMapOf<Long, String>()
                    changes.map(AssignmentChange::studentId).chunked(ASSIGNMENT_READ_BATCH_SIZE).forEach { studentIds ->
                        GradingAssignmentsTable
                            .selectAll()
                            .where {
                                (GradingAssignmentsTable.courseId eq courseId) and
                                    (GradingAssignmentsTable.exerciseId eq exerciseId) and
                                    (GradingAssignmentsTable.studentId inList studentIds)
                            }.forEach {
                                revisions[it[GradingAssignmentsTable.studentId]] = it[GradingAssignmentsTable.revision]
                            }
                    }
                    revisions
                }
            val conflicts =
                changes
                    .filter { stored[it.studentId] != it.expectedRevision }
                    .map { it.studentId }
                    .sorted()
            if (conflicts.isNotEmpty()) return@transaction AssignmentWriteOutcome.Conflict(conflicts)
            write(courseId, exerciseId, changes.map { it.studentId to it.assigneeUserId }, byUserId)
            AssignmentWriteOutcome.Applied
        }

    private fun assignmentRevisions(
        courseId: Long,
        exerciseId: Long,
        studentIds: List<Long>,
    ): Map<Long, String> {
        if (studentIds.isEmpty()) return emptyMap()
        require(studentIds.size <= MAX_GRADING_PAGE_SIZE)
        return GradingAssignmentsTable
            .selectAll()
            .where {
                (GradingAssignmentsTable.courseId eq courseId) and
                    (GradingAssignmentsTable.exerciseId eq exerciseId) and
                    (GradingAssignmentsTable.studentId inList studentIds)
            }.associate {
                it[GradingAssignmentsTable.studentId] to it[GradingAssignmentsTable.revision]
            }
    }

    private fun write(
        courseId: Long,
        exerciseId: Long,
        changes: List<Pair<Long, Long?>>,
        byUserId: Long,
    ) {
        val removals = changes.mapNotNull { (studentId, assigneeUserId) -> studentId.takeIf { assigneeUserId == null } }
        removals.chunked(ASSIGNMENT_DELETE_BATCH_SIZE).forEach { batch ->
            GradingAssignmentsTable.deleteWhere {
                (GradingAssignmentsTable.courseId eq courseId) and
                    (GradingAssignmentsTable.exerciseId eq exerciseId) and
                    (GradingAssignmentsTable.studentId inList batch)
            }
        }
        val updates = changes.filter { (_, assigneeUserId) -> assigneeUserId != null }
        val now = nowMillis()
        if (updates.isNotEmpty()) {
            GradingAssignmentsTable.batchUpsert(updates) { (studentId, assigneeUserId) ->
                this[GradingAssignmentsTable.courseId] = courseId
                this[GradingAssignmentsTable.exerciseId] = exerciseId
                this[GradingAssignmentsTable.studentId] = studentId
                this[GradingAssignmentsTable.assigneeUserId] = requireNotNull(assigneeUserId)
                this[GradingAssignmentsTable.assignedByUserId] = byUserId
                this[GradingAssignmentsTable.updatedAtMillis] = now
                this[GradingAssignmentsTable.revision] = newRevision()
            }
        }
    }

    private companion object {
        const val ASSIGNMENT_DELETE_BATCH_SIZE = 1_000
        const val ASSIGNMENT_READ_BATCH_SIZE = 1_000
    }
}
