package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.aplus.AplusClient
import fi.aalto.cs.hanami.manualgrading.*
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ManualGradingAmbiguousDeliveryTest : ManualGradingTestSupport() {
    @Test
    fun `database lease prevents duplicate callbacks across service instances`() =
        runBlocking {
            val db = databaseWithCourse("manual-lease-${java.util.UUID.randomUUID()}")
            val cipher = CapabilityCipher.fromSecret("manual-grading-test-encryption-secret")
            val callbackPosts = AtomicInteger()
            val callbackStarted = CompletableDeferred<Unit>()
            val releaseCallback = CompletableDeferred<Unit>()

            fun callbackClient() =
                HttpClient(
                    MockEngine {
                        callbackPosts.incrementAndGet()
                        callbackStarted.complete(Unit)
                        releaseCallback.await()
                        respond("ok", HttpStatusCode.OK)
                    },
                )

            val first =
                testManualGradingService(
                    ManualGradingCapabilityStore(db, cipher),
                    STRONG_REGISTRATION_SECRET,
                    listOf("http://plus:8000"),
                    callbackClient(),
                    archiveDownloader,
                    persistenceDispatcher = testDatabaseDispatcher(db),
                )
            val second =
                testManualGradingService(
                    ManualGradingCapabilityStore(db, cipher),
                    STRONG_REGISTRATION_SECRET,
                    listOf("http://plus:8000"),
                    callbackClient(),
                    archiveDownloader,
                    persistenceDispatcher = testDatabaseDispatcher(db),
                )
            first.register(STRONG_REGISTRATION_SECRET, registration())
            val aplus =
                AplusClient(
                    "http://aplus.test/api/v2/",
                    MockEngine {
                        jsonResponse(
                            if (callbackPosts.get() == 0) {
                                submissionJson(status = "waiting", grade = 0)
                            } else {
                                submissionJson()
                            },
                        )
                    },
                )

            try {
                val delivery =
                    launch {
                        first.sendManualGrade(aplus, payload = testManualGradePayload().copy(feedbackHtml = "<p>Feedback</p>"))
                    }
                callbackStarted.await()

                assertFailsWith<ManualGradingCapabilityConflictException> {
                    second.sendManualGrade(aplus, payload = testManualGradePayload().copy(feedbackHtml = "<p>Feedback</p>"))
                }
                assertEquals(1, callbackPosts.get())

                releaseCallback.complete(Unit)
                delivery.join()
                assertEquals(ManualGradingState.CONFIRMING, ManualGradingCapabilityStore(db, cipher).find(1, 100, 501)?.state)
            } finally {
                releaseCallback.complete(Unit)
                first.close()
                second.close()
                aplus.close()
            }
        }

    @Test
    fun `unconfirmed callback failure preserves the immutable attempt for a retry`() =
        runBlocking {
            val db = databaseWithCourse("manual-${java.util.UUID.randomUUID()}")
            val store =
                ManualGradingCapabilityStore(
                    db,
                    CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
                )
            val pollingDelays = mutableListOf<Long>()
            val service =
                testManualGradingService(
                    store = store,
                    registrationSecret = STRONG_REGISTRATION_SECRET,
                    allowedCallbackOrigins = listOf("http://plus:8000"),
                    callbackClient = HttpClient(MockEngine { respond("callback failed", HttpStatusCode.BadGateway) }),
                    archiveDownloader = archiveDownloader,
                    pollingPolicy = ManualGradePollingPolicy(recoveryAttempts = 3, confirmationAttempts = 1, intervalMillis = 17),
                    pause = { pollingDelays += it },
                    persistenceDispatcher = testDatabaseDispatcher(db),
                )
            service.register(STRONG_REGISTRATION_SECRET, registration())

            assertFailsWith<ManualGradingDeliveryException> {
                service.sendManualGrade(
                    aplus =
                        AplusClient(
                            "http://aplus.test/api/v2/",
                            MockEngine { jsonResponse(submissionJson(status = "waiting", grade = 0)) },
                        ),
                )
            }
            assertEquals(listOf(17L, 17L, 17L), pollingDelays)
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
    fun `cancellation during preflight releases a newly claimed capability`(): Unit =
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
                    HttpClient(MockEngine { error("callback must not be posted") }),
                    archiveDownloader,
                    persistenceDispatcher = testDatabaseDispatcher(db),
                )
            service.register(STRONG_REGISTRATION_SECRET, registration())
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val aplus =
                AplusClient(
                    "http://aplus.test/api/v2/",
                    MockEngine {
                        started.complete(Unit)
                        release.await()
                        jsonResponse(submissionJson(status = "waiting", grade = 0))
                    },
                )

            val send =
                launch {
                    service.sendManualGrade(aplus)
                }
            started.await()
            send.cancelAndJoin()

            assertEquals(
                ManualGradingState.ACTIVE,
                store
                    .listPage(1, 100)
                    .items
                    .single()
                    .state,
            )
            release.complete(Unit)
        }

    @Test
    fun `definitive callback rejection releases the capability for a changed retry`() =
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
                            respond("invalid grading_data", HttpStatusCode.BadRequest)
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

            suspend fun send(
                points: Int,
                feedbackHtml: String,
            ) = service.sendManualGrade(
                aplus = aplus,
                payload = testManualGradePayload().copy(points = points, feedbackHtml = feedbackHtml),
            )

            assertFailsWith<ManualGradingCallbackRejectedException> { send(77, "<p>Manual feedback</p>") }
            assertEquals(1, callbackPosts)
            assertEquals(
                ManualGradingState.ACTIVE,
                store
                    .listPage(1, 100)
                    .items
                    .single()
                    .state,
            )

            assertFailsWith<ManualGradingCallbackRejectedException> { send(60, "<p>Changed feedback</p>") }
            assertEquals(2, callbackPosts, "a released capability accepts a changed retry")
            assertEquals(
                ManualGradingState.ACTIVE,
                store
                    .listPage(1, 100)
                    .items
                    .single()
                    .state,
            )
        }
}
