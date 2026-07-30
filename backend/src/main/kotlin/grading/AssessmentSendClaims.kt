package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.courses.CourseRevisionInvariant
import fi.aalto.cs.hanami.courses.persistence.CourseConfigsTable
import fi.aalto.cs.hanami.manualgrading.ManualGradingCapabilitiesTable
import fi.aalto.cs.hanami.manualgrading.ManualGradingState
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update

/** How long a send claim stays authoritative before another send may take it over. */
internal const val SEND_CLAIM_LEASE_MILLIS = 15 * 60_000L

internal enum class AssessmentSendClaimOutcome {
    CLAIMED,
    REJECTED,
    COURSE_CHANGED,
    RUBRIC_CHANGED,
}

internal class AssessmentSendClaims(
    private val db: Database,
    private val nowMillis: () -> Long,
) {
    fun claim(request: AssessmentSendClaimRequest): AssessmentSendClaimOutcome =
        transaction(db) {
            // Course mutations use the same lock. Keep the global order course -> exercise.
            CourseRevisionInvariant.lock(request.courseId)
            val currentCourseRevision =
                CourseConfigsTable
                    .select(CourseConfigsTable.revision)
                    .where { CourseConfigsTable.courseId eq request.courseId }
                    .firstOrNull()
                    ?.get(CourseConfigsTable.revision)
            if (currentCourseRevision != request.expectedCourseRevision) {
                return@transaction AssessmentSendClaimOutcome.COURSE_CHANGED
            }
            RubricPublicationInvariant.lockExercise(request.courseId, request.exerciseId)
            val stored =
                AssessmentsTable
                    .selectAll()
                    .where { key(request.courseId, request.exerciseId, request.studentId) }
                    .forUpdate()
                    .firstOrNull()
                    ?: return@transaction AssessmentSendClaimOutcome.REJECTED
            if (stored[AssessmentsTable.revision] != request.expectedRevision ||
                stored[AssessmentsTable.status] != AssessmentStatus.READY.name
            ) {
                return@transaction AssessmentSendClaimOutcome.REJECTED
            }
            if (stored[AssessmentsTable.sending]) {
                val claimedAt = stored[AssessmentsTable.claimedAtMillis]
                val expiredBefore = nowMillis() - SEND_CLAIM_LEASE_MILLIS
                if (!request.allowExpiredTakeover || claimedAt == null || claimedAt >= expiredBefore) {
                    return@transaction AssessmentSendClaimOutcome.REJECTED
                }
                if (request.manualSubmissionId != null) {
                    val state =
                        ManualGradingCapabilitiesTable
                            .select(ManualGradingCapabilitiesTable.state)
                            .where {
                                (ManualGradingCapabilitiesTable.courseId eq request.courseId) and
                                    (ManualGradingCapabilitiesTable.exerciseId eq request.exerciseId) and
                                    (ManualGradingCapabilitiesTable.submissionId eq request.manualSubmissionId)
                            }.forUpdate()
                            .firstOrNull()
                            ?.get(ManualGradingCapabilitiesTable.state)
                    if (state == ManualGradingState.SENDING || state == ManualGradingState.CONFIRMING) {
                        return@transaction AssessmentSendClaimOutcome.REJECTED
                    }
                }
            }
            val currentRubric =
                RubricPublicationInvariant.currentRubric(request.courseId, request.exerciseId)
                    ?: return@transaction AssessmentSendClaimOutcome.RUBRIC_CHANGED
            val storedAssessment = Assessment.parse(stored[AssessmentsTable.content])
            val compatible =
                currentRubric.revision == storedAssessment.rubricRevision ||
                    (
                        storedAssessment.rubricStructureHash != null &&
                            currentRubric.rubric.structureFingerprint() == storedAssessment.rubricStructureHash
                    )
            if (!compatible) return@transaction AssessmentSendClaimOutcome.RUBRIC_CHANGED
            val claimed =
                AssessmentsTable.update({
                    key(request.courseId, request.exerciseId, request.studentId) and
                        (AssessmentsTable.revision eq request.expectedRevision) and
                        (AssessmentsTable.status eq AssessmentStatus.READY.name)
                }) {
                    it[sending] = true
                    it[claimedAtMillis] = nowMillis()
                    it[claimOwner] = request.owner
                } == 1
            if (claimed) AssessmentSendClaimOutcome.CLAIMED else AssessmentSendClaimOutcome.REJECTED
        }

    /** Renews [owner]'s lease and fences a coroutine whose claim was taken over. */
    fun renew(
        courseId: Long,
        exerciseId: Long,
        studentId: Long,
        expectedRevision: String,
        owner: String,
    ): Boolean =
        transaction(db) {
            AssessmentsTable.update({
                key(courseId, exerciseId, studentId) and
                    (AssessmentsTable.revision eq expectedRevision) and
                    (AssessmentsTable.status neq AssessmentStatus.SENT.name) and
                    (AssessmentsTable.sending eq true) and
                    (AssessmentsTable.claimOwner eq owner)
            }) {
                it[claimedAtMillis] = nowMillis()
            } == 1
        }

    fun release(
        courseId: Long,
        exerciseId: Long,
        studentId: Long,
        expectedRevision: String,
        owner: String,
    ): Boolean =
        transaction(db) {
            AssessmentsTable.update({
                key(courseId, exerciseId, studentId) and
                    (AssessmentsTable.revision eq expectedRevision) and
                    (AssessmentsTable.status neq AssessmentStatus.SENT.name) and
                    (AssessmentsTable.sending eq true) and
                    (AssessmentsTable.claimOwner eq owner)
            }) {
                it[sending] = false
                it[claimedAtMillis] = null
                it[claimOwner] = null
            } == 1
        }

    private fun key(
        courseId: Long,
        exerciseId: Long,
        studentId: Long,
    ) = (AssessmentsTable.courseId eq courseId) and
        (AssessmentsTable.exerciseId eq exerciseId) and
        (AssessmentsTable.studentId eq studentId)
}
