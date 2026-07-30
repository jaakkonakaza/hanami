package fi.aalto.cs.hanami.courses

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.security.SecureRandom
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class CourseRefreshJobsTest {
    @Test
    fun `jobs deduplicate by course and kind and retain terminal state`() =
        runBlocking {
            val release = CompletableDeferred<Unit>()
            val jobs = CourseRefreshJobs(random = SecureRandom(byteArrayOf(1, 2, 3)))
            val first =
                jobs.start(1, "tags") { phase ->
                    phase("fetching-tags")
                    release.await()
                }
            val duplicate = jobs.start(1, "tags") { error("must not start") }
            assertEquals(first.id, duplicate.id)
            assertNotNull(jobs.start(1, "templates") { })
            release.complete(Unit)
            eventually { jobs.find(1, first.id)?.phase == "completed" }
            assertEquals("completed", jobs.find(1, first.id)?.phase)
            jobs.close()
        }

    @Test
    fun `failed and expired jobs have explicit states`() =
        runBlocking {
            var now = 0L
            val jobs = CourseRefreshJobs(retentionMillis = 10, nowMillis = { now })
            val failed = jobs.start(1, "tags") { error("upstream unavailable") }
            eventually { jobs.find(1, failed.id)?.phase == "failed" }
            now = 11
            assertNull(jobs.find(1, failed.id))
            jobs.close()
        }

    @Test
    fun `phase history preserves every transition for event stream consumers`() =
        runBlocking {
            val jobs = CourseRefreshJobs()
            val job =
                jobs.start(1, "tags") { phase ->
                    phase("fetching-course")
                    phase("fetching-tags")
                }
            eventually { jobs.find(1, job.id)?.phase == "completed" }

            assertEquals(
                listOf("queued", "fetching-course", "fetching-tags", "completed"),
                jobs.eventsSince(1, job.id, 0)?.map { it.phase },
            )
            assertEquals(listOf("fetching-tags", "completed"), jobs.eventsSince(1, job.id, 2)?.map { it.phase })
            jobs.close()
        }

    @Test
    fun `bounded job storage rejects work while every retained job is active`() =
        runBlocking {
            val release = CompletableDeferred<Unit>()
            val jobs = CourseRefreshJobs(concurrency = 1, maxJobs = 1)
            jobs.start(1, "tags") { release.await() }

            assertFailsWith<CourseRefreshQueueFullException> {
                jobs.start(2, "tags") { }
            }

            release.complete(Unit)
            jobs.close()
        }

    private suspend fun eventually(condition: () -> Boolean) {
        withTimeout(2_000) {
            while (!condition()) delay(1)
        }
    }
}
