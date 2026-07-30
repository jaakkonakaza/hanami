package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.courses.CourseRevisionInvariant
import fi.aalto.cs.hanami.ids.isUniqueViolation
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.exceptions.ExposedSQLException
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.util.UUID

internal sealed interface AssessmentPutOutcome {
    data class Saved(
        val revision: String,
    ) : AssessmentPutOutcome

    data object Conflict : AssessmentPutOutcome

    data object StaleRubric : AssessmentPutOutcome

    data object StaleCourse : AssessmentPutOutcome
}

internal class AssessmentCrud(
    private val db: Database,
    private val newRevision: () -> String = { UUID.randomUUID().toString() },
) {
    fun put(request: AssessmentWriteRequest): AssessmentPutOutcome {
        require(request.status != AssessmentStatus.SENT) { "sent status is set through markSent" }
        repeat(2) { attempt ->
            try {
                return transaction(db) {
                    putInTransaction(request)
                }
            } catch (error: ExposedSQLException) {
                if (!error.isUniqueViolation() || attempt == 1) throw error
            }
        }
        return AssessmentPutOutcome.Conflict
    }

    fun deleteInternal(
        courseId: Long,
        exerciseId: Long,
        studentId: Long?,
    ): Int =
        transaction(db) {
            AssessmentsTable.deleteWhere {
                val exercise =
                    (AssessmentsTable.courseId eq courseId) and
                        (AssessmentsTable.exerciseId eq exerciseId) and
                        (AssessmentsTable.sending eq false)
                if (studentId == null) exercise else exercise and (AssessmentsTable.studentId eq studentId)
            }
        }

    private fun putInTransaction(request: AssessmentWriteRequest): AssessmentPutOutcome {
        if (!CourseRevisionInvariant.lockAndValidate(request.courseId, request.expectedCourseRevision)) {
            return AssessmentPutOutcome.StaleCourse
        }
        RubricPublicationInvariant.lockExercise(request.courseId, request.exerciseId)
        if (RubricPublicationInvariant.currentRubric(request.courseId, request.exerciseId)?.revision !=
            request.expectedRubricRevision
        ) {
            return AssessmentPutOutcome.StaleRubric
        }
        val content = Assessment.encode(request.assessment)
        val revision = newRevision().also(::requireValidRevision)
        val existing =
            AssessmentsTable
                .selectAll()
                .where {
                    (AssessmentsTable.courseId eq request.courseId) and
                        (AssessmentsTable.exerciseId eq request.exerciseId) and
                        (AssessmentsTable.studentId eq request.studentId)
                }.forUpdate()
                .firstOrNull()
        if (existing == null) {
            if (request.expectedRevision != null) return AssessmentPutOutcome.Conflict
            AssessmentsTable.insert {
                it[AssessmentsTable.courseId] = request.courseId
                it[AssessmentsTable.exerciseId] = request.exerciseId
                it[AssessmentsTable.studentId] = request.studentId
                it[AssessmentsTable.content] = content
                it[AssessmentsTable.status] = request.status.name
                it[graderUserId] = request.creatorUserId
                it[AssessmentsTable.revision] = revision
                it[sending] = false
                it[claimOwner] = null
            }
            replaceMembers(request)
            return AssessmentPutOutcome.Saved(revision)
        }
        if (existing[AssessmentsTable.revision] != request.expectedRevision ||
            existing[AssessmentsTable.status] == AssessmentStatus.SENT.name ||
            existing[AssessmentsTable.sending] ||
            (!request.overwriteExisting && existing[AssessmentsTable.graderUserId] != request.creatorUserId)
        ) {
            return AssessmentPutOutcome.Conflict
        }
        val updated =
            AssessmentsTable.update({
                (AssessmentsTable.courseId eq request.courseId) and
                    (AssessmentsTable.exerciseId eq request.exerciseId) and
                    (AssessmentsTable.studentId eq request.studentId)
            }) {
                it[AssessmentsTable.content] = content
                it[AssessmentsTable.status] = request.status.name
                it[AssessmentsTable.revision] = revision
            } == 1
        if (updated) replaceMembers(request)
        return if (updated) AssessmentPutOutcome.Saved(revision) else AssessmentPutOutcome.Conflict
    }

    private fun replaceMembers(request: AssessmentWriteRequest) {
        AssessmentMembersTable.deleteWhere {
            (AssessmentMembersTable.courseId eq request.courseId) and
                (AssessmentMembersTable.exerciseId eq request.exerciseId) and
                (AssessmentMembersTable.studentId eq request.studentId)
        }
        AssessmentMembersTable.batchInsert((request.assessment.memberIds + request.studentId).distinct()) { memberId ->
            this[AssessmentMembersTable.courseId] = request.courseId
            this[AssessmentMembersTable.exerciseId] = request.exerciseId
            this[AssessmentMembersTable.studentId] = request.studentId
            this[AssessmentMembersTable.memberId] = memberId
        }
    }

    private fun requireValidRevision(revision: String) {
        require(runCatching { UUID.fromString(revision) }.isSuccess) {
            "generated an invalid assessment revision"
        }
    }
}
