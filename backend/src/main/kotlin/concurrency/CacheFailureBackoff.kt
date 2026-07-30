package fi.aalto.cs.hanami.concurrency

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.min
import kotlin.random.Random

/** Bounded retry state kept separately from Caffeine's resident entries. */
internal class CacheFailureBackoff<K : Any>(
    private val maximumOrphans: Int,
    private val elapsedMillis: () -> Long,
    private val retryDelayMillis: (Int) -> Long,
    private val onFailure: () -> Unit,
) {
    private data class Failure(
        val count: Int,
        val retryAtMillis: Long,
    )

    private val failures = ConcurrentHashMap<K, Failure>()
    private val orphanOrder = LinkedHashSet<K>()

    val size: Int
        get() = failures.size

    fun isBackingOff(key: K): Boolean = failures[key]?.retryAtMillis?.let { it > elapsedMillis() } == true

    @Synchronized
    fun record(
        key: K,
        orphan: Boolean,
    ) {
        val count = min((failures[key]?.count ?: 0) + 1, MAX_RETRY_EXPONENT)
        failures[key] = Failure(count, elapsedMillis() + retryDelayMillis(count))
        orphanOrder.remove(key)
        if (orphan) {
            orphanOrder.add(key)
            trimOrphans()
        }
        onFailure()
    }

    @Synchronized
    fun residentEvicted(key: K) {
        if (!failures.containsKey(key)) return
        orphanOrder.remove(key)
        orphanOrder.add(key)
        trimOrphans()
    }

    @Synchronized
    fun remove(key: K) {
        orphanOrder.remove(key)
        failures.remove(key)
    }

    fun keys(): Set<K> = failures.keys

    @Synchronized
    fun clear() {
        failures.clear()
        orphanOrder.clear()
    }

    private fun trimOrphans() {
        while (orphanOrder.size > maximumOrphans) {
            val oldest = orphanOrder.firstOrNull() ?: return
            orphanOrder.remove(oldest)
            failures.remove(oldest)
        }
    }
}

private const val MAX_RETRY_EXPONENT = 6

internal fun defaultStaleCacheRetryDelayMillis(failureCount: Int): Long {
    val exponent = (failureCount - 1).coerceIn(0, MAX_RETRY_EXPONENT)
    val base = min(30_000L shl exponent, 15 * 60_000L)
    return min(base + Random.nextLong(0, base / 5 + 1), 15 * 60_000L)
}
