package fi.aalto.cs.hanami.concurrency

import com.github.benmanes.caffeine.cache.RemovalCause
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.Semaphore
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

internal enum class CacheFreshness {
    FRESH,
    STALE,
}

internal enum class CacheDisposition {
    HIT,
    MISS,
    STALE,
}

internal data class CachedValue<T : Any>(
    val value: T,
    val fetchedAtMillis: Long,
    val freshness: CacheFreshness,
    val refreshing: Boolean,
    val disposition: CacheDisposition,
)

internal fun interface CacheEventListener {
    fun record(event: String)
}

internal data class StaleCacheClock(
    val elapsedMillis: () -> Long = { System.nanoTime() / 1_000_000 },
    val epochMillis: () -> Long = System::currentTimeMillis,
)

internal data class StaleCachePolicy<V : Any>(
    val freshForMillis: Long,
    val maxAgeMillis: Long,
    val maxEntries: Int,
    val maxWeight: Long = Long.MAX_VALUE,
    val weigh: (V) -> Long = { 1L },
    val foregroundConcurrency: Int = 64,
    val refreshConcurrency: Int = 4,
    val refreshQueueCapacity: Int = 256,
)

internal data class StaleCacheRuntime(
    val sharedRefreshQueue: StaleRefreshQueue? = null,
    val clock: StaleCacheClock = StaleCacheClock(),
    val retryDelayMillis: (Int) -> Long = ::defaultStaleCacheRetryDelayMillis,
    val events: CacheEventListener = CacheEventListener {},
    val queueDepthChanged: (Int) -> Unit = {},
    val dispatcher: CoroutineDispatcher = Dispatchers.Default,
)

/**
 * Caffeine-backed two-lifetime cache.
 *
 * Caffeine owns resident entries, monotonic expiration, weighted admission, eviction, and
 * coalescing of foreground misses. This adapter retains the Hanami-specific policy: a fresh
 * lifetime, stale-while-revalidate delivery, bounded coroutine refresh admission, retry backoff,
 * and explicit invalidation that must beat older in-flight work.
 */
@Suppress("LargeClass", "TooManyFunctions")
internal class StaleWhileRevalidateCache<K : Any, V : Any>(
    private val policy: StaleCachePolicy<V>,
    private val runtime: StaleCacheRuntime = StaleCacheRuntime(),
    private val onInstalled: (K, V) -> Unit = { _, _ -> },
    private val partitionOf: ((K) -> Any)? = null,
) : AutoCloseable {
    private data class Entry<V : Any>(
        val value: V,
        val fetchedAtMillis: Long,
        val storedAtElapsedMillis: Long,
        val evictionWeight: Int,
        val cacheable: Boolean,
    )

    private enum class RefreshMode {
        STALE,
        EXPLICIT,
        PRELOAD,
    }

    private data class Inspected<K : Any, V : Any>(
        val future: CompletableFuture<Entry<V>>,
        val cached: CachedValue<V>,
    )

    private data class MissingLookupState(
        var generation: Long = 0,
        var active: Int = 0,
    )

    init {
        require(policy.freshForMillis > 0) { "cache fresh lifetime must be positive" }
        require(policy.maxAgeMillis >= policy.freshForMillis) {
            "cache maximum age must not be shorter than its fresh lifetime"
        }
        require(policy.maxEntries > 0) { "cache entry limit must be positive" }
        require(policy.maxWeight > 0) { "cache weight limit must be positive" }
        require(policy.foregroundConcurrency > 0) { "cache foreground concurrency must be positive" }
        require(policy.refreshConcurrency > 0) { "cache refresh concurrency must be positive" }
        require(policy.refreshQueueCapacity > 0) { "cache refresh queue capacity must be positive" }
    }

    private val scope = CoroutineScope(SupervisorJob() + runtime.dispatcher)
    private val foregroundAdmission = Semaphore(minOf(policy.foregroundConcurrency, policy.maxEntries))
    private val revalidations = CaffeineLoadRegistry<K, Entry<V>>(policy.maxEntries)
    private val backoff =
        CacheFailureBackoff<K>(
            maximumOrphans = policy.maxEntries,
            elapsedMillis = runtime.clock.elapsedMillis,
            retryDelayMillis = runtime.retryDelayMillis,
            onFailure = { runtime.events.record("refresh_failed") },
        )
    private val entries = residentCache()
    private val refreshQueue =
        runtime.sharedRefreshQueue
            ?: StaleRefreshQueue(
                concurrency = policy.refreshConcurrency,
                capacity = policy.refreshQueueCapacity,
                queueDepthChanged = runtime.queueDepthChanged,
                dispatcher = runtime.dispatcher,
            )
    private val ownsRefreshQueue = runtime.sharedRefreshQueue == null
    private val ownerId = nextOwnerId.incrementAndGet()
    private val partitionKeys = ConcurrentHashMap<Any, MutableSet<K>>()
    private val refreshPlaceholders = ConcurrentHashMap<K, CompletableFuture<Entry<V>>>()
    private val missingLookupStates = mutableMapOf<K, MissingLookupState>()

    internal val failureCount: Int
        get() = backoff.size

    internal val residentCount: Long
        get() = entries.residentCount

    suspend fun get(
        key: K,
        load: suspend () -> V,
    ): CachedValue<V> {
        lookup(key, load)?.let { return it }
        runtime.events.record("miss")
        val loaded = loadMissing(key, load).awaitShared()
        return inspect(key)?.cached?.withDisposition(CacheDisposition.MISS)
            ?: loaded.asCached(CacheDisposition.MISS)
    }

    @Suppress("SwallowedException", "TooGenericExceptionCaught")
    suspend fun getRevalidated(
        key: K,
        useStaleOnFailure: (Throwable) -> Boolean,
        load: suspend () -> V,
    ): CachedValue<V> {
        val inspected = inspect(key)
        recordLookup(inspected?.cached)
        if (inspected?.cached?.freshness == CacheFreshness.FRESH) return inspected.cached
        if (inspected != null && backoff.isBackingOff(key)) {
            return inspected.cached
        }
        if (inspected == null) {
            val loaded = loadMissing(key, load).awaitShared()
            return inspect(key)?.cached?.withDisposition(CacheDisposition.MISS)
                ?: loaded.asCached(CacheDisposition.MISS)
        }

        return try {
            val loaded = loadRevalidation(key, inspected.future, load).awaitShared()
            if (installReplacement(key, inspected.future, loaded)) {
                inspect(key)?.cached ?: loaded.asCached(CacheDisposition.MISS)
            } else {
                val current = inspect(key)
                if (current != null && current.future !== inspected.future) {
                    current.cached
                } else {
                    entries.remove(key, inspected.future)
                    loaded.asCached(CacheDisposition.MISS)
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            val cause = error.unwrapCompletion()
            val fallback = inspect(key)
            if (fallback == null || fallback.future !== inspected.future || !useStaleOnFailure(cause)) throw cause
            fallback.cached
        }
    }

    fun peek(key: K): CachedValue<V>? = inspect(key)?.cached

    fun refresh(
        key: K,
        load: suspend () -> V,
    ): Boolean = enqueue(key, RefreshMode.EXPLICIT, load)

    fun preload(
        key: K,
        load: suspend () -> V,
    ): Boolean = inspect(key) == null && enqueue(key, RefreshMode.PRELOAD, load)

    fun put(
        key: K,
        value: V,
    ) {
        val entry = entry(value)
        if (!entry.cacheable) return
        entries.put(key, CompletableFuture.completedFuture(entry))
        backoff.remove(key)
    }

    @Synchronized
    fun invalidate(
        key: K,
        detachInFlight: Boolean = true,
    ) {
        missingLookupStates[key]?.let { it.generation += 1 }
        val resident = entries[key]
        if (resident != null) {
            if (detachInFlight || resident.isDone) {
                entries.remove(key, resident)
            } else {
                entries.discardWhenComplete(key, resident)
            }
        }
        refreshPlaceholders.remove(key)?.cancel(false)
        if (detachInFlight) revalidations.remove(key)
        backoff.remove(key)
    }

    @Synchronized
    fun invalidateWhere(predicate: (K) -> Boolean) {
        knownKeys().filter(predicate).toSet().forEach(::invalidate)
    }

    fun invalidatePartition(partition: Any) {
        partitionKeys.remove(partition)?.toSet()?.forEach(::invalidate)
    }

    fun invalidateEntriesWhere(predicate: (K, V) -> Boolean) {
        entries
            .completedEntries()
            .map { (key, entry) -> key to entry.value }
            .filter { (key, value) -> predicate(key, value) }
            .forEach { (key) -> invalidate(key) }
    }

    @Synchronized
    fun clear() {
        missingLookupStates.values.forEach { it.generation += 1 }
        revalidations.clear()
        refreshPlaceholders.values.toList().forEach { it.cancel(false) }
        refreshPlaceholders.clear()
        entries.clear()
        backoff.clear()
        partitionKeys.clear()
    }

    private fun residentCache() =
        CaffeineAsyncStore<K, Entry<V>>(
            maxAgeMillis = policy.maxAgeMillis,
            maxEntries = policy.maxEntries,
            maxWeight = policy.maxWeight,
            elapsedMillis = runtime.clock.elapsedMillis,
            weight = Entry<V>::evictionWeight,
            onEviction = { key, cause ->
                residentEvicted(key)
                if (cause == RemovalCause.SIZE) runtime.events.record("evicted_capacity")
            },
            onStored = { key, entry ->
                if (entry.cacheable) onInstalled(key, entry.value)
            },
            onPresent = ::trackPartition,
            onAbsent = ::untrackPartition,
        )

    private fun inspect(key: K): Inspected<K, V>? {
        val future = entries[key] ?: return null
        val entry = future.completedValue() ?: return null
        if (!entry.cacheable) {
            entries.remove(key, future)
            return null
        }
        val age = runtime.clock.elapsedMillis() - entry.storedAtElapsedMillis
        if (age !in 0..<policy.maxAgeMillis) {
            entries.remove(key, future)
            return null
        }
        entries.ensureStored(key, future, entry)
        val freshness = if (age < policy.freshForMillis) CacheFreshness.FRESH else CacheFreshness.STALE
        return Inspected(
            future = future,
            cached =
                CachedValue(
                    value = entry.value,
                    fetchedAtMillis = entry.fetchedAtMillis,
                    freshness = freshness,
                    refreshing = refreshQueue.contains(ownerId, key),
                    disposition = if (freshness == CacheFreshness.FRESH) CacheDisposition.HIT else CacheDisposition.STALE,
                ),
        )
    }

    private fun lookup(
        key: K,
        load: suspend () -> V,
    ): CachedValue<V>? {
        val inspected = inspect(key) ?: return null
        recordLookup(inspected.cached)
        if (inspected.cached.freshness == CacheFreshness.FRESH) return inspected.cached
        val refreshing = enqueue(key, RefreshMode.STALE, load)
        return inspected.cached.copy(refreshing = refreshing || refreshQueue.contains(ownerId, key))
    }

    private fun recordLookup(cached: CachedValue<V>?) {
        runtime.events.record(
            when (cached?.freshness) {
                CacheFreshness.FRESH -> "hit"
                CacheFreshness.STALE -> "stale"
                null -> "miss"
            },
        )
    }

    private suspend fun loadMissing(
        key: K,
        load: suspend () -> V,
    ): CompletableFuture<Entry<V>> {
        entries[key]?.let { return it }
        val generation = beginMissingLookup(key)
        var completionOwnsLookup = false
        var releasePermit = true
        try {
            foregroundAdmission.acquire()
            val registered = registerMissing(key, load)
            if (registered.created) {
                registered.future.whenComplete { _, _ -> foregroundAdmission.release() }
                releasePermit = false
            }
            val future = registered.future
            if (!isCurrentMissingLookup(key, generation)) {
                entries.remove(key, future)
            }
            future.whenComplete { loaded, _ ->
                try {
                    if (loaded != null) {
                        if (!loaded.cacheable || !isCurrentMissingLookup(key, generation)) {
                            entries.remove(key, future)
                        }
                        if (entries[key] === future) backoff.remove(key)
                    }
                } finally {
                    endMissingLookup(key)
                }
            }
            completionOwnsLookup = true
            return future
        } finally {
            if (releasePermit) foregroundAdmission.release()
            if (!completionOwnsLookup) endMissingLookup(key)
        }
    }

    @Suppress("RethrowCaughtException", "TooGenericExceptionCaught")
    private suspend fun loadRevalidation(
        key: K,
        expected: CompletableFuture<Entry<V>>,
        load: suspend () -> V,
    ): CompletableFuture<Entry<V>> {
        foregroundAdmission.acquire()
        var releasePermit = true
        try {
            val registered =
                revalidations.getOrStart(key) {
                    scope.lazyFuture {
                        try {
                            entry(load())
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            recordFailure(key, expected)
                            throw error
                        }
                    }
                }
            if (registered.created) {
                registered.future.whenComplete { _, _ -> foregroundAdmission.release() }
                releasePermit = false
            }
            return registered.future
        } finally {
            if (releasePermit) foregroundAdmission.release()
        }
    }

    @Synchronized
    private fun enqueue(
        key: K,
        mode: RefreshMode,
        load: suspend () -> V,
    ): Boolean {
        if (backoff.isBackingOff(key)) return false
        val current = entries[key]
        if (mode == RefreshMode.PRELOAD && current != null) return false
        val placeholder =
            if (current == null) {
                CompletableFuture<Entry<V>>().also { candidate ->
                    if (refreshPlaceholders.putIfAbsent(key, candidate) != null) return false
                }
            } else {
                null
            }
        val expected = current ?: checkNotNull(placeholder)
        if (refreshQueue.enqueue(ownerId, key, scope) { refreshQueued(key, expected, placeholder != null, mode, load) }) {
            runtime.events.record("refresh_queued")
            return true
        }
        if (placeholder != null) {
            if (refreshPlaceholders.remove(key, placeholder)) placeholder.cancel(false)
        }
        runtime.events.record("refresh_dropped")
        return false
    }

    @Suppress("RethrowCaughtException", "TooGenericExceptionCaught")
    private suspend fun refreshQueued(
        key: K,
        expected: CompletableFuture<Entry<V>>,
        placeholder: Boolean,
        mode: RefreshMode,
        load: suspend () -> V,
    ) {
        try {
            runtime.events.record("refresh_running")
            val before = inspect(key)
            val current =
                if (placeholder) {
                    refreshPlaceholders[key]
                } else {
                    entries[key]
                }
            if (current !== expected) {
                if (placeholder) expected.cancel(false)
                return
            }
            if (mode == RefreshMode.STALE && before?.cached?.freshness == CacheFreshness.FRESH) return
            try {
                val loaded = entry(load())
                if (installRefreshResult(key, expected, placeholder, loaded)) {
                    runtime.events.record("refresh_succeeded")
                }
            } catch (error: CancellationException) {
                if (placeholder) expected.cancel(false)
                throw error
            } catch (error: Exception) {
                val stillCurrent =
                    if (placeholder) {
                        refreshPlaceholders[key] === expected
                    } else {
                        entries[key] === expected
                    }
                if (stillCurrent) {
                    recordFailure(key, expected, forceOrphan = placeholder)
                }
                if (placeholder) expected.completeExceptionally(error)
            }
        } finally {
            if (placeholder) refreshPlaceholders.remove(key, expected)
        }
    }

    private fun installRefreshResult(
        key: K,
        expected: CompletableFuture<Entry<V>>,
        placeholder: Boolean,
        loaded: Entry<V>,
    ): Boolean {
        if (placeholder) {
            if (refreshPlaceholders[key] !== expected) {
                expected.complete(loaded)
                return false
            }
            val installed = loaded.cacheable && entries.putIfAbsent(key, expected)
            expected.complete(loaded)
            if (installed) backoff.remove(key)
            return installed
        }
        val installed = installReplacement(key, expected, loaded)
        if (!installed && !loaded.cacheable) entries.remove(key, expected)
        return installed
    }

    private fun installReplacement(
        key: K,
        expected: CompletableFuture<Entry<V>>?,
        loaded: Entry<V>,
    ): Boolean {
        if (!loaded.cacheable) return false
        val replacement = CompletableFuture.completedFuture(loaded)
        val installed =
            if (expected == null) {
                entries.putIfAbsent(key, replacement)
            } else {
                entries.replace(key, expected, replacement)
            }
        if (installed) backoff.remove(key)
        return installed
    }

    @Synchronized
    private fun recordFailure(
        key: K,
        expected: CompletableFuture<Entry<V>>?,
        forceOrphan: Boolean = false,
    ) {
        val current = entries[key]
        if (expected == null) {
            if (current != null || refreshPlaceholders.containsKey(key)) return
        } else if (current !== expected && refreshPlaceholders[key] !== expected) {
            return
        }
        backoff.record(key, orphan = current == null || forceOrphan)
    }

    private fun entry(value: V): Entry<V> {
        val weighted = policy.maxWeight != Long.MAX_VALUE
        val actualWeight = if (weighted) policy.weigh(value) else 1L
        val cacheable =
            !weighted ||
                (
                    actualWeight > 0 &&
                        actualWeight <= policy.maxWeight &&
                        actualWeight <= Int.MAX_VALUE
                )
        if (!cacheable) runtime.events.record("rejected_weight")
        val countFloor =
            if (weighted) {
                policy.maxWeight / policy.maxEntries +
                    if (policy.maxWeight % policy.maxEntries == 0L) 0L else 1L
            } else {
                1L
            }
        val evictionWeight =
            if (cacheable) {
                maxOf(actualWeight, countFloor).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            } else {
                1
            }
        return Entry(
            value = value,
            fetchedAtMillis = runtime.clock.epochMillis(),
            storedAtElapsedMillis = runtime.clock.elapsedMillis(),
            evictionWeight = evictionWeight,
            cacheable = cacheable,
        )
    }

    private fun residentEvicted(key: K) {
        backoff.residentEvicted(key)
    }

    private fun knownKeys(): Set<K> =
        buildSet {
            addAll(entries.keys())
            addAll(refreshPlaceholders.keys)
            addAll(revalidations.keys())
            addAll(backoff.keys())
        }

    override fun close() {
        scope.cancelAndJoinScope()
        if (ownsRefreshQueue) refreshQueue.close()
        synchronized(this) {
            missingLookupStates.values.forEach { it.generation += 1 }
            revalidations.clear()
            refreshPlaceholders.values.toList().forEach { it.cancel(false) }
            refreshPlaceholders.clear()
            entries.clear()
            backoff.clear()
            partitionKeys.clear()
            missingLookupStates.clear()
        }
    }

    private fun Entry<V>.asCached(disposition: CacheDisposition): CachedValue<V> =
        CachedValue(
            value = value,
            fetchedAtMillis = fetchedAtMillis,
            freshness = CacheFreshness.FRESH,
            refreshing = false,
            disposition = disposition,
        )

    private fun CachedValue<V>.withDisposition(disposition: CacheDisposition): CachedValue<V> = copy(disposition = disposition)

    @Synchronized
    private fun registerMissing(
        key: K,
        load: suspend () -> V,
    ): RegisteredFuture<Entry<V>> {
        entries[key]?.let { return RegisteredFuture(it, false) }
        refreshPlaceholders[key]?.let { return RegisteredFuture(it, false) }
        return entries.getOrStart(key) {
            scope.lazyFuture {
                entry(load())
            }
        }
    }

    private fun trackPartition(key: K) {
        val partition = partitionOf?.invoke(key) ?: return
        partitionKeys.computeIfAbsent(partition) { ConcurrentHashMap.newKeySet() }.add(key)
    }

    private fun untrackPartition(key: K) {
        val partition = partitionOf?.invoke(key) ?: return
        partitionKeys[partition]?.let { keys ->
            keys.remove(key)
            if (keys.isEmpty()) partitionKeys.remove(partition, keys)
        }
    }

    @Synchronized
    private fun beginMissingLookup(key: K): Long {
        trackPartition(key)
        val state = missingLookupStates.getOrPut(key, ::MissingLookupState)
        state.active += 1
        return state.generation
    }

    @Synchronized
    private fun isCurrentMissingLookup(
        key: K,
        generation: Long,
    ): Boolean = missingLookupStates[key]?.generation == generation

    @Synchronized
    private fun endMissingLookup(key: K) {
        val state = missingLookupStates[key] ?: return
        state.active -= 1
        if (state.active <= 0) {
            missingLookupStates.remove(key)
            if (entries[key] == null && refreshPlaceholders[key] == null && key !in revalidations.keys()) {
                untrackPartition(key)
            }
        }
    }

    private companion object {
        val nextOwnerId = AtomicLong()
    }
}
