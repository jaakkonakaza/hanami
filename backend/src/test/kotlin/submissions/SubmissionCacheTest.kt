package fi.aalto.cs.hanami.submissions

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class SubmissionCacheTest {
    @Test
    fun `evicts within weight and entry bounds and accounts for replacements`() {
        var now = 0L
        val cache = SubmissionCache<String, String>(5, 4, 10, 2, { _, value -> value.length.toLong() }) { now }

        cache.store("a", "aa")
        cache.store("b", "bbb")
        assertEquals("aa", cache.get("a"))
        cache.store("c", "c")

        var retained = listOfNotNull(cache.get("a"), cache.get("b"), cache.get("c"))
        assertEquals(true, retained.size <= 2)
        assertEquals(true, retained.sumOf(String::length) <= 5)

        cache.store("a", "xxxx")
        assertEquals("xxxx", cache.get("a"))
        cache.store("d", "d")
        retained = listOfNotNull(cache.get("a"), cache.get("b"), cache.get("c"), cache.get("d"))
        assertEquals(true, retained.size <= 2)
        assertEquals(true, retained.sumOf(String::length) <= 5)

        now = 11
        assertNull(cache.get("a"))
    }

    @Test
    fun `rejects oversized entries and clears retained entries`() {
        val cache = SubmissionCache<String, String>(4, 3, 10, 2, { _, value -> value.length.toLong() })

        cache.store("oversized", "four")
        assertNull(cache.get("oversized"))

        cache.store("valid", "ok")
        assertEquals("ok", cache.get("valid"))
        cache.clear()

        assertNull(cache.get("valid"))
    }

    @Test
    fun `coalesces concurrent loads and retries after failure`() =
        runBlocking {
            Executors.newFixedThreadPool(4).asCoroutineDispatcher().use { dispatcher ->
                val scope = CoroutineScope(SupervisorJob() + dispatcher)
                val cache =
                    SubmissionCache<String, String>(
                        100,
                        100,
                        1_000,
                        10,
                        { _, value -> value.length.toLong() },
                    )
                val attempts = AtomicInteger()
                val release = CompletableDeferred<Unit>()

                val callers =
                    List(4) {
                        async(start = CoroutineStart.UNDISPATCHED) {
                            cache.coalesce("shared", scope) {
                                attempts.incrementAndGet()
                                release.await()
                                "value"
                            }
                        }
                    }
                release.complete(Unit)

                assertEquals(listOf("value", "value", "value", "value"), callers.awaitAll())
                assertEquals(1, attempts.get())

                assertFailsWith<IllegalStateException> {
                    cache.coalesce("failure", scope) {
                        attempts.incrementAndGet()
                        error("failed")
                    }
                }
                assertEquals(
                    "recovered",
                    cache.coalesce("failure", scope) {
                        attempts.incrementAndGet()
                        "recovered"
                    },
                )
                assertEquals(3, attempts.get())
                scope.cancel()
            }
        }
}
