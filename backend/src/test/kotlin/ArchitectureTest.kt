package fi.aalto.cs.hanami

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ArchitectureTest {
    private val sourceRoot = Path.of("src/main/kotlin")

    @Test
    fun `source paths agree with package declarations`() {
        kotlinSources().forEach { file ->
            val packageName =
                file
                    .readText()
                    .lineSequence()
                    .firstOrNull { it.startsWith("package ") }
                    ?.removePrefix("package ")
                    ?: error("missing package in $file")
            val relativeDirectory = sourceRoot.relativize(file.parent).toString().replace('\\', '/')
            val expectedDirectory = packageName.removePrefix("fi.aalto.cs.hanami").trimStart('.').replace('.', '/')
            assertEquals(expectedDirectory, relativeDirectory, "package/path mismatch in $file")
        }
    }

    @Test
    fun `domain and model files do not contain Exposed persistence declarations`() {
        val modelFileName = Regex(".*(?:Model|Models|Contracts|Info|Record|Summary)\\.kt")
        kotlinSources()
            .filter { file ->
                val name = file.fileName.toString()
                modelFileName.matches(name) || name.startsWith("Stored") || name == "Rubric.kt"
            }.forEach { file ->
                val source = file.readText()
                assertFalse("org.jetbrains.exposed" in source, "domain or model file imports Exposed: $file")
                assertFalse(Regex("""object\s+\w+Table\s*:\s*Table\(""").containsMatchIn(source), "domain or model file declares a table: $file")
            }
    }

    @Test
    fun `route files do not import persistence or raw A plus transport`() {
        val declaredInfrastructure = declaredInfrastructureTypes()
        assertTrue(declaredInfrastructure.isNotEmpty(), "no infrastructure types were discovered under $sourceRoot")
        kotlinSources()
            .filter { it.isRouteSource() }
            .forEach { file ->
                val source = file.readText()
                assertFalse("org.jetbrains.exposed" in source, "route file imports Exposed: $file")
                assertFalse("fi.aalto.cs.hanami.aplus.internal" in source, "route file imports raw A+ DTOs: $file")
                assertFalse("fi.aalto.cs.hanami.aplus.AplusClient" in source, "route file imports A+ transport: $file")
                assertFalse("fi.aalto.cs.hanami.concurrency" in source, "route file performs concurrent orchestration: $file")
                assertFalse("Dispatchers.IO" in source, "route file dispatches repository work: $file")
                assertFalse(
                    Regex(
                        """(?m)^import fi\.aalto\.cs\..*\.\w*(?:Store|Repository|Cache|Source|Publisher|Client)$""",
                    ).containsMatchIn(source),
                    "route file imports infrastructure directly: $file",
                )
                val declared = declaredInfrastructure.filter { Regex("""\b$it\b""").containsMatchIn(source) }
                assertTrue(declared.isEmpty(), "route file references infrastructure $declared: $file")
                val infrastructureTypes =
                    INFRASTRUCTURE_TYPE
                        .findAll(source)
                        .map { it.value }
                        .filterNot { it in TRANSPORT_TYPES }
                        .toSet()
                assertTrue(infrastructureTypes.isEmpty(), "route file references infrastructure $infrastructureTypes: $file")
            }
    }

    @Test
    fun `lower packages do not depend on application configuration`() {
        kotlinSources()
            .filter { it.parent != sourceRoot && it.topLevelPackage() != "app" }
            .forEach { file ->
                assertFalse(
                    "fi.aalto.cs.hanami.app.BackendConfig" in file.readText(),
                    "lower package imports application configuration: $file",
                )
            }
    }

    @Test
    fun `request id MDC key is rendered by logback`() {
        val application = sourceRoot.resolve("Application.kt").readText()
        val logback = Path.of("src/main/resources/logback.xml").readText()

        assertTrue("callIdMdc(\"call-id\")" in application)
        assertTrue("%X{call-id}" in logback)
    }

    @Test
    fun `route modules receive explicit dependencies`() {
        kotlinSources()
            .filter { it.parent != sourceRoot && it.isRouteSource() && it.fileName.toString() != "HttpRouting.kt" }
            .forEach { file ->
                val source = file.readText()
                assertFalse("fi.aalto.cs.hanami.AppServices" in source, "route module imports the application service container: $file")
                assertFalse("services." in source, "route module reaches through a service container: $file")
            }
    }

    @Test
    fun `every discovered package has exactly one architecture classification`() {
        val discovered =
            kotlinSources()
                .filter { it.parent != sourceRoot }
                .mapTo(mutableSetOf()) { it.topLevelPackage() }
        val classified = FEATURE_PACKAGES + FOUNDATION_PACKAGES + ADAPTER_PACKAGES

        assertEquals(classified, discovered, "top-level package classifications must be complete")
        assertTrue(FEATURE_PACKAGES.intersect(FOUNDATION_PACKAGES).isEmpty())
        assertTrue(FEATURE_PACKAGES.intersect(ADAPTER_PACKAGES).isEmpty())
        assertTrue(FOUNDATION_PACKAGES.intersect(ADAPTER_PACKAGES).isEmpty())
    }

    @Test
    fun `feature route groups do not import other feature routes`() {
        FEATURE_PACKAGES.forEach { feature ->
            kotlinSources()
                .filter {
                    sourceRoot
                        .relativize(it)
                        .toString()
                        .replace('\\', '/')
                        .startsWith("$feature/")
                }.filter { it.fileName.toString().contains("Route") }
                .forEach { file ->
                    val source = file.readText()
                    (FEATURE_PACKAGES - feature).forEach { other ->
                        assertFalse(
                            Regex(
                                """(?m)^import fi\.aalto\.cs\.hanami\.$other\.[A-Za-z0-9_.]*Routes?$""",
                            ).containsMatchIn(source),
                            "feature route imports another feature route package: $file imports $other",
                        )
                    }
                }
        }
    }

    @Test
    fun `A plus internals stay in the adapter package`() {
        kotlinSources()
            .filterNot {
                sourceRoot
                    .relativize(it)
                    .toString()
                    .replace('\\', '/')
                    .startsWith("aplus/")
            }.forEach { file ->
                assertFalse("fi.aalto.cs.hanami.aplus.internal" in file.readText(), "A+ internal import outside adapter: $file")
            }
    }

    @Test
    fun `feature cores do not depend on transport or the A plus adapter`() {
        kotlinSources()
            .filter { it.parent != sourceRoot }
            .filterNot { it.isRouteSource() }
            .filterNot { it.topLevelPackage() == "aplus" }
            .forEach { file ->
                val source = file.readText()
                assertFalse("fi.aalto.cs.hanami.AppServices" in source, "feature core imports application wiring: $file")
                assertFalse("fi.aalto.cs.hanami.http." in source, "feature core imports HTTP transport: $file")
                assertFalse("io.ktor.server." in source, "feature core imports Ktor server APIs: $file")
                assertFalse("fi.aalto.cs.hanami.aplus." in source, "feature core imports the A+ adapter: $file")
            }
    }

    @Test
    fun `core package dependencies are acyclic`() {
        val graph = mutableMapOf<String, MutableSet<String>>()
        kotlinSources()
            .filter { it.parent != sourceRoot }
            .filterNot { it.isRouteSource() }
            .forEach { file ->
                val sourcePackage = file.topLevelPackage()
                val imports =
                    Regex("""(?m)^import fi\.aalto\.cs\.hanami\.([a-z][a-z0-9]*)\.""")
                        .findAll(file.readText())
                        .map { it.groupValues[1] }
                        .filter { it != sourcePackage && it != "http" }
                graph.getOrPut(sourcePackage) { mutableSetOf() }.addAll(imports)
            }

        graph.keys.forEach { start ->
            val visited = mutableSetOf<String>()

            fun reachesStart(current: String): Boolean =
                graph[current].orEmpty().any { dependency ->
                    dependency == start || (visited.add(dependency) && reachesStart(dependency))
                }
            assertFalse(reachesStart(start), "core package dependency cycle starts at $start")
        }
    }

    @Test
    fun `feature sources do not use root package wildcard imports`() {
        kotlinSources()
            .filter { it.parent != sourceRoot }
            .forEach { file ->
                assertFalse("import fi.aalto.cs.hanami.*" in file.readText(), "feature source relies on root package wildcard: $file")
            }
    }

    @Test
    fun `production sources do not hide project dependencies behind wildcard imports`() {
        kotlinSources().forEach { file ->
            assertFalse(
                Regex("""(?m)^import fi\.aalto\.cs\..*\.\*$""").containsMatchIn(file.readText()),
                "project wildcard import obscures a dependency: $file",
            )
        }
    }

    @Test
    fun `HTTP error handling requires explicit boundary exception types`() {
        val errorHandling = sourceRoot.resolve("http/ErrorHandling.kt").readText()
        assertFalse("exception<IllegalArgumentException>" in errorHandling)
        assertFalse("exception<IOException>" in errorHandling)
        assertTrue("exception<InputValidationException>" in errorHandling)
        assertTrue("exception<AplusException>" in errorHandling)
        assertTrue("exception<OutboundResourceException>" in errorHandling)
        assertTrue("exception<CancellationException>" in errorHandling)
    }

    @Test
    fun `HTTP errors use the request-correlated response boundary`() {
        kotlinSources()
            .filterNot { sourceRoot.relativize(it).toString().replace('\\', '/') == "http/ErrorHandling.kt" }
            .forEach { file ->
                assertFalse("ErrorBody(" in file.readText(), "HTTP error bypasses request correlation: $file")
            }
    }

    @Test
    fun `broad recovery catches preserve coroutine cancellation`() {
        fun assertCancellationPrecedesFallback(
            source: String,
            context: String,
        ) {
            val cancellation = source.indexOf("catch (error: CancellationException)")
            val fallback =
                listOf("catch (error: Exception)", "catch (_: Exception)")
                    .map(source::indexOf)
                    .filter { it >= 0 }
                    .minOrNull() ?: -1
            assertTrue(cancellation >= 0, "$context lacks an explicit CancellationException catch")
            assertTrue(fallback >= 0, "$context lacks its expected recovery catch")
            assertTrue(cancellation < fallback, "$context catches Exception before cancellation")
        }

        val publication = sourceRoot.resolve("grading/GradePublicationService.kt").readText()
        assertCancellationPrecedesFallback(
            publication.substringAfter("if (manualExercise)").substringBefore("} else if (!resumablePublishedSend)"),
            "GradePublicationService manual delivery",
        )
        assertCancellationPrecedesFallback(
            publication.substringAfter("private suspend fun recordingState").substringBefore("private fun publicationResult"),
            "GradePublicationService.recordingState",
        )
        val application = sourceRoot.resolve("Application.kt").readText()
        assertCancellationPrecedesFallback(
            application.substringAfter("suspend fun isReady").substringBefore("fun scrapeMetrics"),
            "AppServices.isReady",
        )
        val templates = sourceRoot.resolve("templates/TemplateSubmissionEnricher.kt").readText()
        assertCancellationPrecedesFallback(
            templates.substringAfter("private suspend fun activateModules").substringBefore("private suspend fun enrichFile"),
            "TemplateSubmissionEnricher.activateModules",
        )
    }

    @Test
    fun `runtime environment variables stay exposed across deployment surfaces`() {
        val config = sourceRoot.resolve("app/BackendConfig.kt").readText()
        val frontendEnvironment = Path.of("../frontend/src/env.ts").readText()
        val environmentExample = Path.of("../.env.example").readText()
        val compose = Path.of("../docker-compose.yml").readText()
        val developmentCompose = Path.of("../docker-compose.dev.yml").readText()
        val documentation = Path.of("../docs/src/content/docs/reference/environment-variables.md").readText()
        val backendVariables =
            Regex("\"([A-Z][A-Z0-9_]+)\"")
                .findAll(config)
                .mapTo(mutableSetOf()) { it.groupValues[1] }
        val frontendVariables =
            Regex("""(?m)^\s*([A-Z][A-Z0-9_]+):\s*\{""")
                .findAll(frontendEnvironment)
                .mapTo(mutableSetOf()) { it.groupValues[1] }
        val composeVariables =
            Regex("""\$\{([A-Z][A-Z0-9_]*)""")
                .findAll("$compose\n$developmentCompose")
                .mapTo(mutableSetOf()) { it.groupValues[1] }
        val documentedVariables = backendVariables + frontendVariables + composeVariables
        assertTrue(
            backendVariables.size >= MINIMUM_BACKEND_VARIABLE_COUNT,
            "BackendConfig names ${backendVariables.size} environment variables, expected at least " +
                "$MINIMUM_BACKEND_VARIABLE_COUNT; the inventory derivation has likely collapsed",
        )
        assertTrue(frontendVariables.isNotEmpty(), "the frontend environment schema no longer names its variables")
        assertTrue(composeVariables.isNotEmpty(), "Compose no longer names its interpolated variables")

        (backendVariables - EXAMPLE_OMISSIONS).forEach { variable ->
            assertTrue(Regex("(?m)^#?$variable=").containsMatchIn(environmentExample), "$variable is missing from .env.example")
        }
        (backendVariables - COMPOSE_OMISSIONS).forEach { variable ->
            assertTrue(Regex("(?m)^\\s+$variable:").containsMatchIn(compose), "$variable is not passed through Compose")
        }
        documentedVariables.forEach { variable ->
            assertTrue(
                Regex("""`$variable(?:=[^`]*)?`""").containsMatchIn(documentation),
                "$variable is missing from environment-variable documentation",
            )
        }
    }

    @Test
    fun `production code does not use the process wide IO dispatcher`() {
        val sources = kotlinSources().associateWith { it.readText() }
        sources.forEach { (file, source) ->
            assertFalse(
                "Dispatchers.IO" in source,
                "production code reaches for the process-wide IO dispatcher: $file",
            )
        }
    }

    private fun kotlinSources(): List<Path> = Files.walk(sourceRoot).use { paths -> paths.filter { it.extension == "kt" }.toList() }

    private fun declaredInfrastructureTypes(): Set<String> =
        kotlinSources()
            .flatMap { file ->
                TOP_LEVEL_DECLARATION
                    .findAll(file.readText())
                    .map { it.groupValues[1] }
                    .toList()
            }.filterTo(mutableSetOf()) { INFRASTRUCTURE_TYPE.matches(it) }

    private fun Path.isRouteSource(): Boolean {
        val name = fileName.toString()
        return topLevelPackage() == "http" ||
            name.contains("Route") ||
            name == "PublicCourseSettingsApi.kt" ||
            name == "PublicCourseSettingsDecoder.kt"
    }

    private fun Path.topLevelPackage(): String =
        sourceRoot
            .relativize(this)
            .firstOrNull()
            ?.toString()
            .orEmpty()

    private companion object {
        val TOP_LEVEL_DECLARATION = Regex("""(?m)^(?:[a-z]+ )*(?:class|object|interface) ([A-Z]\w*)""")
        val INFRASTRUCTURE_TYPE = Regex("""\b[A-Z][A-Za-z0-9]*(?:Store|Repository|Cache|Source|Publisher|Client)\b""")

        /** Framework types that routing wiring names even though they are not project infrastructure. */
        val TRANSPORT_TYPES = setOf("OpenApiDocSource")

        val FEATURE_PACKAGES =
            setOf(
                "auth",
                "codequestions",
                "courseconfig",
                "courses",
                "feedback",
                "grading",
                "manualgrading",
                "preferences",
                "submissions",
                "templates",
            )

        val FOUNDATION_PACKAGES =
            setOf(
                "concurrency",
                "content",
                "encoding",
                "ids",
                "outbound",
                "validation",
            )

        val ADAPTER_PACKAGES = setOf("aplus", "app", "http", "persistence")

        /** The derivation currently finds about 30 variables; well under this means it broke, not that config shrank. */
        const val MINIMUM_BACKEND_VARIABLE_COUNT = 25

        /** Variables Compose supplies, so the example file leaves them out. */
        val EXAMPLE_OMISSIONS = setOf("POSTGRES_URL")

        /** Variables that only a native run sets. */
        val COMPOSE_OMISSIONS = setOf("ALLOW_IN_MEMORY_DATABASE")
    }
}
