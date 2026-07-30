package fi.aalto.cs.hanami.manualgrading

import fi.aalto.cs.hanami.auth.InvalidTokenException
import fi.aalto.cs.hanami.encoding.LengthPrefixedFields
import fi.aalto.cs.hanami.submissions.SubmissionFileReference
import fi.aalto.cs.hanami.submissions.SubmissionRecord
import fi.aalto.cs.hanami.submissions.SubmissionSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.HexFormat
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

internal class ManualGradeDeliveryCoordinator(
    private val store: ManualGradingCapabilityStore,
    private val callback: ManualGradingCallbackClient,
    private val archiveDownloader: suspend (SubmissionSource, String, SubmissionFileReference) -> ByteArray,
    private val pollingPolicy: ManualGradePollingPolicy,
    private val persistenceDispatcher: CoroutineDispatcher,
    private val pause: suspend (Long) -> Unit = { delay(it.milliseconds) },
) {
    private val sends = ConcurrentHashMap<String, Mutex>()

    fun clear() = sends.clear()

    fun invalidateCourse(courseId: Long) {
        sends.keys.removeIf { it.startsWith("$courseId:") }
    }

    fun invalidateExercise(
        courseId: Long,
        exerciseId: Long,
    ) {
        sends.keys.removeIf { it.startsWith("$courseId:$exerciseId:") }
    }

    fun invalidate(
        courseId: Long,
        exerciseId: Long,
        submissionId: Long,
    ) {
        sends.remove("$courseId:$exerciseId:$submissionId")
    }

    suspend fun isPending(
        courseId: Long,
        exerciseId: Long,
        submissionId: Long,
    ): Boolean =
        withStore {
            find(courseId, exerciseId, submissionId)?.state in
                setOf(ManualGradingState.SENDING, ManualGradingState.CONFIRMING)
        }

    /**
     * True only while a callback POST may still be outstanding.
     *
     * A CONFIRMING capability is excluded: the callback durably accepted the grade, so only
     * idempotent confirmation polling remains.
     */
    suspend fun isDeliveryInFlight(
        courseId: Long,
        exerciseId: Long,
        submissionId: Long,
    ): Boolean = withStore { find(courseId, exerciseId, submissionId)?.state == ManualGradingState.SENDING }

    suspend fun send(
        command: ManualGradeDeliveryCommand,
        authorizeCallback: suspend () -> Boolean = { true },
    ) {
        val target = command.target
        val key = "${target.courseId}:${target.exerciseId}:${target.submissionId}"
        val mutex = sends.computeIfAbsent(key) { Mutex() }
        try {
            mutex.withLock { sendLocked(command, authorizeCallback) }
        } finally {
            sends.remove(key, mutex)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun sendLocked(
        command: ManualGradeDeliveryCommand,
        authorizeCallback: suspend () -> Boolean,
    ) {
        val target = command.target
        val payload = command.payload
        val capability =
            withStore {
                findForDelivery(
                    courseId = target.courseId,
                    expectedCourseRevision = command.courseRevision,
                    exerciseId = target.exerciseId,
                    submissionId = target.submissionId,
                )
            }
                ?: throw ManualGradingCapabilityConflictException(
                    "manual grading capability is missing for submission ${target.submissionId}",
                )
        val registration = capability.registration
        if (capability.state == ManualGradingState.COMPLETED) {
            throw ManualGradingCapabilityConflictException("manual grading capability was already consumed")
        }
        val payloadDigest = manualGradePayloadDigest(payload)
        if (capability.state == ManualGradingState.CONFIRMING) {
            requireAttemptMatches(capability, payload, payloadDigest)
            confirmGrade(command.submissions, command.token, registration, requireNotNull(capability.points))
            return
        }
        if (capability.state == ManualGradingState.SENDING) {
            requireAttemptMatches(capability, payload, payloadDigest)
        } else if (registration.expiresAtMillis <= withStore { currentTimeMillis() }) {
            throw ManualGradingCapabilityExpiredException("manual grading capability has expired")
        }
        val claim =
            withStore {
                claimDelivery(
                    ManualGradingDeliveryRequest(
                        registrationKey = registration.registrationKey,
                        courseId = target.courseId,
                        expectedCourseRevision = command.courseRevision,
                        points = payload.points,
                        maxPoints = payload.maxPoints,
                        payloadDigest = payloadDigest,
                        owner = UUID.randomUUID().toString(),
                        leaseMillis = pollingPolicy.deliveryLeaseMillis,
                    ),
                )
            } ?: return handleRejectedClaim(command, payloadDigest)
        requireAttemptMatches(claim.capability, payload, payloadDigest)
        val postedPoints = requireNotNull(claim.capability.points)

        val submission =
            try {
                requireMatchingSubmission(command.submissions, command.token, registration)
            } catch (error: CancellationException) {
                releaseBeforeCallback(registration.registrationKey, claim)
                throw error
            } catch (error: Exception) {
                releaseBeforeCallback(registration.registrationKey, claim)
                throw error
            }
        if (submission.status == "ready") {
            if (claim.initializedAttempt) {
                releaseBeforeCallback(registration.registrationKey, claim)
                throw ManualGradingCapabilityConflictException(
                    "A+ submission ${target.submissionId} was graded before this delivery attempt",
                )
            }
            if (!gradeApplied(submission, postedPoints)) {
                releaseBeforeCallback(registration.registrationKey, claim)
                throw ManualGradingCapabilityConflictException(
                    "A+ submission ${target.submissionId} already has grade ${submission.grade}, expected $postedPoints",
                )
            }
            startConfirming(registration.registrationKey, claim.owner)
            confirmGrade(command.submissions, command.token, registration, postedPoints)
            return
        }

        if (!withStore { renewDeliveryLease(registration.registrationKey, claim.owner, pollingPolicy.deliveryLeaseMillis) }) {
            throw ManualGradingCapabilityConflictException("manual grading delivery lease was lost before the callback")
        }
        val callbackAuthorized =
            try {
                authorizeCallback()
            } catch (error: CancellationException) {
                releaseBeforeCallback(registration.registrationKey, claim)
                throw error
            } catch (error: Exception) {
                releaseBeforeCallback(registration.registrationKey, claim)
                throw error
            }
        if (!callbackAuthorized) {
            releaseBeforeCallback(registration.registrationKey, claim)
            throw ManualGradingCapabilityConflictException("assessment send claim was lost before the callback")
        }
        try {
            callback.post(registration, payload.copy(points = postedPoints))
        } catch (error: ManualGradingCallbackRejectedException) {
            releaseBeforeCallback(registration.registrationKey, claim)
            throw error
        } catch (error: Exception) {
            if (error is CancellationException) {
                withStoreAfterCancellation { releaseDeliveryLease(registration.registrationKey, claim.owner) }
                throw error
            }
            if (recoverDeliveredGrade(command.submissions, command.token, registration, postedPoints, claim.owner)) return
            withStore { releaseDeliveryLease(registration.registrationKey, claim.owner) }
            throw ManualGradingDeliveryException(
                "manual grading callback delivery was not confirmed; retry with the unchanged assessment",
            ).also { it.addSuppressed(error) }
        }
        startConfirming(registration.registrationKey, claim.owner)
        confirmGrade(command.submissions, command.token, registration, postedPoints)
    }

    private suspend fun handleRejectedClaim(
        command: ManualGradeDeliveryCommand,
        payloadDigest: String,
    ) {
        val target = command.target
        val current =
            withStore { find(target.courseId, target.exerciseId, target.submissionId) }
                ?: throw ManualGradingCapabilityConflictException(
                    "manual grading capability is missing for submission ${target.submissionId}",
                )
        if (current.state == ManualGradingState.COMPLETED) {
            throw ManualGradingCapabilityConflictException("manual grading capability was already consumed")
        }
        if (
            current.state == ManualGradingState.ACTIVE &&
            current.registration.expiresAtMillis <= withStore { currentTimeMillis() }
        ) {
            throw ManualGradingCapabilityExpiredException("manual grading capability has expired")
        }
        requireAttemptMatches(current, command.payload, payloadDigest)
        if (current.state == ManualGradingState.CONFIRMING) {
            confirmGrade(command.submissions, command.token, current.registration, requireNotNull(current.points))
            return
        }
        throw ManualGradingCapabilityConflictException("manual grading capability is already being used")
    }

    private suspend fun releaseBeforeCallback(
        registrationKey: String,
        claim: ManualGradingDeliveryClaim,
    ) {
        if (claim.initializedAttempt) {
            withStoreAfterCancellation { release(registrationKey, claim.owner) }
        } else {
            withStoreAfterCancellation { releaseDeliveryLease(registrationKey, claim.owner) }
        }
    }

    private suspend fun requireMatchingSubmission(
        submissions: SubmissionSource,
        token: String,
        registration: ManualGradingCapabilityRegistration,
    ): SubmissionRecord {
        val submission = submissions.submission(registration.submissionId, token)
        if (submission.exerciseId != registration.exerciseId) {
            throw ManualGradingCapabilityConflictException(
                "A+ submission ${registration.submissionId} belongs to exercise ${submission.exerciseId}, " +
                    "not exercise ${registration.exerciseId}",
            )
        }
        if (submission.submitterIds.sorted() != registration.submitterIds) {
            throw ManualGradingCapabilityConflictException(
                "A+ submission ${registration.submissionId} submitters do not match the registered capability",
            )
        }
        if (submission.files.size != 1 || submission.files.single().filename != registration.filename) {
            throw ManualGradingCapabilityConflictException(
                "A+ submission ${registration.submissionId} archive filename does not match the registered capability",
            )
        }
        val archive = archiveDownloader(submissions, token, submission.files.single())
        if (sha256Hex(archive) != registration.archiveSha256) {
            throw ManualGradingCapabilityConflictException(
                "A+ submission ${registration.submissionId} archive SHA-256 does not match the registered capability",
            )
        }
        return submission
    }

    private fun requireAttemptMatches(
        capability: ManualGradingCapability,
        payload: ManualGradePayload,
        payloadDigest: String,
    ) {
        if (capability.points != payload.points ||
            capability.maxPoints != payload.maxPoints ||
            capability.payloadDigest != payloadDigest
        ) {
            throw ManualGradingCapabilityConflictException("manual grading retry must use the unchanged assessment and feedback")
        }
    }

    private suspend fun startConfirming(
        registrationKey: String,
        owner: String,
    ) {
        if (!withStore { startConfirming(registrationKey, owner) }) {
            throw ManualGradingCapabilityConflictException("manual grading capability state changed after the callback was delivered")
        }
    }

    private suspend fun recoverDeliveredGrade(
        submissions: SubmissionSource,
        token: String,
        registration: ManualGradingCapabilityRegistration,
        points: Int,
        owner: String,
    ): Boolean {
        repeat(pollingPolicy.recoveryAttempts) {
            val submission =
                try {
                    submissions.submission(registration.submissionId, token)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: InvalidTokenException) {
                    throw error
                } catch (_: Exception) {
                    null
                }
            if (submission != null && gradeApplied(submission, points)) {
                startConfirming(registration.registrationKey, owner)
                return true
            }
            pause(pollingPolicy.intervalMillis)
        }
        return false
    }

    private suspend fun confirmGrade(
        submissions: SubmissionSource,
        token: String,
        registration: ManualGradingCapabilityRegistration,
        points: Int,
    ) {
        repeat(pollingPolicy.confirmationAttempts) {
            if (gradeApplied(submissions.submission(registration.submissionId, token), points)) return
            pause(pollingPolicy.intervalMillis)
        }
        throw ManualGradingConfirmationPendingException(
            "A+ did not confirm the manual grade for submission ${registration.submissionId}; retry with the unchanged assessment",
        )
    }

    private fun gradeApplied(
        submission: SubmissionRecord,
        points: Int,
    ): Boolean {
        if (submission.status != "ready") return false
        val penalty = submission.latePenaltyApplied
        val expectedGrade =
            if (penalty == null) {
                points
            } else {
                if (penalty !in 0.0..1.0) return false
                (points * (1.0 - penalty)).roundToInt()
            }
        return submission.grade == expectedGrade
    }

    private suspend fun <T> withStore(block: ManualGradingCapabilityStore.() -> T): T = withContext(persistenceDispatcher) { store.block() }

    private suspend fun <T> withStoreAfterCancellation(block: ManualGradingCapabilityStore.() -> T): T = withContext(NonCancellable + persistenceDispatcher) { store.block() }
}

internal fun manualGradePayloadDigest(payload: ManualGradePayload): String =
    sha256Hex(
        LengthPrefixedFields.encode(
            MANUAL_GRADE_PAYLOAD_DIGEST_DOMAIN,
            LengthPrefixedFields.int(payload.points),
            LengthPrefixedFields.int(payload.maxPoints),
            LengthPrefixedFields.utf8(payload.feedbackHtml),
            LengthPrefixedFields.utf8(payload.gradingData),
        ),
    )

private fun sha256Hex(value: ByteArray): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value))

private const val MANUAL_GRADE_PAYLOAD_DIGEST_DOMAIN = "manual-grade-payload/v1"
