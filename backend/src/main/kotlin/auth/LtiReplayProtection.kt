package fi.aalto.cs.hanami.auth

import fi.aalto.cs.hanami.encoding.LengthPrefixedFields
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.HexFormat
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds

@Serializable
data class ConsumeLtiNonceRequest(
    val consumerKey: String,
    val nonce: String,
    val timestampSeconds: Long,
)

class InvalidLtiNonceException : RuntimeException("Invalid LTI nonce")

class ReplayedLtiNonceException : RuntimeException("LTI nonce has already been used")

/**
 * Accepts each LTI consumer-key and nonce pair once within the configured timestamp window.
 *
 * The repository stores a digest of the pair until every valid replay time has passed.
 */
class LtiReplayProtectionService internal constructor(
    private val repository: LtiNonceRepository,
    private val timestampWindowMillis: Long = DEFAULT_TIMESTAMP_WINDOW_MILLIS,
    cleanupIntervalMillis: Long = DEFAULT_CLEANUP_INTERVAL_MILLIS,
    private val cleanupBatchSize: Int = DEFAULT_CLEANUP_BATCH_SIZE,
    private val clock: () -> Long = System::currentTimeMillis,
) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob())

    init {
        require(timestampWindowMillis > 0)
        require(cleanupIntervalMillis > 0)
        require(cleanupBatchSize > 0)
    }

    private val cleanupJob =
        scope.launch {
            while (isActive) {
                delay(cleanupIntervalMillis.milliseconds)
                runCatching { repository.deleteExpired(clock(), cleanupBatchSize) }
                    .onFailure { error ->
                        if (error is CancellationException) throw error
                        logger.warn("LTI nonce cleanup failed", error)
                    }
            }
        }

    suspend fun consume(request: ConsumeLtiNonceRequest) {
        val consumerKeyBytes = request.consumerKey.toByteArray(StandardCharsets.UTF_8)
        val nonceBytes = request.nonce.toByteArray(StandardCharsets.UTF_8)
        if (
            consumerKeyBytes.isEmpty() ||
            consumerKeyBytes.size > MAX_CONSUMER_KEY_BYTES ||
            nonceBytes.isEmpty() ||
            nonceBytes.size > MAX_NONCE_BYTES
        ) {
            throw InvalidLtiNonceException()
        }
        val timestampMillis =
            runCatching { Math.multiplyExact(request.timestampSeconds, 1_000L) }
                .getOrElse { throw InvalidLtiNonceException() }
        val now = clock()
        val difference = runCatching { Math.subtractExact(now, timestampMillis) }.getOrElse { Long.MAX_VALUE }
        if (difference == Long.MIN_VALUE || abs(difference) > timestampWindowMillis) throw InvalidLtiNonceException()
        val expiry = expiryAfterReplayWindow(timestampMillis)
        val consumed = repository.consume(digest(consumerKeyBytes, nonceBytes), expiry)
        if (!consumed) throw ReplayedLtiNonceException()
    }

    override fun close() {
        cleanupJob.cancel()
        runBlocking { cleanupJob.join() }
        scope.cancel()
    }

    private fun digest(
        consumerKey: ByteArray,
        nonce: ByteArray,
    ): String =
        HexFormat.of().formatHex(
            MessageDigest
                .getInstance("SHA-256")
                .digest(
                    LengthPrefixedFields.encode(
                        LTI_REPLAY_NONCE_DOMAIN,
                        consumerKey,
                        nonce,
                    ),
                ),
        )

    private fun expiryAfterReplayWindow(timestampMillis: Long): Long {
        val lastAcceptedMillis = saturatingAdd(timestampMillis, timestampWindowMillis)
        return saturatingAdd(lastAcceptedMillis, 1)
    }

    private fun saturatingAdd(
        value: Long,
        increment: Long,
    ): Long =
        try {
            Math.addExact(value, increment)
        } catch (_: ArithmeticException) {
            Long.MAX_VALUE
        }

    private companion object {
        val logger: Logger = LoggerFactory.getLogger(LtiReplayProtectionService::class.java)
        const val MAX_CONSUMER_KEY_BYTES = 512
        const val MAX_NONCE_BYTES = 512
        const val DEFAULT_TIMESTAMP_WINDOW_MILLIS = 5 * 60 * 1_000L
        const val DEFAULT_CLEANUP_INTERVAL_MILLIS = 5 * 60 * 1_000L
        const val DEFAULT_CLEANUP_BATCH_SIZE = 1_000
        const val LTI_REPLAY_NONCE_DOMAIN = "lti-replay-nonce/v1"
    }
}
