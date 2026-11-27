package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.aplus.AplusClient
import fi.aalto.cs.hanami.aplus.AplusGateway
import fi.aalto.cs.hanami.courses.CourseEntry
import fi.aalto.cs.hanami.grading.Assessment
import fi.aalto.cs.hanami.grading.AssessmentPublicationResult
import fi.aalto.cs.hanami.grading.AssessmentPublicationState
import fi.aalto.cs.hanami.grading.AssessmentStatus
import fi.aalto.cs.hanami.grading.AssessmentStore
import fi.aalto.cs.hanami.grading.GradePublicationService
import fi.aalto.cs.hanami.grading.Rubric
import fi.aalto.cs.hanami.grading.RubricStore
import fi.aalto.cs.hanami.grading.RubricWriteOutcome
import fi.aalto.cs.hanami.grading.SendAssessmentCommand
import fi.aalto.cs.hanami.grading.VersionedRubric
import fi.aalto.cs.hanami.manualgrading.CapabilityCipher
import fi.aalto.cs.hanami.manualgrading.ManualGradePollingPolicy
import fi.aalto.cs.hanami.manualgrading.ManualGradingCapabilityConflictException
import fi.aalto.cs.hanami.manualgrading.ManualGradingCapabilityRegistration
import fi.aalto.cs.hanami.manualgrading.ManualGradingCapabilityStore
import fi.aalto.cs.hanami.manualgrading.ManualGradingException
import fi.aalto.cs.hanami.manualgrading.ManualGradingOrigin
import fi.aalto.cs.hanami.manualgrading.ManualGradingService
import fi.aalto.cs.hanami.manualgrading.ManualGradingState
import fi.aalto.cs.hanami.persistence.ExposedAssessmentPublicationRecorder
import fi.aalto.cs.hanami.submissions.SubmissionContentService
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.runBlocking
import org.jetbrains.exposed.v1.jdbc.Database
import java.security.MessageDigest
import java.util.HexFormat
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ManualGradePublicationRecoveryTest : DatabaseTestSupport() {
    override fun databaseCourseConfiguration() = testCourseConfiguration().copy(manualGradingExercises = listOf(100))

    @Test
    fun `ambiguous manual delivery keeps the assessment send claim`() =
        runBlocking {
            val archive = "manual archive".toByteArray()
            val archiveSha256 =
                MessageDigest
                    .getInstance("SHA-256")
                    .digest(archive)
                    .let(HexFormat.of()::formatHex)
            val db = databaseWithCourse("grade-publication-${UUID.randomUUID()}")
            val capabilities =
                ManualGradingCapabilityStore(
                    db,
                    CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
                )
            val manualGrading =
                testManualGradingService(
                    capabilities,
                    "manual-grading-registration-secret-for-tests",
                    listOf("http://plus:8000"),
                    HttpClient(MockEngine { respond("callback failed", HttpStatusCode.BadGateway) }),
                    archiveDownloader = { _, _, _ -> archive },
                    persistenceDispatcher = testDatabaseDispatcher(db),
                )
            manualGrading.register(
                "manual-grading-registration-secret-for-tests",
                ManualGradingCapabilityRegistration(
                    registrationKey = "seeded-submission-501",
                    courseId = 1,
                    courseRevision = 1,
                    exerciseId = 100,
                    submissionId = 501,
                    callbackUrl = "http://plus:8000/api/v2/submissions/501/grader/",
                    capability = "s501.x.secret-callback-hash",
                    archiveSha256 = archiveSha256,
                    filename = "submission.zip",
                    submitterIds = listOf(12),
                    origin = ManualGradingOrigin.SEEDED,
                    expiresAtMillis = System.currentTimeMillis() + 60_000,
                ),
            )
            val aplus =
                AplusClient(
                    "http://aplus.test/api/v2/",
                    MockEngine { request ->
                        when {
                            request.url.encodedPath.endsWith("/exercises/100") -> {
                                jsonResponse("""{"id":100,"display_name":"Manual","max_points":200,"exercise_info":null}""")
                            }

                            request.url.encodedPath.endsWith("/submissions/501") -> {
                                jsonResponse(
                                    """
                                    {
                                      "id":501,"feedback":"","html_url":"http://aplus.test/submissions/501",
                                      "status":"waiting","grade":0,"late_penalty_applied":null,
                                      "exercise":{"id":100,"max_points":200},
                                      "files":[{"id":9,"url":"http://aplus.test/files/submission.zip","filename":"submission.zip","param_name":"archive"}],
                                      "submitters":[{"id":12,"username":"u12","is_external":false}]
                                    }
                                    """.trimIndent(),
                                )
                            }

                            else -> {
                                error("Unexpected A+ request ${request.url}")
                            }
                        }
                    },
                )
            val gateway = AplusGateway(aplus)
            val assessments = AssessmentStore(db)
            val rubric =
                Rubric(
                    "Manual",
                    Rubric.Type.POINTS,
                    Rubric.Aggregation.SUM,
                    listOf(Rubric.Category("Category0001", mapOf("en" to "Result"), 200)),
                )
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
                        finalGrade = 77,
                    ).versionedWith(storedRubric),
                status = AssessmentStatus.READY,
                creatorUserId = 10,
                overwriteExisting = true,
                expectedRevision = null,
                expectedCourseRevision = 1,
            )
            val row = requireNotNull(assessments.get(1, 100, 12))
            val entry = CourseEntry(testCourseConfiguration().copy(manualGradingExercises = listOf(100)), 1)
            val publication =
                testGradePublicationService(
                    gateway,
                    gateway,
                    assessments,
                    SubmissionContentService(gateway),
                    manualGrading,
                    ExposedAssessmentPublicationRecorder(db, testDatabaseDispatcher(db)),
                    testDatabaseDispatcher(db),
                )

            assertFailsWith<ManualGradingException> {
                publication.send(
                    request = teacherRequest(entry),
                    exerciseId = 100,
                    row = row,
                    rubric = rubric,
                    command = SendAssessmentCommand("<p>Feedback</p>", row.revision),
                )
            }

            assertTrue(requireNotNull(assessments.get(1, 100, 12)).sending)
            assertEquals(
                ManualGradingState.SENDING,
                capabilities
                    .listPage(1, 100)
                    .items
                    .single()
                    .state,
            )
            manualGrading.close()
        }

    @Test
    fun `confirmation exhaustion releases the send claim and an unchanged retry reconciles`() =
        runBlocking {
            val scenario = confirmingScenario("confirm-exhaustion")
            val row = scenario.row()

            val first =
                assertIs<AssessmentPublicationResult.Published>(
                    scenario.publication.send(
                        request = teacherRequest(scenario.entry),
                        exerciseId = 100,
                        row = row,
                        rubric = scenario.rubric,
                        command = SendAssessmentCommand("<p>Feedback</p>", row.revision),
                    ),
                ).response

            assertEquals(AssessmentPublicationState.RECONCILIATION_REQUIRED, first.state)
            assertEquals(77, first.points)
            assertEquals(1, scenario.callbackPosts.get())
            assertEquals(1, scenario.reconciliationSignals.get())
            val afterExhaustion = scenario.row()
            assertFalse(afterExhaustion.sending, "the send claim is released once the callback is durably accepted")
            assertEquals(AssessmentStatus.READY, afterExhaustion.status)
            assertEquals(ManualGradingState.CONFIRMING, scenario.capabilityState())

            assertIs<RubricWriteOutcome.Saved>(
                RubricStore(scenario.db).put(
                    courseId = 1,
                    exerciseId = 100,
                    rubric = scenario.rubric,
                    updatedByUserId = 10,
                    expectedRevision = scenario.storedRubric.revision,
                    expectedCourseRevision = 1,
                ),
                "rubric writes are unblocked after the failed confirmation round",
            )

            scenario.aplusGrade.set(77)
            val retryRow = scenario.row()
            val second =
                assertIs<AssessmentPublicationResult.Published>(
                    scenario.publication.send(
                        request = teacherRequest(scenario.entry),
                        exerciseId = 100,
                        row = retryRow,
                        rubric = scenario.rubric,
                        command = SendAssessmentCommand("<p>Feedback</p>", retryRow.revision),
                    ),
                ).response

            assertEquals(AssessmentPublicationState.RECORDED, second.state)
            assertEquals(1, scenario.callbackPosts.get(), "the retry confirms without a second callback delivery")
            assertEquals(AssessmentStatus.SENT, scenario.row().status)
            assertEquals(ManualGradingState.COMPLETED, scenario.capabilityState())
            scenario.close()
        }

    @Test
    fun `changed retry against a confirming capability conflicts and releases the send claim`() =
        runBlocking {
            val scenario = confirmingScenario("confirm-conflict")
            val row = scenario.row()

            val first =
                assertIs<AssessmentPublicationResult.Published>(
                    scenario.publication.send(
                        request = teacherRequest(scenario.entry),
                        exerciseId = 100,
                        row = row,
                        rubric = scenario.rubric,
                        command = SendAssessmentCommand("<p>Feedback</p>", row.revision),
                    ),
                ).response
            assertEquals(AssessmentPublicationState.RECONCILIATION_REQUIRED, first.state)

            val changedRow = scenario.row()
            assertFailsWith<ManualGradingCapabilityConflictException> {
                scenario.publication.send(
                    request = teacherRequest(scenario.entry),
                    exerciseId = 100,
                    row = changedRow,
                    rubric = scenario.rubric,
                    command = SendAssessmentCommand("<p>Changed feedback</p>", changedRow.revision),
                )
            }

            assertEquals(1, scenario.callbackPosts.get(), "a changed retry must not post another callback")
            val afterConflict = scenario.row()
            assertFalse(afterConflict.sending, "the attempt-mismatch conflict releases the send claim")
            assertEquals(ManualGradingState.CONFIRMING, scenario.capabilityState())

            scenario.aplusGrade.set(77)
            val retryRow = scenario.row()
            val second =
                assertIs<AssessmentPublicationResult.Published>(
                    scenario.publication.send(
                        request = teacherRequest(scenario.entry),
                        exerciseId = 100,
                        row = retryRow,
                        rubric = scenario.rubric,
                        command = SendAssessmentCommand("<p>Feedback</p>", retryRow.revision),
                    ),
                ).response
            assertEquals(AssessmentPublicationState.RECORDED, second.state)
            assertEquals(1, scenario.callbackPosts.get())
            scenario.close()
        }

    private suspend fun confirmingScenario(name: String): ConfirmingCapabilityScenario {
        val archive = "manual archive".toByteArray()
        val archiveSha256 =
            MessageDigest
                .getInstance("SHA-256")
                .digest(archive)
                .let(HexFormat.of()::formatHex)
        val db = databaseWithCourse("grade-publication-$name-${UUID.randomUUID()}")
        val capabilities =
            ManualGradingCapabilityStore(
                db,
                CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
            )
        val callbackPosts = AtomicInteger()
        val manualGrading =
            testManualGradingService(
                capabilities,
                "manual-grading-registration-secret-for-tests",
                listOf("http://plus:8000"),
                HttpClient(
                    MockEngine {
                        callbackPosts.incrementAndGet()
                        respond("ok", HttpStatusCode.OK)
                    },
                ),
                archiveDownloader = { _, _, _ -> archive },
                pollingPolicy = ManualGradePollingPolicy(recoveryAttempts = 1, confirmationAttempts = 1, intervalMillis = 0),
                pause = { },
                persistenceDispatcher = testDatabaseDispatcher(db),
            )
        manualGrading.register(
            "manual-grading-registration-secret-for-tests",
            ManualGradingCapabilityRegistration(
                registrationKey = "seeded-submission-501",
                courseId = 1,
                courseRevision = 1,
                exerciseId = 100,
                submissionId = 501,
                callbackUrl = "http://plus:8000/api/v2/submissions/501/grader/",
                capability = "s501.x.secret-callback-hash",
                archiveSha256 = archiveSha256,
                filename = "submission.zip",
                submitterIds = listOf(12),
                origin = ManualGradingOrigin.SEEDED,
                expiresAtMillis = System.currentTimeMillis() + 60_000,
            ),
        )
        val aplusGrade = AtomicReference<Int?>(null)
        val aplus =
            AplusClient(
                "http://aplus.test/api/v2/",
                MockEngine { request ->
                    when {
                        request.url.encodedPath.endsWith("/exercises/100") -> {
                            jsonResponse("""{"id":100,"display_name":"Manual","max_points":200,"exercise_info":null}""")
                        }

                        request.url.encodedPath.endsWith("/submissions/501") -> {
                            val grade = aplusGrade.get()
                            jsonResponse(
                                """
                                {
                                  "id":501,"feedback":"","html_url":"http://aplus.test/submissions/501",
                                  "status":"${if (grade == null) "waiting" else "ready"}","grade":${grade ?: 0},"late_penalty_applied":null,
                                  "exercise":{"id":100,"max_points":200},
                                  "files":[{"id":9,"url":"http://aplus.test/files/submission.zip","filename":"submission.zip","param_name":"archive"}],
                                  "submitters":[{"id":12,"username":"u12","is_external":false}]
                                }
                                """.trimIndent(),
                            )
                        }

                        else -> {
                            error("Unexpected A+ request ${request.url}")
                        }
                    }
                },
            )
        val gateway = AplusGateway(aplus)
        val assessments = AssessmentStore(db)
        val rubric =
            Rubric(
                "Manual",
                Rubric.Type.POINTS,
                Rubric.Aggregation.SUM,
                listOf(Rubric.Category("Category0001", mapOf("en" to "Result"), 200)),
            )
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
                    finalGrade = 77,
                ).versionedWith(storedRubric),
            status = AssessmentStatus.READY,
            creatorUserId = 10,
            overwriteExisting = true,
            expectedRevision = null,
            expectedCourseRevision = 1,
        )
        val reconciliationSignals = AtomicInteger()
        val submissionContent = SubmissionContentService(gateway)
        val publication =
            testGradePublicationService(
                gateway,
                gateway,
                assessments,
                submissionContent,
                manualGrading,
                ExposedAssessmentPublicationRecorder(db, testDatabaseDispatcher(db)),
                testDatabaseDispatcher(db),
                onReconciliationRequired = { reconciliationSignals.incrementAndGet() },
            )
        return ConfirmingCapabilityScenario(
            db = db,
            capabilities = capabilities,
            manualGrading = manualGrading,
            assessments = assessments,
            publication = publication,
            rubric = rubric,
            storedRubric = storedRubric,
            entry = CourseEntry(testCourseConfiguration().copy(manualGradingExercises = listOf(100)), 1),
            aplus = aplus,
            submissionContent = submissionContent,
            aplusGrade = aplusGrade,
            callbackPosts = callbackPosts,
            reconciliationSignals = reconciliationSignals,
        )
    }
}

private class ConfirmingCapabilityScenario(
    val db: Database,
    val capabilities: ManualGradingCapabilityStore,
    val manualGrading: ManualGradingService,
    val assessments: AssessmentStore,
    val publication: GradePublicationService,
    val rubric: Rubric,
    val storedRubric: VersionedRubric,
    val entry: CourseEntry,
    val aplus: AplusClient,
    val submissionContent: SubmissionContentService,
    val aplusGrade: AtomicReference<Int?>,
    val callbackPosts: AtomicInteger,
    val reconciliationSignals: AtomicInteger,
) : AutoCloseable {
    fun row() = requireNotNull(assessments.get(1, 100, 12))

    fun capabilityState() =
        capabilities
            .listPage(1, 100)
            .items
            .single()
            .state

    override fun close() {
        submissionContent.close()
        manualGrading.close()
        aplus.close()
    }
}
