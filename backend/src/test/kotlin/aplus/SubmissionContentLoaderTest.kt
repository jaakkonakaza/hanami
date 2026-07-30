package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.hanami.submissions.*
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class SubmissionContentLoaderTest {
    @Test
    fun `coalesces concurrent downloads and reuses cached bytes`() =
        runBlocking {
            val downloads = AtomicInteger()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val service =
                SubmissionContentService(
                    source =
                        TestSubmissionSource(
                            fileLoad = { _, _, _ ->
                                downloads.incrementAndGet()
                                started.complete(Unit)
                                release.await()
                                "fun main() {}".encodeToByteArray()
                            },
                        ),
                    settings = cachedSubmissionContentSettings(),
                )
            val detail = testSubmission()

            val callers = List(4) { async(start = CoroutineStart.UNDISPATCHED) { service.content(1, detail, "token") } }
            started.await()
            release.complete(Unit)
            callers.awaitAll()
            service.content(1, detail, "token")

            assertEquals(1, downloads.get())
        }

    @Test
    fun `does not share cached submission bytes across token scopes`() =
        runBlocking {
            val downloads = AtomicInteger()
            val service =
                SubmissionContentService(
                    source =
                        TestSubmissionSource(
                            fileLoad = { _, token, _ ->
                                downloads.incrementAndGet()
                                token.encodeToByteArray()
                            },
                        ),
                    settings = cachedSubmissionContentSettings(),
                )

            val first = service.content(1, testSubmission(), "first-token")
            val second = service.content(1, testSubmission(), "second-token")

            assertEquals(2, downloads.get())
            assertTrue(first.files.single().contentBase64 != second.files.single().contentBase64)
            service.close()
        }

    @Test
    fun `does not reuse cached file metadata after an upstream rename`() =
        runBlocking {
            val downloads = AtomicInteger()
            val engine =
                MockEngine {
                    downloads.incrementAndGet()
                    respond("content", HttpStatusCode.OK)
                }
            val service =
                SubmissionContentService(
                    AplusGateway(AplusClient("https://aplus.test/api/v2/", engine)),
                    settings = cachedSubmissionContentSettings(),
                )
            val original = testSubmissionFile(1, "original.txt")
            val renamed = original.copy(filename = "renamed.txt")

            val first = service.content(1, testSubmission(listOf(original)), "token")
            val second = service.content(1, testSubmission(listOf(renamed)), "token")

            assertEquals("original.txt", first.files.single().filename)
            assertEquals("renamed.txt", second.files.single().filename)
            assertEquals(2, downloads.get())
        }

    @Test
    fun `missing submission tag endpoint is an upstream failure`() =
        runBlocking {
            val engine =
                MockEngine { request ->
                    if (request.url.encodedPath.endsWith("/submissiondata")) {
                        respond(
                            content = "{}",
                            status = HttpStatusCode.NotFound,
                            headers =
                                headersOf(
                                    HttpHeaders.ContentType,
                                    ContentType.Application.Json.toString(),
                                ),
                        )
                    } else {
                        respond(
                            content = "fun main() {}",
                            status = HttpStatusCode.OK,
                            headers =
                                headersOf(
                                    HttpHeaders.ContentType,
                                    ContentType.Text.Plain.toString(),
                                ),
                        )
                    }
                }
            val service = SubmissionContentService(AplusGateway(AplusClient("https://aplus.test/api/v2/", engine)))

            assertFailsWith<AplusNotFoundException> {
                service.contentWithTags(1, testSubmission(), "token")
            }
        }

    @Test
    fun `completed tag fetch is cached after caller cancellation`() =
        runBlocking {
            val requests = AtomicInteger()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val loaderJob = CompletableDeferred<Job>()
            val service =
                SubmissionContentService(
                    TestSubmissionSource(
                        tagLoad = { _, _, _ ->
                            requests.incrementAndGet()
                            loaderJob.complete(currentCoroutineContext().job)
                            started.complete(Unit)
                            release.await()
                            mapOf(1L to listOf("suspicious"))
                        },
                    ),
                )

            val caller = async { service.tagsForExercise(1, 1, "token") }
            started.await()
            caller.cancelAndJoin()
            release.complete(Unit)
            loaderJob.await().join()

            assertEquals(listOf("suspicious"), service.tagsForExercise(1, 1, "token")[1])
            assertEquals(1, requests.get())
        }

    @Test
    fun `a cancelled tag caller leaves shared completed work reusable`() =
        runBlocking {
            val requests = AtomicInteger()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val loaderJob = CompletableDeferred<Job>()
            val service =
                SubmissionContentService(
                    TestSubmissionSource(
                        tagLoad = { _, _, _ ->
                            if (requests.incrementAndGet() == 1) {
                                loaderJob.complete(currentCoroutineContext().job)
                                started.complete(Unit)
                                release.await()
                            }
                            mapOf(1L to listOf("suspicious"))
                        },
                    ),
                )

            val caller = async { service.tagsForExercise(1, 1, "token") }
            started.await()
            caller.cancelAndJoin()
            release.complete(Unit)
            loaderJob.await().join()

            assertEquals(listOf("suspicious"), service.tagsForExercise(1, 1, "token")[1])
            assertEquals(1, requests.get())
        }

    @Test
    fun `a cancelled caller does not cancel a shared download`() =
        runBlocking {
            val downloads = AtomicInteger()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val engine =
                MockEngine {
                    downloads.incrementAndGet()
                    started.complete(Unit)
                    release.await()
                    respond(
                        content = "fun main() {}",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Plain.toString()),
                    )
                }
            val service =
                SubmissionContentService(
                    source = AplusGateway(AplusClient("https://aplus.test/api/v2/", engine)),
                    settings = cachedSubmissionContentSettings(),
                )
            val detail = testSubmission()

            val cancelled = async { service.content(1, detail, "token") }
            started.await()
            val waiting = async(start = CoroutineStart.UNDISPATCHED) { service.content(1, detail, "token") }
            cancelled.cancelAndJoin()
            release.complete(Unit)

            assertEquals(
                "main.kt",
                waiting
                    .await()
                    .files
                    .single()
                    .filename,
            )
            assertEquals(1, downloads.get())
        }

    @Test
    fun `cancels a download after its last caller leaves`() =
        runBlocking {
            val started = CompletableDeferred<Unit>()
            val stopped = CompletableDeferred<Unit>()
            val engine =
                MockEngine {
                    started.complete(Unit)
                    try {
                        awaitCancellation()
                    } finally {
                        stopped.complete(Unit)
                    }
                }
            val service = SubmissionContentService(AplusGateway(AplusClient("https://aplus.test/api/v2/", engine)))
            val caller = async { service.content(1, testSubmission(), "token") }

            started.await()
            caller.cancelAndJoin()

            withTimeout(1_000.milliseconds) { stopped.await() }
        }

    @Test
    fun `returns oversized direct files as download only without reading the body`() =
        runBlocking {
            val engine =
                MockEngine {
                    respond(
                        content = ByteArray(MAX_INLINE_FILE_BYTES + 1),
                        status = HttpStatusCode.OK,
                        headers =
                            headersOf(
                                HttpHeaders.ContentType to listOf(ContentType.Text.Plain.toString()),
                                HttpHeaders.ContentLength to listOf((MAX_INLINE_FILE_BYTES + 1).toString()),
                            ),
                    )
                }
            val file =
                SubmissionContentService(AplusGateway(AplusClient("https://aplus.test/api/v2/", engine)))
                    .content(1, testSubmission(), "token")
                    .files
                    .single()

            assertEquals(SubmissionFilePreview.DOWNLOAD_ONLY, file.preview)
            assertEquals(null, file.contentBase64)
            assertEquals(SubmissionFilePreviewReason.TOO_LARGE, file.previewReason)
            assertEquals(SubmissionFileDownloadKind.FILE, file.downloadKind)
        }

    @Test
    fun `does not cache sources from an invalid response`() =
        runBlocking {
            val downloads = AtomicInteger()
            val engine =
                MockEngine {
                    downloads.incrementAndGet()
                    respond("content", HttpStatusCode.OK)
                }
            val service =
                SubmissionContentService(
                    AplusGateway(AplusClient("https://aplus.test/api/v2/", engine)),
                    settings = cachedSubmissionContentSettings(),
                )
            val duplicate =
                testSubmission(
                    listOf(
                        testSubmissionFile(1, "same.txt"),
                        testSubmissionFile(2, "same.txt"),
                    ),
                )

            assertFailsWith<InvalidSubmissionContentException> { service.content(1, duplicate, "token") }
            service.content(1, testSubmission(listOf(testSubmissionFile(1, "same.txt"))), "token")

            assertEquals(3, downloads.get())
        }
}

private fun cachedSubmissionContentSettings() =
    SubmissionContentSettings(
        files =
            SubmissionFileCacheSettings(
                maxBytes = 1024,
                maxEntryBytes = 1024,
                ttlMillis = 60_000,
            ),
    )
