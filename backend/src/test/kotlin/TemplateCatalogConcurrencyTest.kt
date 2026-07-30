package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.courses.*
import fi.aalto.cs.hanami.templates.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TemplateCatalogConcurrencyTest : DatabaseTestSupport() {
    @Test
    fun `concurrent service refreshes share database catalog identity`() =
        runBlocking {
            val provider =
                object : TemplateCatalogProvider {
                    override suspend fun manifest(
                        sourceUrl: String,
                        timeoutMillis: Long,
                    ) = TemplateManifest(
                        "1",
                        listOf(TemplateModuleDescriptor("Pack", "https://templates.test/pack.zip", "1")),
                        emptyMap(),
                    )

                    override suspend fun archive(
                        descriptor: TemplateModuleDescriptor,
                        timeoutMillis: Long,
                    ) = error("archive should not be fetched")
                }
            val db = testDatabase("templates-upsert-${java.util.UUID.randomUUID()}")
            val course =
                CourseConfigurationRepository(db).create(
                    testCourseConfiguration().copy(courseConfigUrl = "https://templates.test/config.json"),
                )
            val services =
                listOf(
                    testCourseTemplateService(
                        TemplateCatalogRepository(db),
                        provider,
                        testDatabaseDispatcher(db),
                        testRefreshDispatcher,
                    ),
                    testCourseTemplateService(
                        TemplateCatalogRepository(db),
                        provider,
                        testDatabaseDispatcher(db),
                        testRefreshDispatcher,
                    ),
                )

            services.map { service -> async { service.refresh(course) } }.awaitAll()

            assertEquals(1L, transaction(db) { TemplateCatalogsTable.selectAll().count() })
            assertEquals(1L, transaction(db) { TemplateModulesTable.selectAll().count() })
            assertTrue(services.all { it.status(course).state == TemplateCatalogState.READY })
        }
}
