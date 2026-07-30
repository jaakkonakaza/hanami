package fi.aalto.cs.hanami.auth

import fi.aalto.cs.hanami.concurrency.cancelAndJoinScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.HexFormat
import kotlin.time.Duration.Companion.milliseconds

/**
 * Exchanges A+ tokens for opaque browser sessions and resolves those sessions on later requests.
 *
 * Persistent session state contains only a digest of the session ID and an authenticated encryption
 * of the A+ token. Resolution enforces idle and absolute expiry, revokes invalid upstream tokens,
 * and limits last-use writes to the configured interval.
 */
class FrontendSessionService internal constructor(
    private val repository: FrontendSessionRepository,
    private val sessions: SessionService,
    private val settings: FrontendSessionSettings,
    private val random: SecureRandom = SecureRandom(),
    private val clock: () -> Long = System::currentTimeMillis,
) : AutoCloseable {
    private val cipher = FrontendSessionCipher(settings.encryptionKeys, random)
    private val scope = CoroutineScope(SupervisorJob())

    init {
        scope.launch {
            while (isActive) {
                delay(settings.cleanupIntervalMillis.milliseconds)
                runCatching { cleanupExpiredSessions() }
                    .onFailure { error ->
                        if (error is CancellationException) throw error
                        logger.warn("Frontend session cleanup failed", error)
                    }
            }
        }
    }

    suspend fun create(
        token: String,
        replacedSessionId: String? = null,
    ): CreateFrontendSessionResponse {
        if (!settings.creationEnabled) throw FrontendSessionCreationDisabledException()
        val normalizedToken = token.trim()
        if (normalizedToken.isEmpty() || normalizedToken.toByteArray(StandardCharsets.UTF_8).size > MAX_TOKEN_BYTES) {
            throw InvalidTokenException()
        }
        val identity = sessions.identify(normalizedToken)
        val now = clock()
        val lifetime = lifetime(identity)
        val absoluteExpiry = now + lifetime.absoluteTimeoutMillis
        val sessionId = ByteArray(SESSION_ID_BYTES).also(random::nextBytes).let(Base64.getUrlEncoder().withoutPadding()::encodeToString)
        val digest = digest(sessionId)
        val replacedDigest =
            replacedSessionId
                ?.trim()
                ?.takeIf(SESSION_ID_PATTERN::matches)
                ?.let(::digest)
        val context = FrontendSessionCipherContext(digest, identity.userId, now, absoluteExpiry)
        repository.create(
            StoredFrontendSession(
                digest = digest,
                encryptedToken = cipher.encrypt(normalizedToken, settings.activeEncryptionKeyVersion, context),
                encryptionKeyVersion = settings.activeEncryptionKeyVersion,
                userId = identity.userId,
                createdAtMillis = now,
                lastUsedAtMillis = now,
                idleExpiresAtMillis = now + lifetime.idleTimeoutMillis,
                absoluteExpiresAtMillis = absoluteExpiry,
                revokedAtMillis = null,
            ),
            settings.maxActiveSessionsPerUser,
            replacedDigest,
        )
        return CreateFrontendSessionResponse(sessionId, absoluteExpiry)
    }

    suspend fun resolve(sessionId: String): ResolvedFrontendSession {
        val normalizedId = sessionId.trim()
        if (!SESSION_ID_PATTERN.matches(normalizedId)) throw InvalidFrontendSessionException()
        val digest = digest(normalizedId)
        val stored = repository.find(digest) ?: throw InvalidFrontendSessionException()
        val now = clock()
        if (stored.revokedAtMillis != null || stored.idleExpiresAtMillis <= now || stored.absoluteExpiresAtMillis <= now) {
            repository.revoke(digest, now)
            throw InvalidFrontendSessionException()
        }
        val context = FrontendSessionCipherContext(digest, stored.userId, stored.createdAtMillis, stored.absoluteExpiresAtMillis)
        val token =
            runCatching { cipher.decrypt(stored.encryptedToken, stored.encryptionKeyVersion, context) }.getOrElse { error ->
                logger.warn("Frontend session decryption failed", error)
                repository.revoke(digest, now)
                throw InvalidFrontendSessionException(error)
            }
        val identity =
            try {
                sessions.identify(token)
            } catch (error: InvalidTokenException) {
                repository.revoke(digest, now)
                throw InvalidFrontendSessionException(error)
            }
        if (identity.userId != stored.userId) {
            repository.revoke(digest, now)
            throw InvalidFrontendSessionException()
        }
        val lifetime = lifetime(identity)
        val effectiveIdleExpiry = minOf(stored.idleExpiresAtMillis, stored.lastUsedAtMillis + lifetime.idleTimeoutMillis)
        val effectiveAbsoluteExpiry = minOf(stored.absoluteExpiresAtMillis, stored.createdAtMillis + lifetime.absoluteTimeoutMillis)
        if (effectiveIdleExpiry <= now || effectiveAbsoluteExpiry <= now) {
            repository.revoke(digest, now)
            throw InvalidFrontendSessionException()
        }
        if (now - stored.lastUsedAtMillis >= settings.lastUseWriteIntervalMillis) {
            repository.touch(
                digest = digest,
                expectedLastUsedAtMillis = stored.lastUsedAtMillis,
                lastUsedAtMillis = now,
                idleExpiresAtMillis = minOf(now + lifetime.idleTimeoutMillis, effectiveAbsoluteExpiry),
            )
        }
        return ResolvedFrontendSession(token, identity)
    }

    suspend fun revoke(sessionId: String) {
        if (SESSION_ID_PATTERN.matches(sessionId)) {
            repository.revoke(digest(sessionId), clock())
        }
    }

    suspend fun revokeAllForUser(userId: Long) {
        repository.revokeAllForUser(userId, clock())
    }

    fun revokeAllForUserAsync(userId: Long) {
        scope.launch {
            runCatching { revokeAllForUser(userId) }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    logger.warn("Frontend session revocation failed for user {}", userId, error)
                }
        }
    }

    internal suspend fun cleanupExpiredSessions(): Int {
        val now = clock()
        var total = 0
        repeat(MAX_CLEANUP_BATCHES_PER_RUN) {
            val deleted = repository.deleteExpired(now, settings.cleanupBatchSize)
            total += deleted
            if (deleted < settings.cleanupBatchSize) return total
        }
        return total
    }

    fun verifyServiceSecret(candidate: String?) {
        if (candidate == null) throw MissingFrontendServiceCredentialException()
        val digest = MessageDigest.getInstance("SHA-256")
        val expected = digest.digest(settings.serviceSecret.toByteArray(StandardCharsets.UTF_8))
        val provided = digest.digest(candidate.toByteArray(StandardCharsets.UTF_8))
        if (!MessageDigest.isEqual(expected, provided)) {
            throw InvalidFrontendServiceCredentialException()
        }
    }

    override fun close() = scope.cancelAndJoinScope()

    private fun lifetime(identity: Identity): FrontendSessionLifetime =
        if (identity.teacherCourses.isNotEmpty() || identity.assistantCourses.isNotEmpty() || identity.staffCourses.isNotEmpty()) {
            FrontendSessionLifetime(settings.staffIdleTimeoutMillis, settings.staffAbsoluteTimeoutMillis)
        } else {
            FrontendSessionLifetime(settings.studentIdleTimeoutMillis, settings.studentAbsoluteTimeoutMillis)
        }

    private fun digest(value: String): String =
        HexFormat.of().formatHex(
            MessageDigest
                .getInstance("SHA-256")
                .digest(value.toByteArray(StandardCharsets.US_ASCII)),
        )

    private companion object {
        val logger: Logger = LoggerFactory.getLogger(FrontendSessionService::class.java)
        const val SESSION_ID_BYTES = 32
        const val MAX_TOKEN_BYTES = 4_096
        const val MAX_CLEANUP_BATCHES_PER_RUN = 10
        val SESSION_ID_PATTERN = Regex("[A-Za-z0-9_-]{43}")
    }
}

private data class FrontendSessionLifetime(
    val idleTimeoutMillis: Long,
    val absoluteTimeoutMillis: Long,
)
