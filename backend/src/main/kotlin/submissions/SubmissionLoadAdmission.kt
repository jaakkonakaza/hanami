package fi.aalto.cs.hanami.submissions

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Semaphore
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.Semaphore as JavaSemaphore

class SubmissionLoadOverloadedException : RuntimeException("submission load capacity is exhausted")

internal class SubmissionLoadAdmission(
    maxActive: Int,
    private val maxQueued: Int,
) : AutoCloseable {
    private val active = Semaphore(maxActive)
    private val queued = JavaSemaphore(maxQueued, true)
    private val closed = AtomicBoolean()

    internal val queuedCount: Int
        get() = maxQueued - queued.availablePermits()

    init {
        require(maxActive > 0) { "active submission load limit must be positive" }
        require(maxQueued >= 0) { "queued submission load limit must not be negative" }
    }

    suspend fun <T> run(block: suspend () -> T): T {
        if (closed.get()) throw SubmissionLoadOverloadedException()
        if (active.tryAcquire()) return runWithPermit(block)
        if (!queued.tryAcquire()) throw SubmissionLoadOverloadedException()
        try {
            active.acquire()
        } finally {
            queued.release()
        }
        return runWithPermit(block)
    }

    override fun close() {
        closed.set(true)
    }

    private suspend fun <T> runWithPermit(block: suspend () -> T): T =
        try {
            if (closed.get()) throw SubmissionLoadOverloadedException()
            block()
        } finally {
            active.release()
        }
}

internal class SubmissionLoadCoordinator<K : Any, V : Any>(
    private val scope: CoroutineScope,
    private val admission: SubmissionLoadAdmission,
) {
    private data class Shared<V>(
        val deferred: Deferred<V>,
        val waiters: AtomicInteger = AtomicInteger(1),
    )

    private val inFlight = ConcurrentHashMap<K, Shared<V>>()

    suspend fun load(
        key: K,
        block: suspend () -> V,
    ): V {
        val shared =
            checkNotNull(
                inFlight.compute(key) { _, current ->
                    if (current != null) {
                        current.waiters.incrementAndGet()
                        current
                    } else {
                        val deferred = scope.async(start = CoroutineStart.LAZY) { admission.run(block) }
                        Shared(deferred).also { created ->
                            deferred.invokeOnCompletion { inFlight.remove(key, created) }
                        }
                    }
                },
            )
        shared.deferred.start()
        return try {
            shared.deferred.await()
        } finally {
            if (shared.waiters.decrementAndGet() == 0 && !shared.deferred.isCompleted) {
                shared.deferred.cancel()
            }
        }
    }

    fun cancelAll() {
        inFlight.values.forEach { it.deferred.cancel() }
        inFlight.clear()
    }

    fun cancelWhere(predicate: (K) -> Boolean) {
        inFlight.entries.removeIf { (key, shared) ->
            if (!predicate(key)) return@removeIf false
            shared.deferred.cancel()
            true
        }
    }
}
