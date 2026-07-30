package fi.aalto.cs.hanami.submissions

import com.github.benmanes.caffeine.cache.Cache
import com.github.benmanes.caffeine.cache.Caffeine
import com.github.benmanes.caffeine.cache.Ticker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

internal class SubmissionCache<K : Any, T : Any>(
    private val maxBytes: Long,
    private val maxEntryBytes: Long,
    private val ttlMillis: Long,
    private val maxEntries: Int,
    private val weightOf: (K, T) -> Long,
    private val partitionsOf: (K) -> Iterable<Any> = { emptyList() },
    private val elapsedMillis: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private data class Entry<T>(
        val value: T,
        val evictionWeight: Int,
    )

    private data class Shared<T>(
        val deferred: Deferred<T>,
        val waiters: AtomicInteger = AtomicInteger(1),
    )

    private val entries: Cache<K, Entry<T>> = residentCache()
    private val inFlight = ConcurrentHashMap<K, Shared<T>>()
    private val partitionKeys = ConcurrentHashMap<Any, MutableSet<K>>()

    suspend fun coalesce(
        key: K,
        scope: CoroutineScope,
        load: suspend () -> T,
    ): T {
        get(key)?.let { return it }
        track(key)
        val shared =
            checkNotNull(
                inFlight.compute(key) { _, current ->
                    if (current != null) {
                        current.waiters.incrementAndGet()
                        current
                    } else {
                        val deferred = scope.async(start = CoroutineStart.LAZY) { load() }
                        Shared(deferred).also { created ->
                            deferred.invokeOnCompletion {
                                inFlight.remove(key, created)
                                if (entries.getIfPresent(key) == null) untrack(key)
                            }
                        }
                    }
                },
            ) { "submission load registration unexpectedly returned null" }
        shared.deferred.start()
        return try {
            shared.deferred.await()
        } finally {
            if (shared.waiters.decrementAndGet() == 0 && !shared.deferred.isCompleted) {
                shared.deferred.cancel()
            }
        }
    }

    fun get(key: K): T? = entries.getIfPresent(key)?.value

    fun store(
        key: K,
        value: T,
    ) {
        val weight = weightOf(key, value)
        require(weight > 0) { "cache entry weight must be positive" }
        val cacheDisabled = maxBytes <= 0 || maxEntryBytes <= 0 || ttlMillis <= 0 || maxEntries <= 0
        val entryRejected = weight > maxBytes || weight > maxEntryBytes || weight > Int.MAX_VALUE
        if (cacheDisabled || entryRejected) return
        track(key)
        val countFloor =
            maxBytes / maxEntries +
                if (maxBytes % maxEntries == 0L) 0L else 1L
        entries.put(
            key,
            Entry(
                value = value,
                evictionWeight = maxOf(weight, countFloor).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            ),
        )
        entries.cleanUp()
    }

    @Synchronized
    fun clear() {
        entries.invalidateAll()
        inFlight.values.forEach { it.deferred.cancel() }
        inFlight.clear()
        partitionKeys.clear()
    }

    @Synchronized
    fun invalidateWhere(predicate: (K) -> Boolean) {
        entries.invalidateAll(entries.asMap().keys.filter(predicate))
        inFlight.entries.removeIf { (key, shared) ->
            if (!predicate(key)) return@removeIf false
            shared.deferred.cancel()
            true
        }
    }

    @Synchronized
    fun invalidatePartition(partition: Any) {
        val keys = partitionKeys.remove(partition)?.toSet() ?: return
        keys.forEach { key ->
            entries.invalidate(key)
            inFlight.remove(key)?.deferred?.cancel()
            untrack(key)
        }
    }

    private fun residentCache(): Cache<K, Entry<T>> {
        val builder =
            Caffeine
                .newBuilder()
                .ticker(Ticker { TimeUnit.MILLISECONDS.toNanos(elapsedMillis()) })
                .expireAfterWrite(Duration.ofMillis(ttlMillis.coerceAtLeast(0)))
                .executor(DIRECT_EXECUTOR)
                .removalListener { key: K?, _: Entry<T>?, _ ->
                    if (key != null && !inFlight.containsKey(key)) untrack(key)
                }
        if (maxBytes > 0 && maxEntries > 0) {
            builder
                .maximumWeight(maxBytes)
                .weigher { _: K, entry: Entry<T> -> entry.evictionWeight }
        } else {
            builder.maximumSize(0)
        }
        return builder.build()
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
