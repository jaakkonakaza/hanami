package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.aplus.AplusClient
import fi.aalto.cs.hanami.aplus.AplusGateway
import fi.aalto.cs.hanami.app.OperationalMetrics
import fi.aalto.cs.hanami.courses.CourseEntry
import fi.aalto.cs.hanami.grading.Assessment
import fi.aalto.cs.hanami.grading.AssessmentPublicationCoordinator
import fi.aalto.cs.hanami.grading.AssessmentPublicationRecord
import fi.aalto.cs.hanami.grading.AssessmentPublicationRecorder
import fi.aalto.cs.hanami.grading.AssessmentPublicationResult
import fi.aalto.cs.hanami.grading.AssessmentPublicationState
import fi.aalto.cs.hanami.grading.AssessmentRow
import fi.aalto.cs.hanami.grading.AssessmentSendOutcome
import fi.aalto.cs.hanami.grading.AssessmentStatus
import fi.aalto.cs.hanami.grading.AssessmentStore
import fi.aalto.cs.hanami.grading.GradeConfirmation
import fi.aalto.cs.hanami.grading.GradePublication
import fi.aalto.cs.hanami.grading.GradePublicationService
import fi.aalto.cs.hanami.grading.GradePublisher
import fi.aalto.cs.hanami.grading.Rubric
import fi.aalto.cs.hanami.grading.RubricStore
import fi.aalto.cs.hanami.grading.SEND_CLAIM_LEASE_MILLIS
import fi.aalto.cs.hanami.grading.SendAssessmentCommand
import fi.aalto.cs.hanami.persistence.ExposedAssessmentPublicationRecorder
import fi.aalto.cs.hanami.submissions.ExerciseRecord
import fi.aalto.cs.hanami.submissions.SubmissionContentService
import fi.aalto.cs.hanami.submissions.SubmissionFileReference
import fi.aalto.cs.hanami.submissions.SubmissionRecord
import fi.aalto.cs.hanami.submissions.SubmissionSource
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class NormalGradePublicationRecoveryTest : DatabaseTestSupport() {
    @Test
    fun `concurrent successful recording is reported as recorded`() =
        runBlocking {
            val db = databaseWithCourse("publication-recorded-by-peer-${UUID.randomUUID()}")
            val assessments = AssessmentStore(db)
            val rubric = normalRubric()
            val storedRubric = persistTestRubric(db, rubric)
            assessments.put(
                courseId = 1,
                exerciseId = 100,
                studentId = 12,
                assessment =
                    Assessment(
                        submissionId = 501,
                        memberIds = listOf(12),
                        feedbackLanguage = "en",
                        finalGrade = 8,
                    ).versionedWith(storedRubric),
                status = AssessmentStatus.READY,
                creatorUserId = 10,
                overwriteExisting = true,
                expectedRevision = null,
                expectedCourseRevision = 1,
            )
            val row = requireNotNull(assessments.get(1, 100, 12))
            val source = readySubmissionSource()
            val recorder = ExposedAssessmentPublicationRecorder(db, testDatabaseDispatcher(db))
            val publisher =
                object : GradePublisher {
                    override suspend fun publish(
                        token: String,
                        grade: GradePublication,
                    ) {
                        assertTrue(
                            recorder.record(
                                AssessmentPublicationRecord(
                                    courseId = 1,
                                    exerciseId = 100,
                                    studentId = 12,
                                    expectedRevision = row.revision,
                                    claimOwner =
                                        requireNotNull(
                                            assessments.get(1, 100, 12)?.claimOwner,
                                        ),
                                    sentByUserId = 99,
                                    manualSubmissionId = null,
                                ),
                            ),
                        )
                    }

                    override suspend fun confirmation(
                        token: String,
                        grade: GradePublication,
                    ) = error("confirmation is not needed after an accepted publication")
                }
            val submissionContent = SubmissionContentService(source)
            val invalidatedProgress = mutableListOf<Pair<Long, Collection<Long>>>()
            val result =
                assertIs<AssessmentPublicationResult.Published>(
                    testGradePublicationService(
                        publisher,
                        source,
                        assessments,
                        submissionContent,
                        null,
                        recorder,
                        testDatabaseDispatcher(db),
                        invalidateStudentProgress = { courseId, studentIds ->
                            invalidatedProgress += courseId to studentIds
                        },
                    ).send(
                        request = teacherRequest(CourseEntry(testCourseConfiguration(), 1)),
                        exerciseId = 100,
                        row = row,
                        rubric = rubric,
                        command = SendAssessmentCommand("<p>Feedback</p>", row.revision),
                    ),
                ).response

            assertEquals(AssessmentPublicationState.RECORDED, result.state)
            assertEquals(AssessmentStatus.SENT, requireNotNull(assessments.get(1, 100, 12)).status)
            assertEquals(1, invalidatedProgress.size)
            assertEquals(1L, invalidatedProgress.single().first)
            assertEquals(listOf(12L), invalidatedProgress.single().second)
            submissionContent.close()
        }

    @Test
    fun `published grade requiring local reconciliation has an explicit success state`() =
        runBlocking {
            val db = databaseWithCourse("publication-reconciliation-${UUID.randomUUID()}")
            val assessments = AssessmentStore(db)
            val rubric = normalRubric()
            val storedRubric = persistTestRubric(db, rubric)
            assessments.put(
                courseId = 1,
                exerciseId = 100,
                studentId = 12,
                assessment =
                    Assessment(
                        submissionId = 501,
                        memberIds = listOf(12),
                        feedbackLanguage = "en",
                        finalGrade = 8,
                    ).versionedWith(storedRubric),
                status = AssessmentStatus.READY,
                creatorUserId = 10,
                overwriteExisting = true,
                expectedRevision = null,
                expectedCourseRevision = 1,
            )
            val row = requireNotNull(assessments.get(1, 100, 12))
            val source = readySubmissionSource()
            val publisher =
                object : GradePublisher {
                    override suspend fun publish(
                        token: String,
                        grade: GradePublication,
                    ) = Unit

                    override suspend fun confirmation(
                        token: String,
                        grade: GradePublication,
                    ) = error("confirmation is not needed after an accepted publication")
                }
            val submissionContent = SubmissionContentService(source)
            val metricsRegistry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)
            val operationalMetrics = OperationalMetrics(metricsRegistry)
            val result =
                assertIs<AssessmentPublicationResult.Published>(
                    testGradePublicationService(
                        publisher,
                        source,
                        assessments,
                        submissionContent,
                        null,
                        fi.aalto.cs.hanami.grading
                            .AssessmentPublicationRecorder { false },
                        testDatabaseDispatcher(db),
                    ) {
                        operationalMetrics.gradePublicationReconciliationRequired()
                        error("observer unavailable")
                    }.send(
                        request = teacherRequest(CourseEntry(testCourseConfiguration(), 1)),
                        exerciseId = 100,
                        row = row,
                        rubric = rubric,
                        command = SendAssessmentCommand("<p>Feedback</p>", row.revision),
                    ),
                ).response

            assertEquals(AssessmentPublicationState.RECONCILIATION_REQUIRED, result.state)
            assertEquals(8, result.points)
            assertEquals(AssessmentStatus.READY, requireNotNull(assessments.get(1, 100, 12)).status)
            assertEquals(
                1.0,
                metricsRegistry
                    .find("hanami.grade.publication.reconciliation.required")
                    .counter()
                    ?.count(),
            )
            assertTrue(metricsRegistry.scrape().contains("hanami_grade_publication_reconciliation_required_total 1.0"))
            submissionContent.close()
            metricsRegistry.close()
        }

    @Test
    fun `ambiguous normal delivery ignores the original submission and resumes from the publication identity`() =
        runBlocking {
            val db = databaseWithCourse("normal-grade-publication-${UUID.randomUUID()}")
            val assessments = AssessmentStore(db)
            val rubric = normalRubric()
            val storedRubric = persistTestRubric(db, rubric)
            assessments.put(
                courseId = 1,
                exerciseId = 100,
                studentId = 12,
                assessment =
                    Assessment(
                        submissionId = 501,
                        memberIds = listOf(12),
                        feedbackLanguage = "en",
                        finalGrade = 8,
                    ).versionedWith(storedRubric),
                status = AssessmentStatus.READY,
                creatorUserId = 10,
                overwriteExisting = true,
                expectedRevision = null,
                expectedCourseRevision = 1,
            )
            val row = requireNotNull(assessments.get(1, 100, 12))
            val source = readySubmissionSource()
            var confirmed = false
            val publisher =
                object : GradePublisher {
                    override suspend fun publish(
                        token: String,
                        grade: GradePublication,
                    ): Unit = throw IOException("connection reset after delivery")

                    override suspend fun confirmation(
                        token: String,
                        grade: GradePublication,
                    ) = if (confirmed) {
                        GradeConfirmation(900, "ready", 8)
                    } else {
                        null
                    }
                }
            val submissionContent = SubmissionContentService(source)
            val publication =
                testGradePublicationService(
                    publisher,
                    source,
                    assessments,
                    submissionContent,
                    null,
                    ExposedAssessmentPublicationRecorder(db, testDatabaseDispatcher(db)),
                    testDatabaseDispatcher(db),
                )

            val request = teacherRequest(CourseEntry(testCourseConfiguration(), 1))
            val command = SendAssessmentCommand("<p>Feedback</p>", row.revision)
            assertFailsWith<IOException> {
                publication.send(request, 100, row, rubric, command)
            }
            assertTrue(requireNotNull(assessments.get(1, 100, 12)).sending)

            confirmed = true
            val rubrics = RubricStore(db)
            val coordinator =
                AssessmentPublicationCoordinator(
                    rubrics,
                    assessments,
                    publication,
                    testDatabaseDispatcher(db),
                )
            val result = assertIs<AssessmentSendOutcome.Sent>(coordinator.send(request, 100, 12, command)).result

            assertEquals(AssessmentPublicationState.RECORDED, result.state)
            assertEquals(8, result.points)
            assertEquals(AssessmentStatus.SENT, requireNotNull(assessments.get(1, 100, 12)).status)
            submissionContent.close()
        }

    @Test
    fun `confirmed recovery cannot record after its observed owner is taken over`() =
        runBlocking {
            val db = databaseWithCourse("publication-confirmed-owner-race-${UUID.randomUUID()}")
            var clockMillis = 100L
            val assessments = AssessmentStore(db) { clockMillis }
            val row = claimedAssessment(db, assessments)
            clockMillis += SEND_CLAIM_LEASE_MILLIS + 1
            val source = readySubmissionSource()
            val publisher =
                object : GradePublisher {
                    override suspend fun publish(
                        token: String,
                        grade: GradePublication,
                    ): Unit = error("confirmed recovery must not publish again")

                    override suspend fun confirmation(
                        token: String,
                        grade: GradePublication,
                    ) = GradeConfirmation(900, "ready", 8)
                }
            val recordingStarted = CompletableDeferred<Unit>()
            val continueRecording = CompletableDeferred<Unit>()
            val delegate = ExposedAssessmentPublicationRecorder(db, testDatabaseDispatcher(db))
            val recorder =
                AssessmentPublicationRecorder { publication ->
                    recordingStarted.complete(Unit)
                    continueRecording.await()
                    delegate.record(publication)
                }
            val submissionContent = SubmissionContentService(source)
            val publication =
                testGradePublicationService(
                    publisher,
                    source,
                    assessments,
                    submissionContent,
                    null,
                    recorder,
                    testDatabaseDispatcher(db),
                )
            val pending =
                async {
                    publication.send(
                        request = teacherRequest(CourseEntry(testCourseConfiguration(), 1)),
                        exerciseId = 100,
                        row = row,
                        rubric = normalRubric(),
                        command = SendAssessmentCommand("<p>Feedback</p>", row.revision),
                    )
                }

            try {
                withTimeout(5_000) { recordingStarted.await() }
                clockMillis += SEND_CLAIM_LEASE_MILLIS + 1
                assertEquals(
                    fi.aalto.cs.hanami.grading.AssessmentSendClaimOutcome.CLAIMED,
                    assessments.claimForSend(
                        courseId = 1,
                        exerciseId = 100,
                        studentId = 12,
                        expectedRevision = row.revision,
                        owner = "takeover-owner",
                        allowExpiredTakeover = true,
                        manualSubmissionId = null,
                        expectedCourseRevision = 1,
                    ),
                )
            } finally {
                continueRecording.complete(Unit)
            }
            val result =
                assertIs<AssessmentPublicationResult.Published>(
                    withTimeout(5_000) { pending.await() },
                ).response

            assertEquals(AssessmentPublicationState.RECONCILIATION_REQUIRED, result.state)
            val current = requireNotNull(assessments.get(1, 100, 12))
            assertEquals(AssessmentStatus.READY, current.status)
            assertTrue(current.sending)
            assertEquals("takeover-owner", current.claimOwner)
            submissionContent.close()
        }

    @Test
    fun `an expired send claim is taken over once A+ confirms the grade never arrived`() =
        runBlocking {
            val db = databaseWithCourse("publication-expired-claim-${UUID.randomUUID()}")
            var clockMillis = System.currentTimeMillis()
            val assessments = AssessmentStore(db) { clockMillis }
            val row = claimedAssessment(db, assessments)
            clockMillis += SEND_CLAIM_LEASE_MILLIS + 1
            val source = readySubmissionSource()
            val published = mutableListOf<GradePublication>()
            val publisher =
                object : GradePublisher {
                    override suspend fun publish(
                        token: String,
                        grade: GradePublication,
                    ) {
                        published += grade
                    }

                    override suspend fun confirmation(
                        token: String,
                        grade: GradePublication,
                    ): GradeConfirmation? = null
                }
            val submissionContent = SubmissionContentService(source)
            val rubric = normalRubric()
            val result =
                assertIs<AssessmentPublicationResult.Published>(
                    testGradePublicationService(
                        publisher,
                        source,
                        assessments,
                        submissionContent,
                        null,
                        ExposedAssessmentPublicationRecorder(db, testDatabaseDispatcher(db)),
                        testDatabaseDispatcher(db),
                    ).send(
                        request = teacherRequest(CourseEntry(testCourseConfiguration(), 1)),
                        exerciseId = 100,
                        row = row,
                        rubric = rubric,
                        command = SendAssessmentCommand("<p>Feedback</p>", row.revision),
                    ),
                ).response

            assertEquals(AssessmentPublicationState.RECORDED, result.state)
            assertEquals(1, published.size)
            assertEquals(AssessmentStatus.SENT, requireNotNull(assessments.get(1, 100, 12)).status)
            submissionContent.close()
        }

    @Test
    fun `an expired send claim whose grade reached A+ is recorded without publishing again`() =
        runBlocking {
            val db = databaseWithCourse("publication-expired-claim-sent-${UUID.randomUUID()}")
            var clockMillis = System.currentTimeMillis()
            val assessments = AssessmentStore(db) { clockMillis }
            val row = claimedAssessment(db, assessments)
            clockMillis += SEND_CLAIM_LEASE_MILLIS + 1
            val source = readySubmissionSource()
            val publisher =
                object : GradePublisher {
                    override suspend fun publish(
                        token: String,
                        grade: GradePublication,
                    ): Unit = error("the grade is already in A+")

                    override suspend fun confirmation(
                        token: String,
                        grade: GradePublication,
                    ) = GradeConfirmation(900, "ready", 8)
                }
            val submissionContent = SubmissionContentService(source)
            val rubric = normalRubric()
            val result =
                assertIs<AssessmentPublicationResult.Published>(
                    testGradePublicationService(
                        publisher,
                        source,
                        assessments,
                        submissionContent,
                        null,
                        ExposedAssessmentPublicationRecorder(db, testDatabaseDispatcher(db)),
                        testDatabaseDispatcher(db),
                    ).send(
                        request = teacherRequest(CourseEntry(testCourseConfiguration(), 1)),
                        exerciseId = 100,
                        row = row,
                        rubric = rubric,
                        command = SendAssessmentCommand("<p>Feedback</p>", row.revision),
                    ),
                ).response

            assertEquals(AssessmentPublicationState.RECORDED, result.state)
            assertEquals(AssessmentStatus.SENT, requireNotNull(assessments.get(1, 100, 12)).status)
            submissionContent.close()
        }

    @Test
    fun `a send claim inside its lease still refuses a concurrent send`() =
        runBlocking {
            val db = databaseWithCourse("publication-fresh-claim-${UUID.randomUUID()}")
            var clockMillis = System.currentTimeMillis()
            val assessments = AssessmentStore(db) { clockMillis }
            val row = claimedAssessment(db, assessments)
            clockMillis += SEND_CLAIM_LEASE_MILLIS - 1
            val source = readySubmissionSource()
            val publisher =
                object : GradePublisher {
                    override suspend fun publish(
                        token: String,
                        grade: GradePublication,
                    ): Unit = error("a held claim must not publish")

                    override suspend fun confirmation(
                        token: String,
                        grade: GradePublication,
                    ): GradeConfirmation? = null
                }
            val submissionContent = SubmissionContentService(source)
            val rubric = normalRubric()
            val result =
                testGradePublicationService(
                    publisher,
                    source,
                    assessments,
                    submissionContent,
                    null,
                    ExposedAssessmentPublicationRecorder(db, testDatabaseDispatcher(db)),
                    testDatabaseDispatcher(db),
                ).send(
                    request = teacherRequest(CourseEntry(testCourseConfiguration(), 1)),
                    exerciseId = 100,
                    row = row,
                    rubric = rubric,
                    command = SendAssessmentCommand("<p>Feedback</p>", row.revision),
                )

            assertEquals(AssessmentPublicationResult.ClaimRejected, result)
            assertTrue(requireNotNull(assessments.get(1, 100, 12)).sending)
            assertEquals(AssessmentStatus.READY, requireNotNull(assessments.get(1, 100, 12)).status)
            submissionContent.close()
        }

    @Test
    fun `heartbeat keeps an in-flight normal publication claim from expiring`() =
        runBlocking {
            val db = databaseWithCourse("publication-heartbeat-${UUID.randomUUID()}")
            var clockMillis = 100L
            val assessments = AssessmentStore(db) { clockMillis }
            val initiallyClaimed = claimedAssessment(db, assessments)
            assertTrue(
                assessments.releaseSendClaim(
                    courseId = 1,
                    exerciseId = 100,
                    studentId = 12,
                    expectedRevision = initiallyClaimed.revision,
                    owner = "original-owner",
                ),
            )
            val row = requireNotNull(assessments.get(1, 100, 12))
            val source = readySubmissionSource()
            val publishStarted = CompletableDeferred<Unit>()
            val finishPublish = CompletableDeferred<Unit>()
            var publishCount = 0
            val publisher =
                object : GradePublisher {
                    override suspend fun publish(
                        token: String,
                        grade: GradePublication,
                    ) {
                        publishCount += 1
                        publishStarted.complete(Unit)
                        finishPublish.await()
                    }

                    override suspend fun confirmation(
                        token: String,
                        grade: GradePublication,
                    ): GradeConfirmation? = null
                }
            val heartbeatWaiting = Channel<Unit>(Channel.UNLIMITED)
            val heartbeatTick = Channel<Unit>(Channel.UNLIMITED)
            val submissionContent = SubmissionContentService(source)
            val publication =
                testGradePublicationService(
                    publisher,
                    source,
                    assessments,
                    submissionContent,
                    null,
                    ExposedAssessmentPublicationRecorder(db, testDatabaseDispatcher(db)),
                    testDatabaseDispatcher(db),
                    awaitSendClaimHeartbeat = {
                        heartbeatWaiting.send(Unit)
                        heartbeatTick.receive()
                    },
                )
            val request = teacherRequest(CourseEntry(testCourseConfiguration(), 1))
            val command = SendAssessmentCommand("<p>Feedback</p>", row.revision)
            val first =
                async {
                    publication.send(
                        request = request,
                        exerciseId = 100,
                        row = row,
                        rubric = normalRubric(),
                        command = command,
                    )
                }

            try {
                withTimeout(5_000) {
                    publishStarted.await()
                    heartbeatWaiting.receive()
                }
                clockMillis += SEND_CLAIM_LEASE_MILLIS + 1
                heartbeatTick.send(Unit)
                withTimeout(5_000) { heartbeatWaiting.receive() }

                val current = requireNotNull(assessments.get(1, 100, 12))
                assertEquals(
                    AssessmentPublicationResult.ClaimRejected,
                    publication.send(
                        request = request,
                        exerciseId = 100,
                        row = current,
                        rubric = normalRubric(),
                        command = command,
                    ),
                )
                assertEquals(1, publishCount)
            } finally {
                finishPublish.complete(Unit)
            }

            val firstResult =
                assertIs<AssessmentPublicationResult.Published>(
                    withTimeout(5_000) { first.await() },
                ).response
            assertEquals(AssessmentPublicationState.RECORDED, firstResult.state)
            assertEquals(1, publishCount)
            assertEquals(AssessmentStatus.SENT, requireNotNull(assessments.get(1, 100, 12)).status)
            submissionContent.close()
        }

    @Test
    fun `cancelled publish releases the claim once A+ shows the grade never arrived`() =
        runBlocking {
            val db = databaseWithCourse("publication-cancel-release-${UUID.randomUUID()}")
            val assessments = AssessmentStore(db)
            val initiallyClaimed = claimedAssessment(db, assessments)
            assertTrue(
                assessments.releaseSendClaim(
                    courseId = 1,
                    exerciseId = 100,
                    studentId = 12,
                    expectedRevision = initiallyClaimed.revision,
                    owner = "original-owner",
                ),
            )
            val row = requireNotNull(assessments.get(1, 100, 12))
            val source = readySubmissionSource()
            val publishStarted = CompletableDeferred<Unit>()
            val publisher =
                object : GradePublisher {
                    override suspend fun publish(
                        token: String,
                        grade: GradePublication,
                    ) {
                        publishStarted.complete(Unit)
                        awaitCancellation()
                    }

                    override suspend fun confirmation(
                        token: String,
                        grade: GradePublication,
                    ): GradeConfirmation? = null
                }
            val submissionContent = SubmissionContentService(source)
            val publication =
                testGradePublicationService(
                    publisher,
                    source,
                    assessments,
                    submissionContent,
                    null,
                    ExposedAssessmentPublicationRecorder(db, testDatabaseDispatcher(db)),
                    testDatabaseDispatcher(db),
                )
            val send =
                launch {
                    publication.send(
                        request = teacherRequest(CourseEntry(testCourseConfiguration(), 1)),
                        exerciseId = 100,
                        row = row,
                        rubric = normalRubric(),
                        command = SendAssessmentCommand("<p>Feedback</p>", row.revision),
                    )
                }

            withTimeout(5_000) { publishStarted.await() }
            send.cancelAndJoin()

            assertFalse(
                requireNotNull(assessments.get(1, 100, 12)).sending,
                "a cancelled publish that A+ never saw releases its claim",
            )
            submissionContent.close()
        }

    @Test
    fun `cancelled publish keeps the claim when the confirmation probe fails`() =
        runBlocking {
            val db = databaseWithCourse("publication-cancel-fail-closed-${UUID.randomUUID()}")
            val assessments = AssessmentStore(db)
            val initiallyClaimed = claimedAssessment(db, assessments)
            assertTrue(
                assessments.releaseSendClaim(
                    courseId = 1,
                    exerciseId = 100,
                    studentId = 12,
                    expectedRevision = initiallyClaimed.revision,
                    owner = "original-owner",
                ),
            )
            val row = requireNotNull(assessments.get(1, 100, 12))
            val source = readySubmissionSource()
            val publishStarted = CompletableDeferred<Unit>()
            val publisher =
                object : GradePublisher {
                    override suspend fun publish(
                        token: String,
                        grade: GradePublication,
                    ) {
                        publishStarted.complete(Unit)
                        awaitCancellation()
                    }

                    override suspend fun confirmation(
                        token: String,
                        grade: GradePublication,
                    ): GradeConfirmation = throw IOException("confirmation probe unavailable")
                }
            val submissionContent = SubmissionContentService(source)
            val publication =
                testGradePublicationService(
                    publisher,
                    source,
                    assessments,
                    submissionContent,
                    null,
                    ExposedAssessmentPublicationRecorder(db, testDatabaseDispatcher(db)),
                    testDatabaseDispatcher(db),
                )
            val send =
                launch {
                    publication.send(
                        request = teacherRequest(CourseEntry(testCourseConfiguration(), 1)),
                        exerciseId = 100,
                        row = row,
                        rubric = normalRubric(),
                        command = SendAssessmentCommand("<p>Feedback</p>", row.revision),
                    )
                }

            withTimeout(5_000) { publishStarted.await() }
            send.cancelAndJoin()

            assertTrue(
                requireNotNull(assessments.get(1, 100, 12)).sending,
                "an unverifiable delivery keeps its claim",
            )
            submissionContent.close()
        }

    @Test
    fun `cancelled publish keeps the claim when A+ answers with an unreadable confirmation`() =
        runBlocking {
            val db = databaseWithCourse("publication-cancel-unreadable-${UUID.randomUUID()}")
            val assessments = AssessmentStore(db)
            val initiallyClaimed = claimedAssessment(db, assessments)
            assertTrue(
                assessments.releaseSendClaim(
                    courseId = 1,
                    exerciseId = 100,
                    studentId = 12,
                    expectedRevision = initiallyClaimed.revision,
                    owner = "original-owner",
                ),
            )
            val row = requireNotNull(assessments.get(1, 100, 12))
            val source = readySubmissionSource()
            val publishStarted = CompletableDeferred<Unit>()
            val gateway =
                AplusGateway(AplusClient("https://aplus.test/api/v2/", confirmationMissingExerciseMaximum()))
            val publisher =
                object : GradePublisher {
                    override suspend fun publish(
                        token: String,
                        grade: GradePublication,
                    ) {
                        publishStarted.complete(Unit)
                        awaitCancellation()
                    }

                    override suspend fun confirmation(
                        token: String,
                        grade: GradePublication,
                    ) = gateway.confirmation(token, grade)
                }
            val submissionContent = SubmissionContentService(source)
            val publication =
                testGradePublicationService(
                    publisher,
                    source,
                    assessments,
                    submissionContent,
                    null,
                    ExposedAssessmentPublicationRecorder(db, testDatabaseDispatcher(db)),
                    testDatabaseDispatcher(db),
                )
            val send =
                launch {
                    publication.send(
                        request = teacherRequest(CourseEntry(testCourseConfiguration(), 1)),
                        exerciseId = 100,
                        row = row,
                        rubric = normalRubric(),
                        command = SendAssessmentCommand("<p>Feedback</p>", row.revision),
                    )
                }

            withTimeout(5_000) { publishStarted.await() }
            send.cancelAndJoin()

            assertTrue(
                requireNotNull(assessments.get(1, 100, 12)).sending,
                "a confirmation Hanami cannot read leaves the delivery ambiguous and keeps its claim",
            )
            gateway.close()
            submissionContent.close()
        }

    @Test
    fun `a claim lost after publishing surfaces reconciliation without recording`() =
        runBlocking {
            val db = databaseWithCourse("publication-lost-claim-${UUID.randomUUID()}")
            var clockMillis = 100L
            val assessments = AssessmentStore(db) { clockMillis }
            val initiallyClaimed = claimedAssessment(db, assessments)
            assertTrue(
                assessments.releaseSendClaim(
                    courseId = 1,
                    exerciseId = 100,
                    studentId = 12,
                    expectedRevision = initiallyClaimed.revision,
                    owner = "original-owner",
                ),
            )
            val row = requireNotNull(assessments.get(1, 100, 12))
            val source = readySubmissionSource()
            val publisher =
                object : GradePublisher {
                    override suspend fun publish(
                        token: String,
                        grade: GradePublication,
                    ) {
                        clockMillis += SEND_CLAIM_LEASE_MILLIS + 1
                        assertEquals(
                            fi.aalto.cs.hanami.grading.AssessmentSendClaimOutcome.CLAIMED,
                            assessments.claimForSend(
                                courseId = 1,
                                exerciseId = 100,
                                studentId = 12,
                                expectedRevision = row.revision,
                                owner = "takeover-owner",
                                allowExpiredTakeover = true,
                                manualSubmissionId = null,
                                expectedCourseRevision = 1,
                            ),
                        )
                    }

                    override suspend fun confirmation(
                        token: String,
                        grade: GradePublication,
                    ): GradeConfirmation? = null
                }
            var recordAttempts = 0
            val recorder =
                AssessmentPublicationRecorder {
                    recordAttempts += 1
                    true
                }
            var reconciliationSignals = 0
            val submissionContent = SubmissionContentService(source)
            val result =
                assertIs<AssessmentPublicationResult.Published>(
                    testGradePublicationService(
                        publisher,
                        source,
                        assessments,
                        submissionContent,
                        null,
                        recorder,
                        testDatabaseDispatcher(db),
                        onReconciliationRequired = { reconciliationSignals += 1 },
                    ).send(
                        request = teacherRequest(CourseEntry(testCourseConfiguration(), 1)),
                        exerciseId = 100,
                        row = row,
                        rubric = normalRubric(),
                        command = SendAssessmentCommand("<p>Feedback</p>", row.revision),
                    ),
                ).response

            assertEquals(AssessmentPublicationState.RECONCILIATION_REQUIRED, result.state)
            assertEquals(8, result.points)
            assertEquals(0, recordAttempts, "recording is skipped once the claim is lost")
            assertEquals(1, reconciliationSignals)
            val current = requireNotNull(assessments.get(1, 100, 12))
            assertEquals(AssessmentStatus.READY, current.status)
            assertEquals("takeover-owner", current.claimOwner)
            submissionContent.close()
        }

    @Test
    fun `a lost heartbeat after the post starts surfaces reconciliation`() =
        runBlocking {
            val db = databaseWithCourse("publication-heartbeat-lost-${UUID.randomUUID()}")
            var clockMillis = 100L
            val assessments = AssessmentStore(db) { clockMillis }
            val initiallyClaimed = claimedAssessment(db, assessments)
            assertTrue(
                assessments.releaseSendClaim(
                    courseId = 1,
                    exerciseId = 100,
                    studentId = 12,
                    expectedRevision = initiallyClaimed.revision,
                    owner = "original-owner",
                ),
            )
            val row = requireNotNull(assessments.get(1, 100, 12))
            val source = readySubmissionSource()
            val publishStarted = CompletableDeferred<Unit>()
            val publisher =
                object : GradePublisher {
                    override suspend fun publish(
                        token: String,
                        grade: GradePublication,
                    ) {
                        publishStarted.complete(Unit)
                        awaitCancellation()
                    }

                    override suspend fun confirmation(
                        token: String,
                        grade: GradePublication,
                    ): GradeConfirmation = error("a lost claim is surfaced without probing")
                }
            val heartbeatWaiting = Channel<Unit>(Channel.UNLIMITED)
            val heartbeatTick = Channel<Unit>(Channel.UNLIMITED)
            var reconciliationSignals = 0
            val submissionContent = SubmissionContentService(source)
            val publication =
                testGradePublicationService(
                    publisher,
                    source,
                    assessments,
                    submissionContent,
                    null,
                    ExposedAssessmentPublicationRecorder(db, testDatabaseDispatcher(db)),
                    testDatabaseDispatcher(db),
                    awaitSendClaimHeartbeat = {
                        heartbeatWaiting.send(Unit)
                        heartbeatTick.receive()
                    },
                    onReconciliationRequired = { reconciliationSignals += 1 },
                )
            val pending =
                async {
                    publication.send(
                        request = teacherRequest(CourseEntry(testCourseConfiguration(), 1)),
                        exerciseId = 100,
                        row = row,
                        rubric = normalRubric(),
                        command = SendAssessmentCommand("<p>Feedback</p>", row.revision),
                    )
                }

            withTimeout(5_000) {
                publishStarted.await()
                heartbeatWaiting.receive()
            }
            clockMillis += SEND_CLAIM_LEASE_MILLIS + 1
            assertEquals(
                fi.aalto.cs.hanami.grading.AssessmentSendClaimOutcome.CLAIMED,
                assessments.claimForSend(
                    courseId = 1,
                    exerciseId = 100,
                    studentId = 12,
                    expectedRevision = row.revision,
                    owner = "takeover-owner",
                    allowExpiredTakeover = true,
                    manualSubmissionId = null,
                    expectedCourseRevision = 1,
                ),
            )
            heartbeatTick.send(Unit)
            val result =
                assertIs<AssessmentPublicationResult.Published>(
                    withTimeout(5_000) { pending.await() },
                ).response

            assertEquals(AssessmentPublicationState.RECONCILIATION_REQUIRED, result.state)
            assertEquals(8, result.points)
            assertEquals(1, reconciliationSignals)
            submissionContent.close()
        }

    @Test
    fun `publication refuses a nonpositive exercise maximum without sending`() =
        runBlocking {
            val db = databaseWithCourse("publication-zero-point-${UUID.randomUUID()}")
            val assessments = AssessmentStore(db)
            val rubric = normalRubric()
            val storedRubric = persistTestRubric(db, rubric)
            assessments.put(
                courseId = 1,
                exerciseId = 100,
                studentId = 12,
                assessment =
                    Assessment(
                        submissionId = 501,
                        memberIds = listOf(12),
                        feedbackLanguage = "en",
                        finalGrade = 8,
                    ).versionedWith(storedRubric),
                status = AssessmentStatus.READY,
                creatorUserId = 10,
                overwriteExisting = true,
                expectedRevision = null,
                expectedCourseRevision = 1,
            )
            val row = requireNotNull(assessments.get(1, 100, 12))
            val source = readySubmissionSource(exerciseMaxPoints = 0)
            val published = mutableListOf<GradePublication>()
            val publisher =
                object : GradePublisher {
                    override suspend fun publish(
                        token: String,
                        grade: GradePublication,
                    ) {
                        published += grade
                    }

                    override suspend fun confirmation(
                        token: String,
                        grade: GradePublication,
                    ) = error("confirmation is not needed after an accepted publication")
                }
            val submissionContent = SubmissionContentService(source)
            val result =
                testGradePublicationService(
                    publisher,
                    source,
                    assessments,
                    submissionContent,
                    null,
                    ExposedAssessmentPublicationRecorder(db, testDatabaseDispatcher(db)),
                    testDatabaseDispatcher(db),
                ).send(
                    request = teacherRequest(CourseEntry(testCourseConfiguration(), 1)),
                    exerciseId = 100,
                    row = row,
                    rubric = rubric,
                    command = SendAssessmentCommand("<p>Feedback</p>", row.revision),
                )

            assertEquals(AssessmentPublicationResult.ExerciseMaximumChanged, result)
            assertTrue(published.isEmpty())
            assertFalse(requireNotNull(assessments.get(1, 100, 12)).sending)
            assertEquals(AssessmentStatus.READY, requireNotNull(assessments.get(1, 100, 12)).status)
            submissionContent.close()
        }
}

private fun claimedAssessment(
    db: org.jetbrains.exposed.v1.jdbc.Database,
    assessments: AssessmentStore,
): AssessmentRow {
    val rubric = persistTestRubric(db, normalRubric())
    assessments
        .put(
            courseId = 1,
            exerciseId = 100,
            studentId = 12,
            assessment =
                Assessment(
                    submissionId = 501,
                    memberIds = listOf(12),
                    feedbackLanguage = "en",
                    finalGrade = 8,
                ).versionedWith(rubric),
            status = AssessmentStatus.READY,
            creatorUserId = 10,
            overwriteExisting = true,
            expectedRevision = null,
            expectedCourseRevision = 1,
        ).savedRevision()
    val stored = requireNotNull(assessments.get(1, 100, 12))
    assertEquals(
        fi.aalto.cs.hanami.grading.AssessmentSendClaimOutcome.CLAIMED,
        assessments.claimForSend(
            1,
            100,
            12,
            stored.revision,
            "original-owner",
            allowExpiredTakeover = false,
            manualSubmissionId = null,
            expectedCourseRevision = 1,
        ),
    )
    return requireNotNull(assessments.get(1, 100, 12))
}

/**
 * A landed publication can have an unreadable confirmation response.
 * Missing exercise maxima must leave the send claim retained.
 */
private fun confirmationMissingExerciseMaximum() =
    MockEngine { request ->
        val body =
            when (request.url.encodedPath) {
                "/api/v2/exercises/100/submissions/12" -> {
                    """{"count": 1, "next": null, "previous": null, "results": [{"id": 900, "grade": 8}]}"""
                }

                "/api/v2/submissions/900" -> {
                    """
                    {
                      "id": 900, "feedback": "", "html_url": "https://aplus.test/submissions/900",
                      "status": "ready", "grade": 8, "exercise": {"id": 100}, "files": [],
                      "submitters": [{"id": 12, "username": "u12", "is_external": false}], "grading_data": {}
                    }
                    """.trimIndent()
                }

                else -> {
                    error("Unexpected A+ request: ${request.url}")
                }
            }
        respond(
            content = body,
            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
        )
    }

private fun normalRubric() =
    Rubric(
        "Normal",
        Rubric.Type.POINTS,
        Rubric.Aggregation.SUM,
        listOf(Rubric.Category("Category0001", mapOf("en" to "Result"), 10)),
    )

private fun readySubmissionSource(exerciseMaxPoints: Int = 10): SubmissionSource =
    object : SubmissionSource {
        override suspend fun submission(
            submissionId: Long,
            token: String,
        ) = SubmissionRecord(
            id = submissionId,
            feedbackHtml = "",
            htmlUrl = "https://aplus.test/submissions/$submissionId",
            status = "ready",
            grade = 8,
            latePenaltyApplied = null,
            exerciseId = 100,
            maxPoints = 10,
            files = emptyList(),
            submitterIds = listOf(12),
            submittedAt = null,
            graderId = 10,
        )

        override suspend fun exercise(
            exerciseId: Long,
            token: String,
        ) = ExerciseRecord(exerciseId, "Exercise", exerciseMaxPoints)

        override suspend fun downloadFile(
            file: SubmissionFileReference,
            token: String,
            maxBytes: Int,
        ) = error("files are not loaded")

        override suspend fun gradingSubmissions(
            courseId: Long,
            exerciseId: Long,
            token: String,
        ) = error("grading submissions are not loaded")

        override suspend fun submissionTags(
            courseId: Long,
            exerciseId: Long,
            token: String,
        ) = error("submission tags are not loaded")
    }
