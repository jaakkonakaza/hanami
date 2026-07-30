package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.courses.*
import fi.aalto.cs.hanami.templates.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TemplateActivationPolicyTest : DatabaseTestSupport() {
    @Test
    fun `cancelled refresh cannot recreate a deleted catalog`() =
        runBlocking {
            val started = CompletableDeferred<Unit>()
            val provider =
                object : TemplateCatalogProvider {
                    override suspend fun manifest(
                        sourceUrl: String,
                        timeoutMillis: Long,
                    ): TemplateManifest {
                        started.complete(Unit)
                        awaitCancellation()
                    }

                    override suspend fun archive(
                        descriptor: TemplateModuleDescriptor,
                        timeoutMillis: Long,
                    ) = error("archive should not be fetched")
                }
            val db = testDatabase("templates-cleanup-${java.util.UUID.randomUUID()}")
            val registry = CourseConfigurationRepository(db)
            val course = registry.create(testCourseConfiguration().copy(courseConfigUrl = "https://templates.test/config.json"))
            val service =
                testCourseTemplateService(
                    TemplateCatalogRepository(db),
                    provider,
                    testDatabaseDispatcher(db),
                    testRefreshDispatcher,
                )
            val refresh = async { runCatching { service.refresh(course) } }

            started.await()
            assertTrue(registry.delete(course.id, course.revision))
            service.invalidateCourse(course.id)
            refresh.await()

            assertEquals(0L, transaction(db) { TemplateCatalogsTable.selectAll().count() })
            assertEquals(TemplateCatalogState.UNCONFIGURED, service.status(course).state)
        }

    @Test
    fun `activation rejects a changed manifest source`() =
        assertActivationRejected { configuration ->
            configuration.copy(courseConfigUrl = "https://templates.test/new.json")
        }

    @Test
    fun `activation rejects a changed extraction policy`() =
        assertActivationRejected { configuration ->
            configuration.copy(highlightLanguages = listOf("kotlin"))
        }

    private fun assertActivationRejected(update: (CourseConfiguration) -> CourseConfiguration) =
        runBlocking {
            val archiveStarted = CompletableDeferred<Unit>()
            val releaseArchive = CompletableDeferred<Unit>()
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
                        archiveStarted.complete(Unit)
                        withContext(NonCancellable) { releaseArchive.await() }
                        return templateZip("Pack/functions.py" to "print('template')")
                    }
                }
            val db = testDatabase("templates-stale-${java.util.UUID.randomUUID()}")
            val registry = CourseConfigurationRepository(db)
            val course = registry.create(testCourseConfiguration().copy(courseConfigUrl = "https://templates.test/old.json"))
            val service =
                testCourseTemplateService(
                    TemplateCatalogRepository(db),
                    provider,
                    testDatabaseDispatcher(db),
                    testRefreshDispatcher,
                )
            val enrichment = async { service.enrich(course, 96, templateContentResponse("print('student')")) }

            archiveStarted.await()
            registry.replace(
                course.id,
                course.revision,
                update(course.configuration),
            )
            releaseArchive.complete(Unit)
            enrichment.await()

            assertEquals(0L, transaction(db) { TemplateFilesTable.selectAll().count() })
            assertEquals(
                0L,
                transaction(db) {
                    TemplateModulesTable
                        .selectAll()
                        .count { it[TemplateModulesTable.activeDescriptorHash] != null }
                        .toLong()
                },
            )
        }
}
