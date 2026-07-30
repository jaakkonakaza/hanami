package fi.aalto.cs.hanami.concurrency

import com.github.benmanes.caffeine.cache.Cache
import com.github.benmanes.caffeine.cache.Caffeine
import com.github.benmanes.caffeine.cache.Ticker
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

/** Small Caffeine-backed set for bounded negative and failure caches. */
internal class ExpiringSet<K : Any>(
    ttlMillis: Long,
    maximumSize: Int,
    elapsedMillis: () -> Long = { System.nanoTime() / 1_000_000L },
    private val partitionsOf: (K) -> Iterable<Any> = { emptyList() },
) {
    private val partitionKeys = ConcurrentHashMap<Any, MutableSet<K>>()
    private val entries: Cache<K, Unit> =
        Caffeine
            .newBuilder()
            .maximumSize(maximumSize.toLong())
            .expireAfterWrite(Duration.ofMillis(ttlMillis))
            .ticker(Ticker { TimeUnit.MILLISECONDS.toNanos(elapsedMillis()) })
            .executor(DIRECT_EXECUTOR)
            .removalListener { key: K?, _: Unit?, _ ->
                if (key != null) untrack(key)
            }.build()

    init {
        require(ttlMillis > 0) { "expiring-set lifetime must be positive" }
        require(maximumSize > 0) { "expiring-set capacity must be positive" }
    }

    fun contains(key: K): Boolean = entries.getIfPresent(key) != null

    fun add(key: K) {
        track(key)
        entries.put(key, Unit)
    }

    fun remove(key: K) {
        entries.invalidate(key)
        untrack(key)
    }

    fun removeWhere(predicate: (K) -> Boolean) {
        entries.invalidateAll(entries.asMap().keys.filter(predicate))
    }

    fun removePartition(partition: Any) {
        val keys = partitionKeys.remove(partition)?.toSet() ?: return
        entries.invalidateAll(keys)
        keys.forEach(::untrack)
    }

    fun clear() {
        entries.invalidateAll()
        partitionKeys.clear()
    }

    private fun track(key: K) {
        partitionsOf(key).forEach { partition ->
            partitionKeys.computeIfAbsent(partition) { ConcurrentHashMap.newKeySet() }.add(key)
        }
    }

    private fun untrack(key: K) {
        partitionsOf(key).forEach { partition ->
            partitionKeys[partition]?.let { keys ->
                keys.remove(key)
                if (keys.isEmpty()) partitionKeys.remove(partition, keys)
            }
        }
    }

    private companion object {
        val DIRECT_EXECUTOR = Executor(Runnable::run)
    }
}
