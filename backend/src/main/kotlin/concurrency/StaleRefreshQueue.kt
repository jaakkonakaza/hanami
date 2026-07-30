package fi.aalto.cs.hanami.concurrency

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

internal class StaleRefreshQueue(
    concurrency: Int = 4,
    capacity: Int = 256,
    private val queueDepthChanged: (Int) -> Unit = {},
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : AutoCloseable {
    private data class WorkId(
        val ownerId: Long,
        val key: Any,
    )

    private data class Work(
        val id: WorkId,
        val ownerScope: CoroutineScope,
        val run: suspend () -> Unit,
    )

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val queue = Channel<Work>(capacity)
    private val queuedOrRunning = ConcurrentHashMap.newKeySet<WorkId>()
    private val queueDepth = AtomicInteger()

    init {
        require(concurrency > 0) { "refresh concurrency must be positive" }
        require(capacity > 0) { "refresh queue capacity must be positive" }
        repeat(concurrency) {
            scope.launch {
                for (work in queue) {
                    queueDepthChanged(queueDepth.decrementAndGet().coerceAtLeast(0))
                    try {
                        if (!work.ownerScope.isActive) continue
                        val job = work.ownerScope.async { work.run() }
                        try {
                            job.await()
                        } catch (error: CancellationException) {
                            if (!isActive) throw error
                        } finally {
                            if (!isActive) job.cancelAndJoin()
                        }
                    } finally {
                        queuedOrRunning.remove(work.id)
                    }
                }
            }
        }
    }

    fun enqueue(
        ownerId: Long,
        key: Any,
        ownerScope: CoroutineScope,
        run: suspend () -> Unit,
    ): Boolean {
        if (!ownerScope.isActive) return false
        val work = Work(WorkId(ownerId, key), ownerScope, run)
        if (!queuedOrRunning.add(work.id)) return false
        queueDepthChanged(queueDepth.incrementAndGet())
        if (queue.trySend(work).isSuccess) return true
        queueDepthChanged(queueDepth.decrementAndGet().coerceAtLeast(0))
        queuedOrRunning.remove(work.id)
        return false
    }

    fun contains(
        ownerId: Long,
        key: Any,
    ): Boolean = WorkId(ownerId, key) in queuedOrRunning

    override fun close() {
        queue.close()
        scope.cancelAndJoinScope()
        queuedOrRunning.clear()
        queueDepth.set(0)
        queueDepthChanged(0)
    }
}
