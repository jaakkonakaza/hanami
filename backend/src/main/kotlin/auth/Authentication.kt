package fi.aalto.cs.hanami.auth

import fi.aalto.cs.hanami.concurrency.CacheEventListener
import fi.aalto.cs.hanami.concurrency.ExpiringSet
import fi.aalto.cs.hanami.concurrency.StaleCacheClock
import fi.aalto.cs.hanami.concurrency.StaleCachePolicy
import fi.aalto.cs.hanami.concurrency.StaleCacheRuntime
import fi.aalto.cs.hanami.concurrency.StaleRefreshQueue
import fi.aalto.cs.hanami.concurrency.StaleWhileRevalidateCache
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

enum class Role { NONE, STUDENT, ASSISTANT, TEACHER }

class MissingTokenException : RuntimeException("Missing Authorization token")

class InvalidTokenException : RuntimeException("A+ rejected the token")

class ForbiddenException(
    courseId: Long,
    role: Role,
) : RuntimeException("Role $role is not sufficient for course $courseId")

data class Identity(
    val userId: Long,
    val username: String,
    val fullName: String?,
    val email: String?,
    val teacherCourses: Set<Long>,
    val teacherCourseDetails: Map<Long, CourseReference> = emptyMap(),
    val assistantCourses: Set<Long>,
    val staffCourses: Set<Long>,
    val enrolledCourses: Set<Long>,
) {
    fun roleFor(courseId: Long): Role =
        when (courseId) {
            in teacherCourses -> Role.TEACHER
            in assistantCourses -> Role.ASSISTANT
            in staffCourses -> Role.ASSISTANT
            in enrolledCourses -> Role.STUDENT
            else -> Role.NONE
        }
}

internal data class TokenCacheCapacity(
    val maxEntries: Int = 10_000,
    val maxBytes: Long = 64L * 1024 * 1024,
    val maxInFlight: Int = minOf(maxEntries, 64),
) {
    init {
        require(maxEntries > 0) { "authentication cache entry limit must be positive" }
        require(maxBytes > 0) { "authentication cache byte limit must be positive" }
        require(maxInFlight > 0) { "authentication concurrent lookup limit must be positive" }
    }
}

internal data class TokenServiceSettings(
    val freshForMillis: Long = 300_000,
    val maxAgeMillis: Long = 900_000,
    val negativeTtlMillis: Long = 30_000,
    val capacity: TokenCacheCapacity = TokenCacheCapacity(),
) {
    init {
        require(negativeTtlMillis > 0) { "authentication negative-cache TTL must be positive" }
    }
}

internal data class TokenServiceRuntime(
    val clock: StaleCacheClock = StaleCacheClock(),
    val cacheEvents: (String) -> Unit = {},
    val cacheQueueDepth: (Int) -> Unit = {},
    val refreshQueue: StaleRefreshQueue? = null,
)

class TokenService internal constructor(
    private val identities: IdentitySource,
    private val settings: TokenServiceSettings = TokenServiceSettings(),
    private val runtime: TokenServiceRuntime = TokenServiceRuntime(),
) : AutoCloseable {
    private val cache =
        StaleWhileRevalidateCache<AuthorizationScopeId, Identity>(
            policy =
                StaleCachePolicy(
                    freshForMillis = settings.freshForMillis,
                    maxAgeMillis = settings.maxAgeMillis,
                    maxEntries = settings.capacity.maxEntries,
                    maxWeight = settings.capacity.maxBytes,
                    weigh = Identity::retainedWeightBytes,
                    foregroundConcurrency = settings.capacity.maxInFlight,
                ),
            runtime =
                StaleCacheRuntime(
                    clock = runtime.clock,
                    events = CacheEventListener(runtime.cacheEvents),
                    queueDepthChanged = runtime.cacheQueueDepth,
                    sharedRefreshQueue = runtime.refreshQueue,
                ),
        )
    private val rejected =
        ExpiringSet<AuthorizationScopeId>(
            ttlMillis = settings.negativeTtlMillis,
            maximumSize = settings.capacity.maxEntries,
            elapsedMillis = runtime.clock.elapsedMillis,
        )
    private val tokenGenerations = ConcurrentHashMap<AuthorizationScopeId, AtomicLong>()
    private val lookupCounts = ConcurrentHashMap<AuthorizationScopeId, AtomicInteger>()

    suspend fun identify(token: String): Identity {
        val key = AuthorizationScopeId.fromToken(token)
        if (rejected.contains(key)) throw InvalidTokenException()
        val generationAtStart = beginLookup(key)
        try {
            return cache
                .getRevalidated(key, { it !is InvalidTokenException }) {
                    try {
                        identities.currentIdentity(token).validated()
                    } catch (error: InvalidTokenException) {
                        cache.invalidate(key, detachInFlight = false)
                        if (tokenGeneration(key) == generationAtStart) {
                            rejected.add(key)
                        }
                        throw error
                    }
                }.value
        } finally {
            endLookup(key)
        }
    }

    suspend fun roleFor(
        token: String,
        courseId: Long,
    ): Role = identify(token).roleFor(courseId)

    fun evict(token: String): Identity? {
        val key = AuthorizationScopeId.fromToken(token)
        val identity = cache.peek(key)?.value
        tokenGenerations.computeIfAbsent(key) { AtomicLong() }.incrementAndGet()
        cache.invalidate(key)
        rejected.remove(key)
        if (!lookupCounts.containsKey(key)) tokenGenerations.remove(key)
        return identity
    }

    fun reject(token: String): Identity? {
        val identity = evict(token)
        val key = AuthorizationScopeId.fromToken(token)
        rejected.add(key)
        return identity
    }

    override fun close() {
        cache.close()
        rejected.clear()
        lookupCounts.clear()
        tokenGenerations.clear()
    }

    @Synchronized
    private fun beginLookup(key: AuthorizationScopeId): Long {
        lookupCounts.computeIfAbsent(key) { AtomicInteger() }.incrementAndGet()
        return tokenGeneration(key)
    }

    @Synchronized
    private fun endLookup(key: AuthorizationScopeId) {
        val count = lookupCounts[key] ?: return
        if (count.decrementAndGet() <= 0) {
            lookupCounts.remove(key, count)
            tokenGenerations.remove(key)
        }
    }

    private fun tokenGeneration(key: AuthorizationScopeId): Long = tokenGenerations[key]?.get() ?: 0
}
