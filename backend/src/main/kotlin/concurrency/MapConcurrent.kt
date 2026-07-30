package fi.aalto.cs.hanami.concurrency

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.min

internal suspend fun <I, O> mapConcurrent(
    inputs: Iterable<I>,
    concurrency: Int = 16,
    block: suspend (I) -> O,
): List<O> =
    coroutineScope {
        require(concurrency > 0) { "concurrency must be positive" }
        val source = inputs.toList()
        if (source.isEmpty()) return@coroutineScope emptyList()

        val nextIndex = AtomicInteger()
        val results = arrayOfNulls<Any?>(source.size)
        List(min(concurrency, source.size)) {
            async {
                while (true) {
                    val index = nextIndex.getAndIncrement()
                    if (index >= source.size) break
                    results[index] = block(source[index])
                }
            }
        }.awaitAll()

        @Suppress("UNCHECKED_CAST")
        results.map { it as O }
    }
