package fi.aalto.cs.hanami.manualgrading

import fi.aalto.cs.hanami.submissions.SubmissionSource
import kotlinx.serialization.Serializable
import java.net.URI

@Serializable
data class ManualGradingCapabilityRegistration(
    val registrationKey: String,
    val courseId: Long,
    val courseRevision: Long,
    val exerciseId: Long,
    val submissionId: Long,
    val callbackUrl: String,
    val capability: String,
    val archiveSha256: String,
    val filename: String,
    val submitterIds: List<Long>,
    val origin: ManualGradingOrigin,
    val expiresAtMillis: Long,
) {
    override fun toString(): String =
        "ManualGradingCapabilityRegistration(registrationKey=$registrationKey, courseId=$courseId, " +
            "courseRevision=$courseRevision, exerciseId=$exerciseId, submissionId=$submissionId, " +
            "callbackUrl=$callbackUrl, capability=[redacted], archiveSha256=$archiveSha256, " +
            "filename=$filename, submitterIds=$submitterIds, origin=$origin, expiresAtMillis=$expiresAtMillis)"
}

@Serializable
data class ManualGradingCapabilityView(
    val registrationKey: String,
    val courseId: Long,
    val courseRevision: Long,
    val exerciseId: Long,
    val submissionId: Long,
    val archiveSha256: String,
    val filename: String,
    val submitterIds: List<Long>,
    val origin: ManualGradingOrigin,
    val state: ManualGradingState,
    val expiresAtMillis: Long,
)

@Serializable
data class ManualGradingCapabilityPage(
    val items: List<ManualGradingCapabilityView>,
    val nextCursor: String? = null,
)

enum class ManualGradingOrigin { SEEDED, LIVE }

/**
 * Durable delivery state for a manual-grading capability.
 *
 * `SENDING` and `CONFIRMING` retain the original payload digest so only an unchanged retry can
 * resume delivery.
 */
enum class ManualGradingState { ACTIVE, SENDING, CONFIRMING, COMPLETED }

sealed interface ManualGradingDeletionOutcome {
    data class Deleted(
        val count: Int,
    ) : ManualGradingDeletionOutcome

    data object PublicationInProgress : ManualGradingDeletionOutcome
}

/** A stored capability together with its delivery state. */
data class ManualGradingCapability(
    val registration: ManualGradingCapabilityRegistration,
    val state: ManualGradingState,
    val points: Int?,
    val maxPoints: Int?,
    val payloadDigest: String?,
)

data class ManualGradeTarget(
    val courseId: Long,
    val exerciseId: Long,
    val submissionId: Long,
)

data class ManualGradePayload(
    val points: Int,
    val maxPoints: Int,
    val feedbackHtml: String,
    val gradingData: String,
)

/**
 * Binds a grade payload to its A+ submission source and authenticated delivery context.
 *
 * A retry for a pending capability must reuse the same points, maximum points, feedback, and
 * grading data.
 */
data class ManualGradeDeliveryCommand(
    val submissions: SubmissionSource,
    val token: String,
    val courseRevision: Long,
    val target: ManualGradeTarget,
    val payload: ManualGradePayload,
) {
    override fun toString(): String =
        "ManualGradeDeliveryCommand(submissions=$submissions, token=[redacted], " +
            "courseRevision=$courseRevision, target=$target, payload=$payload)"
}

/**
 * Limits pending-delivery recovery and confirmation polling.
 *
 * Attempt counts and the delivery lease must be positive. The polling interval may be zero.
 */
data class ManualGradePollingPolicy(
    val recoveryAttempts: Int = 8,
    val confirmationAttempts: Int = 40,
    val intervalMillis: Long = 250,
    val deliveryLeaseMillis: Long = 300_000,
) {
    init {
        require(recoveryAttempts > 0) { "manual grade recovery attempts must be positive" }
        require(confirmationAttempts > 0) { "manual grade confirmation attempts must be positive" }
        require(intervalMillis >= 0) { "manual grade polling interval must not be negative" }
        require(deliveryLeaseMillis > 0) { "manual grade delivery lease must be positive" }
    }
}

/**
 * Manual-grading configuration.
 *
 * [encryptionKeys] is ordered: the first key encrypts new capabilities and the remaining keys are
 * retired keys that may still decrypt outstanding ones.
 */
data class ManualGradingSettings(
    val registrationSecret: String,
    val encryptionKeys: List<String>,
    val callbackOrigins: Set<URI>,
    val connectTimeoutMillis: Long,
    val requestTimeoutMillis: Long,
    val socketTimeoutMillis: Long,
    val maxErrorBodyBytes: Int,
    val completedRetentionMillis: Long,
    val capabilityLifetimeMillis: Long,
) {
    override fun toString(): String =
        "ManualGradingSettings(registrationSecret=[redacted], encryptionKeys=[redacted], " +
            "callbackOrigins=$callbackOrigins, connectTimeoutMillis=$connectTimeoutMillis, " +
            "requestTimeoutMillis=$requestTimeoutMillis, socketTimeoutMillis=$socketTimeoutMillis, " +
            "maxErrorBodyBytes=$maxErrorBodyBytes, completedRetentionMillis=$completedRetentionMillis, " +
            "capabilityLifetimeMillis=$capabilityLifetimeMillis)"
}

sealed class ManualGradingException(
    message: String,
) : RuntimeException(message)

class ManualGradingCapabilityConflictException(
    message: String,
) : ManualGradingException(message)

class ManualGradingCapabilityExpiredException(
    message: String,
) : ManualGradingException(message)

/** Signals that a stored capability was encrypted with a key that is no longer configured. */
class ManualGradingEncryptionKeyException(
    message: String,
) : ManualGradingException(message)

open class ManualGradingDeliveryException(
    message: String,
) : ManualGradingException(message)

/**
 * Signals that the callback durably accepted the grade but A+ has not yet reported it as applied.
 *
 * Only an unchanged retry can resolve this state; it re-enters confirmation polling without a
 * second callback delivery.
 */
class ManualGradingConfirmationPendingException(
    message: String,
) : ManualGradingDeliveryException(message)

class ManualGradingCallbackRejectedException(
    message: String,
) : ManualGradingDeliveryException(message)

class ManualGradingSecretException : RuntimeException("invalid manual grading registration secret")

class ManualGradingDisabledException :
    RuntimeException(
        "manual grading is not configured; set MANUAL_GRADING_REGISTRATION_SECRET and MANUAL_GRADING_ENCRYPTION_KEY",
    )

internal fun URI.origin(): String {
    val normalizedScheme = scheme?.lowercase()
    require(normalizedScheme == "http" || normalizedScheme == "https") { "callback URL must use http or https" }
    require(!host.isNullOrBlank()) { "callback URL must have a host" }
    require(userInfo == null) { "callback URL must not contain user info" }
    require(port == -1 || port in 1..65_535) { "callback URL must have a valid port" }
    val effectivePort =
        if (port >= 0) {
            port
        } else if (normalizedScheme == "https") {
            443
        } else {
            80
        }
    return "$normalizedScheme://${host.lowercase()}:$effectivePort"
}
