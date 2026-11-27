package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.aplus.AplusClient
import fi.aalto.cs.hanami.aplus.AplusGateway
import fi.aalto.cs.hanami.content.sanitizeFeedbackHtml
import fi.aalto.cs.hanami.courses.*
import fi.aalto.cs.hanami.grading.*
import fi.aalto.cs.hanami.manualgrading.*
import fi.aalto.cs.hanami.persistence.ExposedAssessmentPublicationRecorder
import fi.aalto.cs.hanami.submissions.SubmissionContentService
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ManualGradingAssessmentRecoveryTest : ManualGradingTestSupport() {
    @Test
    fun `expired outer claim is atomically taken over while manual capability is active`() =
        runBlocking {
            var nowMillis = 1_000L
            val db = databaseWithCourse("manual-active-takeover-${java.util.UUID.randomUUID()}")
            val capabilities =
                ManualGradingCapabilityStore(
                    db,
                    CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
                    nowMillis = { nowMillis },
                )
            capabilities.register(registration(expiresAtMillis = nowMillis + 60_000))
            val rubric = persistTestRubric(db)
            val assessments = AssessmentStore(db, nowMillis = { nowMillis })
            val revision =
                assessments
                    .put(
                        1,
                        100,
                        12,
                        Assessment(
                            submissionId = 501,
                            feedbackLanguage = "en",
                        ).versionedWith(rubric),
                        AssessmentStatus.READY,
                        10,
                        true,
                        null,
                        expectedCourseRevision = 1,
                    ).savedRevision()
            assertEquals(
                AssessmentSendClaimOutcome.CLAIMED,
                assessments.claimForSend(1, 100, 12, revision, "owner-a", false, 501, expectedCourseRevision = 1),
            )

            nowMillis += SEND_CLAIM_LEASE_MILLIS + 1
            assertEquals(
                AssessmentSendClaimOutcome.CLAIMED,
                assessments.claimForSend(1, 100, 12, revision, "owner-b", true, 501, expectedCourseRevision = 1),
            )
            assertFalse(assessments.renewSendClaim(1, 100, 12, revision, "owner-a"))
            assertTrue(assessments.renewSendClaim(1, 100, 12, revision, "owner-b"))
        }

    @Test
    fun `pending manual delivery prevents outer claim takeover`() =
        runBlocking {
            for (pendingState in listOf(ManualGradingState.SENDING, ManualGradingState.CONFIRMING)) {
                var nowMillis = 1_000L
                val db = databaseWithCourse("manual-pending-takeover-$pendingState-${java.util.UUID.randomUUID()}")
                val capabilities =
                    ManualGradingCapabilityStore(
                        db,
                        CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
                        nowMillis = { nowMillis },
                    )
                val registration = registration(expiresAtMillis = nowMillis + 60_000)
                capabilities.register(registration)
                val innerClaim =
                    requireNotNull(
                        capabilities.claimDelivery(
                            registration.registrationKey,
                            courseId = registration.courseId,
                            expectedCourseRevision = registration.courseRevision,
                            points = 5,
                            maxPoints = 10,
                            payloadDigest = "immutable-payload",
                            owner = "delivery-owner",
                            leaseMillis = SEND_CLAIM_LEASE_MILLIS * 2,
                        ),
                    )
                if (pendingState == ManualGradingState.CONFIRMING) {
                    assertTrue(capabilities.startConfirming(registration.registrationKey, innerClaim.owner))
                }
                val rubric = persistTestRubric(db)
                val assessments = AssessmentStore(db, nowMillis = { nowMillis })
                val revision =
                    assessments
                        .put(
                            1,
                            100,
                            12,
                            Assessment(
                                submissionId = 501,
                                feedbackLanguage = "en",
                            ).versionedWith(rubric),
                            AssessmentStatus.READY,
                            10,
                            true,
                            null,
                            expectedCourseRevision = 1,
                        ).savedRevision()
                assertEquals(
                    AssessmentSendClaimOutcome.CLAIMED,
                    assessments.claimForSend(1, 100, 12, revision, "owner-a", false, 501, expectedCourseRevision = 1),
                )

                nowMillis += SEND_CLAIM_LEASE_MILLIS + 1
                assertEquals(
                    AssessmentSendClaimOutcome.REJECTED,
                    assessments.claimForSend(1, 100, 12, revision, "owner-b", true, 501, expectedCourseRevision = 1),
                    "$pendingState must remain fenced by its durable manual-delivery state",
                )
            }
        }

    @Test
    fun `confirmed manual callback resumes an interrupted assessment transition`() =
        runBlocking {
            val db = databaseWithCourse("manual-${java.util.UUID.randomUUID()}")
            val store =
                ManualGradingCapabilityStore(
                    db,
                    CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
                )
            val service =
                testManualGradingService(
                    store,
                    STRONG_REGISTRATION_SECRET,
                    listOf("http://plus:8000"),
                    HttpClient(MockEngine { respond("ok", HttpStatusCode.OK) }),
                    archiveDownloader,
                    persistenceDispatcher = testDatabaseDispatcher(db),
                )
            service.register(STRONG_REGISTRATION_SECRET, registration())
            val rubric =
                Rubric(
                    title = "Manual rubric",
                    type = Rubric.Type.POINTS,
                    aggregation = Rubric.Aggregation.SUM,
                    categories = listOf(Rubric.Category("Category0001", mapOf("en" to "Result"), 200)),
                )
            val assessment =
                Assessment(
                    submissionId = 501,
                    memberIds = listOf(12),
                    feedbackLanguage = "en",
                    finalGrade = 77,
                ).versionedWith(persistTestRubric(db, rubric))
            val published =
                publishedAssessmentView(
                    AssessmentRow(
                        exerciseId = 100,
                        studentId = 12,
                        assessment = assessment,
                        status = AssessmentStatus.READY,
                        graderUserId = 10,
                        revision = "00000000-0000-0000-0000-000000000001",
                    ),
                )
            val gradingData =
                buildJsonObject {
                    put(
                        "hanami",
                        Json.encodeToJsonElement(PublishedAssessmentView.serializer(), published),
                    )
                    put("rubricTitle", rubric.title)
                }.toString()
            var initialSubmissionCalls = 0
            service.sendManualGrade(
                AplusClient(
                    "http://aplus.test/api/v2/",
                    MockEngine {
                        initialSubmissionCalls += 1
                        jsonResponse(
                            if (initialSubmissionCalls <= 1) {
                                submissionJson(status = "waiting", grade = 0)
                            } else {
                                submissionJson()
                            },
                        )
                    },
                ),
                payload =
                    testManualGradePayload().copy(
                        feedbackHtml = sanitizeFeedbackHtml("<p>Manual feedback</p>"),
                        gradingData = gradingData,
                    ),
            )
            assertEquals(
                ManualGradingState.CONFIRMING,
                store
                    .listPage(1, 100)
                    .items
                    .single()
                    .state,
            )

            val assessments = AssessmentStore(db)
            assessments.put(
                courseId = 1,
                exerciseId = 100,
                studentId = 12,
                assessment = assessment,
                status = AssessmentStatus.READY,
                creatorUserId = 10,
                overwriteExisting = true,
                expectedRevision = null,
                expectedCourseRevision = 1,
            )
            val beforeCrash = assessments.get(1, 100, 12)!!
            assertEquals(
                AssessmentSendClaimOutcome.CLAIMED,
                assessments.claimForSend(
                    1,
                    100,
                    12,
                    beforeCrash.revision,
                    "interrupted-owner",
                    allowExpiredTakeover = false,
                    manualSubmissionId = 501,
                    expectedCourseRevision = 1,
                ),
            )
            val interrupted = assessments.get(1, 100, 12)!!
            assertTrue(interrupted.sending)
            val aplus =
                AplusClient(
                    "http://aplus.test/api/v2/",
                    MockEngine { request ->
                        if (request.url.encodedPath.endsWith("/exercises/100")) {
                            jsonResponse("""{"id":100,"display_name":"Manual","max_points":200,"exercise_info":null}""")
                        } else {
                            jsonResponse(submissionJson())
                        }
                    },
                )
            val gateway = AplusGateway(aplus)
            val entry =
                CourseEntry(
                    testCourseConfiguration().copy(manualGradingExercises = listOf(100)),
                    revision = 1,
                )
            val publication =
                testGradePublicationService(
                    gateway,
                    gateway,
                    assessments,
                    SubmissionContentService(gateway),
                    service,
                    ExposedAssessmentPublicationRecorder(db, testDatabaseDispatcher(db)),
                    testDatabaseDispatcher(db),
                )

            val result =
                assertIs<AssessmentPublicationResult.Published>(
                    publication.send(
                        request = teacherRequest(entry, "teacher-token"),
                        exerciseId = 100,
                        row = interrupted,
                        rubric = rubric,
                        command =
                            SendAssessmentCommand(
                                "<p>Manual feedback</p>",
                                interrupted.revision,
                            ),
                    ),
                ).response

            assertEquals(AssessmentPublicationState.RECORDED, result.state)
            assertEquals(AssessmentStatus.SENT, assessments.get(1, 100, 12)!!.status)
            assertEquals(
                ManualGradingState.COMPLETED,
                store
                    .listPage(1, 100)
                    .items
                    .single()
                    .state,
            )
        }

    @Test
    fun `manual send without a configured service fails loudly`() =
        runBlocking {
            val db = databaseWithCourse("manual-${java.util.UUID.randomUUID()}")
            val aplus = fakeAplus(exercise100MaxPoints = { 6 })
            val assessments = AssessmentStore(db)
            val rubric =
                Rubric(
                    title = "Manual rubric",
                    type = Rubric.Type.POINTS,
                    aggregation = Rubric.Aggregation.SUM,
                    categories = listOf(Rubric.Category("Category0001", mapOf("en" to "C"), 6)),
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
                        selections = mapOf("Category0001" to Assessment.CategorySelection(reviewed = true)),
                    ).versionedWith(storedRubric),
                status = AssessmentStatus.READY,
                creatorUserId = 10,
                overwriteExisting = true,
                expectedRevision = null,
                expectedCourseRevision = 1,
            )
            val row = assessments.get(1, 100, 12)!!
            val entry =
                CourseEntry(
                    testCourseConfiguration().copy(manualGradingExercises = listOf(100)),
                    revision = 1,
                )
            val gateway = AplusGateway(aplus)
            val publication =
                testGradePublicationService(
                    gateway,
                    gateway,
                    assessments,
                    SubmissionContentService(gateway),
                    null,
                    ExposedAssessmentPublicationRecorder(db, testDatabaseDispatcher(db)),
                    testDatabaseDispatcher(db),
                )

            assertFailsWith<ManualGradingDisabledException> {
                publication.send(
                    request = teacherRequest(entry),
                    exerciseId = 100,
                    row = row,
                    rubric = rubric,
                    command = SendAssessmentCommand("<p>Manual feedback</p>", row.revision),
                )
            }
            assertEquals(false, assessments.get(1, 100, 12)!!.sending, "the send claim is released")
        }
}
