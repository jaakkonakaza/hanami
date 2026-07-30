package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.courses.*
import fi.aalto.cs.hanami.templates.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class TemplateActivationTest : DatabaseTestSupport() {
    @Test
    fun `failed module downloads time out and respect retry backoff`() =
        runBlocking {
            var now = 0L
            val archiveFetches = AtomicInteger()
            val provider =
                object : TemplateCatalogProvider {
                    override suspend fun manifest(
                        sourceUrl: String,
                        timeoutMillis: Long,
                    ) = TemplateManifest(
                        "1",
                        listOf(TemplateModuleDescriptor("Pack", "https://templates.test/pack.zip", "1")),
                        mapOf(96L to mapOf("en" to "Pack")),
                    )

                    override suspend fun archive(
                        descriptor: TemplateModuleDescriptor,
                        timeoutMillis: Long,
                    ): ByteArray {
                        archiveFetches.incrementAndGet()
                        awaitCancellation()
                    }
                }
            val db = testDatabase("templates-backoff-${java.util.UUID.randomUUID()}")
            val course =
                CourseConfigurationRepository(db).create(
                    testCourseConfiguration().copy(courseConfigUrl = "https://templates.test/config.json"),
                )
            val service =
                testCourseTemplateService(
                    TemplateCatalogRepository(db),
                    provider,
                    testDatabaseDispatcher(db),
                    testRefreshDispatcher,
                    catalogFreshMillis = 1_000,
                    catalogMaxAgeMillis = 2_000,
                    downloadTimeoutMillis = 10,
                    failureTtlMillis = 50,
                    nowMillis = { now },
                )

            assertTrue(
                service
                    .enrich(course, 96, templateContentResponse("student"))
                    .files
                    .single()
                    .unchangedLines
                    .isEmpty(),
            )
            withTimeout(1.seconds) {
                while (service.status(course).failedModules == 0) yield()
            }
            service.enrich(course, 96, templateContentResponse("student"))
            assertEquals(1, archiveFetches.get())
            assertEquals(1, service.status(course).failedModules)
            val restarted =
                testCourseTemplateService(
                    TemplateCatalogRepository(db),
                    provider,
                    testDatabaseDispatcher(db),
                    testRefreshDispatcher,
                    catalogFreshMillis = 1_000,
                    catalogMaxAgeMillis = 2_000,
                    downloadTimeoutMillis = 10,
                    failureTtlMillis = 50,
                    nowMillis = { now },
                )
            restarted.enrich(course, 96, templateContentResponse("student"))
            assertEquals(1, archiveFetches.get())
            now = 51
            restarted.enrich(course, 96, templateContentResponse("student"))
            assertEquals(2, archiveFetches.get())
        }

    @Test
    fun `shared module downloads survive request cancellation`() =
        runBlocking {
            val archiveStarted = CompletableDeferred<Unit>()
            val releaseArchive = CompletableDeferred<Unit>()
            val archiveFetches = AtomicInteger()
            val provider =
                object : TemplateCatalogProvider {
                    override suspend fun manifest(
                        sourceUrl: String,
                        timeoutMillis: Long,
                    ) = TemplateManifest(
                        "1",
                        listOf(TemplateModuleDescriptor("Pack", "https://templates.test/pack.zip", "1")),
                        mapOf(96L to mapOf("en" to "Pack")),
                    )

                    override suspend fun archive(
                        descriptor: TemplateModuleDescriptor,
                        timeoutMillis: Long,
                    ): ByteArray {
                        archiveFetches.incrementAndGet()
                        archiveStarted.complete(Unit)
                        releaseArchive.await()
                        return templateZip("Pack/functions.py" to "same\nstub")
                    }
                }
            val db = testDatabase("templates-cancellation-${java.util.UUID.randomUUID()}")
            val course =
                CourseConfigurationRepository(db).create(
                    testCourseConfiguration().copy(courseConfigUrl = "https://templates.test/config.json"),
                )
            val service =
                testCourseTemplateService(
                    TemplateCatalogRepository(db),
                    provider,
                    testDatabaseDispatcher(db),
                    testRefreshDispatcher,
                )
            val request = async { service.enrich(course, 96, templateContentResponse("same\nchanged")) }

            archiveStarted.await()
            request.cancelAndJoin()
            releaseArchive.complete(Unit)

            val result = service.enrich(course, 96, templateContentResponse("same\nchanged"))
            assertEquals(listOf(0), result.files.single().unchangedLines)
            assertEquals(1, archiveFetches.get())
        }

    @Test
    fun `module downloads restart after a catalog error is repaired`() =
        runBlocking {
            var manifestCourseId = "1"
            val archiveFetches = AtomicInteger()
            val provider =
                object : TemplateCatalogProvider {
                    override suspend fun manifest(
                        sourceUrl: String,
                        timeoutMillis: Long,
                    ) = TemplateManifest(
                        manifestCourseId,
                        listOf(TemplateModuleDescriptor("Pack", "https://templates.test/pack.zip", "1")),
                        mapOf(96L to mapOf("en" to "Pack")),
                    )

                    override suspend fun archive(
                        descriptor: TemplateModuleDescriptor,
                        timeoutMillis: Long,
                    ): ByteArray {
                        archiveFetches.incrementAndGet()
                        return templateZip("Pack/functions.py" to "same\nstub")
                    }
                }
            val db = testDatabase("templates-repaired-${java.util.UUID.randomUUID()}")
            val course =
                CourseConfigurationRepository(db).create(
                    testCourseConfiguration().copy(courseConfigUrl = "https://templates.test/config.json"),
                )
            manifestCourseId = course.id.toString()
            val service =
                testCourseTemplateService(
                    TemplateCatalogRepository(db),
                    provider,
                    testDatabaseDispatcher(db),
                    testRefreshDispatcher,
                )

            service.enrich(course, 96, templateContentResponse("same\nchanged"))
            manifestCourseId = "different-course"
            assertEquals(TemplateCatalogState.ERROR, service.refresh(course).state)
            manifestCourseId = course.id.toString()
            assertEquals(TemplateCatalogState.READY, service.refresh(course).state)

            val result = service.enrich(course, 96, templateContentResponse("same\nchanged"))
            assertEquals(listOf(0), result.files.single().unchangedLines)
            assertEquals(2, archiveFetches.get())
        }
}
