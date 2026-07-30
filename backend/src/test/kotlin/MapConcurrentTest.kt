package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.concurrency.mapConcurrent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MapConcurrentTest {
    @Test
    fun `limits concurrency and preserves input order`() =
        runBlocking {
            val active = AtomicInteger()
            val peak = AtomicInteger()
            val started = AtomicInteger()
            val release = CompletableDeferred<Unit>()

            val results =
                mapConcurrent(0 until 1_000, concurrency = 3) { value ->
                    val current = active.incrementAndGet()
                    peak.accumulateAndGet(current, ::maxOf)
                    if (started.incrementAndGet() == 3) release.complete(Unit)
                    release.await()
                    (value * 2).also { active.decrementAndGet() }
                }

            assertEquals((0 until 1_000).map { it * 2 }, results)
            assertEquals(3, peak.get())
            assertEquals(0, active.get())
        }

    @Test
    fun `empty input returns immediately and concurrency must be positive`(): Unit =
        runBlocking {
            assertEquals(emptyList(), mapConcurrent(emptyList<Int>()) { error("block must not run") })
            assertFailsWith<IllegalArgumentException> {
                mapConcurrent(listOf(1), concurrency = 0) { it }
            }
        }
}
