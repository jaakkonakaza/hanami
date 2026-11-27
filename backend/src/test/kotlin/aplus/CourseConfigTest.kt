package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.aplus.courseconfig.ConfigVersion
import fi.aalto.cs.aplus.courseconfig.CourseConfig
import fi.aalto.cs.hanami.courseconfig.CourseConfigLoader
import fi.aalto.cs.hanami.courseconfig.TemplateConfigValidation
import fi.aalto.cs.hanami.courseconfig.TemplateConfigValidationError
import fi.aalto.cs.hanami.courseconfig.TemplateConfigValidationException
import fi.aalto.cs.hanami.courses.CourseStructureLimits
import fi.aalto.cs.hanami.outbound.OutboundResourceException
import fi.aalto.cs.hanami.outbound.OutboundResourcePolicy
import fi.aalto.cs.hanami.outbound.ValidatingOutboundResourceFetcher
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.InetAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CourseConfigTest {
    private val strictPolicy = OutboundResourcePolicy.STRICT

    @Test
    fun `isNonPublicHost blocks loopback, private, and link-local hosts`() {
        for (host in listOf(
            "localhost",
            "sub.localhost",
            "127.0.0.1",
            "10.1.2.3",
            "192.168.0.5",
            "172.16.0.1",
            "172.31.255.255",
            "169.254.169.254",
            "0.0.0.0",
            "::1",
            "100.64.0.1",
            "100.127.255.254",
            "fc00::1",
            "fd12::34",
            "fe80::1",
        )) {
            assertTrue(strictPolicy.isNonPublicHost(host), "expected $host to be blocked")
        }
    }

    @Test
    fun `isNonPublicHost allows public hosts`() {
        for (host in listOf(
            "gitmanager.cs.aalto.fi",
            "plus.cs.aalto.fi",
            "grader",
            "example.com",
            "8.8.8.8",
            "100.63.255.255",
            "100.128.0.1",
            "172.15.0.1",
            "172.32.0.1",
            "2606:4700:4700::1111",
        )) {
            assertFalse(strictPolicy.isNonPublicHost(host), "expected $host to be allowed")
        }
    }

    @Test
    fun `validateOutboundUrl rejects non-http schemes and private hosts`() {
        assertFailsWith<IllegalArgumentException> {
            strictPolicy.validateUrl("file:///etc/passwd")
        }
        assertFailsWith<IllegalArgumentException> {
            strictPolicy.validateUrl("http://169.254.169.254/latest/meta-data/")
        }
        assertFailsWith<IllegalArgumentException> {
            strictPolicy.validateUrl("not a url")
        }
        strictPolicy.validateUrl("https://gitmanager.cs.aalto.fi/static/x.json")
        strictPolicy.validateUrl("http://grader:8080/static/default/x.json")
    }

    @Test
    fun `validateOutboundUrl rejects ambiguous authorities and paths`() {
        val invalidUrls =
            listOf(
                "https://user:password@courses.example/course.json",
                "https://courses.example/course.json#section",
                "https://courses.example:0/course.json",
                "https://courses.example:65536/course.json",
                "https://courses.example:invalid/course.json",
                "https://courses.example/a/../course.json",
                "https://courses.example/./course.json",
                "https://courses.example/%2e%2e/course.json",
            )

        invalidUrls.forEach { url ->
            assertFailsWith<IllegalArgumentException>(url) {
                OutboundResourcePolicy(allowPrivateUrls = true).validateUrl(url)
            }
        }
    }

    @Test
    fun `validateOutboundUrl preserves supported query parameters`() {
        strictPolicy.validateUrl("https://courses.example/course.json?version=2&language=fi%20FI")
    }

    @Test
    fun `resolved private addresses are rejected`() {
        assertFailsWith<IllegalArgumentException> {
            strictPolicy.validateAddresses("course.test", listOf(InetAddress.getByName("127.0.0.1")))
        }
    }

    @Test
    fun `resolved non-public ranges are rejected`() {
        for (raw in listOf(
            "0.1.2.3",
            "100.64.0.1",
            "100.127.255.255",
            "192.0.2.1",
            "198.18.0.1",
            "198.51.100.1",
            "203.0.113.1",
            "240.0.0.1",
            "fc00::1",
            "fdff::1",
            "64:ff9b::7f00:1",
            "2001:db8::1",
            "2002:7f00:1::1",
        )) {
            assertFailsWith<IllegalArgumentException>(raw) {
                strictPolicy.validateAddresses("course.test", listOf(InetAddress.getByName(raw)))
            }
        }
    }

    @Test
    fun `a hostname with mixed public and non-public answers is rejected`() {
        assertFailsWith<IllegalArgumentException> {
            strictPolicy.validateAddresses(
                "course.test",
                listOf(InetAddress.getByName("8.8.8.8"), InetAddress.getByName("10.0.0.1")),
            )
        }
    }

    @Test
    fun `public resolved addresses are accepted`() {
        val result =
            runCatching {
                strictPolicy.validateAddresses(
                    "course.test",
                    listOf(InetAddress.getByName("8.8.8.8"), InetAddress.getByName("2606:4700:4700::1111")),
                )
            }

        assertTrue(result.isSuccess, result.exceptionOrNull()?.message)
    }

    @Test
    fun `fetch validates redirect targets`() =
        runBlocking {
            val requests = mutableListOf<String>()
            val client =
                HttpClient(
                    MockEngine { request ->
                        requests += request.url.toString()
                        respond(
                            content = byteArrayOf(),
                            status = HttpStatusCode.Found,
                            headers = headersOf(HttpHeaders.Location, "http://127.0.0.1/course.json"),
                        )
                    },
                ) {
                    followRedirects = false
                    install(HttpTimeout)
                }

            assertFailsWith<OutboundResourceException> {
                CourseConfigLoader.fetch(
                    "https://courses.example/course.json",
                    ValidatingOutboundResourceFetcher(client = client),
                )
            }
            assertEquals(listOf("https://courses.example/course.json"), requests)
        }

    @Test
    fun `fetch classifies malformed redirect locations as outbound failures`() {
        runBlocking {
            val client =
                HttpClient(
                    MockEngine {
                        respond(
                            content = byteArrayOf(),
                            status = HttpStatusCode.Found,
                            headers = headersOf(HttpHeaders.Location, "https://["),
                        )
                    },
                ) {
                    followRedirects = false
                    install(HttpTimeout)
                }

            assertFailsWith<OutboundResourceException> {
                CourseConfigLoader.fetch(
                    "https://courses.example/course.json",
                    ValidatingOutboundResourceFetcher(client = client),
                )
            }
        }
    }

    @Test
    fun `fetch bounds chunked response bodies`() {
        runBlocking {
            val oversized = ByteArray(5 * 1024 * 1024 + 1)
            val client =
                HttpClient(
                    MockEngine {
                        respond(ByteReadChannel(oversized))
                    },
                ) {
                    followRedirects = false
                    install(HttpTimeout)
                }

            assertFailsWith<OutboundResourceException> {
                CourseConfigLoader.fetch(
                    "https://courses.example/course.json",
                    ValidatingOutboundResourceFetcher(client = client),
                )
            }
        }
    }

    @Test
    fun `private outbound policy is isolated from strict policy`() {
        val privatePolicy = OutboundResourcePolicy(allowPrivateUrls = true)
        val loopback = listOf(InetAddress.getByName("127.0.0.1"))

        privatePolicy.validateUrl("http://127.0.0.1/course.json")
        privatePolicy.validateAddresses("localhost", loopback)
        assertFailsWith<IllegalArgumentException> {
            strictPolicy.validateUrl("http://127.0.0.1/course.json")
        }
        assertFailsWith<IllegalArgumentException> {
            strictPolicy.validateAddresses("localhost", loopback)
        }
    }

    @Test
    fun `deserializes an O1 style course config`() {
        val config =
            CourseConfigLoader.deserialize(
                """
                {
                  "id": "197",
                  "name": "O1",
                  "aPlusUrl": "https://plus.cs.aalto.fi/",
                  "languages": ["fi", "en"],
                  "modules": [
                    {"name": "Adventure", "url": "https://grader.example/Adventure.zip", "version": "1.0"}
                  ],
                  "exerciseModules": {
                    "31353": {"en": "Subprograms", "fi": "Aliohjelmia"}
                  },
                  "someFutureField": {"nested": true}
                }
                """.trimIndent(),
            )
        assertEquals("O1", config.name)
        assertEquals("Aliohjelmia", config.exerciseModules[31353L]?.get("fi"))
        assertEquals(1, config.modules.size)
    }

    @Test
    fun `deserialize classifies malformed documents as validation failures`() {
        val error =
            assertFailsWith<TemplateConfigValidationException> {
                CourseConfigLoader.deserialize("""{"id":""")
            }

        assertEquals(TemplateConfigValidationError.INVALID_DOCUMENT, error.validationError)
    }

    @Test
    fun `deserialize rejects template collections just above their limits`() {
        val module = CourseConfig.Module("Pack", "https://templates.example/pack.zip")
        val mappingsAtTotalLimit =
            buildMap {
                repeat(TemplateConfigValidation.MAX_LANGUAGE_MAPPINGS / TemplateConfigValidation.MAX_LANGUAGES) { exercise ->
                    put(
                        exercise.toLong() + 1,
                        List(TemplateConfigValidation.MAX_LANGUAGES) { "lang$it" }
                            .associateWith { "Pack" },
                    )
                }
            }
        val cases =
            listOf(
                TemplateConfigValidationError.TOO_MANY_MODULES to
                    config(
                        modules =
                            List(TemplateConfigValidation.MAX_MODULES + 1) {
                                module.copy(name = "Pack$it")
                            },
                    ),
                TemplateConfigValidationError.TOO_MANY_EXERCISE_MAPPINGS to
                    config(
                        modules = listOf(module),
                        exerciseModules =
                            (1..TemplateConfigValidation.MAX_EXERCISES + 1)
                                .associate { it.toLong() to mapOf("en" to "Pack") },
                    ),
                TemplateConfigValidationError.TOO_MANY_LANGUAGE_MAPPINGS to
                    config(
                        modules = listOf(module),
                        exerciseModules =
                            mappingsAtTotalLimit +
                                ((mappingsAtTotalLimit.size + 1).toLong() to mapOf("en" to "Pack")),
                    ),
            )

        cases.forEach { (expected, invalid) ->
            val error =
                assertFailsWith<TemplateConfigValidationException>(expected.code) {
                    CourseConfigLoader.deserialize(Json.encodeToString(invalid))
                }
            assertEquals(expected, error.validationError)
        }
    }

    @Test
    fun `deserialize rejects template strings just above their limits`() {
        val module = CourseConfig.Module("Pack", "https://templates.example/pack.zip")
        val cases =
            listOf(
                TemplateConfigValidationError.INVALID_COURSE_ID to
                    config(id = "1".repeat(TemplateConfigValidation.MAX_COURSE_ID_CHARS + 1)),
                TemplateConfigValidationError.INVALID_COURSE_NAME to
                    config(name = "x".repeat(CourseStructureLimits.MAX_COURSE_CONFIG_NAME_CHARS + 1)),
                TemplateConfigValidationError.INVALID_COURSE_NAME to
                    config(name = "Course\nInjected"),
                TemplateConfigValidationError.INVALID_MODULE_DESCRIPTOR to
                    config(
                        modules =
                            listOf(
                                module.copy(
                                    url = "x".repeat(TemplateConfigValidation.MAX_MODULE_URL_CHARS + 1),
                                ),
                            ),
                    ),
                TemplateConfigValidationError.INVALID_EXERCISE_MAPPING to
                    config(
                        modules = listOf(module),
                        exerciseModules =
                            mapOf(
                                1L to
                                    mapOf(
                                        "en" to
                                            "x".repeat(
                                                TemplateConfigValidation.MAX_MODULE_NAME_CHARS + 1,
                                            ),
                                    ),
                            ),
                    ),
            )

        cases.forEach { (expected, invalid) ->
            val error =
                assertFailsWith<TemplateConfigValidationException>(expected.code) {
                    CourseConfigLoader.deserialize(Json.encodeToString(invalid))
                }
            assertEquals(expected, error.validationError)
        }
    }

    @Test
    fun `deserialize rejects malformed module versions before projection`() {
        assertEquals("2147483647.2147483647", ConfigVersion.parse("2147483647.2147483647").toString())

        listOf("-1.0", "2147483648.0", "${"1".repeat(22)}.0", "1.-1", "1.0.0").forEach { version ->
            val document =
                """
                {
                  "id":"1",
                  "name":"Course",
                  "modules":[{
                    "name":"Pack",
                    "url":"https://templates.example/pack.zip",
                    "version":"$version"
                  }],
                  "exerciseModules":{}
                }
                """.trimIndent()

            val error =
                assertFailsWith<TemplateConfigValidationException>(version) {
                    CourseConfigLoader.deserialize(document)
                }
            assertEquals(TemplateConfigValidationError.INVALID_DOCUMENT, error.validationError)
        }
    }

    @Test
    fun `template reader accepts unused plugin settings without authoring validation`() {
        val config =
            CourseConfigLoader.deserialize(
                """{
                "id":"1","name":"Course","modules":[],"exerciseModules":{"42":{"en":"Ave"}},
                "version":"not-a-plugin-version","autoInstall":["Missing"],
                "grading":{"style":"o1","points":{"pass":{"A":-1}}}
            }""",
            )
        assertEquals("Ave", config.exerciseModules[42L]?.get("en"))
    }

    private fun config(
        id: String = "1",
        name: String = "Course",
        modules: List<CourseConfig.Module> = emptyList(),
        exerciseModules: Map<Long, Map<String, String>> = emptyMap(),
    ) = CourseConfig.Document(
        id = id,
        name = name,
        modules = modules,
        exerciseModules = exerciseModules,
    )
}
