package fi.aalto.cs.hanami.submissions

import fi.aalto.cs.hanami.auth.AuthorizationScopeId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class SubmissionContentAdmissionTest {
    @Test
    fun `cache scopes distinguish delimiters inside upstream metadata`() {
        val base = submission(1, file(1))
        val firstMetadata = base.copy(feedbackHtml = "a", htmlUrl = "b\u0000c")
        val secondMetadata = base.copy(feedbackHtml = "a\u0000b", htmlUrl = "c")
        val firstFile = file(1).copy(url = "a", filename = "b\u0000c")
        val secondFile = file(1).copy(url = "a\u0000b", filename = "c")

        assertNotEquals(
            firstMetadata.submissionContentMetadataScope(),
            secondMetadata.submissionContentMetadataScope(),
        )
        val scope = SubmissionContentLoader.ScopeKey(1, AuthorizationScopeId.fromToken("token"))
        assertNotEquals(firstFile.cacheKey(scope), secondFile.cacheKey(scope))
    }

    @Test
    fun `coalesces identical loads and rejects excess distinct work before download fanout`() =
        runBlocking {
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val downloads = AtomicInteger()
            val service =
                SubmissionContentService(
                    source =
                        source { _, _, _ ->
                            downloads.incrementAndGet()
                            started.complete(Unit)
                            release.await()
                            "content".encodeToByteArray()
                        },
                    settings =
                        SubmissionContentSettings(
                            files = SubmissionFileCacheSettings(maxBytes = 0, maxEntryBytes = 0),
                            loads = SubmissionLoadSettings(maxActiveLoads = 1, maxQueuedLoads = 0),
                        ),
                )
            val detail = submission(1, file(1))
            val first = async { service.content(1, detail, "token") }
            started.await()
            val coalesced = async { service.content(1, detail, "token") }
            repeat(10) { yield() }

            assertFailsWith<SubmissionLoadOverloadedException> {
                service.content(1, submission(2, file(2)), "token")
            }
            assertEquals(1, downloads.get())

            release.complete(Unit)
            assertEquals(listOf(1L, 1L), listOf(first.await().id, coalesced.await().id))
            assertEquals(1, downloads.get())
            service.close()
        }

    @Test
    fun `limits concurrent upstream files and preserves response order`() =
        runBlocking {
            val active = AtomicInteger()
            val maximum = AtomicInteger()
            val started = AtomicInteger()
            val release = CompletableDeferred<Unit>()
            val service =
                SubmissionContentService(
                    source =
                        source { reference, _, _ ->
                            val current = active.incrementAndGet()
                            maximum.accumulateAndGet(current, ::maxOf)
                            try {
                                if (started.incrementAndGet() == 3) release.complete(Unit)
                                release.await()
                                reference.id.toString().encodeToByteArray()
                            } finally {
                                active.decrementAndGet()
                            }
                        },
                    settings =
                        SubmissionContentSettings(
                            loads = SubmissionLoadSettings(downloadConcurrency = 3),
                        ),
                )
            val files = (1L..12L).map(::file)

            val content = service.content(1, submission(1, *files.toTypedArray()), "token")

            assertEquals(files.map { it.filename }, content.files.map { it.filename })
            assertEquals(3, maximum.get())
            service.close()
        }

    @Test
    fun `authorization invalidation fences a cancellation resistant download`() =
        runBlocking {
            val downloads = AtomicInteger()
            val firstStarted = CompletableDeferred<Unit>()
            val releaseFirst = CompletableDeferred<Unit>()
            val firstFinished = CompletableDeferred<Unit>()
            val service =
                SubmissionContentService(
                    source =
                        source { _, _, _ ->
                            if (downloads.incrementAndGet() == 1) {
                                firstStarted.complete(Unit)
                                withContext(NonCancellable) { releaseFirst.await() }
                                firstFinished.complete(Unit)
                                "old".encodeToByteArray()
                            } else {
                                "new".encodeToByteArray()
                            }
                        },
                )
            val detail = submission(1, file(1))
            val first = async { service.content(1, detail, "token") }
            firstStarted.await()

            service.invalidateAuthorizationScope(AuthorizationScopeId.fromToken("token"))
            assertFailsWith<CancellationException> { first.await() }
            val current = service.content(1, detail, "token")
            releaseFirst.complete(Unit)
            firstFinished.await()
            val cached = service.content(1, detail, "token")

            assertEquals("bmV3", current.files.single().contentBase64)
            assertEquals("bmV3", cached.files.single().contentBase64)
            assertEquals(2, downloads.get())
            service.close()
        }

    @Test
    fun `archive downloads never admit more than the aggregate byte limit`() =
        runBlocking {
            val scope = CoroutineScope(coroutineContext + SupervisorJob())
            val admission = SubmissionLoadAdmission(maxActive = 1, maxQueued = 0)
            val requestedLimits = mutableListOf<Int>()
            val loader =
                SubmissionContentLoader(
                    source =
                        source { _, _, maxBytes ->
                            requestedLimits += maxBytes
                            ByteArray(maxBytes)
                        },
                    archiveCodec = SubmissionArchiveCodec(),
                    scope = scope,
                    admission = admission,
                    settings =
                        SubmissionContentLoaderSettings(
                            downloadConcurrency = 2,
                            maxCacheBytes = 0,
                            maxCacheEntryBytes = 0,
                            cacheTtlMillis = 0,
                            nowMillis = { 0 },
                            maxSubmissionDownloadBytes = 5,
                        ),
                )

            assertFailsWith<InvalidSubmissionContentException> {
                loader.archive(1, submission(1, file(1), file(2)), "token")
            }
            assertEquals(listOf(5), requestedLimits)

            loader.clear()
            admission.close()
            scope.cancel()
        }

    @Test
    fun `single zip archive preserves the original bytes and filename`() =
        runBlocking {
            val original =
                ByteArrayOutputStream()
                    .also { output ->
                        ZipOutputStream(output).use { zip ->
                            zip.putNextEntry(ZipEntry("project/visible.py").apply { time = 1_234 })
                            zip.write("print('visible')".encodeToByteArray())
                            zip.closeEntry()
                            zip.putNextEntry(ZipEntry("project/filtered.bin").apply { time = 5_678 })
                            zip.write(byteArrayOf(0, 1, 2, 3))
                            zip.closeEntry()
                        }
                    }.toByteArray()
            val service = SubmissionContentService(source = source { _, _, _ -> original })
            val detail =
                submission(
                    1,
                    file(1).copy(filename = "assignment.zip"),
                )

            val archive = service.archive(1, detail, "token")
            val downloaded = ByteArrayOutputStream().also(archive::writeTo).toByteArray()

            assertEquals("assignment.zip", archive.filename)
            assertTrue(downloaded.contentEquals(original))
            service.close()
        }

    @Test
    fun `cancelled queued work releases its queue and active permits`() =
        runBlocking {
            val admission = SubmissionLoadAdmission(maxActive = 1, maxQueued = 1)
            val release = CompletableDeferred<Unit>()
            val active = CompletableDeferred<Unit>()
            val first =
                async {
                    admission.run {
                        active.complete(Unit)
                        release.await()
                    }
                }
            active.await()
            val queued = async { admission.run { error("cancelled work started") } }
            withTimeout(1_000.milliseconds) {
                while (admission.queuedCount != 1) yield()
            }

            assertFailsWith<SubmissionLoadOverloadedException> {
                admission.run { error("overloaded work started") }
            }
            queued.cancelAndJoin()
            release.complete(Unit)
            first.await()

            assertEquals("available", admission.run { "available" })
            admission.close()
        }

    private fun file(id: Long): SubmissionFileReference =
        SubmissionFileReference(
            id = id,
            url = "https://aplus.test/files/$id",
            filename = "file-$id.txt",
            parameterName = "file$id",
        )

    private fun submission(
        id: Long,
        vararg files: SubmissionFileReference,
    ): SubmissionRecord =
        SubmissionRecord(
            id = id,
            feedbackHtml = "",
            htmlUrl = "https://aplus.test/submissions/$id",
            status = "ready",
            grade = 0,
            latePenaltyApplied = null,
            exerciseId = 10,
            maxPoints = 10,
            files = files.toList(),
            submitterIds = listOf(20),
            submittedAt = null,
            graderId = null,
        )

    private fun source(
        download: suspend (SubmissionFileReference, String, Int) -> ByteArray,
    ): SubmissionSource = TestSubmissionSource(download)

    private class TestSubmissionSource(
        private val download: suspend (SubmissionFileReference, String, Int) -> ByteArray,
    ) : SubmissionSource {
        override suspend fun submission(
            submissionId: Long,
            token: String,
        ): SubmissionRecord = error("unused")

        override suspend fun exercise(
            exerciseId: Long,
            token: String,
        ): ExerciseRecord = error("unused")

        override suspend fun downloadFile(
            file: SubmissionFileReference,
            token: String,
            maxBytes: Int,
        ): ByteArray = download(file, token, maxBytes)

        override suspend fun gradingSubmissions(
            courseId: Long,
            exerciseId: Long,
            token: String,
        ): List<GradingSubmissionSummary> = error("unused")

        override suspend fun submissionTags(
            courseId: Long,
            exerciseId: Long,
            token: String,
        ): Map<Long, List<String>> = error("unused")
    }
}
