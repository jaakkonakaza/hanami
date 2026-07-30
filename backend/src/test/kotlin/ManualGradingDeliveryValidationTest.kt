package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.aplus.AplusClient
import fi.aalto.cs.hanami.aplus.AplusException
import fi.aalto.cs.hanami.aplus.AplusGateway
import fi.aalto.cs.hanami.manualgrading.*
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.runBlocking
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

class ManualGradingDeliveryValidationTest : ManualGradingTestSupport() {
    @Test
    fun `payload digest distinguishes delimiters inside feedback and grading data`() {
        val first =
            ManualGradePayload(
                points = 1,
                maxPoints = 2,
                feedbackHtml = "a",
                gradingData = "b\u0000c",
            )
        val second =
            ManualGradePayload(
                points = 1,
                maxPoints = 2,
                feedbackHtml = "a\u0000b",
                gradingData = "c",
            )

        assertNotEquals(manualGradePayloadDigest(first), manualGradePayloadDigest(second))
    }

    @Test
    fun `fresh delivery rejects an already graded submission without posting the callback`() =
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
                    MockEngine { jsonResponse(submissionJson()) },
                )

            assertFailsWith<ManualGradingCapabilityConflictException> {
                service.sendManualGrade(aplus)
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
        }

    @Test
    fun `expired capability still reconciles a callback already being confirmed`() =
        runBlocking {
            val db = databaseWithCourse("manual-${java.util.UUID.randomUUID()}")
            var nowMillis = 1_000L
            val store =
                ManualGradingCapabilityStore(
                    db,
                    CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
                    nowMillis = { nowMillis },
                )
            var callbackPosts = 0
            var gradeVisible = false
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
            service.register(
                STRONG_REGISTRATION_SECRET,
                registration().copy(expiresAtMillis = nowMillis + 1),
            )
            val aplus =
                AplusClient(
                    "http://aplus.test/api/v2/",
                    MockEngine {
                        jsonResponse(
                            if (gradeVisible) submissionJson() else submissionJson(status = "waiting", grade = 0),
                        )
                    },
                )

            suspend fun send() = service.sendManualGrade(aplus)

            assertFailsWith<ManualGradingDeliveryException> { send() }
            assertEquals(
                ManualGradingState.CONFIRMING,
                store
                    .listPage(1, 100)
                    .items
                    .single()
                    .state,
            )
            nowMillis += 1
            gradeVisible = true

            send()
            assertEquals(1, callbackPosts)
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
    fun `transient correlation failure on retry never releases a possibly delivered send`() =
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
                            throw IOException("connection reset before the response arrived")
                        },
                    ),
                    archiveDownloader,
                    persistenceDispatcher = testDatabaseDispatcher(db),
                )
            service.register(STRONG_REGISTRATION_SECRET, registration())
            var failNextSubmissionFetch = false
            var gradeVisible = false
            val aplus =
                AplusClient(
                    "http://aplus.test/api/v2/",
                    MockEngine {
                        when {
                            failNextSubmissionFetch -> {
                                failNextSubmissionFetch = false
                                jsonResponse("""{"detail":"read failed"}""", HttpStatusCode.InternalServerError)
                            }

                            gradeVisible -> {
                                jsonResponse(submissionJson())
                            }

                            else -> {
                                jsonResponse(submissionJson(status = "waiting", grade = 0))
                            }
                        }
                    },
                )

            suspend fun send() =
                service.sendManualGrade(
                    submissions = AplusGateway(aplus),
                )

            assertFailsWith<ManualGradingException> { send() }
            assertEquals(1, callbackPosts)
            assertEquals(
                ManualGradingState.SENDING,
                store
                    .listPage(1, 100)
                    .items
                    .single()
                    .state,
            )
            val pinnedDigest = store.find(1, 100, 501)!!.payloadDigest!!

            failNextSubmissionFetch = true
            assertFailsWith<AplusException> { send() }
            assertEquals(
                ManualGradingState.SENDING,
                store
                    .listPage(1, 100)
                    .items
                    .single()
                    .state,
                "a row that was already claimed on entry survives a transient correlation failure",
            )
            assertEquals(pinnedDigest, store.find(1, 100, 501)!!.payloadDigest)

            gradeVisible = true
            send()
            assertEquals(1, callbackPosts, "a recovered delivery must never post the callback again")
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
    fun `late penalty scaled grade confirms the delivered callback`() =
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
                                submissionJson(grade = 50, latePenalty = 0.35)
                            },
                        )
                    },
                )

            service.sendManualGrade(
                aplus = aplus,
            )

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
    fun `unrelated lower grade does not confirm an ambiguous delivery`() =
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
                    HttpClient(MockEngine { throw IOException("ambiguous callback") }),
                    archiveDownloader,
                    pollingPolicy = ManualGradePollingPolicy(recoveryAttempts = 1, confirmationAttempts = 1, intervalMillis = 0),
                    persistenceDispatcher = testDatabaseDispatcher(db),
                )
            service.register(STRONG_REGISTRATION_SECRET, registration())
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
                                submissionJson(grade = 49, latePenalty = 0.35)
                            },
                        )
                    },
                )

            assertFailsWith<ManualGradingDeliveryException> {
                service.sendManualGrade(
                    aplus = aplus,
                )
            }

            assertEquals(
                ManualGradingState.SENDING,
                store
                    .listPage(1, 100)
                    .items
                    .single()
                    .state,
            )
        }

    @Test
    fun `archive content is verified before the callback is posted`() =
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
                    archiveDownloader = { _, _, _ -> "different archive".toByteArray() },
                    persistenceDispatcher = testDatabaseDispatcher(db),
                )
            service.register(STRONG_REGISTRATION_SECRET, registration())

            assertFailsWith<ManualGradingCapabilityConflictException> {
                service.sendManualGrade(
                    AplusClient(
                        "http://aplus.test/api/v2/",
                        MockEngine { jsonResponse(submissionJson(status = "waiting", grade = 0)) },
                    ),
                )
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
        }

    @Test
    fun `ambiguous callback delivery is recovered without replay`() =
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
                            throw IOException("connection closed after delivery")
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

            service.sendManualGrade(aplus)

            assertEquals(1, callbackPosts)
            assertEquals(
                ManualGradingState.CONFIRMING,
                store
                    .listPage(1, 100)
                    .items
                    .single()
                    .state,
            )
        }
}
