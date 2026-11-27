package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.aplus.AplusClient
import fi.aalto.cs.hanami.aplus.AplusException
import fi.aalto.cs.hanami.aplus.AplusGateway
import fi.aalto.cs.hanami.courses.*
import fi.aalto.cs.hanami.grading.*
import fi.aalto.cs.hanami.manualgrading.*
import fi.aalto.cs.hanami.persistence.ExposedAssessmentPublicationRecorder
import fi.aalto.cs.hanami.submissions.SubmissionContentService
import fi.aalto.cs.hanami.validation.InputValidationException
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.forms.FormDataContent
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ManualGradingDeliveryTest : ManualGradingTestSupport() {
    @Test
    fun `lost assessment ownership fences the manual callback and releases its delivery claim`() =
        runBlocking {
            val db = databaseWithCourse("manual-outer-fence-${java.util.UUID.randomUUID()}")
            val store =
                ManualGradingCapabilityStore(
                    db,
                    CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
                )
            var callbackPosts = 0
            val service =
                testManualGradingService(
                    store,
                    STRONG_REGISTRATION_SECRET,
                    listOf("http://plus:8000"),
                    HttpClient(
                        MockEngine {
                            callbackPosts += 1
                            respond("ok", HttpStatusCode.OK)
                        },
                    ),
                    archiveDownloader,
                    persistenceDispatcher = testDatabaseDispatcher(db),
                )
            service.register(STRONG_REGISTRATION_SECRET, registration())
            val aplus =
                AplusClient(
                    "http://aplus.test/api/v2/",
                    MockEngine { jsonResponse(submissionJson(status = "waiting", grade = 0)) },
                )

            assertFailsWith<ManualGradingCapabilityConflictException> {
                service.send(
                    ManualGradeDeliveryCommand(
                        submissions = AplusGateway(aplus),
                        token = "teacher-token",
                        courseRevision = 1,
                        target = testManualGradeTarget(),
                        payload = testManualGradePayload(),
                    ),
                ) {
                    false
                }
            }

            assertEquals(0, callbackPosts)
            assertEquals(
                ManualGradingState.ACTIVE,
                store
                    .listPage(1, 100)
                    .items
                    .single()
                    .state,
            )
            service.close()
            aplus.close()
        }

    @Test
    fun `expired capability fails without contacting A plus or the callback`() =
        runBlocking {
            val db = databaseWithCourse("manual-${java.util.UUID.randomUUID()}")
            var nowMillis = 1_000L
            val persistenceThreads = mutableListOf<String>()
            val persistenceDispatcher =
                Executors
                    .newSingleThreadExecutor { task ->
                        Thread(task, "manual-grading-persistence").apply { isDaemon = true }
                    }.asCoroutineDispatcher()
            val store =
                ManualGradingCapabilityStore(
                    db,
                    CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
                    nowMillis = {
                        persistenceThreads += Thread.currentThread().name
                        nowMillis
                    },
                )
            val service =
                testManualGradingService(
                    store = store,
                    registrationSecret = STRONG_REGISTRATION_SECRET,
                    allowedCallbackOrigins = listOf("http://plus:8000"),
                    callbackClient = HttpClient(MockEngine { error("callback must not be posted") }),
                    archiveDownloader = archiveDownloader,
                    persistenceDispatcher = persistenceDispatcher,
                )
            service.register(
                STRONG_REGISTRATION_SECRET,
                registration().copy(expiresAtMillis = nowMillis + 1),
            )
            nowMillis += 1

            assertFailsWith<ManualGradingCapabilityExpiredException> {
                service.sendManualGrade(
                    AplusClient("http://aplus.test/api/v2/", MockEngine { error("A+ must not be contacted") }),
                )
            }
            assertTrue(persistenceThreads.isNotEmpty())
            assertTrue(persistenceThreads.all { it.startsWith("manual-grading-persistence") })
            persistenceDispatcher.close()
        }

    @Test
    fun `registration rejects a capability beyond the configured lifetime`() =
        runBlocking {
            val db = databaseWithCourse("manual-lifetime-${java.util.UUID.randomUUID()}")
            val nowMillis = 1_000L
            val store =
                ManualGradingCapabilityStore(
                    db,
                    CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
                    nowMillis = { nowMillis },
                    capabilityLifetimeMillis = 10,
                )
            val service =
                testManualGradingService(
                    store = store,
                    registrationSecret = STRONG_REGISTRATION_SECRET,
                    allowedCallbackOrigins = listOf("http://plus:8000"),
                    callbackClient = HttpClient(MockEngine { error("callback must not be posted") }),
                    archiveDownloader = archiveDownloader,
                    persistenceDispatcher = testDatabaseDispatcher(db),
                )
            assertFailsWith<InputValidationException> {
                service.register(
                    STRONG_REGISTRATION_SECRET,
                    registration().copy(expiresAtMillis = nowMillis + 11),
                )
            }
            assertTrue(store.listPage(1, 100).items.isEmpty())
        }

    @Test
    fun `unchanged sending attempt resumes after capability and delivery lease expire`() =
        runBlocking {
            var nowMillis = 1_000L
            val db = databaseWithCourse("manual-resume-${java.util.UUID.randomUUID()}")
            val store =
                ManualGradingCapabilityStore(
                    db,
                    CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
                    nowMillis = { nowMillis },
                )
            val payload = ManualGradePayload(77, 200, "<p>Manual feedback</p>", "{}")
            val payloadDigest = manualGradePayloadDigest(payload)
            val registration = registration().copy(expiresAtMillis = nowMillis + 10)
            store.register(registration)
            assertNotNull(
                store.claimDelivery(
                    registration.registrationKey,
                    1,
                    1,
                    payload.points,
                    payload.maxPoints,
                    payloadDigest,
                    "abandoned-owner",
                    leaseMillis = 5,
                ),
            )
            nowMillis += 10

            var callbackPosts = 0
            val service =
                testManualGradingService(
                    store,
                    STRONG_REGISTRATION_SECRET,
                    listOf("http://plus:8000"),
                    HttpClient(
                        MockEngine {
                            callbackPosts += 1
                            respond("ok", HttpStatusCode.OK)
                        },
                    ),
                    archiveDownloader,
                    pollingPolicy = ManualGradePollingPolicy(confirmationAttempts = 1, intervalMillis = 0),
                    persistenceDispatcher = testDatabaseDispatcher(db),
                )
            var submissionCalls = 0
            val aplus =
                AplusClient(
                    "http://aplus.test/api/v2/",
                    MockEngine {
                        submissionCalls += 1
                        jsonResponse(
                            if (submissionCalls == 1) {
                                submissionJson(status = "waiting", grade = 0)
                            } else {
                                submissionJson()
                            },
                        )
                    },
                )

            service.sendManualGrade(
                aplus,
                payload = payload,
            )

            assertEquals(1, callbackPosts)
            assertEquals(
                ManualGradingState.CONFIRMING,
                store
                    .listPage(1, 100)
                    .items
                    .single()
                    .state,
            )
            service.close()
            aplus.close()
        }

    @Test
    fun `successful exact-submission callback is completed and cannot be replayed`(): Unit =
        runBlocking {
            val db = databaseWithCourse("manual-${java.util.UUID.randomUUID()}")
            val store =
                ManualGradingCapabilityStore(
                    db,
                    CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
                )
            val persistenceDispatcher =
                Executors
                    .newSingleThreadExecutor { task ->
                        Thread(task, "manual-grading-persistence").apply { isDaemon = true }
                    }.asCoroutineDispatcher()
            var archiveThread: String? = null
            val service =
                testManualGradingService(
                    store,
                    STRONG_REGISTRATION_SECRET,
                    listOf("http://plus:8000"),
                    HttpClient(
                        MockEngine { request ->
                            assertEquals("s501.x.secret-callback-hash", request.url.parameters["token"])
                            assertFalse("sid" in (request.body as FormDataContent).formData)
                            respond("ok", HttpStatusCode.OK)
                        },
                    ),
                    archiveDownloader = { submissions, token, file ->
                        archiveThread = Thread.currentThread().name
                        archiveDownloader(submissions, token, file)
                    },
                    persistenceDispatcher = persistenceDispatcher,
                )
            service.register(STRONG_REGISTRATION_SECRET, registration())
            var submissionCalls = 0
            val aplus =
                AplusClient(
                    "http://aplus.test/api/v2/",
                    MockEngine { request ->
                        if (request.url.encodedPath.endsWith("/exercises/100")) {
                            return@MockEngine jsonResponse(
                                """{"id":100,"display_name":"Manual","max_points":200,"exercise_info":null}""",
                            )
                        }
                        submissionCalls += 1
                        jsonResponse(
                            if (submissionCalls <= 2) {
                                submissionJson(status = "waiting", grade = 0)
                            } else {
                                submissionJson()
                            },
                        )
                    },
                )

            service.sendManualGrade(
                aplus = aplus,
            )
            assertFalse(requireNotNull(archiveThread).startsWith("manual-grading-persistence"))
            assertEquals(
                ManualGradingState.CONFIRMING,
                store
                    .listPage(1, 100)
                    .items
                    .single()
                    .state,
            )
            assertFailsWith<ManualGradingCapabilityConflictException> {
                service.sendManualGrade(
                    aplus,
                    payload = testManualGradePayload().copy(feedbackHtml = "<p>Replay</p>"),
                )
            }
            service.close()
            aplus.close()
            persistenceDispatcher.close()
        }

    @Test
    fun `mismatched A+ submitters fail the send before any callback is posted`() =
        runBlocking {
            val db = databaseWithCourse("manual-${java.util.UUID.randomUUID()}")
            val store =
                ManualGradingCapabilityStore(
                    db,
                    CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
                )
            var callbackPosts = 0
            val service =
                testManualGradingService(
                    store,
                    STRONG_REGISTRATION_SECRET,
                    listOf("http://plus:8000"),
                    HttpClient(
                        MockEngine {
                            callbackPosts += 1
                            respond("ok", HttpStatusCode.OK)
                        },
                    ),
                    archiveDownloader,
                    persistenceDispatcher = testDatabaseDispatcher(db),
                )
            service.register(STRONG_REGISTRATION_SECRET, registration())
            val aplus =
                AplusClient(
                    "http://aplus.test/api/v2/",
                    MockEngine { jsonResponse(submissionJson(submitters = listOf(13))) },
                )

            assertFailsWith<ManualGradingCapabilityConflictException> {
                service.sendManualGrade(
                    submissions = AplusGateway(aplus),
                )
            }
            assertEquals(0, callbackPosts, "a mismatched submission must never receive the callback")
            assertEquals(
                ManualGradingState.ACTIVE,
                store
                    .listPage(1, 100)
                    .items
                    .single()
                    .state,
            )
        }

    @Test
    fun `confirmation failure never replays a delivered callback`() =
        runBlocking {
            val db = databaseWithCourse("manual-${java.util.UUID.randomUUID()}")
            val store =
                ManualGradingCapabilityStore(
                    db,
                    CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
                )
            var callbackPosts = 0
            val service =
                testManualGradingService(
                    store,
                    STRONG_REGISTRATION_SECRET,
                    listOf("http://plus:8000"),
                    HttpClient(
                        MockEngine {
                            callbackPosts += 1
                            respond("ok", HttpStatusCode.OK)
                        },
                    ),
                    archiveDownloader,
                    persistenceDispatcher = testDatabaseDispatcher(db),
                )
            service.register(STRONG_REGISTRATION_SECRET, registration())
            var aplusCalls = 0
            val aplus =
                AplusClient(
                    "http://aplus.test/api/v2/",
                    MockEngine {
                        aplusCalls += 1
                        when (aplusCalls) {
                            1 -> jsonResponse(submissionJson(status = "waiting", grade = 0))
                            2 -> jsonResponse("""{"detail":"read failed"}""", HttpStatusCode.InternalServerError)
                            else -> jsonResponse(submissionJson())
                        }
                    },
                )

            suspend fun send() =
                service.sendManualGrade(
                    submissions = AplusGateway(aplus),
                )

            assertFailsWith<AplusException> { send() }
            assertEquals(1, callbackPosts)
            assertEquals(
                ManualGradingState.CONFIRMING,
                store
                    .listPage(1, 100)
                    .items
                    .single()
                    .state,
                "a delivered callback stays claimed while A+ confirmation is pending",
            )

            assertFailsWith<ManualGradingCapabilityConflictException> {
                service.sendManualGrade(
                    aplus,
                    payload = testManualGradePayload().copy(feedbackHtml = "<p>Changed feedback</p>"),
                )
            }
            assertEquals(1, callbackPosts, "a changed retry must not post another callback")

            send()
            assertEquals(1, callbackPosts, "a retry after a delivered callback must not post again")
            assertEquals(
                ManualGradingState.CONFIRMING,
                store
                    .listPage(1, 100)
                    .items
                    .single()
                    .state,
            )
        }

    @Test
    fun `manual send keeps assistant feedback out of student grading data`() =
        runBlocking {
            val db = databaseWithCourse("manual-${java.util.UUID.randomUUID()}")
            val store =
                ManualGradingCapabilityStore(
                    db,
                    CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
                )
            val callbackForms = mutableListOf<Parameters>()
            val service =
                testManualGradingService(
                    store,
                    STRONG_REGISTRATION_SECRET,
                    listOf("http://plus:8000"),
                    HttpClient(
                        MockEngine { request ->
                            callbackForms.add((request.body as FormDataContent).formData)
                            respond("ok", HttpStatusCode.OK)
                        },
                    ),
                    archiveDownloader,
                    persistenceDispatcher = testDatabaseDispatcher(db),
                )
            service.register(STRONG_REGISTRATION_SECRET, registration())
            var submissionCalls = 0
            val aplus =
                AplusClient(
                    "http://aplus.test/api/v2/",
                    MockEngine { request ->
                        if (request.url.encodedPath.endsWith("/exercises/100")) {
                            return@MockEngine jsonResponse(
                                """{"id":100,"display_name":"Manual","max_points":6,"exercise_info":null}""",
                            )
                        }
                        submissionCalls += 1
                        jsonResponse(
                            if (submissionCalls <= 2) {
                                submissionJson(status = "waiting", grade = 0)
                            } else {
                                submissionJson(grade = 6)
                            },
                        )
                    },
                )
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
                        staffNotes = "Staff only note",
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
                    service,
                    ExposedAssessmentPublicationRecorder(db, testDatabaseDispatcher(db)),
                    testDatabaseDispatcher(db),
                )

            val result =
                assertIs<AssessmentPublicationResult.Published>(
                    publication.send(
                        request = teacherRequest(entry),
                        exerciseId = 100,
                        row = row,
                        rubric = rubric,
                        command =
                            SendAssessmentCommand(
                                "<p>Manual feedback</p>",
                                row.revision,
                            ),
                    ),
                ).response

            assertEquals(AssessmentPublicationState.RECORDED, result.state)
            val gradingData = callbackForms.single()["grading_data"]!!
            assertFalse("assistantFeedback" in gradingData, gradingData)
            assertFalse("Staff only note" in gradingData, gradingData)
            assertTrue(""""rubricTitle":"Manual rubric"""" in gradingData, gradingData)
        }
}
