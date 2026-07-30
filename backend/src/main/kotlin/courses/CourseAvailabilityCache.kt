package fi.aalto.cs.hanami.courses

import fi.aalto.cs.hanami.auth.AuthorizationScopeId
import fi.aalto.cs.hanami.auth.InvalidTokenException
import fi.aalto.cs.hanami.concurrency.CacheFreshness
import fi.aalto.cs.hanami.concurrency.ExpiringSet
import fi.aalto.cs.hanami.concurrency.StaleCachePolicy
import fi.aalto.cs.hanami.concurrency.StaleCacheRuntime
import fi.aalto.cs.hanami.concurrency.StaleWhileRevalidateCache
import kotlinx.coroutines.CancellationException
import org.slf4j.Logger
import org.slf4j.LoggerFactory

internal data class CourseAvailabilityPolicy(
    val freshForMillis: Long = 300_000,
    val maxAgeMillis: Long = 900_000,
    val failureTtlMillis: Long = 15_000,
    val maxEntries: Int = 10_000,
    val maxInFlight: Int = minOf(maxEntries, 64),
) {
    init {
        require(failureTtlMillis > 0) { "availability failure-cache TTL must be positive" }
    }
}

/** Caches successful token-scoped probes and briefly suppresses repeated failures. */
internal class CourseAvailabilityCache(
    private val policy: CourseAvailabilityPolicy = CourseAvailabilityPolicy(),
    private val runtime: StaleCacheRuntime = StaleCacheRuntime(),
) : AutoCloseable {
    private data class Key(
        val courseId: Long,
        val authorizationScope: AuthorizationScopeId,
    )

    private class UnavailableCourseException : RuntimeException()

    private val available =
        StaleWhileRevalidateCache<Key, Boolean>(
            policy =
                StaleCachePolicy(
                    freshForMillis = policy.freshForMillis,
                    maxAgeMillis = policy.maxAgeMillis,
                    maxEntries = policy.maxEntries,
                    foregroundConcurrency = policy.maxInFlight,
                ),
            runtime = runtime,
            partitionOf = Key::authorizationScope,
        )
    private val unavailable =
        ExpiringSet<Key>(
            ttlMillis = policy.failureTtlMillis,
            maximumSize = policy.maxEntries,
            elapsedMillis = runtime.clock.elapsedMillis,
            partitionsOf = { key -> listOf(key.authorizationScope) },
        )

    suspend fun available(
        source: CourseSource,
        courseId: Long,
        token: String,
    ): Boolean {
        val key = Key(courseId, AuthorizationScopeId.fromToken(token))
        if (available.peek(key) != null) return available.get(key) { probe(source, key, token) }.value
        if (isUnavailable(key)) return false
        return try {
            available.get(key) { probe(source, key, token) }.value
        } catch (_: UnavailableCourseException) {
            false
        }
    }

    fun cachedOrOptimistic(
        source: CourseSource,
        courseId: Long,
        token: String,
    ): Boolean {
        val key = Key(courseId, AuthorizationScopeId.fromToken(token))
        val cached = available.peek(key)
        if (cached?.freshness == CacheFreshness.FRESH) return true
        if (cached == null && isUnavailable(key)) return false
        available.refresh(key) { probe(source, key, token) }
        return true
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun probe(
        source: CourseSource,
        key: Key,
        token: String,
    ): Boolean =
        try {
            source.course(key.courseId, token)
            unavailable.remove(key)
            true
        } catch (error: CancellationException) {
            throw error
        } catch (error: InvalidTokenException) {
            available.invalidate(key, detachInFlight = false)
            throw error
        } catch (error: Exception) {
            logger.warn(
                "Availability probe for course {} failed: {}",
                key.courseId,
                error.javaClass.simpleName,
            )
            unavailable.add(key)
            throw UnavailableCourseException()
        }

    private fun isUnavailable(key: Key): Boolean = unavailable.contains(key)

    fun invalidate(courseId: Long) {
        available.invalidateWhere { it.courseId == courseId }
        unavailable.removeWhere { it.courseId == courseId }
    }

    fun invalidateAuthorizationScope(scope: AuthorizationScopeId) {
        available.invalidatePartition(scope)
        unavailable.removePartition(scope)
    }

    fun clear() {
        available.clear()
        unavailable.clear()
    }

    override fun close() {
        available.close()
        unavailable.clear()
    }

    private companion object {
        val logger: Logger = LoggerFactory.getLogger(CourseAvailabilityCache::class.java)
    }
}
