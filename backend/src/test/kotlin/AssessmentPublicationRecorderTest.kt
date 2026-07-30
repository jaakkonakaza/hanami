package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.grading.Assessment
import fi.aalto.cs.hanami.grading.AssessmentPublicationRecord
import fi.aalto.cs.hanami.grading.AssessmentStatus
import fi.aalto.cs.hanami.grading.AssessmentStore
import fi.aalto.cs.hanami.manualgrading.CapabilityCipher
import fi.aalto.cs.hanami.manualgrading.ManualGradingCapabilityRegistration
import fi.aalto.cs.hanami.manualgrading.ManualGradingCapabilityStore
import fi.aalto.cs.hanami.manualgrading.ManualGradingOrigin
import fi.aalto.cs.hanami.manualgrading.ManualGradingState
import fi.aalto.cs.hanami.persistence.ExposedAssessmentPublicationRecorder
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AssessmentPublicationRecorderTest : ManualGradingTestSupport() {
    @Test
    fun `manual publication rolls back when its capability is missing or invalid`() =
        runBlocking {
            val db = databaseWithCourse("publication-rollback-${java.util.UUID.randomUUID()}")
            val assessments = AssessmentStore(db)
            val revision = readyAssessment(assessments, persistTestRubric(db), submissionId = 501, studentId = 12)
            val recorder = ExposedAssessmentPublicationRecorder(db, testDatabaseDispatcher(db))
            val publication = publication(revision, submissionId = 501, studentId = 12)

            assertFalse(recorder.record(publication), "a missing capability rejects publication")
            assertAssessmentClaimedAndUnsent(assessments)

            val capabilities = capabilityStore(db)
            capabilities.register(registration(submissionId = 501))
            assertFalse(recorder.record(publication), "an ACTIVE capability rejects publication")
            assertAssessmentClaimedAndUnsent(assessments)
            assertEquals(ManualGradingState.ACTIVE, capabilities.find(1, 100, 501)?.state)
        }

    @Test
    fun `manual publication atomically records sent assessment and completed capability`() =
        runBlocking {
            val db = databaseWithCourse("publication-atomic-${java.util.UUID.randomUUID()}")
            val assessments = AssessmentStore(db)
            val revision = readyAssessment(assessments, persistTestRubric(db), submissionId = 501, studentId = 12)
            val capabilities = capabilityStore(db)
            val registration = registration(submissionId = 501)
            capabilities.register(registration)
            prepareConfirming(capabilities, registration, owner = "atomic-owner")

            assertTrue(
                ExposedAssessmentPublicationRecorder(db, testDatabaseDispatcher(db)).record(
                    publication(revision, submissionId = 501, studentId = 12),
                ),
            )

            val assessment = assertNotNull(assessments.get(1, 100, 12))
            assertEquals(AssessmentStatus.SENT, assessment.status)
            assertFalse(assessment.sending)
            assertNotNull(assessment.sentAtMillis)
            assertEquals(ManualGradingState.COMPLETED, capabilities.find(1, 100, 501)?.state)
        }

    @Test
    fun `repeated recording leaves the completed publication intact`() =
        runBlocking {
            val db = databaseWithCourse("publication-idempotent-${java.util.UUID.randomUUID()}")
            val assessments = AssessmentStore(db)
            val revision = readyAssessment(assessments, persistTestRubric(db), submissionId = 502, studentId = 13)
            val capabilities = capabilityStore(db)
            val registration = registration(submissionId = 502)
            capabilities.register(registration)
            prepareConfirming(capabilities, registration, owner = "idempotent-owner")
            val recorder = ExposedAssessmentPublicationRecorder(db, testDatabaseDispatcher(db))
            val publication = publication(revision, submissionId = 502, studentId = 13)

            assertTrue(recorder.record(publication))
            assertFalse(recorder.record(publication), "a repeated recording does not rewrite an already sent assessment")
            assertEquals(AssessmentStatus.SENT, assessments.get(1, 100, 13)?.status)
            assertEquals(ManualGradingState.COMPLETED, capabilities.find(1, 100, 502)?.state)
        }

    private fun prepareConfirming(
        capabilities: ManualGradingCapabilityStore,
        registration: ManualGradingCapabilityRegistration,
        owner: String,
    ) {
        val claim =
            assertNotNull(
                capabilities.claimDelivery(
                    registration.registrationKey,
                    courseId = registration.courseId,
                    expectedCourseRevision = registration.courseRevision,
                    points = 8,
                    maxPoints = 10,
                    payloadDigest = "a".repeat(64),
                    owner = owner,
                    leaseMillis = 60_000,
                ),
            )
        assertTrue(capabilities.startConfirming(registration.registrationKey, claim.owner))
    }

    private fun readyAssessment(
        assessments: AssessmentStore,
        rubric: fi.aalto.cs.hanami.grading.VersionedRubric,
        submissionId: Long,
        studentId: Long,
    ): String {
        val revision =
            assessments
                .put(
                    courseId = 1,
                    exerciseId = 100,
                    studentId = studentId,
                    assessment =
                        Assessment(
                            submissionId = submissionId,
                            memberIds = listOf(studentId),
                        ).versionedWith(rubric),
                    status = AssessmentStatus.READY,
                    creatorUserId = 10,
                    overwriteExisting = false,
                    expectedRevision = null,
                    expectedCourseRevision = 1,
                ).savedRevision()
        assertEquals(
            fi.aalto.cs.hanami.grading.AssessmentSendClaimOutcome.CLAIMED,
            assessments.claimForSend(
                1,
                100,
                studentId,
                revision,
                "recorder-$studentId",
                allowExpiredTakeover = false,
                manualSubmissionId = submissionId,
                expectedCourseRevision = 1,
            ),
        )
        return revision
    }

    private fun publication(
        revision: String,
        submissionId: Long,
        studentId: Long,
    ) = AssessmentPublicationRecord(
        courseId = 1,
        exerciseId = 100,
        studentId = studentId,
        expectedRevision = revision,
        claimOwner = "recorder-$studentId",
        sentByUserId = 10,
        manualSubmissionId = submissionId,
    )

    private fun capabilityStore(db: org.jetbrains.exposed.v1.jdbc.Database) =
        ManualGradingCapabilityStore(
            db,
            CapabilityCipher.fromSecret("publication-recorder-test-encryption-key"),
        )

    private fun registration(submissionId: Long) =
        ManualGradingCapabilityRegistration(
            registrationKey = "publication-$submissionId",
            courseId = 1,
            courseRevision = 1,
            exerciseId = 100,
            submissionId = submissionId,
            callbackUrl = "https://grader.example/api/v2/submissions/$submissionId/grader/",
            capability = "callback-capability-$submissionId",
            archiveSha256 = "a".repeat(64),
            filename = "submission.zip",
            submitterIds = listOf(if (submissionId == 501L) 12 else 13),
            origin = ManualGradingOrigin.LIVE,
            expiresAtMillis = System.currentTimeMillis() + 60_000,
        )

    private fun assertAssessmentClaimedAndUnsent(assessments: AssessmentStore) {
        val assessment = assertNotNull(assessments.get(1, 100, 12))
        assertEquals(AssessmentStatus.READY, assessment.status)
        assertTrue(assessment.sending)
        assertNull(assessment.sentAtMillis)
        assertNull(assessment.sentByUserId)
    }
}
