package fi.aalto.cs.hanami.concurrency

import com.github.benmanes.caffeine.cache.Cache
import com.github.benmanes.caffeine.cache.Caffeine
import com.github.benmanes.caffeine.cache.RemovalCause
import com.github.benmanes.caffeine.cache.Ticker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Caffeine resident storage for shared coroutine-backed loads. */
internal class CaffeineAsyncStore<K : Any, V : Any>(
    maxAgeMillis: Long,
    maxEntries: Int,
    maxWeight: Long,
    elapsedMillis: () -> Long,
    private val weight: (V) -> Int,
    onEviction: (K, RemovalCause) -> Unit,
    private val onStored: (K, V) -> Unit = { _, _ -> },
    private val onPresent: (K) -> Unit = {},
    private val onAbsent: (K) -> Unit = {},
) {
    private data class Cell<V : Any>(
        val future: CompletableFuture<V>,
        val evictionWeight: Int,
        val storedNotified: AtomicBoolean = AtomicBoolean(),
        val activated: Boolean = false,
    )

    private val pendingWeight =
        if (maxWeight == Long.MAX_VALUE) {
            1
        } else {
            (
                maxWeight / maxEntries +
                    if (maxWeight % maxEntries == 0L) 0L else 1L
            ).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        }
    private val cache: Cache<K, Cell<V>> =
        Caffeine
            .newBuilder()
            .ticker(Ticker { TimeUnit.MILLISECONDS.toNanos(elapsedMillis()) })
            .expireAfterWrite(Duration.ofMillis(maxAgeMillis))
            .executor(DIRECT_EXECUTOR)
            .evictionListener { key: K?, _: Cell<V>?, cause ->
                if (key != null) {
                    onAbsent(key)
                    onEviction(key, cause)
                }
            }.let { builder ->
                if (maxWeight == Long.MAX_VALUE) {
                    builder.maximumSize(maxEntries.toLong())
                } else {
                    builder
                        .maximumWeight(maxWeight)
                        .weigher { _: K, cell: Cell<V> -> cell.evictionWeight }
                }
            }.build()

    operator fun get(key: K): CompletableFuture<V>? = cache.getIfPresent(key)?.future

    fun getOrStart(
        key: K,
        start: () -> StartedFuture<V>,
    ): RegisteredFuture<V> {
        var created: StartedFuture<V>? = null
        val cell =
            cache.asMap().computeIfAbsent(key) {
                onPresent(key)
                start()
                    .also { load -> created = load }
                    .let { load -> Cell(load.future, pendingWeight) }
            }
        created?.let { load ->
            activate(key, cell)
            load.start()
        }
        return RegisteredFuture(cell.future, created != null)
    }

    fun put(
        key: K,
        value: CompletableFuture<V>,
    ) {
        val cell = Cell(value, pendingWeight)
        onPresent(key)
        cache.asMap().put(key, cell)
        activate(key, cell)
    }

    fun putIfAbsent(
        key: K,
        value: CompletableFuture<V>,
    ): Boolean {
        val cell = Cell(value, pendingWeight)
        onPresent(key)
        if (cache.asMap().putIfAbsent(key, cell) != null) return false
        activate(key, cell)
        return true
    }

    fun replace(
        key: K,
        expected: CompletableFuture<V>,
        value: CompletableFuture<V>,
    ): Boolean {
        while (true) {
            val current = cache.getIfPresent(key) ?: return false
            if (current.future !== expected) return false
            val replacement = Cell(value, pendingWeight)
            if (!cache.asMap().replace(key, current, replacement)) continue
            activate(key, replacement)
            return true
        }
    }

    fun remove(
        key: K,
        expected: CompletableFuture<V>? = null,
    ): Boolean {
        while (true) {
            val current = cache.getIfPresent(key) ?: return false
            if (expected != null && current.future !== expected) return false
            if (cache.asMap().remove(key, current)) {
                onAbsent(key)
                return true
            }
        }
    }

    fun discardWhenComplete(
        key: K,
        expected: CompletableFuture<V>,
    ) {
        expected.whenComplete { _, _ -> remove(key, expected) }
    }

    fun keys(): Set<K> = cache.asMap().keys

    fun completedEntries(): List<Pair<K, V>> = cache.asMap().mapNotNull { (key, cell) -> cell.future.completedValue()?.let { key to it } }

    fun ensureStored(
        key: K,
        expected: CompletableFuture<V>,
        value: V,
    ) {
        while (true) {
            val current = cache.getIfPresent(key) ?: return
            if (current.future !== expected) return
            if (!current.activated) {
                val completed =
                    Cell(
                        future = current.future,
                        evictionWeight = weight(value),
                        storedNotified = current.storedNotified,
                        activated = true,
                    )
                if (!cache.asMap().replace(key, current, completed)) continue
            }
            if (
                cache.getIfPresent(key)?.future === expected &&
                current.storedNotified.compareAndSet(false, true)
            ) {
                onStored(key, value)
            }
            return
        }
    }

    val residentCount: Long
        get() {
            cache.cleanUp()
            return cache.estimatedSize()
        }

    fun clear() {
        val residentKeys = cache.asMap().keys.toList()
        cache.invalidateAll()
        residentKeys.forEach(onAbsent)
        cache.cleanUp()
    }

    private fun activate(
        key: K,
        cell: Cell<V>,
    ) {
        cell.future.whenComplete { value, error ->
            if (error != null || cell.future.isCancelled) {
                remove(key, cell.future)
                return@whenComplete
            }
            ensureStored(key, cell.future, value)
        }
    }
}

/** Caffeine single-flight registry for loads whose results are installed elsewhere. */
internal class CaffeineLoadRegistry<K : Any, V : Any>(
    maximumSize: Int,
) {
    private val cache: Cache<K, CompletableFuture<V>> =
        Caffeine
            .newBuilder()
            .maximumSize(maximumSize.toLong())
            .executor(DIRECT_EXECUTOR)
            .build()

    fun getOrStart(
        key: K,
        start: () -> StartedFuture<V>,
    ): RegisteredFuture<V> {
        var created: StartedFuture<V>? = null
        val future =
            cache.asMap().computeIfAbsent(key) {
                start().also { load -> created = load }.future
            }
        created?.let { load ->
            future.whenComplete { _, _ -> cache.asMap().remove(key, future) }
            load.start()
        }
        return RegisteredFuture(future, created != null)
    }

    fun remove(
        key: K,
        expected: CompletableFuture<V>? = null,
    ) {
        if (expected == null) {
            cache.asMap().remove(key)
        } else {
            cache.asMap().remove(key, expected)
        }
    }

    fun keys(): Set<K> = cache.asMap().keys

    fun clear() {
        cache.invalidateAll()
    }
}

internal data class StartedFuture<T : Any>(
    val future: CompletableFuture<T>,
    val start: () -> Unit,
)

internal data class RegisteredFuture<T : Any>(
    val future: CompletableFuture<T>,
    val created: Boolean,
)

@Suppress("TooGenericExceptionCaught")
internal fun <T : Any> CoroutineScope.lazyFuture(load: suspend () -> T): StartedFuture<T> {
    val future = CompletableFuture<T>()
    val job =
        launch(start = CoroutineStart.LAZY) {
            try {
                future.complete(load())
            } catch (_: CancellationException) {
                future.cancel(false)
            } catch (error: Throwable) {
                future.completeExceptionally(error)
            }
        }
    future.whenComplete { _, _ ->
        if (future.isCancelled) job.cancel()
    }
    return StartedFuture(future, job::start)
}

internal fun <T : Any> CompletableFuture<T>.completedValue(): T? {
    if (!isDone || isCancelled || isCompletedExceptionally) return null
    return getNow(null)
}

internal suspend fun <T : Any> CompletableFuture<T>.awaitShared(): T =
    suspendCancellableCoroutine { continuation ->
        whenComplete { value, error ->
            val cause = error?.unwrapCompletion()
            if (cause == null) {
                continuation.resume(value)
            } else {
                continuation.resumeWithException(cause)
            }
        }
    }

internal fun Throwable.unwrapCompletion(): Throwable =
    if (this is CompletionException && cause != null) {
        checkNotNull(cause)
    } else {
        this
    }

private val DIRECT_EXECUTOR = Executor(Runnable::run)
