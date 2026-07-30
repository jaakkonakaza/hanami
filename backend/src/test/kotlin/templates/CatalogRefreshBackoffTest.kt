package fi.aalto.cs.hanami.templates

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CatalogRefreshBackoffTest {
    @Test
    fun `retained failures keep exponential backoff`() {
        var now = 0L
        val backoff =
            CatalogRefreshBackoff(
                maxEntries = 2,
                maxFailureCount = 6,
                nowMillis = { now },
                retryDelayMillis = { failureCount -> failureCount * 10L },
            )

        backoff.recordFailure(1)
        assertFalse(backoff.mayRetry(1))
        now = 10
        assertTrue(backoff.mayRetry(1))

        backoff.recordFailure(1)
        now = 29
        assertFalse(backoff.mayRetry(1))
        now = 30
        assertTrue(backoff.mayRetry(1))
    }

    @Test
    fun `least recently used failure is pruned at the configured bound`() {
        val now = 0L
        val backoff =
            CatalogRefreshBackoff(
                maxEntries = 2,
                maxFailureCount = 6,
                nowMillis = { now },
                retryDelayMillis = { failureCount -> failureCount * 10L },
            )

        backoff.recordFailure(1)
        backoff.recordFailure(2)
        backoff.mayRetry(1)
        backoff.recordFailure(3)

        assertTrue(backoff.mayRetry(2), "the least recently used course should be evicted")
        assertFalse(backoff.mayRetry(1), "a recently used course should retain its backoff")
        assertFalse(backoff.mayRetry(3))
    }
}
