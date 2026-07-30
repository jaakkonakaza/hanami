package fi.aalto.cs.hanami.grading

import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.innerJoin
import org.jetbrains.exposed.v1.core.isNotNull
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

internal class AssessmentQueries(
    private val db: Database,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    fun get(
        courseId: Long,
        exerciseId: Long,
        studentId: Long,
    ): AssessmentRow? =
        transaction(db) {
            AssessmentsTable
                .selectAll()
                .where {
                    (AssessmentsTable.courseId eq courseId) and
                        (AssessmentsTable.exerciseId eq exerciseId) and
                        (AssessmentsTable.studentId eq studentId)
                }.firstOrNull()
                ?.toAssessmentRow()
        }

    fun getMany(
        courseId: Long,
        exerciseId: Long,
        studentIds: Collection<Long>,
    ): Map<Long, AssessmentRow> =
        transaction(db) {
            require(studentIds.size <= MAX_GRADING_PAGE_SIZE) { "assessment lookup exceeds the bounded page size" }
            if (studentIds.isEmpty()) return@transaction emptyMap()
            AssessmentsTable
                .selectAll()
                .where {
                    (AssessmentsTable.courseId eq courseId) and
                        (AssessmentsTable.exerciseId eq exerciseId) and
                        (AssessmentsTable.studentId inList studentIds.toList())
                }.map(ResultRow::toAssessmentRow)
                .associateBy(AssessmentRow::studentId)
        }

    /**
     * Reduces each row to its queue facts one at a time: a query may span
     * [MAX_GRADING_QUERY_ENTRIES] assessments whose parsed rubric snapshots must never
     * be retained together.
     */
    fun getManyBatched(
        courseId: Long,
        exerciseId: Long,
        studentIds: Collection<Long>,
    ): Map<Long, GradingQueueAssessment> =
        transaction(db) {
            require(studentIds.size <= MAX_GRADING_QUERY_ENTRIES) {
                "assessment query exceeds the bounded grading query size"
            }
            if (studentIds.isEmpty()) return@transaction emptyMap()
            buildMap {
                studentIds.chunked(ASSESSMENT_QUERY_BATCH_SIZE).forEach { batch ->
                    AssessmentsTable
                        .selectAll()
                        .where {
                            (AssessmentsTable.courseId eq courseId) and
                                (AssessmentsTable.exerciseId eq exerciseId) and
                                (AssessmentsTable.studentId inList batch)
                        }.forEach { row ->
                            put(row[AssessmentsTable.studentId], row.toAssessmentRow().toGradingQueueAssessment())
                        }
                }
            }
        }

    fun listReadyPage(
        courseId: Long,
        exerciseId: Long,
        afterStudentId: Long?,
    ): ReadyAssessmentPage =
        transaction(db) {
            val rows =
                AssessmentsTable
                    .select(
                        AssessmentsTable.studentId,
                        AssessmentsTable.revision,
                    ).where {
                        (AssessmentsTable.courseId eq courseId) and
                            (AssessmentsTable.exerciseId eq exerciseId) and
                            (AssessmentsTable.status eq AssessmentStatus.READY.name) and
                            (
                                // A row whose send-claim lease expired is claimable again, so a
                                // batch send heals claims abandoned mid-flight.
                                (AssessmentsTable.sending eq false) or
                                    (AssessmentsTable.claimedAtMillis less (nowMillis() - SEND_CLAIM_LEASE_MILLIS))
                            ) and
                            (afterStudentId?.let { AssessmentsTable.studentId greater it } ?: org.jetbrains.exposed.v1.core.Op.TRUE)
                    }.orderBy(AssessmentsTable.studentId to SortOrder.ASC)
                    .limit(READY_ASSESSMENT_PAGE_SIZE + 1)
                    .map {
                        ReadyAssessmentRef(
                            studentId = it[AssessmentsTable.studentId],
                            revision = it[AssessmentsTable.revision],
                        )
                    }
            ReadyAssessmentPage(
                items = rows.take(READY_ASSESSMENT_PAGE_SIZE),
                nextCursor = rows.getOrNull(READY_ASSESSMENT_PAGE_SIZE - 1)?.studentId.takeIf { rows.size > READY_ASSESSMENT_PAGE_SIZE },
            )
        }

    fun listSentForStudentSummaryPage(
        courseId: Long,
        userId: Long,
        after: StudentAssessmentRef?,
    ): StudentAssessmentSummaryRowPage =
        transaction(db) {
            val cursorCondition =
                after?.let { cursor ->
                    (AssessmentsTable.sentAtMillis less cursor.sentAtMillis) or
                        (
                            (AssessmentsTable.sentAtMillis eq cursor.sentAtMillis) and
                                (
                                    (AssessmentsTable.exerciseId less cursor.exerciseId) or
                                        (
                                            (AssessmentsTable.exerciseId eq cursor.exerciseId) and
                                                (AssessmentsTable.studentId less cursor.studentId)
                                        )
                                )
                        )
                } ?: org.jetbrains.exposed.v1.core.Op.TRUE
            val rows =
                AssessmentMembersTable
                    .innerJoin(
                        AssessmentsTable,
                        { AssessmentMembersTable.courseId },
                        { AssessmentsTable.courseId },
                    ) {
                        (AssessmentMembersTable.exerciseId eq AssessmentsTable.exerciseId) and
                            (AssessmentMembersTable.studentId eq AssessmentsTable.studentId)
                    }.selectAll()
                    .where {
                        (AssessmentsTable.courseId eq courseId) and
                            (AssessmentsTable.status eq AssessmentStatus.SENT.name) and
                            AssessmentsTable.sentAtMillis.isNotNull() and
                            (AssessmentMembersTable.memberId eq userId) and
                            cursorCondition
                    }.orderBy(
                        AssessmentsTable.sentAtMillis to SortOrder.DESC,
                        AssessmentsTable.exerciseId to SortOrder.DESC,
                        AssessmentsTable.studentId to SortOrder.DESC,
                    ).limit(STUDENT_ASSESSMENT_PAGE_SIZE + 1)
                    .map { row -> studentAssessmentSummary(row.toAssessmentRow()) }
            StudentAssessmentSummaryRowPage(
                items = rows.take(STUDENT_ASSESSMENT_PAGE_SIZE),
                nextCursor =
                    rows
                        .getOrNull(STUDENT_ASSESSMENT_PAGE_SIZE - 1)
                        ?.assessmentRef
                        .takeIf { rows.size > STUDENT_ASSESSMENT_PAGE_SIZE },
            )
        }

    fun getSentForStudent(
        courseId: Long,
        userId: Long,
        ref: StudentAssessmentRef,
    ): AssessmentRow? =
        transaction(db) {
            AssessmentMembersTable
                .innerJoin(
                    AssessmentsTable,
                    { AssessmentMembersTable.courseId },
                    { AssessmentsTable.courseId },
                ) {
                    (AssessmentMembersTable.exerciseId eq AssessmentsTable.exerciseId) and
                        (AssessmentMembersTable.studentId eq AssessmentsTable.studentId)
                }.selectAll()
                .where {
                    (AssessmentsTable.courseId eq courseId) and
                        (AssessmentsTable.exerciseId eq ref.exerciseId) and
                        (AssessmentsTable.studentId eq ref.studentId) and
                        (AssessmentsTable.sentAtMillis eq ref.sentAtMillis) and
                        (AssessmentsTable.status eq AssessmentStatus.SENT.name) and
                        (AssessmentMembersTable.memberId eq userId)
                }.firstOrNull()
                ?.toAssessmentRow()
        }

    private companion object {
        const val ASSESSMENT_QUERY_BATCH_SIZE = 1_000
    }
}

internal fun ResultRow.toAssessmentRow() =
    AssessmentRow(
        exerciseId = this[AssessmentsTable.exerciseId],
        studentId = this[AssessmentsTable.studentId],
        assessment = Assessment.parse(this[AssessmentsTable.content]),
        status = AssessmentStatus.valueOf(this[AssessmentsTable.status]),
        graderUserId = this[AssessmentsTable.graderUserId],
        sentAtMillis = this[AssessmentsTable.sentAtMillis],
        sentByUserId = this[AssessmentsTable.sentByUserId],
        revision = this[AssessmentsTable.revision],
        sending = this[AssessmentsTable.sending],
        claimOwner = this[AssessmentsTable.claimOwner],
    )
