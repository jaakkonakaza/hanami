package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.courses.CourseRevisionInvariant
import fi.aalto.cs.hanami.courses.persistence.CourseConfigsTable
import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.isNotNull
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.batchUpsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.util.UUID

internal object AutoAssignmentPlansTable : Table("auto_assignment_plans") {
    val runId = varchar("run_id", 36)
    val courseId = reference("course_id", CourseConfigsTable.courseId, onDelete = ReferenceOption.CASCADE)
    val exerciseId = long("exercise_id")
    val createdAtMillis = long("created_at_millis").index("auto_assignment_plans_expiry_idx")

    override val primaryKey = PrimaryKey(runId)
}

internal object AutoAssignmentPlanRowsTable : Table("auto_assignment_plan_rows") {
    val runId = reference("run_id", AutoAssignmentPlansTable.runId, onDelete = ReferenceOption.CASCADE)
    val studentId = long("student_id")
    val expectedRevision = varchar("expected_revision", 36).nullable()
    val eligibleAssigneeCount = integer("eligible_assignee_count").nullable()
    val assigneeUserId = long("assignee_user_id").nullable()
    val writeRequired = bool("write_required")

    override val primaryKey = PrimaryKey(runId, studentId)

    init {
        index(
            "auto_assignment_plan_candidates_idx",
            false,
            runId,
            eligibleAssigneeCount,
            studentId,
        )
    }
}

internal object AutoAssignmentPlanEligibilitiesTable : Table("auto_assignment_plan_eligibilities") {
    val runId = varchar("run_id", 36)
    val studentId = long("student_id")
    val assigneeUserId = long("assignee_user_id")

    override val primaryKey = PrimaryKey(runId, studentId, assigneeUserId)

    init {
        foreignKey(
            runId,
            studentId,
            target = AutoAssignmentPlanRowsTable.primaryKey,
            onDelete = ReferenceOption.CASCADE,
        )
    }
}

internal data class AutoAssignmentPlanRow(
    val studentId: Long,
    val expectedRevision: String?,
    val eligibleAssigneeUserIds: List<Long>?,
    val assigneeUserId: Long?,
    val writeRequired: Boolean = true,
)

internal data class AutoAssignmentCandidate(
    val studentId: Long,
    val expectedRevision: String?,
    val eligibleAssigneeUserIds: List<Long>,
)

internal data class AutoAssignmentCandidatePage(
    val items: List<AutoAssignmentCandidate>,
    val nextCursor: GradingPageCursor?,
)

private data class AutoAssignmentFinalRow(
    val change: AssignmentChange,
    val writeRequired: Boolean,
)

private data class AutoAssignmentFinalPage(
    val items: List<AutoAssignmentFinalRow>,
    val nextStudentId: Long?,
)

/** Transactional staging repository for one bounded automatic-assignment run. */
internal class AutoAssignmentPlanStore(
    private val db: Database,
    private val assignmentRevisions: (Long, Long, List<Long>) -> Map<Long, String>,
    private val writeAssignments: (Long, Long, List<Pair<Long, Long?>>, Long) -> Unit,
    private val nowMillis: () -> Long,
) {
    fun begin(
        runId: String,
        courseId: Long,
        exerciseId: Long,
    ) {
        require(UUID.fromString(runId).toString() == runId) { "invalid automatic assignment run id" }
        transaction(db) {
            val now = nowMillis()
            // The sweep stays within this course exercise so it can never delete another
            // exercise's in-flight plan; each exercise clears its own leftovers on its next run.
            AutoAssignmentPlansTable.deleteWhere {
                (AutoAssignmentPlansTable.courseId eq courseId) and
                    (AutoAssignmentPlansTable.exerciseId eq exerciseId) and
                    (AutoAssignmentPlansTable.createdAtMillis less (now - AUTO_ASSIGNMENT_PLAN_TTL_MILLIS))
            }
            AutoAssignmentPlansTable.insert {
                it[AutoAssignmentPlansTable.runId] = runId
                it[AutoAssignmentPlansTable.courseId] = courseId
                it[AutoAssignmentPlansTable.exerciseId] = exerciseId
                it[AutoAssignmentPlansTable.createdAtMillis] = now
            }
        }
    }

    fun stageRows(
        runId: String,
        courseId: Long,
        exerciseId: Long,
        rows: List<AutoAssignmentPlanRow>,
    ) {
        require(rows.size <= MAX_GRADING_PAGE_SIZE) { "automatic assignment staging exceeds the bounded page size" }
        require(rows.distinctBy(AutoAssignmentPlanRow::studentId).size == rows.size) {
            "automatic assignment staging contains duplicate students"
        }
        rows.forEach { row ->
            row.eligibleAssigneeUserIds?.let { eligibleAssigneeUserIds ->
                require(eligibleAssigneeUserIds.isNotEmpty()) {
                    "automatic assignment candidate has no eligible graders"
                }
                require(eligibleAssigneeUserIds.distinct().size == eligibleAssigneeUserIds.size) {
                    "automatic assignment candidate contains duplicate eligible graders"
                }
                require(row.assigneeUserId == null) {
                    "automatic assignment candidate is already resolved"
                }
                require(row.writeRequired) {
                    "automatic assignment candidate must require a write"
                }
            }
        }
        transaction(db) {
            requirePlan(runId, courseId, exerciseId)
            if (rows.isEmpty()) return@transaction
            AutoAssignmentPlanRowsTable.batchUpsert(rows) { row ->
                this[AutoAssignmentPlanRowsTable.runId] = runId
                this[AutoAssignmentPlanRowsTable.studentId] = row.studentId
                this[AutoAssignmentPlanRowsTable.expectedRevision] = row.expectedRevision
                this[AutoAssignmentPlanRowsTable.eligibleAssigneeCount] = row.eligibleAssigneeUserIds?.size
                this[AutoAssignmentPlanRowsTable.assigneeUserId] = row.assigneeUserId
                this[AutoAssignmentPlanRowsTable.writeRequired] = row.writeRequired
            }
            val studentIds = rows.map(AutoAssignmentPlanRow::studentId)
            AutoAssignmentPlanEligibilitiesTable.deleteWhere {
                (AutoAssignmentPlanEligibilitiesTable.runId eq runId) and
                    (AutoAssignmentPlanEligibilitiesTable.studentId inList studentIds)
            }
            val eligibilities =
                rows.flatMap { row ->
                    row.eligibleAssigneeUserIds.orEmpty().map { assigneeUserId ->
                        row.studentId to assigneeUserId
                    }
                }
            if (eligibilities.isNotEmpty()) {
                AutoAssignmentPlanEligibilitiesTable.batchInsert(eligibilities) { (studentId, assigneeUserId) ->
                    this[AutoAssignmentPlanEligibilitiesTable.runId] = runId
                    this[AutoAssignmentPlanEligibilitiesTable.studentId] = studentId
                    this[AutoAssignmentPlanEligibilitiesTable.assigneeUserId] = assigneeUserId
                }
            }
        }
    }

    fun listCandidatesPage(
        runId: String,
        courseId: Long,
        exerciseId: Long,
        after: GradingPageCursor?,
        limit: Int,
    ): AutoAssignmentCandidatePage =
        transaction(db) {
            require(limit in 1..MAX_GRADING_PAGE_SIZE) { "invalid automatic assignment candidate page size" }
            require(after == null || after.primary in 1..Int.MAX_VALUE.toLong()) {
                "invalid automatic assignment candidate cursor"
            }
            requirePlan(runId, courseId, exerciseId)
            val candidateRows =
                AutoAssignmentPlanRowsTable
                    .selectAll()
                    .where {
                        (AutoAssignmentPlanRowsTable.runId eq runId) and
                            AutoAssignmentPlanRowsTable.eligibleAssigneeCount.isNotNull() and
                            (
                                after?.let {
                                    (AutoAssignmentPlanRowsTable.eligibleAssigneeCount greater it.primary.toInt()) or
                                        (
                                            (AutoAssignmentPlanRowsTable.eligibleAssigneeCount eq it.primary.toInt()) and
                                                (AutoAssignmentPlanRowsTable.studentId greater it.secondary)
                                        )
                                } ?: org.jetbrains.exposed.v1.core.Op.TRUE
                            )
                    }.orderBy(
                        AutoAssignmentPlanRowsTable.eligibleAssigneeCount to SortOrder.ASC,
                        AutoAssignmentPlanRowsTable.studentId to SortOrder.ASC,
                    ).limit(limit + 1)
                    .map {
                        Triple(
                            it[AutoAssignmentPlanRowsTable.studentId],
                            it[AutoAssignmentPlanRowsTable.expectedRevision],
                            requireNotNull(it[AutoAssignmentPlanRowsTable.eligibleAssigneeCount]),
                        )
                    }
            val pageRows = candidateRows.take(limit)
            val eligibleAssigneesByStudent =
                if (pageRows.isEmpty()) {
                    emptyMap()
                } else {
                    AutoAssignmentPlanEligibilitiesTable
                        .selectAll()
                        .where {
                            (AutoAssignmentPlanEligibilitiesTable.runId eq runId) and
                                (
                                    AutoAssignmentPlanEligibilitiesTable.studentId inList
                                        pageRows.map { it.first }
                                )
                        }.orderBy(
                            AutoAssignmentPlanEligibilitiesTable.studentId to SortOrder.ASC,
                            AutoAssignmentPlanEligibilitiesTable.assigneeUserId to SortOrder.ASC,
                        ).groupBy(
                            keySelector = { it[AutoAssignmentPlanEligibilitiesTable.studentId] },
                            valueTransform = { it[AutoAssignmentPlanEligibilitiesTable.assigneeUserId] },
                        )
                }
            val page =
                pageRows.map { (studentId, expectedRevision, eligibleAssigneeCount) ->
                    val eligibleAssigneeUserIds = eligibleAssigneesByStudent[studentId].orEmpty()
                    check(eligibleAssigneeUserIds.size == eligibleAssigneeCount) {
                        "automatic assignment candidate eligibility is inconsistent"
                    }
                    AutoAssignmentCandidate(
                        studentId = studentId,
                        expectedRevision = expectedRevision,
                        eligibleAssigneeUserIds = eligibleAssigneeUserIds,
                    )
                }
            AutoAssignmentCandidatePage(
                items = page,
                nextCursor =
                    page
                        .lastOrNull()
                        ?.takeIf { candidateRows.size > limit }
                        ?.let { GradingPageCursor(it.eligibleAssigneeUserIds.size.toLong(), it.studentId) },
            )
        }

    fun resolveCandidates(
        runId: String,
        courseId: Long,
        exerciseId: Long,
        resolutions: List<Pair<Long, Long>>,
    ) {
        require(resolutions.size <= MAX_GRADING_PAGE_SIZE) {
            "automatic assignment resolution exceeds the bounded page size"
        }
        require(resolutions.map { it.first }.distinct().size == resolutions.size) {
            "automatic assignment resolution contains duplicate students"
        }
        transaction(db) {
            requirePlan(runId, courseId, exerciseId)
            resolutions.forEach { (studentId, assigneeUserId) ->
                check(
                    AutoAssignmentPlanEligibilitiesTable
                        .selectAll()
                        .where {
                            (AutoAssignmentPlanEligibilitiesTable.runId eq runId) and
                                (AutoAssignmentPlanEligibilitiesTable.studentId eq studentId) and
                                (AutoAssignmentPlanEligibilitiesTable.assigneeUserId eq assigneeUserId)
                        }.limit(1)
                        .any(),
                ) {
                    "automatic assignment selected an ineligible grader"
                }
                check(
                    AutoAssignmentPlanRowsTable.update({
                        (AutoAssignmentPlanRowsTable.runId eq runId) and
                            (AutoAssignmentPlanRowsTable.studentId eq studentId) and
                            AutoAssignmentPlanRowsTable.eligibleAssigneeCount.isNotNull()
                    }) {
                        it[eligibleAssigneeCount] = null
                        it[AutoAssignmentPlanRowsTable.assigneeUserId] = assigneeUserId
                    } == 1,
                ) {
                    "automatic assignment candidate changed while it was being resolved"
                }
                AutoAssignmentPlanEligibilitiesTable.deleteWhere {
                    (AutoAssignmentPlanEligibilitiesTable.runId eq runId) and
                        (AutoAssignmentPlanEligibilitiesTable.studentId eq studentId)
                }
            }
        }
    }

    fun apply(
        runId: String,
        courseId: Long,
        exerciseId: Long,
        byUserId: Long,
        expectedCourseRevision: Long,
    ): AssignmentWriteOutcome =
        transaction(db) {
            requirePlan(runId, courseId, exerciseId)
            if (!CourseRevisionInvariant.lockAndValidate(courseId, expectedCourseRevision)) {
                deletePlan(runId)
                return@transaction AssignmentWriteOutcome.StaleCourse
            }
            check(
                AutoAssignmentPlanRowsTable
                    .selectAll()
                    .where {
                        (AutoAssignmentPlanRowsTable.runId eq runId) and
                            AutoAssignmentPlanRowsTable.eligibleAssigneeCount.isNotNull()
                    }.limit(1)
                    .none(),
            ) {
                "automatic assignment plan contains unresolved candidates"
            }
            check(
                AutoAssignmentPlanEligibilitiesTable
                    .selectAll()
                    .where { AutoAssignmentPlanEligibilitiesTable.runId eq runId }
                    .limit(1)
                    .none(),
            ) {
                "automatic assignment plan contains orphaned candidate eligibility"
            }

            var afterStudentId: Long? = null
            do {
                val page = finalPage(runId, afterStudentId)
                val stored =
                    assignmentRevisions(
                        courseId,
                        exerciseId,
                        page.items.map { it.change.studentId },
                    )
                val conflict =
                    page.items
                        .map(AutoAssignmentFinalRow::change)
                        .firstOrNull { stored[it.studentId] != it.expectedRevision }
                if (conflict != null) {
                    deletePlan(runId)
                    return@transaction AssignmentWriteOutcome.Conflict(listOf(conflict.studentId))
                }
                requireGradingCursorProgress(afterStudentId, page.nextStudentId, "automatic assignment validation")
                afterStudentId = page.nextStudentId
            } while (afterStudentId != null)

            afterStudentId = null
            do {
                val page = finalPage(runId, afterStudentId)
                writeAssignments(
                    courseId,
                    exerciseId,
                    page.items
                        .asSequence()
                        .filter(AutoAssignmentFinalRow::writeRequired)
                        .map { it.change.studentId to it.change.assigneeUserId }
                        .toList(),
                    byUserId,
                )
                requireGradingCursorProgress(afterStudentId, page.nextStudentId, "automatic assignment apply")
                afterStudentId = page.nextStudentId
            } while (afterStudentId != null)
            deletePlan(runId)
            AssignmentWriteOutcome.Applied
        }

    fun discard(runId: String) {
        transaction(db) {
            deletePlan(runId)
        }
    }

    private fun requirePlan(
        runId: String,
        courseId: Long,
        exerciseId: Long,
    ) {
        check(
            AutoAssignmentPlansTable
                .selectAll()
                .where {
                    (AutoAssignmentPlansTable.runId eq runId) and
                        (AutoAssignmentPlansTable.courseId eq courseId) and
                        (AutoAssignmentPlansTable.exerciseId eq exerciseId)
                }.limit(1)
                .any(),
        ) {
            "automatic assignment plan does not belong to the requested course exercise"
        }
    }

    private fun finalPage(
        runId: String,
        afterStudentId: Long?,
    ): AutoAssignmentFinalPage {
        val rows =
            AutoAssignmentPlanRowsTable
                .selectAll()
                .where {
                    (AutoAssignmentPlanRowsTable.runId eq runId) and
                        AutoAssignmentPlanRowsTable.eligibleAssigneeCount.isNull() and
                        (
                            afterStudentId?.let { AutoAssignmentPlanRowsTable.studentId greater it }
                                ?: org.jetbrains.exposed.v1.core.Op.TRUE
                        )
                }.orderBy(AutoAssignmentPlanRowsTable.studentId to SortOrder.ASC)
                .limit(MAX_GRADING_PAGE_SIZE + 1)
                .map {
                    AutoAssignmentFinalRow(
                        change =
                            AssignmentChange(
                                studentId = it[AutoAssignmentPlanRowsTable.studentId],
                                expectedRevision = it[AutoAssignmentPlanRowsTable.expectedRevision],
                                assigneeUserId = it[AutoAssignmentPlanRowsTable.assigneeUserId],
                            ),
                        writeRequired = it[AutoAssignmentPlanRowsTable.writeRequired],
                    )
                }
        val page = rows.take(MAX_GRADING_PAGE_SIZE)
        return AutoAssignmentFinalPage(
            items = page,
            nextStudentId =
                page
                    .lastOrNull()
                    ?.change
                    ?.studentId
                    .takeIf { rows.size > MAX_GRADING_PAGE_SIZE },
        )
    }

    private fun deletePlan(runId: String) {
        AutoAssignmentPlansTable.deleteWhere { AutoAssignmentPlansTable.runId eq runId }
    }

    private companion object {
        const val AUTO_ASSIGNMENT_PLAN_TTL_MILLIS = 60 * 60_000L
    }
}
