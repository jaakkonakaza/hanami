package fi.aalto.cs.hanami.concurrency

import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

internal fun ownedFixedCoroutineDispatcher(
    parallelism: Int,
    threadNamePrefix: String,
): ExecutorCoroutineDispatcher {
    require(parallelism > 0) { "dispatcher parallelism must be positive" }
    require(threadNamePrefix.isNotBlank()) { "dispatcher thread name prefix must not be blank" }
    val threadNumber = AtomicInteger()
    return Executors
        .newFixedThreadPool(parallelism) { task ->
            Thread(task, "$threadNamePrefix-${threadNumber.incrementAndGet()}").apply { isDaemon = true }
        }.asCoroutineDispatcher()
}
