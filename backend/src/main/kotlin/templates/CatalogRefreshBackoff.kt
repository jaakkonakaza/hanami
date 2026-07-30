package fi.aalto.cs.hanami.templates

import kotlin.math.min

/**
 * Bounded per-course retry state for template catalog refreshes.
 *
 * Entries use access order so active failing courses retain their exponential backoff while old,
 * inactive courses are the first ones pruned when the configured bound is reached.
 */
internal class CatalogRefreshBackoff(
    private val maxEntries: Int,
    private val maxFailureCount: Int,
    private val nowMillis: () -> Long,
    private val retryDelayMillis: (Int) -> Long,
) {
    private val failures =
        object : LinkedHashMap<Long, Failure>(INITIAL_CAPACITY, LOAD_FACTOR, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Failure>?): Boolean = size > maxEntries
        }

    init {
        require(maxEntries > 0) { "maxEntries must be positive" }
        require(maxFailureCount > 0) { "maxFailureCount must be positive" }
    }

    fun mayRetry(courseId: Long): Boolean =
        synchronized(failures) {
            (failures[courseId]?.retryAtMillis ?: Long.MIN_VALUE) <= nowMillis()
        }

    fun recordFailure(courseId: Long) {
        synchronized(failures) {
            val count = min((failures[courseId]?.count ?: 0) + 1, maxFailureCount)
            failures[courseId] = Failure(count, nowMillis() + retryDelayMillis(count))
        }
    }

    fun remove(courseId: Long) {
        synchronized(failures) {
            failures.remove(courseId)
        }
    }

    fun clear() {
        synchronized(failures) {
            failures.clear()
        }
    }

    private data class Failure(
        val count: Int,
        val retryAtMillis: Long,
    )

    private companion object {
        const val INITIAL_CAPACITY = 16
        const val LOAD_FACTOR = 0.75f
    }
}
