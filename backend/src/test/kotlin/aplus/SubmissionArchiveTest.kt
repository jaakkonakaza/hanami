package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.hanami.submissions.*
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SubmissionArchiveTest {
    @Test
    fun `expands nested archive paths`() {
        val files =
            expandZipArchive(
                submissionZip("src/main.kt" to "fun main() {}", "README.md" to "Hello"),
            ).files

        assertEquals(listOf("src/main.kt", "README.md"), files.map { it.filename })
    }

    @Test
    fun `drops a shared archive root folder`() {
        val files =
            expandZipArchive(
                submissionZip("project/src/main.kt" to "fun main() {}", "project/README.md" to "Hello"),
            ).files

        assertEquals(listOf("src/main.kt", "README.md"), files.map { it.filename })
    }

    @Test
    fun `keeps paths when a root-level file breaks the shared root`() {
        val files =
            expandZipArchive(
                submissionZip("project/src/main.kt" to "fun main() {}", "notes.txt" to "Hi"),
            ).files

        assertEquals(listOf("project/src/main.kt", "notes.txt"), files.map { it.filename })
    }

    @Test
    fun `accepts the archive path boundary and rejects one additional character`() {
        val prefix = "nested/"
        val suffix = ".txt"
        val filename = prefix + "x".repeat(MAX_ARCHIVE_PATH_LENGTH - prefix.length - suffix.length) + suffix

        val files = expandZipArchive(submissionZip(filename to "content", "notes.txt" to "notes")).files

        assertEquals(listOf(filename, "notes.txt"), files.map { it.filename })
        assertFailsWith<IllegalArgumentException> {
            expandZipArchive(submissionZip("${filename}x" to "content"))
        }
    }

    @Test
    fun `keeps oversized archive entries download only`() {
        val content = "x".repeat(MAX_INLINE_FILE_BYTES + 1)
        val file =
            expandZipArchive(
                submissionZip("large.txt" to content),
                downloadUrl = "https://aplus.test/files/submission.zip",
            ).files.single()

        assertEquals(null, file.bytes)
        assertEquals(SubmissionFilePreviewReason.TOO_LARGE, file.previewReason)
        assertEquals(SubmissionFileDownloadKind.ARCHIVE, file.downloadKind)
    }

    @Test
    fun `keeps the aggregate inline response bounded`() {
        val files =
            listOf(
                SubmissionFileBytes("first.txt", bytes = ByteArray(3), downloadUrl = "first"),
                SubmissionFileBytes("second.txt", bytes = ByteArray(3), downloadUrl = "second"),
            )

        val bounded = boundInlineContent(files, limit = 5)

        assertEquals(3, bounded[0].bytes?.size)
        assertEquals(null, bounded[1].bytes)
        assertEquals(SubmissionFilePreviewReason.TOO_LARGE, bounded[1].previewReason)
    }

    @Test
    fun `returns a lone zip byte for byte without normalizing its entries`() =
        runBlocking {
            val original = submissionZip("projekti/ääkkönen.txt" to "hei")
            val engine = MockEngine { respond(original, headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Zip.toString())) }
            val service = SubmissionContentService(AplusGateway(AplusClient("https://aplus.test/api/v2/", engine)))

            val archive = service.archive(1, testSubmission(listOf(testSubmissionFile(1, "palautus.zip"))), "token")
            val output = ByteArrayOutputStream()
            archive.writeTo(output)

            assertTrue(output.toByteArray().contentEquals(original))
            assertEquals("palautus.zip", archive.filename)
        }

    @Test
    fun `returns a lone zip file without rewriting its bytes`() =
        runBlocking {
            val engine =
                MockEngine {
                    respond(
                        "not a zip",
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Zip.toString()),
                    )
                }
            val service = SubmissionContentService(AplusGateway(AplusClient("https://aplus.test/api/v2/", engine)))

            val archive = service.archive(1, testSubmission(listOf(testSubmissionFile(1, "broken.zip"))), "token")
            val output = ByteArrayOutputStream().also(archive::writeTo).toByteArray()

            assertTrue(output.contentEquals("not a zip".encodeToByteArray()))
            assertEquals("broken.zip", archive.filename)
        }

    @Test
    fun `disambiguates duplicate paths in rebuilt archives`() =
        runBlocking {
            val engine =
                MockEngine { request ->
                    val id = if ("/files/1/" in request.url.encodedPath) 1 else 2
                    respond("content-$id", headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Plain.toString()))
                }
            val service = SubmissionContentService(AplusGateway(AplusClient("https://aplus.test/api/v2/", engine)))
            val detail =
                testSubmission(
                    listOf(
                        testSubmissionFile(1, "same.txt"),
                        testSubmissionFile(2, "same.txt"),
                    ),
                )

            val output = ByteArrayOutputStream().also { service.archive(1, detail, "token").writeTo(it) }.toByteArray()

            assertEquals(
                listOf("same.txt" to "content-1", "same.txt (2)" to "content-2"),
                unzipSubmission(output),
            )
        }

    @Test
    fun `builds a deterministic zip from direct submission files`() =
        runBlocking {
            val engine =
                MockEngine { request ->
                    val id = if ("/files/1/" in request.url.encodedPath) 1 else 2
                    respond("content-$id", headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Plain.toString()))
                }
            val service = SubmissionContentService(AplusGateway(AplusClient("https://aplus.test/api/v2/", engine)))
            val detail =
                testSubmission(
                    listOf(
                        testSubmissionFile(2, "src/ää.kt"),
                        testSubmissionFile(1, "README.md"),
                    ),
                )

            val first = ByteArrayOutputStream().also { service.archive(1, detail, "token").writeTo(it) }.toByteArray()
            val second = ByteArrayOutputStream().also { service.archive(1, detail, "token").writeTo(it) }.toByteArray()

            assertTrue(first.contentEquals(second))
            assertEquals(
                listOf("README.md" to "content-1", "src/ää.kt" to "content-2"),
                unzipSubmission(first),
            )
        }

    @Test
    fun `rejects paths outside the archive root`() {
        assertFailsWith<IllegalArgumentException> {
            expandZipArchive(submissionZip("../secret.txt" to "secret"))
        }
        assertFailsWith<IllegalArgumentException> {
            expandZipArchive(submissionZip("C:\\secret.txt" to "secret"))
        }
        assertFailsWith<IllegalArgumentException> {
            expandZipArchive(submissionZip("src/../secret.txt" to "secret"))
        }
    }

    @Test
    fun `rejects duplicate normalized paths`() {
        assertFailsWith<IllegalArgumentException> {
            expandZipArchive(submissionZip("src/../main.kt" to "one", "main.kt" to "two"))
        }
    }

    @Test
    fun `counts directory entries against the archive entry limit`() {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            repeat(MAX_ARCHIVE_ENTRIES + 1) { index ->
                zip.putNextEntry(ZipEntry("directory-$index/").apply { size = 0 })
                zip.closeEntry()
            }
        }

        assertFailsWith<IllegalArgumentException> { expandZipArchive(bytes.toByteArray()) }
    }

    @Test
    fun `shares one expanded content budget across archives`() {
        val budget = SubmissionContentBudget(5)

        expandZipArchive(submissionZip("first.txt" to "123"), budget)
        assertFailsWith<IllegalArgumentException> {
            expandZipArchive(submissionZip("second.txt" to "456"), budget)
        }
    }
}
