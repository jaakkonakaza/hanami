package fi.aalto.cs.hanami.persistence

import fi.aalto.cs.hanami.grading.AssessmentPublicationRecord
import fi.aalto.cs.hanami.grading.AssessmentPublicationRecorder
import fi.aalto.cs.hanami.grading.AssessmentStatus
import fi.aalto.cs.hanami.grading.AssessmentsTable
import fi.aalto.cs.hanami.manualgrading.ManualGradingCapabilitiesTable
import fi.aalto.cs.hanami.manualgrading.ManualGradingState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.util.UUID

internal class ExposedAssessmentPublicationRecorder(
    private val db: Database,
    private val databaseDispatcher: CoroutineDispatcher,
    private val newRevision: () -> String = { UUID.randomUUID().toString() },
    private val nowMillis: () -> Long = System::currentTimeMillis,
) : AssessmentPublicationRecorder {
    override suspend fun record(publication: AssessmentPublicationRecord): Boolean =
        withContext(databaseDispatcher) {
            try {
                transaction(db) { recordInTransaction(publication) }
            } catch (_: PublicationRecordRejected) {
                false
            }
        }

    private fun recordInTransaction(publication: AssessmentPublicationRecord): Boolean {
        val recordedAtMillis = nowMillis()
        val assessmentUpdated =
            AssessmentsTable.update({
                (AssessmentsTable.courseId eq publication.courseId) and
                    (AssessmentsTable.exerciseId eq publication.exerciseId) and
                    (AssessmentsTable.studentId eq publication.studentId) and
                    (AssessmentsTable.revision eq publication.expectedRevision) and
                    (AssessmentsTable.status neq AssessmentStatus.SENT.name) and
                    (AssessmentsTable.sending eq true) and
                    (AssessmentsTable.claimOwner eq publication.claimOwner)
            }) {
                it[status] = AssessmentStatus.SENT.name
                it[sentAtMillis] = recordedAtMillis
                it[sentByUserId] = publication.sentByUserId
                it[revision] = newRevision()
                it[sending] = false
                it[claimedAtMillis] = null
                it[claimOwner] = null
            } == 1
        if (!assessmentUpdated) throw PublicationRecordRejected()

        publication.manualSubmissionId?.let { submissionId ->
            val capabilityKey =
                (ManualGradingCapabilitiesTable.courseId eq publication.courseId) and
                    (ManualGradingCapabilitiesTable.exerciseId eq publication.exerciseId) and
                    (ManualGradingCapabilitiesTable.submissionId eq submissionId)
            val capabilityCompleted =
                ManualGradingCapabilitiesTable.update({
                    capabilityKey and (ManualGradingCapabilitiesTable.state eq ManualGradingState.CONFIRMING)
                }) {
                    it[state] = ManualGradingState.COMPLETED
                    it[completedAtMillis] = recordedAtMillis
                    it[deliveryLeaseOwner] = null
                    it[deliveryLeaseExpiresAtMillis] = null
                } == 1
            if (!capabilityCompleted) {
                val alreadyCompleted =
                    ManualGradingCapabilitiesTable
                        .select(ManualGradingCapabilitiesTable.registrationKey)
                        .where {
                            capabilityKey and
                                (ManualGradingCapabilitiesTable.state eq ManualGradingState.COMPLETED)
                        }.limit(1)
                        .any()
                if (!alreadyCompleted) throw PublicationRecordRejected()
            }
        }
        return true
    }
}

private class PublicationRecordRejected : RuntimeException(null, null, false, false)
