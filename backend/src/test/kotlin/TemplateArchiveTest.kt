package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.outbound.OutboundResourceException
import fi.aalto.cs.hanami.outbound.OutboundResourcePolicy
import fi.aalto.cs.hanami.outbound.ValidatingOutboundResourceFetcher
import fi.aalto.cs.hanami.templates.*
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TemplateArchiveTest {
    @Test
    fun `template URL validation uses the supplied outbound policy`() {
        assertFalse(isValidAbsoluteTemplateUrl("http://127.0.0.1/template.zip"))
        assertTrue(
            isValidAbsoluteTemplateUrl(
                "http://127.0.0.1/template.zip",
                OutboundResourcePolicy(allowPrivateUrls = true),
            ),
        )
    }

    @Test
    fun `matches all frontend unchanged-line vectors`() {
        assertEquals(listOf(0, 1, 2), computeUnchangedLines("a\nb\nc", "a\nb\nc"))
        assertEquals(emptyList(), computeUnchangedLines("a\nb", "x\ny\nz"))
        assertEquals(listOf(0, 2), computeUnchangedLines("def f():\n    pass", "def f():\n    x = 1\n    pass"))
        assertEquals(listOf(0, 1), computeUnchangedLines("a\nb\nc", "a\nc"))
        assertEquals(listOf(0, 1), computeUnchangedLines("a\r\nb", "a\nb"))
        assertEquals(listOf(0), computeUnchangedLines("b\na", "a\nb"))
        assertEquals(emptyList(), computeUnchangedLines("same\n".repeat(5_000) + "same", "same"))
        assertEquals(emptyList(), computeUnchangedLines("a\n".repeat(2_001), "a\n".repeat(2_001)))
    }

    @Test
    fun `extracts configured source files after stripping the common root`() {
        val files =
            extractTemplateFiles(
                templateZip(
                    "Pack/src/main.py" to "print('hello')",
                    "Pack/lib/hidden.py" to "hidden = True",
                    "Pack/src/library.py" to "kept = True",
                    "Pack/docs/readme.py" to "ignored = True",
                    "Pack/src/data.json" to "{}",
                ),
                extensions = setOf("py"),
                excludedPathSegments = setOf("lib", "docs"),
            )

        assertEquals(listOf("src/main.py", "src/library.py"), files.map { it.normalizedPath })
    }

    @Test
    fun `rejects unsafe paths and drops invalid UTF-8`() {
        assertFailsWith<OutboundResourceException> {
            extractTemplateFiles(
                templateZip("../main.py" to "x"),
                setOf("py"),
                emptySet(),
            )
        }
        assertFailsWith<OutboundResourceException> {
            extractTemplateFiles(
                templateZip("Pack/docs/../main.py" to "x"),
                setOf("py"),
                setOf("docs"),
            )
        }
        val invalid = rawTemplateZip("main.py", byteArrayOf(0xC3.toByte(), 0x28))
        assertTrue(extractTemplateFiles(invalid, setOf("py"), emptySet()).isEmpty())
        val binary = rawTemplateZip("main.py", byteArrayOf('x'.code.toByte(), 0))
        assertTrue(extractTemplateFiles(binary, setOf("py"), emptySet()).isEmpty())
    }

    @Test
    fun `counts directory payloads against the expanded archive limit`() {
        val archive = rawTemplateZip("Pack/", byteArrayOf(1, 2))

        assertFailsWith<OutboundResourceException> {
            extractTemplateFiles(
                archive,
                setOf("py"),
                emptySet(),
                TemplateArchiveLimits(expandedBytes = 1),
            )
        }
    }

    @Test
    fun `enforces compressed entry and retained-file archive limits`() {
        val oneFile = templateZip("Pack/main.py" to "print('hello')")
        assertFailsWith<OutboundResourceException> {
            extractTemplateFiles(
                oneFile,
                setOf("py"),
                emptySet(),
                TemplateArchiveLimits(archiveBytes = oneFile.size - 1),
            )
        }
        assertFailsWith<OutboundResourceException> {
            extractTemplateFiles(
                templateZip("Pack/main.py" to "x", "Pack/util.py" to "y"),
                setOf("py"),
                emptySet(),
                TemplateArchiveLimits(entries = 1),
            )
        }
        assertTrue(
            extractTemplateFiles(
                oneFile,
                setOf("py"),
                emptySet(),
                TemplateArchiveLimits(retainedFileBytes = 2),
            ).isEmpty(),
        )
    }

    @Test
    fun `validates every redirect target`() =
        runBlocking {
            val requested = mutableListOf<String>()
            val client =
                HttpClient(
                    MockEngine { request ->
                        requested += request.url.toString()
                        when (request.url.encodedPath) {
                            "/start" -> {
                                respond(
                                    content = byteArrayOf(),
                                    status = HttpStatusCode.Found,
                                    headers = headersOf(HttpHeaders.Location, "/archive"),
                                )
                            }

                            "/archive" -> {
                                respond("zip".encodeToByteArray())
                            }

                            else -> {
                                error("unexpected request")
                            }
                        }
                    },
                ) {
                    followRedirects = false
                    install(HttpTimeout)
                }
            val fetcher = ValidatingOutboundResourceFetcher(client = client)

            assertEquals("zip", fetcher.fetch("https://templates.test/start", 10, 1_000).decodeToString())
            assertEquals(
                listOf("https://templates.test/start", "https://templates.test/archive"),
                requested,
            )
        }
}
