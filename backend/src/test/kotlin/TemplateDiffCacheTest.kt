package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.courses.*
import fi.aalto.cs.hanami.templates.*
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TemplateDiffCacheTest : DatabaseTestSupport() {
    @Test
    fun `coalesces concurrent diffs for the same template and submission`() =
        runBlocking {
            val started = CountDownLatch(1)
            val release = CountDownLatch(1)
            val computations = AtomicInteger()
            val cache =
                UnchangedLineCache(
                    nowMillis = { 0 },
                    compute = { _, _ ->
                        computations.incrementAndGet()
                        started.countDown()
                        release.await(1, TimeUnit.SECONDS)
                        listOf(1)
                    },
                )
            val template = StoredTemplateFile("main.py", "main.py", "template", "template-sha")

            val first =
                async(start = CoroutineStart.UNDISPATCHED) {
                    cache.unchangedLines(template, "submission", "submission-sha")
                }
            assertTrue(started.await(1, TimeUnit.SECONDS))
            val second =
                async(start = CoroutineStart.UNDISPATCHED) {
                    cache.unchangedLines(template, "submission", "submission-sha")
                }
            release.countDown()

            assertEquals(listOf(1), first.await())
            assertEquals(listOf(1), second.await())
            assertEquals(1, computations.get())
        }

    @Test
    fun `evicts cached diffs by retained line count`() =
        runBlocking {
            val computations = AtomicInteger()
            val cache =
                UnchangedLineCache(
                    nowMillis = { 0 },
                    compute = { _, _ ->
                        computations.incrementAndGet()
                        listOf(1, 2)
                    },
                    maxEntries = 10,
                    maxLineReferences = 2,
                    maxConcurrentComputations = 1,
                )
            val first = StoredTemplateFile("first.py", "first.py", "first", "first-sha")
            val second = StoredTemplateFile("second.py", "second.py", "second", "second-sha")

            cache.unchangedLines(first, "submission", "submission-sha")
            cache.unchangedLines(second, "submission", "submission-sha")
            cache.unchangedLines(first, "submission", "submission-sha")

            assertEquals(3, computations.get())
        }

    @Test
    fun `limits concurrent uncached diffs within a request`() =
        runBlocking {
            val active = AtomicInteger()
            val maximum = AtomicInteger()
            val concurrentDiffs = CyclicBarrier(2)
            val provider =
                object : TemplateCatalogProvider {
                    override suspend fun manifest(
                        sourceUrl: String,
                        timeoutMillis: Long,
                    ) = TemplateManifest(
                        "1",
                        listOf("En", "Fi", "Sv", "De").map { name ->
                            TemplateModuleDescriptor(name, "https://templates.test/$name.zip", "1")
                        },
                        mapOf(96L to mapOf("en" to "En", "fi" to "Fi", "sv" to "Sv", "de" to "De")),
                    )

                    override suspend fun archive(
                        descriptor: TemplateModuleDescriptor,
                        timeoutMillis: Long,
                    ) = templateZip("${descriptor.name}/functions.py" to "print('${descriptor.name}')")
                }
            val db = testDatabase("templates-diff-limit-${java.util.UUID.randomUUID()}")
            val course =
                CourseConfigurationRepository(db).create(
                    testCourseConfiguration().copy(
                        languages = listOf("en", "fi", "sv", "de"),
                        courseConfigUrl = "https://templates.test/config.json",
                    ),
                )
            val service =
                testCourseTemplateService(
                    TemplateCatalogRepository(db),
                    provider,
                    testDatabaseDispatcher(db),
                    testRefreshDispatcher,
                    diffComputer = { template, submission ->
                        val current = active.incrementAndGet()
                        maximum.updateAndGet { maxOf(it, current) }
                        try {
                            concurrentDiffs.await(1, TimeUnit.SECONDS)
                            computeUnchangedLines(template, submission)
                        } finally {
                            active.decrementAndGet()
                        }
                    },
                )

            service.enrich(course, 96, templateContentResponse("print('student')"))

            assertEquals(2, maximum.get())
        }
}
