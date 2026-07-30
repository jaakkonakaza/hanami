package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.courses.*
import fi.aalto.cs.hanami.templates.*
import kotlinx.coroutines.runBlocking
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TemplateEnrichmentTest : DatabaseTestSupport() {
    @Test
    fun `matches exact paths and unique basenames without accepting ambiguous names`() =
        runBlocking {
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
                    ) = templateZip(
                        "Pack/src/main.py" to "same\nstub",
                        "Pack/a/util.py" to "first\nstub",
                        "Pack/b/util.py" to "second\nstub",
                    )
                }
            val db = testDatabase("templates-matching-${java.util.UUID.randomUUID()}")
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

            assertEquals(
                listOf(0),
                service
                    .enrich(course, 96, templateContentResponse("same\nchanged", "src/main.py"))
                    .files
                    .single()
                    .unchangedLines,
            )
            assertEquals(
                listOf(0),
                service
                    .enrich(course, 96, templateContentResponse("same\nchanged", "main.py"))
                    .files
                    .single()
                    .unchangedLines,
            )
            assertTrue(
                service
                    .enrich(course, 96, templateContentResponse("first\nchanged", "util.py"))
                    .files
                    .single()
                    .unchangedLines
                    .isEmpty(),
            )
            assertEquals(
                listOf(0),
                service
                    .enrich(course, 96, templateContentResponse("first\nchanged", "a/util.py"))
                    .files
                    .single()
                    .unchangedLines,
            )
            assertTrue(
                service
                    .enrich(course, 96, templateContentResponse("same\nchanged", "Main.py"))
                    .files
                    .single()
                    .unchangedLines
                    .isEmpty(),
            )
        }

    @Test
    fun `flags files whose every line is unchanged from the template`() =
        runBlocking {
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
                    ) = templateZip("Pack/functions.py" to "line1\nline2\n")
                }
            val db = testDatabase("templates-matches-${java.util.UUID.randomUUID()}")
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

            val untouched = service.enrich(course, 96, templateContentResponse("line1\nline2\n")).files.single()
            assertTrue(untouched.matchesTemplate, "an exact copy of the template matches")
            assertEquals(listOf(0, 1, 2), untouched.unchangedLines)

            val edited = service.enrich(course, 96, templateContentResponse("line1\nchanged\n")).files.single()
            assertFalse(edited.matchesTemplate)

            val truncated = service.enrich(course, 96, templateContentResponse("line1")).files.single()
            assertFalse(truncated.matchesTemplate, "deleting template lines is student work, not an untouched file")
            assertEquals(listOf(0), truncated.unchangedLines)

            val empty = service.enrich(course, 96, templateContentResponse("")).files.single()
            assertFalse(empty.matchesTemplate)

            val unrelated = service.enrich(course, 96, templateContentResponse("line1\nline2\n", "other.py")).files.single()
            assertFalse(unrelated.matchesTemplate)
        }

    @Test
    fun `module errors suppress matching active descriptors`() =
        runBlocking {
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
                    ) = templateZip("Pack/functions.py" to "same\nstub")
                }
            val db = testDatabase("templates-module-error-${java.util.UUID.randomUUID()}")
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
            assertEquals(
                listOf(0),
                service
                    .enrich(course, 96, templateContentResponse("same\nchanged"))
                    .files
                    .single()
                    .unchangedLines,
            )

            transaction(db) {
                TemplateModulesTable.update({ TemplateModulesTable.courseId eq course.id }) {
                    it[TemplateModulesTable.state] = "ERROR"
                    it[TemplateModulesTable.retryAt] = null
                    it[TemplateModulesTable.errorCode] = "INVALID_URL"
                }
            }

            assertTrue(
                service
                    .enrich(course, 96, templateContentResponse("same\nchanged"))
                    .files
                    .single()
                    .unchangedLines
                    .isEmpty(),
            )
            assertEquals(0, service.status(course).cachedModules)
        }

    @Test
    fun `image submissions never receive template lines`() =
        runBlocking {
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
                        return templateZip("Pack/diagram.svg" to "<svg><path /></svg>")
                    }
                }
            val db = testDatabase("templates-images-${java.util.UUID.randomUUID()}")
            val course =
                CourseConfigurationRepository(db).create(
                    testCourseConfiguration().copy(
                        courseConfigUrl = "https://templates.test/config.json",
                        templates =
                            CourseTemplateSettings.automatic().copy(
                                automaticExtensions = false,
                                extensions = listOf("svg"),
                            ),
                    ),
                )
            val service =
                testCourseTemplateService(
                    TemplateCatalogRepository(db),
                    provider,
                    testDatabaseDispatcher(db),
                    testRefreshDispatcher,
                )

            val response = templateContentResponse("<svg><path /></svg>", "diagram.svg")

            assertTrue(
                service
                    .enrich(course, 96, response)
                    .files
                    .single()
                    .unchangedLines
                    .isEmpty(),
            )
            assertEquals(0, archiveFetches.get())
        }

    @Test
    fun `empty extension settings disable template fetching`() =
        runBlocking {
            val manifestFetches = AtomicInteger()
            val provider =
                object : TemplateCatalogProvider {
                    override suspend fun manifest(
                        sourceUrl: String,
                        timeoutMillis: Long,
                    ): TemplateManifest {
                        manifestFetches.incrementAndGet()
                        return TemplateManifest("1", emptyList(), emptyMap())
                    }

                    override suspend fun archive(
                        descriptor: TemplateModuleDescriptor,
                        timeoutMillis: Long,
                    ) = error("archive should not be fetched")
                }
            val db = testDatabase("templates-disabled-${java.util.UUID.randomUUID()}")
            val course =
                CourseConfigurationRepository(db).create(
                    testCourseConfiguration().copy(
                        courseConfigUrl = "https://templates.test/config.json",
                        templates = CourseTemplateSettings.automatic().copy(automaticExtensions = false),
                    ),
                )
            val service =
                testCourseTemplateService(
                    TemplateCatalogRepository(db),
                    provider,
                    testDatabaseDispatcher(db),
                    testRefreshDispatcher,
                )

            assertTrue(
                service
                    .enrich(course, 96, templateContentResponse("student"))
                    .files
                    .single()
                    .unchangedLines
                    .isEmpty(),
            )
            assertEquals(0, manifestFetches.get())
        }
}
