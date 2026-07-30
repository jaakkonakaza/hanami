package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.aplus.AplusClient
import fi.aalto.cs.hanami.aplus.AplusGateway
import fi.aalto.cs.hanami.courses.CourseConfigurationRepository
import fi.aalto.cs.hanami.courses.StaleCourseException
import fi.aalto.cs.hanami.manualgrading.*
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.request.delete
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import javax.crypto.AEADBadTagException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ManualGradingRegistrationTest : ManualGradingTestSupport() {
    private fun liveRegistration(
        submissionId: Long = 501,
        expiresAtMillis: Long = System.currentTimeMillis() + 120_000,
    ) = registration(key = "live:1:100:$submissionId", submissionId = submissionId, expiresAtMillis = expiresAtMillis)
        .copy(
            capability = "s$submissionId.live.replacement-callback-hash",
            archiveSha256 = "b".repeat(64),
            filename = "s1000002-signal-lost.zip",
            submitterIds = listOf(12, 13),
            origin = ManualGradingOrigin.LIVE,
        )

    @Test
    fun `capability pages use a stable submission and registration key cursor`() {
        val db = testDatabase("manual-page-${java.util.UUID.randomUUID()}")
        CourseConfigurationRepository(db).create(
            testCourseConfiguration().copy(manualGradingExercises = listOf(100, 101)),
        )
        val store =
            ManualGradingCapabilityStore(
                db,
                CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
            )
        val expected =
            listOf(
                registration(key = "page-registration-b", submissionId = 501).copy(exerciseId = 101),
                registration(key = "page-registration-a", submissionId = 501),
                registration(key = "page-registration-c", submissionId = 502),
            )
        expected.forEach(store::register)

        val actual = mutableListOf<String>()
        var cursor: ManualGradingCursor? = null
        do {
            val page = store.listPage(1, exerciseId = null, cursor = cursor, limit = 1)
            actual += page.items.map { it.registrationKey }
            cursor = page.nextCursor?.let(ManualGradingCursor::parse)
        } while (cursor != null)

        assertEquals(
            listOf("page-registration-a", "page-registration-b", "page-registration-c"),
            actual,
        )
        assertFailsWith<fi.aalto.cs.hanami.validation.InputValidationException> {
            ManualGradingCursor.parse("not-a-cursor")
        }
    }

    @Test
    fun `stale registration cannot attach to a recreated course generation`() {
        val db = databaseWithCourse("manual-recreate-${java.util.UUID.randomUUID()}")
        val courses = CourseConfigurationRepository(db)
        val original = courses.get(1)
        assertTrue(courses.delete(1, original.revision))
        val recreated = courses.create(databaseCourseConfiguration())
        val store =
            ManualGradingCapabilityStore(
                db,
                CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
            )

        assertFailsWith<StaleCourseException> {
            store.register(registration(courseRevision = original.revision))
        }
        assertTrue(store.listPage(1, 100).items.isEmpty())
        assertEquals(
            recreated.revision,
            store.register(registration(courseRevision = recreated.revision)).courseRevision,
        )
    }

    @Test
    fun `capability from an old course revision cannot be used after replacement`() {
        val db = databaseWithCourse("manual-replace-${java.util.UUID.randomUUID()}")
        val courses = CourseConfigurationRepository(db)
        val original = courses.get(1)
        val store =
            ManualGradingCapabilityStore(
                db,
                CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
            )
        val registered = registration(courseRevision = original.revision)
        store.register(registered)
        val replacement =
            courses.replace(
                1,
                original.revision,
                databaseCourseConfiguration().copy(name = "Replacement"),
            )

        assertFailsWith<StaleCourseException> {
            store.claimDelivery(
                registered.registrationKey,
                1,
                replacement.revision,
                77,
                200,
                "a".repeat(64),
                "delivery-owner",
                60_000,
            )
        }
        assertEquals(ManualGradingState.ACTIVE, store.find(1, 100, registered.submissionId)?.state)
    }

    @Test
    fun `expired delivery lease can be reclaimed without changing the pinned payload`() {
        val db = databaseWithCourse("manual-lease-expiry-${java.util.UUID.randomUUID()}")
        var now = System.currentTimeMillis()
        val store =
            ManualGradingCapabilityStore(
                db,
                CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
                nowMillis = { now },
            )
        val registration = registration().copy(expiresAtMillis = now + 60_000)
        store.register(registration)

        val first =
            assertNotNull(store.claimDelivery(registration.registrationKey, 1, 1, 77, 200, "a".repeat(64), "first", 10))
        assertTrue(first.initializedAttempt)
        assertNull(store.claimDelivery(registration.registrationKey, 1, 1, 77, 200, "a".repeat(64), "second", 10))

        now += 11
        val recovered =
            assertNotNull(store.claimDelivery(registration.registrationKey, 1, 1, 77, 200, "a".repeat(64), "second", 10))
        assertFalse(recovered.initializedAttempt)
        assertEquals("a".repeat(64), recovered.capability.payloadDigest)
        assertFalse(store.releaseDeliveryLease(registration.registrationKey, first.owner))
        assertTrue(store.releaseDeliveryLease(registration.registrationKey, recovered.owner))
    }

    @Test
    fun `an expired active capability cannot be claimed`() {
        val db = databaseWithCourse("manual-expired-claim-${java.util.UUID.randomUUID()}")
        var nowMillis = System.currentTimeMillis()
        val store =
            ManualGradingCapabilityStore(
                db,
                CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
                nowMillis = { nowMillis },
            )
        val row = registration().copy(expiresAtMillis = nowMillis + 1)
        store.register(row)
        nowMillis += 1

        assertNull(
            store.claimDelivery(
                row.registrationKey,
                row.courseId,
                row.courseRevision,
                77,
                200,
                "a".repeat(64),
                "claim-owner",
                60_000,
            ),
        )
    }

    @Test
    fun `registration is idempotent and exact submissions cannot be claimed twice`() {
        val db = databaseWithCourse("manual-${java.util.UUID.randomUUID()}")
        val store =
            ManualGradingCapabilityStore(
                db,
                CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
            )
        val row = registration()

        assertEquals(ManualGradingState.ACTIVE, store.register(row).state)
        assertEquals(store.register(row), store.listPage(1, 100).items.single())
        val firstClaim =
            assertNotNull(
                store.claimDelivery(row.registrationKey, 1, 1, 77, 200, "b".repeat(64), "first-owner", 60_000),
            )
        assertNull(store.claimDelivery(row.registrationKey, 1, 1, 77, 200, "b".repeat(64), "second-owner", 60_000))
        assertTrue(store.release(row.registrationKey, firstClaim.owner))
        val secondClaim =
            assertNotNull(
                store.claimDelivery(row.registrationKey, 1, 1, 77, 200, "b".repeat(64), "second-owner", 60_000),
            )
        assertEquals(
            ManualGradingDeletionOutcome.PublicationInProgress,
            store.delete(1, 100, 501),
            "SENDING capability must remain durable",
        )
        assertEquals(
            ManualGradingDeletionOutcome.PublicationInProgress,
            store.delete(1, 100),
            "bulk cleanup must also preserve SENDING capabilities",
        )
        assertFalse(store.startConfirming(row.registrationKey, firstClaim.owner), "a stale owner cannot advance delivery")
        assertTrue(store.startConfirming(row.registrationKey, secondClaim.owner))
        assertNull(
            store.claimDelivery(row.registrationKey, 1, 1, 77, 200, "b".repeat(64), "third-owner", 60_000),
            "a delivered callback cannot be claimed again",
        )
        assertEquals(
            ManualGradingState.CONFIRMING,
            store
                .listPage(1, 100)
                .items
                .single()
                .state,
        )
        assertEquals(ManualGradingDeletionOutcome.PublicationInProgress, store.delete(1, 100, 501))
        assertEquals(ManualGradingDeletionOutcome.PublicationInProgress, store.delete(1, 100))
        assertEquals(
            ManualGradingState.CONFIRMING,
            store
                .listPage(1, 100)
                .items
                .single()
                .state,
            "cleanup must not delete a capability whose callback outcome is pending",
        )
    }

    @Test
    fun `re-registration replaces an active capability in full`() {
        val db = databaseWithCourse("manual-reregister-active-${java.util.UUID.randomUUID()}")
        val store =
            ManualGradingCapabilityStore(
                db,
                CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
            )
        val original = registration()
        store.register(original)
        val replacement = liveRegistration()

        val replaced = store.register(replacement)

        assertEquals(ManualGradingState.ACTIVE, replaced.state)
        assertEquals(replacement.registrationKey, replaced.registrationKey)
        assertEquals(replacement.archiveSha256, replaced.archiveSha256)
        assertEquals(replacement.filename, replaced.filename)
        assertEquals(replacement.submitterIds, replaced.submitterIds)
        assertEquals(replacement.origin, replaced.origin)
        assertEquals(replacement.expiresAtMillis, replaced.expiresAtMillis)
        assertEquals(listOf(replaced), store.listPage(1, 100).items)
        assertEquals(
            replacement,
            assertNotNull(store.find(1, 100, original.submissionId)).registration,
            "the replacement capability must decrypt under its own registration",
        )
    }

    @Test
    fun `re-registration is refused while a delivery is in flight`() {
        val db = databaseWithCourse("manual-reregister-inflight-${java.util.UUID.randomUUID()}")
        val store =
            ManualGradingCapabilityStore(
                db,
                CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
            )
        val original = registration()
        store.register(original)
        val claim =
            assertNotNull(
                store.claimDelivery(original.registrationKey, 1, 1, 77, 200, "a".repeat(64), "delivery-owner", 60_000),
            )

        assertFailsWith<ManualGradingCapabilityConflictException> { store.register(liveRegistration()) }
        assertFailsWith<ManualGradingCapabilityConflictException> { store.register(original) }
        val sending = assertNotNull(store.find(1, 100, original.submissionId))
        assertEquals(ManualGradingState.SENDING, sending.state)
        assertEquals(original, sending.registration)

        assertTrue(store.startConfirming(original.registrationKey, claim.owner))
        assertFailsWith<ManualGradingCapabilityConflictException> { store.register(liveRegistration()) }
        val confirming = assertNotNull(store.find(1, 100, original.submissionId))
        assertEquals(ManualGradingState.CONFIRMING, confirming.state)
        assertEquals(original, confirming.registration)
    }

    @Test
    fun `re-registration is refused until a consumed capability is deleted`() {
        val db = databaseWithCourse("manual-reregister-completed-${java.util.UUID.randomUUID()}")
        val store =
            ManualGradingCapabilityStore(
                db,
                CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
            )
        val original = registration()
        store.register(original)
        transaction(db) {
            ManualGradingCapabilitiesTable.update({
                ManualGradingCapabilitiesTable.registrationKey eq original.registrationKey
            }) {
                it[state] = ManualGradingState.COMPLETED
                it[completedAtMillis] = System.currentTimeMillis()
            }
        }

        assertFailsWith<ManualGradingCapabilityConflictException> { store.register(liveRegistration()) }
        assertEquals(
            ManualGradingState.COMPLETED,
            assertNotNull(store.find(1, 100, original.submissionId)).state,
        )

        assertEquals(ManualGradingDeletionOutcome.Deleted(1), store.delete(1, 100, original.submissionId))
        val reopened = liveRegistration()
        assertEquals(ManualGradingState.ACTIVE, store.register(reopened).state)
        assertEquals(reopened, assertNotNull(store.find(1, 100, original.submissionId)).registration)
    }

    @Test
    fun `a registration key bound to another submission stays a conflict`() {
        val db = databaseWithCourse("manual-reregister-key-${java.util.UUID.randomUUID()}")
        val store =
            ManualGradingCapabilityStore(
                db,
                CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
            )
        val original = registration()
        store.register(original)

        assertFailsWith<ManualGradingCapabilityConflictException> {
            store.register(registration(key = original.registrationKey, submissionId = 502))
        }
        assertEquals(listOf(original.registrationKey), store.listPage(1, 100).items.map { it.registrationKey })
        assertEquals(original, assertNotNull(store.find(1, 100, original.submissionId)).registration)
    }

    @Test
    fun `active manual capabilities remain deletable`() {
        val db = databaseWithCourse("manual-active-delete-${java.util.UUID.randomUUID()}")
        val store =
            ManualGradingCapabilityStore(
                db,
                CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
            )
        store.register(registration())

        assertEquals(ManualGradingDeletionOutcome.Deleted(1), store.delete(1, 100, 501))
        assertTrue(store.listPage(1, 100).items.isEmpty())
    }

    @Test
    fun `bulk delete is all or nothing when one capability is publishing`() {
        val db = databaseWithCourse("manual-atomic-delete-${java.util.UUID.randomUUID()}")
        val store =
            ManualGradingCapabilityStore(
                db,
                CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
            )
        val publishing = registration()
        val active = registration(key = "active-registration", submissionId = 502)
        store.register(publishing)
        store.register(active)
        assertNotNull(
            store.claimDelivery(
                publishing.registrationKey,
                1,
                1,
                77,
                200,
                "a".repeat(64),
                "delivery-owner",
                60_000,
            ),
        )

        assertEquals(ManualGradingDeletionOutcome.PublicationInProgress, store.delete(1, 100))
        assertEquals(
            setOf(publishing.registrationKey, active.registrationKey),
            store.listPage(1, 100).items.mapTo(mutableSetOf()) { it.registrationKey },
        )
    }

    @Test
    fun `encrypted capabilities cannot be swapped between registrations`() {
        val db = databaseWithCourse("manual-${java.util.UUID.randomUUID()}")
        val store =
            ManualGradingCapabilityStore(
                db,
                CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
            )
        val first = registration()
        val second = registration(key = "second-registration", submissionId = 502)
        store.register(first)
        store.register(second)
        val secondCiphertext =
            transaction(db) {
                ManualGradingCapabilitiesTable
                    .selectAll()
                    .where { ManualGradingCapabilitiesTable.registrationKey eq second.registrationKey }
                    .single()[ManualGradingCapabilitiesTable.encryptedCapability]
            }
        transaction(db) {
            ManualGradingCapabilitiesTable.update({
                ManualGradingCapabilitiesTable.registrationKey eq first.registrationKey
            }) {
                it[encryptedCapability] = secondCiphertext
            }
        }

        assertFailsWith<AEADBadTagException> { store.find(first.courseId, first.exerciseId, first.submissionId) }
    }

    @Test
    fun `rotated keys keep outstanding capabilities readable and refuse dropped ones`() {
        val db = databaseWithCourse("manual-key-rotation-${java.util.UUID.randomUUID()}")
        val row = registration()
        val original =
            ManualGradingCapabilityStore(
                db,
                CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
            )
        original.register(row)

        val withoutRetiredKey =
            ManualGradingCapabilityStore(
                db,
                CapabilityCipher.fromSecret("manual-grading-rotated-encryption-secret"),
            )
        assertFailsWith<ManualGradingEncryptionKeyException> {
            withoutRetiredKey.find(row.courseId, row.exerciseId, row.submissionId)
        }

        val rotated =
            ManualGradingCapabilityStore(
                db,
                CapabilityCipher.fromSecrets(
                    listOf("manual-grading-rotated-encryption-secret", "manual-grading-test-encryption-secret"),
                ),
            )
        assertEquals(row, assertNotNull(rotated.find(row.courseId, row.exerciseId, row.submissionId)).registration)
    }

    @Test
    fun `registration rejects an expiry beyond the configured lifetime`() {
        val db = databaseWithCourse("manual-lifetime-${java.util.UUID.randomUUID()}")
        val nowMillis = System.currentTimeMillis()
        val store =
            ManualGradingCapabilityStore(
                db,
                CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
                nowMillis = { nowMillis },
                capabilityLifetimeMillis = 1_000,
            )
        val accepted = registration().copy(expiresAtMillis = nowMillis + 1_000)
        assertEquals(accepted.expiresAtMillis, store.register(accepted).expiresAtMillis)

        assertFailsWith<fi.aalto.cs.hanami.validation.InputValidationException> {
            store.register(
                registration(key = "distant-expiry", submissionId = 502)
                    .copy(expiresAtMillis = nowMillis + 1_001),
            )
        }
    }

    @Test
    fun `configuration changes preserve accepted expiry and cannot resurrect a capability`() {
        val db = databaseWithCourse("manual-lifetime-change-${java.util.UUID.randomUUID()}")
        var nowMillis = System.currentTimeMillis()
        val row = registration().copy(expiresAtMillis = nowMillis + 900)
        val original =
            ManualGradingCapabilityStore(
                db,
                CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
                nowMillis = { nowMillis },
                capabilityLifetimeMillis = 1_000,
            )
        assertEquals(row.expiresAtMillis, original.register(row).expiresAtMillis)

        val shortened =
            ManualGradingCapabilityStore(
                db,
                CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
                nowMillis = { nowMillis },
                capabilityLifetimeMillis = 100,
            )
        assertEquals(
            row.expiresAtMillis,
            shortened.register(row).expiresAtMillis,
            "an exact retry returns the already accepted registration",
        )

        nowMillis = row.expiresAtMillis + 1
        val extended =
            ManualGradingCapabilityStore(
                db,
                CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
                nowMillis = { nowMillis },
                capabilityLifetimeMillis = 10_000,
            )
        assertEquals(
            row.expiresAtMillis,
            assertNotNull(extended.find(row.courseId, row.exerciseId, row.submissionId))
                .registration
                .expiresAtMillis,
        )
        assertTrue(extended.listPage(row.courseId, row.exerciseId).items.isEmpty())
    }

    @Test
    fun `capability lifetime bound handles clock values near long maximum`() {
        val db = databaseWithCourse("manual-lifetime-overflow-${java.util.UUID.randomUUID()}")
        val nowMillis = Long.MAX_VALUE - 5
        val store =
            ManualGradingCapabilityStore(
                db,
                CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
                nowMillis = { nowMillis },
                capabilityLifetimeMillis = 10,
            )
        val row = registration().copy(expiresAtMillis = Long.MAX_VALUE)

        assertEquals(Long.MAX_VALUE, store.register(row).expiresAtMillis)
    }

    @Test
    fun `registration bounds callback credentials and submitter groups`() {
        val nowMillis = System.currentTimeMillis()
        val valid = registration().copy(expiresAtMillis = nowMillis + 60_000)
        ManualGradingRegistrationPolicy.validate(
            valid.copy(capability = "x".repeat(ManualGradingRegistrationPolicy.MAX_CAPABILITY_BYTES)),
            nowMillis,
        )
        ManualGradingRegistrationPolicy.validate(
            valid.copy(submitterIds = List(ManualGradingRegistrationPolicy.MAX_SUBMITTER_IDS) { it.toLong() + 1 }),
            nowMillis,
        )

        val invalid =
            listOf(
                valid.copy(
                    callbackUrl = "x".repeat(ManualGradingRegistrationPolicy.MAX_CALLBACK_URL_CHARS + 1),
                ),
                valid.copy(
                    capability = "x".repeat(ManualGradingRegistrationPolicy.MAX_CAPABILITY_BYTES + 1),
                ),
                valid.copy(
                    submitterIds =
                        List(ManualGradingRegistrationPolicy.MAX_SUBMITTER_IDS + 1) {
                            it.toLong() + 1
                        },
                ),
            )
        invalid.forEach { registration ->
            assertFailsWith<fi.aalto.cs.hanami.validation.InputValidationException> {
                ManualGradingRegistrationPolicy.validate(registration, nowMillis)
            }
        }
    }

    @Test
    fun `direct store registration rejects callback URLs without an HTTP origin`() {
        val db = databaseWithCourse("manual-invalid-origin-${java.util.UUID.randomUUID()}")
        val store =
            ManualGradingCapabilityStore(
                db,
                CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
            )

        for ((index, callbackUrl) in listOf(
            "ftp://plus:8000/api/v2/submissions/501/grader/",
            "/api/v2/submissions/501/grader/",
        ).withIndex()) {
            assertFailsWith<fi.aalto.cs.hanami.validation.InputValidationException> {
                store.register(
                    registration(key = "invalid-origin-${index + 1}").copy(callbackUrl = callbackUrl),
                )
            }
        }
        assertTrue(store.listPage(1, 100).items.isEmpty())
    }

    @Test
    fun `service authenticates registrations and limits callback origins`() {
        runBlocking {
            val db = databaseWithCourse("manual-${java.util.UUID.randomUUID()}")
            val service =
                testManualGradingService(
                    ManualGradingCapabilityStore(
                        db,
                        CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
                    ),
                    STRONG_REGISTRATION_SECRET,
                    listOf("http://plus:8000"),
                    archiveDownloader = archiveDownloader,
                    persistenceDispatcher = testDatabaseDispatcher(db),
                )

            assertFailsWith<ManualGradingSecretException> { service.register("wrong", registration()) }
            assertFailsWith<ManualGradingSecretException> { service.list(null, 1, 100) }
            assertFailsWith<ManualGradingSecretException> { service.delete("wrong", 1, 100) }
            assertEquals(ManualGradingState.ACTIVE, service.register(STRONG_REGISTRATION_SECRET, registration()).state)
            assertEquals(1, service.list(STRONG_REGISTRATION_SECRET, 1, 100).items.size)
            assertFailsWith<fi.aalto.cs.hanami.validation.InputValidationException> {
                service.register(
                    STRONG_REGISTRATION_SECRET,
                    registration(key = "malformed-callback", submissionId = 502).copy(callbackUrl = "http://["),
                )
            }
            assertFailsWith<IllegalArgumentException> {
                service.register(
                    STRONG_REGISTRATION_SECRET,
                    registration(key = "evil-registration", submissionId = 502).copy(
                        callbackUrl = "http://example.invalid/callback",
                    ),
                )
            }
            assertFailsWith<IllegalArgumentException>("the callback must target the registered submission") {
                service.register(
                    STRONG_REGISTRATION_SECRET,
                    registration(key = "mismatched-callback", submissionId = 502).copy(
                        callbackUrl = "http://plus:8000/api/v2/submissions/999/grader/",
                    ),
                )
            }
            assertFailsWith<IllegalArgumentException>("a fragment would swallow the appended token query") {
                service.register(
                    STRONG_REGISTRATION_SECRET,
                    registration(key = "fragment-callback", submissionId = 502).copy(
                        callbackUrl = "http://plus:8000/api/v2/submissions/502/grader/#fragment",
                    ),
                )
            }
            assertFailsWith<IllegalArgumentException>("empty path segments are not the exact grader path") {
                service.register(
                    STRONG_REGISTRATION_SECRET,
                    registration(key = "multi-slash-callback", submissionId = 502).copy(
                        callbackUrl = "http://plus:8000/api/v2/submissions/502/grader////",
                    ),
                )
            }
        }
    }

    @Test
    fun `registration route distinguishes malformed input from capability conflicts`() =
        testApplication {
            application {
                mainModule(
                    testServices(
                        configuration = testCourseConfiguration().copy(manualGradingExercises = listOf(100)),
                    ),
                )
            }
            val secret = "test-manual-grading-registration-secret"

            suspend fun register(registration: ManualGradingCapabilityRegistration) =
                client.post("/api/internal/manual-grading/capabilities") {
                    header("X-Hanami-Manual-Grading-Secret", secret)
                    contentType(ContentType.Application.Json)
                    setBody(Json.encodeToString(registration))
                }

            val malformed = register(registration().copy(callbackUrl = "http://["))
            assertEquals(HttpStatusCode.BadRequest, malformed.status)

            assertEquals(HttpStatusCode.Created, register(registration()).status)
            assertEquals(HttpStatusCode.Created, register(registration(key = "another-registration-key")).status)
            val conflict = register(registration(key = "another-registration-key", submissionId = 502))
            assertEquals(HttpStatusCode.Conflict, conflict.status)
        }

    @Test
    fun `capability deletion route reports a publication conflict`() =
        testApplication {
            val database = testDatabase("manual-delete-route-${java.util.UUID.randomUUID()}")
            val services =
                testServices(
                    configuration = testCourseConfiguration().copy(manualGradingExercises = listOf(100)),
                    options = TestServiceOptions(database = database),
                )
            val store =
                ManualGradingCapabilityStore(
                    database,
                    CapabilityCipher.fromSecret("test-manual-grading-encryption-key"),
                )
            val registration = registration()
            store.register(registration)
            assertNotNull(
                store.claimDelivery(
                    registration.registrationKey,
                    1,
                    1,
                    77,
                    200,
                    "a".repeat(64),
                    "delivery-owner",
                    60_000,
                ),
            )
            application { mainModule(services) }

            val response =
                client.delete(
                    "/api/internal/manual-grading/capabilities/${registration.submissionId}?courseId=1&exerciseId=100",
                ) {
                    header(
                        "X-Hanami-Manual-Grading-Secret",
                        "test-manual-grading-registration-secret",
                    )
                }

            assertEquals(HttpStatusCode.Conflict, response.status)
            assertTrue("manual_grading_publication_in_progress" in response.bodyAsText())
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
    fun `callback allowlist accepts origins only`() {
        val db = databaseWithCourse("manual-${java.util.UUID.randomUUID()}")

        assertFailsWith<IllegalArgumentException> {
            testManualGradingService(
                ManualGradingCapabilityStore(
                    db,
                    CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
                ),
                STRONG_REGISTRATION_SECRET,
                listOf("http://plus:8000/api"),
                archiveDownloader = archiveDownloader,
                persistenceDispatcher = testDatabaseDispatcher(db),
            )
        }
    }

    @Test
    fun `concurrent duplicate registrations converge on the stored capability`() {
        val db = databaseWithCourse("manual-${java.util.UUID.randomUUID()}")
        val store =
            ManualGradingCapabilityStore(
                db,
                CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
            )
        val row = registration()
        val workers = 8
        val barrier = java.util.concurrent.CyclicBarrier(workers)
        val results = java.util.Collections.synchronizedList(mutableListOf<ManualGradingCapabilityView>())
        val failures = java.util.Collections.synchronizedList(mutableListOf<Throwable>())
        (1..workers)
            .map {
                Thread {
                    barrier.await()
                    try {
                        results.add(store.register(row))
                    } catch (failure: Throwable) {
                        failures.add(failure)
                    }
                }.apply { start() }
            }.forEach { it.join() }

        assertEquals(emptyList(), failures.map { it.stackTraceToString() })
        assertEquals(setOf(store.listPage(1, 100).items.single()), results.toSet())
    }

    @Test
    fun `expired capabilities are purged on register and filtered from read-only listings`() {
        val db = databaseWithCourse("manual-${java.util.UUID.randomUUID()}")
        var nowMillis = System.currentTimeMillis()
        val store =
            ManualGradingCapabilityStore(
                db,
                CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
                nowMillis = { nowMillis },
            )
        store.register(
            registration(key = "expiring-registration", submissionId = 502)
                .copy(expiresAtMillis = nowMillis + 100),
        )
        nowMillis += 101

        assertEquals(ManualGradingState.ACTIVE, store.register(registration()).state)
        assertNull(store.find(1, 100, 502), "register purges the expired capability")
        assertEquals(
            listOf(registration().registrationKey),
            store.listPage(1, 100).items.map { it.registrationKey },
        )

        store.register(
            registration(key = "expiring-again", submissionId = 502)
                .copy(expiresAtMillis = nowMillis + 100),
        )
        nowMillis += 101
        assertEquals(
            listOf(registration().registrationKey),
            store.listPage(1, 100).items.map { it.registrationKey },
            "listing filters the expired capability",
        )
        assertNotNull(store.find(1, 100, 502), "listing retains the expired row until a mutation purges it")

        val sending = registration(key = "sending-tombstone", submissionId = 601)
        val confirming = registration(key = "confirming-tombstone", submissionId = 602)
        listOf(sending, confirming).forEach { store.register(it) }
        assertNull(store.find(1, 100, 502), "the next registration purges the expired capability")
        assertNotNull(store.claimDelivery(sending.registrationKey, 1, 1, 77, 200, "a".repeat(64), "sending-owner", 60_000))
        val confirmingClaim =
            assertNotNull(
                store.claimDelivery(
                    confirming.registrationKey,
                    1,
                    1,
                    77,
                    200,
                    "a".repeat(64),
                    "confirming-owner",
                    60_000,
                ),
            )
        assertTrue(store.startConfirming(confirming.registrationKey, confirmingClaim.owner))

        store.purgeExpired(nowMillis = System.currentTimeMillis() + 3_600_000)
        assertEquals(
            mapOf(
                sending.registrationKey to ManualGradingState.SENDING,
                confirming.registrationKey to ManualGradingState.CONFIRMING,
            ),
            store.listPage(1, 100).items.associate { it.registrationKey to it.state },
            "purge removes only capabilities that were never claimed",
        )
    }

    @Test
    fun `secret-bearing manual grading types redact their secrets in toString`() {
        val row = registration()
        assertFalse(row.capability in row.toString())
        assertTrue("capability=[redacted]" in row.toString())

        val settings =
            ManualGradingSettings(
                registrationSecret = "registration-secret-0123456789abcdef",
                encryptionKeys = listOf("encryption-key-0123456789abcdef"),
                callbackOrigins = setOf(java.net.URI("http://plus:8000")),
                connectTimeoutMillis = 1,
                requestTimeoutMillis = 2,
                socketTimeoutMillis = 3,
                maxErrorBodyBytes = 4,
                completedRetentionMillis = 5,
                capabilityLifetimeMillis = 6,
            )
        assertFalse("registration-secret" in settings.toString())
        assertFalse("encryption-key" in settings.toString())
        assertTrue("registrationSecret=[redacted]" in settings.toString())
        assertTrue("encryptionKeys=[redacted]" in settings.toString())

        val aplus = AplusClient("http://aplus.test/api/v2/", MockEngine { error("unused") })
        val command =
            ManualGradeDeliveryCommand(
                submissions = AplusGateway(aplus),
                token = "grader-token-value",
                courseRevision = 1,
                target = testManualGradeTarget(),
                payload = testManualGradePayload(),
            )
        assertFalse("grader-token-value" in command.toString())
        assertTrue("token=[redacted]" in command.toString())
        aplus.close()
    }

    @Test
    fun `completed capabilities leave listings after the retention period and are purged on mutation`() {
        val db = databaseWithCourse("manual-completed-retention-${java.util.UUID.randomUUID()}")
        var nowMillis = System.currentTimeMillis()
        val store =
            ManualGradingCapabilityStore(
                db,
                CapabilityCipher.fromSecret("manual-grading-test-encryption-secret"),
                nowMillis = { nowMillis },
                completedRetentionMillis = 100,
            )
        val row = registration()
        store.register(row)
        transaction(db) {
            ManualGradingCapabilitiesTable.update({
                ManualGradingCapabilitiesTable.registrationKey eq row.registrationKey
            }) {
                it[state] = ManualGradingState.COMPLETED
                it[completedAtMillis] = nowMillis
            }
        }

        assertEquals(1, store.listPage(1, 100).items.size)
        nowMillis += 101
        assertTrue(store.listPage(1, 100).items.isEmpty())
        assertNotNull(store.find(1, 100, 501), "the completed row is retained until a mutation purges it")
        assertEquals(1, store.purgeExpired())
        assertNull(store.find(1, 100, 501))
    }
}
