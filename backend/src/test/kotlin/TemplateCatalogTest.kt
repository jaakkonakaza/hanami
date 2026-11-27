package fi.aalto.cs.hanami

import fi.aalto.cs.aplus.courseconfig.CourseConfig
import fi.aalto.cs.hanami.courseconfig.TemplateConfigValidation
import fi.aalto.cs.hanami.courseconfig.TemplateConfigValidationError
import fi.aalto.cs.hanami.courses.*
import fi.aalto.cs.hanami.outbound.OutboundResourceFetcher
import fi.aalto.cs.hanami.templates.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TemplateCatalogTest : DatabaseTestSupport() {
    @Test
    fun `shared manifest versions retain canonical descriptor strings`() =
        runBlocking {
            val json = """{
            "id":"1","name":"Course","modules":[
                {"name":"Pack","url":"https://templates.test/pack.zip","version":"01.02"}
            ],"exerciseModules":{}
        }"""
            val provider =
                CourseConfigZipTemplateProvider(
                    fetcher = OutboundResourceFetcher { _, _, _ -> json.encodeToByteArray() },
                )
            val manifest = provider.manifest("https://templates.test/config.json", 1_000)
            assertEquals("1.2", manifest.modules.single().version)
        }

    @Test
    fun `parsed manifest over a structural limit leaves only the catalog error state`() =
        runBlocking {
            val db = testDatabase("templates-manifest-limits-${java.util.UUID.randomUUID()}")
            val repository = TemplateCatalogRepository(db)
            val course =
                CourseConfigurationRepository(db).create(
                    testCourseConfiguration().copy(courseConfigUrl = "https://templates.test/config.json"),
                )
            val validModule =
                CourseConfig.Module(
                    name = "Pack",
                    url = "https://templates.test/pack.zip",
                )
            var manifest =
                templateConfigJson(
                    course.id,
                    modules = listOf(validModule),
                    exerciseModules = mapOf(96L to mapOf("en" to "Pack")),
                )
            val provider =
                CourseConfigZipTemplateProvider(
                    fetcher =
                        OutboundResourceFetcher { _, _, _ ->
                            manifest.encodeToByteArray()
                        },
                )
            val service =
                testCourseTemplateService(
                    repository,
                    provider,
                    testDatabaseDispatcher(db),
                    testRefreshDispatcher,
                )

            assertEquals(TemplateCatalogState.READY, service.refresh(course).state)
            assertNotNull(repository.loadModule(course.id, "Pack"))
            manifest =
                templateConfigJson(
                    course.id,
                    modules =
                        List(TemplateConfigValidation.MAX_MODULES + 1) {
                            validModule.copy(name = "Pack$it")
                        },
                    exerciseModules = mapOf(96L to mapOf("en" to "Pack0")),
                )

            val status = service.refresh(course)

            assertEquals(TemplateCatalogState.ERROR, status.state)
            assertEquals(TemplateConfigValidationError.TOO_MANY_MODULES.code, status.errorCode)
            assertEquals(0, status.discoveredModules)
            assertEquals(0, status.cachedModules)
            assertNull(repository.loadModule(course.id, "Pack"))
            val persisted = assertNotNull(repository.loadCatalog(course.id))
            assertEquals(TemplateCatalogState.ERROR, persisted.snapshot.state)
            assertEquals(emptyMap(), persisted.snapshot.exerciseModules)
            service.close()
        }

    @Test
    fun `malformed parsed manifest clears the previously valid catalog`() =
        runBlocking {
            val db = testDatabase("templates-malformed-manifest-${java.util.UUID.randomUUID()}")
            val repository = TemplateCatalogRepository(db)
            val course =
                CourseConfigurationRepository(db).create(
                    testCourseConfiguration().copy(courseConfigUrl = "https://templates.test/config.json"),
                )
            var manifest =
                templateConfigJson(
                    course.id,
                    modules =
                        listOf(
                            CourseConfig.Module(
                                name = "Pack",
                                url = "https://templates.test/pack.zip",
                            ),
                        ),
                    exerciseModules = mapOf(96L to mapOf("en" to "Pack")),
                )
            val service =
                testCourseTemplateService(
                    repository,
                    CourseConfigZipTemplateProvider(
                        fetcher =
                            OutboundResourceFetcher { _, _, _ ->
                                manifest.encodeToByteArray()
                            },
                    ),
                    testDatabaseDispatcher(db),
                    testRefreshDispatcher,
                )

            assertEquals(TemplateCatalogState.READY, service.refresh(course).state)
            assertNotNull(repository.loadModule(course.id, "Pack"))
            manifest = """{"id":"""

            val status = service.refresh(course)

            assertEquals(TemplateCatalogState.ERROR, status.state)
            assertEquals(TemplateConfigValidationError.INVALID_DOCUMENT.code, status.errorCode)
            assertEquals(0, status.discoveredModules)
            assertNull(repository.loadModule(course.id, "Pack"))
            assertEquals(emptyMap(), assertNotNull(repository.loadCatalog(course.id)).snapshot.exerciseModules)
            service.close()
        }

    @Test
    fun `provider manifest over a string limit leaves only the catalog error state`() =
        runBlocking {
            val db = testDatabase("templates-manifest-string-limits-${java.util.UUID.randomUUID()}")
            val repository = TemplateCatalogRepository(db)
            val course =
                CourseConfigurationRepository(db).create(
                    testCourseConfiguration().copy(courseConfigUrl = "https://templates.test/config.json"),
                )
            val validModule =
                TemplateModuleDescriptor(
                    name = "Pack",
                    url = "https://templates.test/pack.zip",
                    version = "1.0",
                )
            var manifest =
                TemplateManifest(
                    courseId = course.id.toString(),
                    modules = listOf(validModule),
                    exerciseModules = mapOf(96L to mapOf("en" to "Pack")),
                )
            val provider =
                object : TemplateCatalogProvider {
                    override suspend fun manifest(
                        sourceUrl: String,
                        timeoutMillis: Long,
                    ) = manifest

                    override suspend fun archive(
                        descriptor: TemplateModuleDescriptor,
                        timeoutMillis: Long,
                    ) = error("archive should not be fetched")
                }
            val service =
                testCourseTemplateService(
                    repository,
                    provider,
                    testDatabaseDispatcher(db),
                    testRefreshDispatcher,
                )

            assertEquals(TemplateCatalogState.READY, service.refresh(course).state)
            manifest =
                manifest.copy(
                    modules =
                        listOf(
                            validModule.copy(
                                version =
                                    "1".repeat(
                                        TemplateConfigValidation.MAX_MODULE_VERSION_CHARS + 1,
                                    ),
                            ),
                        ),
                )

            val status = service.refresh(course)

            assertEquals(TemplateCatalogState.ERROR, status.state)
            assertEquals(TemplateConfigValidationError.INVALID_MODULE_DESCRIPTOR.code, status.errorCode)
            assertEquals(0, status.discoveredModules)
            assertNull(repository.loadModule(course.id, "Pack"))
            assertEquals(emptyMap(), assertNotNull(repository.loadCatalog(course.id)).snapshot.exerciseModules)
            service.close()
        }

    @Test
    fun `a completed refresh is removed before the next forced refresh`() =
        runBlocking {
            val manifestFetches = AtomicInteger()
            val provider =
                object : TemplateCatalogProvider {
                    override suspend fun manifest(
                        sourceUrl: String,
                        timeoutMillis: Long,
                    ) = TemplateManifest(
                        courseId = "1",
                        modules = emptyList(),
                        exerciseModules = emptyMap(),
                    ).also { manifestFetches.incrementAndGet() }

                    override suspend fun archive(
                        descriptor: TemplateModuleDescriptor,
                        timeoutMillis: Long,
                    ) = error("archive should not be fetched")
                }
            val db = testDatabase("templates-fast-refresh-${java.util.UUID.randomUUID()}")
            val course =
                CourseConfigurationRepository(db).create(
                    testCourseConfiguration().copy(courseConfigUrl = "https://templates.test/config.json"),
                )
            val service =
                testCourseTemplateService(
                    TemplateCatalogRepository(db),
                    provider,
                    Dispatchers.Unconfined,
                    refreshDispatcher = Dispatchers.Unconfined,
                )

            service.refresh(course)
            service.refresh(course)

            assertEquals(2, manifestFetches.get())
            service.close()
        }

    @Test
    fun `refreshes lazily coalesces activation and selects best language template`() =
        runBlocking {
            val manifestFetches = AtomicInteger()
            val archiveFetches = AtomicInteger()
            val provider =
                object : TemplateCatalogProvider {
                    override suspend fun manifest(
                        sourceUrl: String,
                        timeoutMillis: Long,
                    ): TemplateManifest {
                        manifestFetches.incrementAndGet()
                        return TemplateManifest(
                            courseId = "1",
                            modules =
                                listOf(
                                    TemplateModuleDescriptor("PythonPack", "https://templates.test/en.zip", "1.0"),
                                    TemplateModuleDescriptor("PythonPackFi", "https://templates.test/fi.zip", "1.0"),
                                ),
                            exerciseModules =
                                mapOf(
                                    96L to mapOf("en" to "PythonPack", "fi" to "PythonPackFi"),
                                ),
                        )
                    }

                    override suspend fun archive(
                        descriptor: TemplateModuleDescriptor,
                        timeoutMillis: Long,
                    ): ByteArray {
                        archiveFetches.incrementAndGet()
                        val content =
                            if (descriptor.name == "PythonPack") {
                                "# English starter\ndef hello():\n    raise NotImplementedError"
                            } else {
                                "# Suomenkielinen pohja\ndef hello():\n    raise NotImplementedError"
                            }
                        return templateZip("${descriptor.name}/functions.py" to content)
                    }
                }
            val db = testDatabase("templates-${java.util.UUID.randomUUID()}")
            val course =
                CourseConfigurationRepository(db).create(
                    testCourseConfiguration().copy(
                        languages = listOf("en", "fi"),
                        courseConfigUrl = "https://templates.test/config.json",
                    ),
                )
            val service =
                testCourseTemplateService(
                    TemplateCatalogRepository(db),
                    provider,
                    testDatabaseDispatcher(db),
                    testRefreshDispatcher,
                )
            val submission = "# Suomenkielinen pohja\ndef hello():\n    return 'hei'"
            val response = templateContentResponse(submission)

            val results = List(4) { async { service.enrich(course, 96, response) } }.awaitAll()

            assertEquals(1, manifestFetches.get())
            assertEquals(2, archiveFetches.get())
            assertTrue(results.all { it.files.single().unchangedLines == listOf(0, 1) })
            assertEquals(TemplateCatalogState.READY, service.status(course).state)
            assertEquals(2, service.status(course).cachedModules)
        }

    @Test
    fun `course mismatch suppresses templates and records an error`() =
        runBlocking {
            val provider =
                object : TemplateCatalogProvider {
                    override suspend fun manifest(
                        sourceUrl: String,
                        timeoutMillis: Long,
                    ) = TemplateManifest("439", emptyList(), emptyMap())

                    override suspend fun archive(
                        descriptor: TemplateModuleDescriptor,
                        timeoutMillis: Long,
                    ) = error("archive should not be fetched")
                }
            val db = testDatabase("templates-mismatch-${java.util.UUID.randomUUID()}")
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

            val result = service.enrich(course, 96, templateContentResponse("print('student')"))

            assertTrue(
                result.files
                    .single()
                    .unchangedLines
                    .isEmpty(),
            )
            assertEquals(TemplateCatalogState.ERROR, service.status(course).state)
            assertEquals("COURSE_ID_MISMATCH", service.status(course).errorCode)
        }

    @Test
    fun `failed manifest checks use backoff without renewing catalog age`() =
        runBlocking {
            var now = 0L
            val errorFetches = AtomicInteger()
            val failingProvider =
                object : TemplateCatalogProvider {
                    override suspend fun manifest(
                        sourceUrl: String,
                        timeoutMillis: Long,
                    ): TemplateManifest {
                        errorFetches.incrementAndGet()
                        error("unavailable")
                    }

                    override suspend fun archive(
                        descriptor: TemplateModuleDescriptor,
                        timeoutMillis: Long,
                    ) = error("archive should not be fetched")
                }
            val errorDb = testDatabase("templates-error-ttl-${java.util.UUID.randomUUID()}")
            val errorCourse =
                CourseConfigurationRepository(errorDb).create(
                    testCourseConfiguration().copy(courseConfigUrl = "https://templates.test/config.json"),
                )
            val errorService =
                testCourseTemplateService(
                    TemplateCatalogRepository(errorDb),
                    failingProvider,
                    testDatabaseDispatcher(errorDb),
                    testRefreshDispatcher,
                    catalogFreshMillis = 10,
                    catalogMaxAgeMillis = 20,
                    nowMillis = { now },
                    retryDelayMillis = { 10 },
                )

            errorService.enrich(errorCourse, 96, templateContentResponse("x"))
            errorService.enrich(errorCourse, 96, templateContentResponse("x"))
            assertEquals(1, errorFetches.get())
            now = 11
            errorService.enrich(errorCourse, 96, templateContentResponse("x"))
            eventually { errorFetches.get() == 2 }
            assertEquals(2, errorFetches.get())

            now = 0
            val staleFetches = AtomicInteger()
            val staleProvider =
                object : TemplateCatalogProvider {
                    override suspend fun manifest(
                        sourceUrl: String,
                        timeoutMillis: Long,
                    ): TemplateManifest =
                        if (staleFetches.incrementAndGet() == 1) {
                            TemplateManifest("1", emptyList(), emptyMap())
                        } else {
                            error("unavailable")
                        }

                    override suspend fun archive(
                        descriptor: TemplateModuleDescriptor,
                        timeoutMillis: Long,
                    ) = error("archive should not be fetched")
                }
            val staleDb = testDatabase("templates-stale-ttl-${java.util.UUID.randomUUID()}")
            val staleCourse =
                CourseConfigurationRepository(staleDb).create(
                    testCourseConfiguration().copy(courseConfigUrl = "https://templates.test/config.json"),
                )
            val staleService =
                testCourseTemplateService(
                    TemplateCatalogRepository(staleDb),
                    staleProvider,
                    testDatabaseDispatcher(staleDb),
                    testRefreshDispatcher,
                    catalogFreshMillis = 10,
                    catalogMaxAgeMillis = 20,
                    nowMillis = { now },
                    retryDelayMillis = { 10 },
                )

            staleService.enrich(staleCourse, 96, templateContentResponse("x"))
            now = 11
            staleService.enrich(staleCourse, 96, templateContentResponse("x"))
            staleService.enrich(staleCourse, 96, templateContentResponse("x"))
            eventually {
                staleFetches.get() == 2 && staleService.status(staleCourse).state == TemplateCatalogState.STALE
            }
            assertEquals(2, staleFetches.get())
            assertEquals(TemplateCatalogState.STALE, staleService.status(staleCourse).state)
            now = 19
            staleService.enrich(staleCourse, 96, templateContentResponse("x"))
            assertEquals(2, staleFetches.get())
            now = 21
            staleService.enrich(staleCourse, 96, templateContentResponse("x"))
            assertEquals(3, staleFetches.get())
        }

    @Test
    fun `status ignores a catalog from another configured source`() =
        runBlocking {
            val provider =
                object : TemplateCatalogProvider {
                    override suspend fun manifest(
                        sourceUrl: String,
                        timeoutMillis: Long,
                    ) = TemplateManifest("1", emptyList(), emptyMap())

                    override suspend fun archive(
                        descriptor: TemplateModuleDescriptor,
                        timeoutMillis: Long,
                    ) = error("archive should not be fetched")
                }
            val db = testDatabase("templates-source-status-${java.util.UUID.randomUUID()}")
            val registry = CourseConfigurationRepository(db)
            val course = registry.create(testCourseConfiguration().copy(courseConfigUrl = "https://templates.test/old.json"))
            val service =
                testCourseTemplateService(
                    TemplateCatalogRepository(db),
                    provider,
                    testDatabaseDispatcher(db),
                    testRefreshDispatcher,
                )
            service.refresh(course)

            val updated =
                registry.replace(
                    course.id,
                    course.revision,
                    course.configuration.copy(courseConfigUrl = "https://templates.test/new.json"),
                )

            assertEquals(TemplateCatalogState.UNCONFIGURED, service.status(updated).state)
            assertEquals("https://templates.test/new.json", service.status(updated).source)
        }

    @Test
    fun `drops exercise mappings to unknown modules and indexes the valid ones`() =
        runBlocking {
            val provider =
                object : TemplateCatalogProvider {
                    override suspend fun manifest(
                        sourceUrl: String,
                        timeoutMillis: Long,
                    ) = TemplateManifest(
                        "1",
                        listOf(TemplateModuleDescriptor("Pack", "https://templates.test/pack.zip", "1")),
                        mapOf(
                            96L to mapOf("en" to "Pack"),
                            97L to mapOf("en" to "Missing"),
                        ),
                    )

                    override suspend fun archive(
                        descriptor: TemplateModuleDescriptor,
                        timeoutMillis: Long,
                    ) = error("archive should not be fetched")
                }
            val db = testDatabase("templates-unknown-module-${java.util.UUID.randomUUID()}")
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

            val status = service.refresh(course)

            assertEquals(TemplateCatalogState.READY, status.state)
            assertEquals(null, status.errorCode)
            assertEquals(1, status.discoveredModules)

            val moduleLess = service.enrich(course, 97, templateContentResponse("print('student')"))
            assertTrue(
                moduleLess.files
                    .single()
                    .unchangedLines
                    .isEmpty(),
            )
        }

    private suspend fun eventually(condition: suspend () -> Boolean) {
        repeat(100) {
            if (condition()) return
            delay(10)
        }
        assertTrue(condition())
    }

    private fun templateConfigJson(
        courseId: Long,
        modules: List<CourseConfig.Module>,
        exerciseModules: Map<Long, Map<String, String>>,
    ): String =
        Json.encodeToString(
            CourseConfig.Document(
                id = courseId.toString(),
                name = "Course",
                modules = modules,
                exerciseModules = exerciseModules,
            ),
        )
}
