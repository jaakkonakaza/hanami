package fi.aalto.cs.hanami.concurrency

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StaleWhileRevalidateCacheTest {
    @Test
    fun `preload fills a missing value once and leaves a cached value alone`() =
        runBlocking {
            val loads = AtomicInteger()
            val cache =
                testCache<String, Int>(
                    freshForMillis = 100,
                    maxAgeMillis = 200,
                    maxEntries = 10,
                )

            assertTrue(cache.preload("key") { loads.incrementAndGet() })
            assertTrue(!cache.preload("key") { loads.incrementAndGet() })
            eventually { cache.peek("key")?.value == 1 }
            assertTrue(!cache.preload("key") { loads.incrementAndGet() })
            assertEquals(1, loads.get())
            cache.close()
        }

    @Test
    fun `fresh stale and expired values follow their separate lifetimes`() =
        runBlocking {
            var now = 0L
            val loads = AtomicInteger()
            val cache =
                testCache<String, Int>(
                    freshForMillis = 10,
                    maxAgeMillis = 30,
                    maxEntries = 10,
                    nowMillis = { now },
                    retryDelayMillis = { 1 },
                )
            assertEquals(1, cache.get("key") { loads.incrementAndGet() }.value)
            now = 9
            assertEquals(CacheFreshness.FRESH, cache.get("key") { loads.incrementAndGet() }.freshness)
            now = 10
            val stale = cache.get("key") { loads.incrementAndGet() }
            assertEquals(1, stale.value)
            assertEquals(CacheFreshness.STALE, stale.freshness)
            eventually { loads.get() == 2 && cache.peek("key")?.value == 2 }
            now = 40
            assertEquals(3, cache.get("key") { loads.incrementAndGet() }.value)
            cache.close()
        }

    @Test
    fun `stale refreshes coalesce and failures retain data with backoff`() =
        runBlocking {
            var now = 0L
            val loads = AtomicInteger()
            val events = CopyOnWriteArrayList<String>()
            val cache =
                testCache<String, Int>(
                    freshForMillis = 1,
                    maxAgeMillis = 100,
                    maxEntries = 10,
                    nowMillis = { now },
                    retryDelayMillis = { 20 },
                    events = CacheEventListener(events::add),
                )
            cache.put("key", 7)
            now = 2
            List(20) {
                async {
                    cache.get("key") {
                        loads.incrementAndGet()
                        error("unavailable")
                    }
                }
            }.awaitAll()
            eventually { "refresh_failed" in events }
            eventually { cache.peek("key")?.refreshing == false }
            assertEquals(1, loads.get())
            repeat(5) { assertEquals(7, cache.get("key") { loads.incrementAndGet() }.value) }
            assertEquals(1, loads.get())
            now = 23
            cache.get("key") { loads.incrementAndGet() }
            eventually { loads.get() == 2 }
            cache.close()
        }

    @Test
    fun `foreground revalidation never returns stale data after a rejected credential`() =
        runBlocking {
            var now = 0L
            val cache =
                testCache<String, Int>(
                    freshForMillis = 1,
                    maxAgeMillis = 100,
                    maxEntries = 10,
                    nowMillis = { now },
                )
            cache.put("key", 7)
            now = 2

            assertFailsWith<RejectedCredential> {
                cache.getRevalidated("key", { it !is RejectedCredential }) { throw RejectedCredential() }
            }
            cache.close()
        }

    @Test
    fun `foreground revalidation falls back to stale data during transient backoff`() =
        runBlocking {
            var now = 0L
            val loads = AtomicInteger()
            val cache =
                testCache<String, Int>(
                    freshForMillis = 1,
                    maxAgeMillis = 100,
                    maxEntries = 10,
                    nowMillis = { now },
                    retryDelayMillis = { 20 },
                )
            cache.put("key", 7)
            now = 2

            repeat(2) {
                assertEquals(
                    7,
                    cache
                        .getRevalidated("key", { true }) {
                            loads.incrementAndGet()
                            error("unavailable")
                        }.value,
                )
            }

            assertEquals(1, loads.get())
            cache.close()
        }

    @Test
    fun `foreground revalidation does not use an entry invalidated during the load`() =
        runBlocking {
            var now = 0L
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val cache =
                testCache<String, Int>(
                    freshForMillis = 1,
                    maxAgeMillis = 100,
                    maxEntries = 10,
                    nowMillis = { now },
                )
            cache.put("key", 7)
            now = 2

            val revalidation =
                async {
                    assertFailsWith<TransientFailure> {
                        cache.getRevalidated("key", { true }) {
                            started.complete(Unit)
                            release.await()
                            throw TransientFailure()
                        }
                    }
                }
            started.await()
            cache.invalidate("key")
            release.complete(Unit)
            revalidation.await()

            assertNull(cache.peek("key"))
            cache.close()
        }

    @Test
    fun `foreground waiter is released when an in-flight preload is invalidated`() =
        runBlocking {
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val cache =
                testCache<String, Int>(
                    freshForMillis = 10,
                    maxAgeMillis = 100,
                    maxEntries = 10,
                )
            assertTrue(
                cache.preload("key") {
                    started.complete(Unit)
                    release.await()
                    1
                },
            )
            started.await()
            val waiter = async(start = CoroutineStart.UNDISPATCHED) { cache.get("key") { 2 } }

            cache.invalidate("key")

            assertFailsWith<CancellationException> {
                withTimeout(2_000) { waiter.await() }
            }
            release.complete(Unit)
            cache.close()
        }

    @Test
    fun `pending foreground misses are bounded before loads are registered`() =
        runBlocking {
            val started = AtomicInteger()
            val release = CompletableDeferred<Unit>()
            val cache =
                testCache<String, Int>(
                    freshForMillis = 10,
                    maxAgeMillis = 100,
                    maxEntries = 2,
                    foregroundConcurrency = 64,
                )
            val requests =
                List(10) { index ->
                    async {
                        cache.get("key-$index") {
                            started.incrementAndGet()
                            release.await()
                            index
                        }
                    }
                }

            eventually { started.get() == 2 }
            delay(20)
            assertEquals(2, started.get())

            release.complete(Unit)
            requests.awaitAll()
            cache.close()
        }

    @Test
    fun `bounded refresh queue drops excess work without dropping stale values`() =
        runBlocking {
            var now = 0L
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val events = CopyOnWriteArrayList<String>()
            val cache =
                testCache<String, Int>(
                    freshForMillis = 1,
                    maxAgeMillis = 100,
                    maxEntries = 10,
                    refreshConcurrency = 1,
                    refreshQueueCapacity = 1,
                    nowMillis = { now },
                    events = CacheEventListener(events::add),
                )
            listOf("one", "two", "three").forEach { cache.put(it, 1) }
            now = 2
            cache.get("one") {
                started.complete(Unit)
                release.await()
                2
            }
            started.await()
            cache.get("two") { 2 }
            assertEquals(1, cache.get("three") { 2 }.value)
            assertTrue("refresh_dropped" in events)
            release.complete(Unit)
            cache.close()
        }

    @Test
    fun `weight limit applies before the entry count limit`() {
        var now = 0L
        val cache =
            testCache<String, String>(
                freshForMillis = 10,
                maxAgeMillis = 100,
                maxEntries = 10,
                maxWeight = 5,
                weigh = { it.length.toLong() },
                nowMillis = { now },
            )
        cache.put("one", "123")
        now = 1
        cache.put("two", "456")
        val retained = listOfNotNull(cache.peek("one")?.value, cache.peek("two")?.value)
        assertEquals(1, retained.size)
        assertTrue(retained.single() in setOf("123", "456"))
        cache.close()
    }

    @Test
    fun `successful overweight revalidation returns fresh data and removes stale data`() =
        runBlocking {
            var now = 0L
            val cache =
                testCache<String, String>(
                    freshForMillis = 1,
                    maxAgeMillis = 100,
                    maxEntries = 10,
                    maxWeight = 3,
                    weigh = { it.length.toLong() },
                    nowMillis = { now },
                )
            cache.put("key", "1")
            now = 2

            val result = cache.getRevalidated("key", { true }) { "1234" }

            assertEquals("1234", result.value)
            assertNull(cache.peek("key"))
            cache.close()
        }

    @Test
    fun `replacing an entry moves it behind older entries in eviction order`() {
        var now = 0L
        val cache =
            testCache<String, Int>(
                freshForMillis = 10,
                maxAgeMillis = 100,
                maxEntries = 2,
                nowMillis = { now },
            )

        cache.put("one", 1)
        now = 1
        cache.put("two", 2)
        now = 2
        cache.put("one", 3)
        now = 3
        cache.put("three", 4)

        assertEquals(3, cache.peek("one")?.value)
        assertNull(cache.peek("two"))
        assertEquals(4, cache.peek("three")?.value)
        cache.close()
    }

    @Test
    fun `replacement keeps the resident value visible until the atomic swap`() {
        val replacementReachedTimestamp = CountDownLatch(1)
        val releaseReplacement = CountDownLatch(1)
        val timestampCalls = AtomicInteger()
        val replacementFailure = AtomicReference<Throwable>()
        val cache =
            StaleWhileRevalidateCache<String, Int>(
                policy =
                    StaleCachePolicy(
                        freshForMillis = 10,
                        maxAgeMillis = 100,
                        maxEntries = 2,
                    ),
                runtime =
                    StaleCacheRuntime(
                        clock =
                            StaleCacheClock(
                                elapsedMillis = { 0 },
                                epochMillis = {
                                    if (timestampCalls.incrementAndGet() == 2) {
                                        replacementReachedTimestamp.countDown()
                                        check(releaseReplacement.await(2, TimeUnit.SECONDS)) {
                                            "replacement was not released"
                                        }
                                    }
                                    0
                                },
                            ),
                    ),
            )
        cache.put("key", 1)
        val replacement =
            thread(start = true, name = "cache-replacement") {
                runCatching { cache.put("key", 2) }.exceptionOrNull()?.let(replacementFailure::set)
            }

        try {
            assertTrue(replacementReachedTimestamp.await(2, TimeUnit.SECONDS))
            assertEquals(1, cache.peek("key")?.value)
            releaseReplacement.countDown()
            replacement.join(2_000)
            assertTrue(!replacement.isAlive)
            assertNull(replacementFailure.get())
            assertEquals(2, cache.peek("key")?.value)
        } finally {
            releaseReplacement.countDown()
            replacement.join(2_000)
            cache.close()
        }
    }

    @Test
    fun `weighted entries are weighed once per store`() {
        val weighs = AtomicInteger()
        val cache =
            testCache<String, String>(
                freshForMillis = 10,
                maxAgeMillis = 100,
                maxEntries = 10,
                maxWeight = 100,
                weigh = {
                    weighs.incrementAndGet()
                    it.length.toLong()
                },
            )

        cache.put("one", "1")
        cache.put("two", "22")
        cache.put("three", "333")

        assertEquals(3, weighs.get())
        cache.close()
    }

    @Test
    fun `unbounded caches do not calculate entry weights`() {
        val weighs = AtomicInteger()
        val cache =
            testCache<String, String>(
                freshForMillis = 10,
                maxAgeMillis = 100,
                maxEntries = 10,
                weigh = {
                    weighs.incrementAndGet()
                    it.length.toLong()
                },
            )

        cache.put("one", "123")
        cache.put("two", "456")

        assertEquals(0, weighs.get())
        cache.close()
    }

    @Test
    fun `invalidation rejects an obsolete refresh result`() =
        runBlocking {
            var now = 0L
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val cache =
                testCache<String, Int>(
                    freshForMillis = 1,
                    maxAgeMillis = 100,
                    maxEntries = 10,
                    nowMillis = { now },
                )
            cache.put("key", 1)
            now = 2
            cache.get("key") {
                started.complete(Unit)
                release.await()
                2
            }
            started.await()
            cache.invalidate("key")
            release.complete(Unit)
            delay(20)
            assertNull(cache.peek("key"))
            cache.close()
        }

    @Test
    fun `invalidation rejects an obsolete preload result`() =
        runBlocking {
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val cache =
                testCache<String, Int>(
                    freshForMillis = 10,
                    maxAgeMillis = 100,
                    maxEntries = 10,
                )

            assertTrue(
                cache.preload("key") {
                    started.complete(Unit)
                    release.await()
                    2
                },
            )
            started.await()
            cache.invalidate("key")
            release.complete(Unit)
            delay(20)

            assertNull(cache.peek("key"))
            cache.close()
        }

    @Test
    fun `an older refresh cannot overwrite a newer foreground load`() =
        runBlocking {
            var now = 0L
            val refreshStarted = CompletableDeferred<Unit>()
            val releaseRefresh = CompletableDeferred<Unit>()
            val cache =
                testCache<String, Int>(
                    freshForMillis = 1,
                    maxAgeMillis = 100,
                    maxEntries = 10,
                    nowMillis = { now },
                )
            cache.put("key", 1)
            now = 2
            cache.get("key") {
                refreshStarted.complete(Unit)
                releaseRefresh.await()
                2
            }
            refreshStarted.await()

            now = 101
            assertEquals(3, cache.get("key") { 3 }.value)
            releaseRefresh.complete(Unit)
            eventually { cache.peek("key")?.value == 3 }

            cache.close()
        }

    @Test
    fun `inspection does not record a logical cache lookup`() {
        val events = CopyOnWriteArrayList<String>()
        val cache =
            testCache<String, Int>(
                freshForMillis = 10,
                maxAgeMillis = 20,
                maxEntries = 2,
                events = CacheEventListener(events::add),
            )
        cache.put("key", 1)
        events.clear()

        assertEquals(1, cache.peek("key")?.value)
        assertTrue(events.isEmpty())
        cache.close()
    }

    @Test
    fun `elapsed time controls freshness while fetched timestamp remains epoch time`() {
        var elapsed = 0L
        var epoch = 1_000L
        val cache =
            StaleWhileRevalidateCache<String, Int>(
                policy =
                    StaleCachePolicy(
                        freshForMillis = 10,
                        maxAgeMillis = 20,
                        maxEntries = 2,
                    ),
                runtime =
                    StaleCacheRuntime(
                        clock =
                            StaleCacheClock(
                                elapsedMillis = { elapsed },
                                epochMillis = { epoch },
                            ),
                    ),
            )
        cache.put("key", 1)
        elapsed = 11
        epoch = 50_000

        val cached = cache.peek("key")
        assertEquals(1_000, cached?.fetchedAtMillis)
        assertEquals(CacheFreshness.STALE, cached?.freshness)
        cache.close()
    }

    @Test
    fun `invalidation churn leaves no resident or failure state`() {
        val cache =
            testCache<String, Int>(
                freshForMillis = 10,
                maxAgeMillis = 20,
                maxEntries = 2,
            )

        repeat(1_000) { cache.invalidate("key-$it") }

        assertNull(cache.peek("key-999"))
        assertEquals(0, cache.failureCount)
        cache.close()
    }

    @Test
    fun `failed refresh state is bounded with the cache`() =
        runBlocking {
            val failures = AtomicInteger()
            val cache =
                testCache<String, Int>(
                    freshForMillis = 10,
                    maxAgeMillis = 20,
                    maxEntries = 2,
                    refreshConcurrency = 1,
                    refreshQueueCapacity = 1,
                    events =
                        CacheEventListener { event ->
                            if (event == "refresh_failed") failures.incrementAndGet()
                        },
                )

            repeat(10) { index ->
                assertTrue(cache.preload("key-$index") { error("unavailable") })
                eventually { failures.get() == index + 1 }
            }

            assertEquals(2, cache.failureCount)
            cache.close()
        }

    @Test
    fun `orphan failure churn preserves resident entry backoff`() =
        runBlocking {
            var now = 0L
            val failures = AtomicInteger()
            val queued = AtomicInteger()
            val residentLoads = ConcurrentHashMap<String, AtomicInteger>()
            val cache =
                testCache<String, Int>(
                    freshForMillis = 1,
                    maxAgeMillis = 100,
                    maxEntries = 2,
                    refreshConcurrency = 1,
                    refreshQueueCapacity = 2,
                    nowMillis = { now },
                    retryDelayMillis = { 50 },
                    events =
                        CacheEventListener { event ->
                            if (event == "refresh_failed") failures.incrementAndGet()
                            if (event == "refresh_queued") queued.incrementAndGet()
                        },
                )
            cache.put("resident-one", 1)
            cache.put("resident-two", 2)
            now = 2

            listOf("resident-one", "resident-two").forEachIndexed { index, key ->
                cache.get(key) {
                    residentLoads.computeIfAbsent(key) { AtomicInteger() }.incrementAndGet()
                    error("unavailable")
                }
                eventually { failures.get() == index + 1 }
            }
            repeat(6) { index ->
                eventually {
                    cache.preload("orphan-$index") { error("unavailable") }
                }
                eventually { failures.get() == index + 3 }
            }

            val queuedBeforeResidentReads = queued.get()
            cache.get("resident-one") {
                residentLoads.getValue("resident-one").incrementAndGet()
                error("unavailable")
            }
            cache.get("resident-two") {
                residentLoads.getValue("resident-two").incrementAndGet()
                error("unavailable")
            }

            assertEquals(queuedBeforeResidentReads, queued.get())
            assertEquals(1, residentLoads.getValue("resident-one").get())
            assertEquals(1, residentLoads.getValue("resident-two").get())
            assertEquals(4, cache.failureCount)
            cache.close()
        }

    @Test
    fun `shared refresh queue bounds work across cache instances`() =
        runBlocking {
            var now = 0L
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val thirdEvents = CopyOnWriteArrayList<String>()
            val refreshQueue = StaleRefreshQueue(concurrency = 1, capacity = 1)
            val first = cacheWithQueue(refreshQueue, nowMillis = { now })
            val second = cacheWithQueue(refreshQueue, nowMillis = { now })
            val third =
                cacheWithQueue(
                    refreshQueue,
                    nowMillis = { now },
                    events = CacheEventListener(thirdEvents::add),
                )
            first.put("one", 1)
            second.put("two", 1)
            third.put("three", 1)
            now = 2

            first.get("one") {
                started.complete(Unit)
                release.await()
                2
            }
            started.await()
            second.get("two") { 2 }
            third.get("three") { 2 }

            assertTrue("refresh_dropped" in thirdEvents)
            release.complete(Unit)
            first.close()
            second.close()
            third.close()
            refreshQueue.close()
        }

    @Test
    fun `owned refresh queue uses the cache runtime dispatcher`() =
        runBlocking {
            var now = 0L
            Executors
                .newSingleThreadExecutor { task -> Thread(task, "cache-runtime-test") }
                .asCoroutineDispatcher()
                .use { dispatcher ->
                    val refreshThread = CompletableDeferred<String>()
                    val cache =
                        testCache<String, Int>(
                            freshForMillis = 1,
                            maxAgeMillis = 100,
                            maxEntries = 10,
                            nowMillis = { now },
                            dispatcher = dispatcher,
                        )
                    cache.put("key", 1)
                    now = 2

                    cache.get("key") {
                        refreshThread.complete(Thread.currentThread().name)
                        2
                    }

                    assertTrue(withTimeout(2_000) { refreshThread.await() }.startsWith("cache-runtime-test"))
                    cache.close()
                }
        }

    private suspend fun eventually(condition: () -> Boolean) {
        withTimeout(2_000) {
            while (!condition()) delay(1)
        }
    }

    private fun cacheWithQueue(
        refreshQueue: StaleRefreshQueue,
        nowMillis: () -> Long,
        events: CacheEventListener = CacheEventListener {},
    ) = testCache<String, Int>(
        freshForMillis = 1,
        maxAgeMillis = 100,
        maxEntries = 10,
        sharedRefreshQueue = refreshQueue,
        nowMillis = nowMillis,
        events = events,
    )

    private class RejectedCredential : RuntimeException()

    private class TransientFailure : RuntimeException()
}

private fun <K : Any, V : Any> testCache(
    freshForMillis: Long,
    maxAgeMillis: Long,
    maxEntries: Int,
    maxWeight: Long = Long.MAX_VALUE,
    weigh: (V) -> Long = { 1L },
    refreshConcurrency: Int = 4,
    refreshQueueCapacity: Int = 256,
    foregroundConcurrency: Int = 64,
    sharedRefreshQueue: StaleRefreshQueue? = null,
    nowMillis: () -> Long = System::currentTimeMillis,
    retryDelayMillis: ((Int) -> Long)? = null,
    events: CacheEventListener = CacheEventListener {},
    dispatcher: CoroutineDispatcher? = null,
): StaleWhileRevalidateCache<K, V> {
    val defaultRuntime = StaleCacheRuntime()
    return StaleWhileRevalidateCache(
        policy =
            StaleCachePolicy(
                freshForMillis = freshForMillis,
                maxAgeMillis = maxAgeMillis,
                maxEntries = maxEntries,
                maxWeight = maxWeight,
                weigh = weigh,
                foregroundConcurrency = foregroundConcurrency,
                refreshConcurrency = refreshConcurrency,
                refreshQueueCapacity = refreshQueueCapacity,
            ),
        runtime =
            defaultRuntime.copy(
                sharedRefreshQueue = sharedRefreshQueue,
                clock = StaleCacheClock(elapsedMillis = nowMillis, epochMillis = nowMillis),
                retryDelayMillis = retryDelayMillis ?: defaultRuntime.retryDelayMillis,
                events = events,
                dispatcher = dispatcher ?: defaultRuntime.dispatcher,
            ),
    )
}
