package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.hanami.submissions.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SubmissionMetadataCacheTest {
    @Test
    fun `coalesces submission details and scopes the cache to the token`() =
        runBlocking {
            val requests = AtomicInteger()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val source =
                TestSubmissionSource(
                    submissionLoad = { _, _ ->
                        requests.incrementAndGet()
                        started.complete(Unit)
                        release.await()
                        testSubmission()
                    },
                )
            val service = SubmissionContentService(source)

            val details = List(4) { async(start = CoroutineStart.UNDISPATCHED) { service.detail(1, 1, 1, "token") } }
            started.await()
            release.complete(Unit)
            val loaded = details.awaitAll()
            service.detail(1, 1, 1, "token")
            service.detail(1, 1, 1, "other-token")

            assertTrue(loaded.all { it.exerciseId == 1L })
            assertEquals(2, requests.get())
            service.close()
        }

    @Test
    fun `completed detail fetch is cached after caller cancellation`() =
        runBlocking {
            val requests = AtomicInteger()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val loaderJob = CompletableDeferred<Job>()
            val source =
                TestSubmissionSource(
                    submissionLoad = { _, _ ->
                        requests.incrementAndGet()
                        loaderJob.complete(currentCoroutineContext().job)
                        started.complete(Unit)
                        release.await()
                        testSubmission()
                    },
                )
            val service = SubmissionContentService(source)

            val caller = async { service.detail(1, 1, 1, "token") }
            started.await()
            caller.cancelAndJoin()
            release.complete(Unit)
            loaderJob.await().join()

            assertEquals(1L, service.detail(1, 1, 1, "token").id)
            assertEquals(1, requests.get())
            service.close()
        }

    @Test
    fun `scopes grading snapshots to the requesting token`() =
        runBlocking {
            val gradingRequests = AtomicInteger()
            val source =
                TestSubmissionSource(
                    exerciseLoad = { exerciseId, _ -> ExerciseRecord(exerciseId, "Exercise", 10) },
                    gradingLoad = { _, _, token ->
                        gradingRequests.incrementAndGet()
                        listOf(testGradingSubmission().copy(grade = if (token == "teacher-a") 1 else 2))
                    },
                )
            val service = SubmissionContentService(source)

            val first = service.gradingSubmissions(1, 1, "teacher-a")
            service.gradingSubmissions(1, 1, "teacher-a")
            val second = service.gradingSubmissions(1, 1, "teacher-b")

            assertEquals(1, first.submissions.single().grade)
            assertEquals(2, second.submissions.single().grade)
            assertEquals(2, gradingRequests.get())
            service.close()
        }

    @Test
    fun `clamps grading snapshot grades above the exercise maximum`() =
        runBlocking {
            val source =
                TestSubmissionSource(
                    exerciseLoad = { exerciseId, _ -> ExerciseRecord(exerciseId, "Exercise", 10) },
                    gradingLoad = { _, _, _ ->
                        listOf(
                            testGradingSubmission(1).copy(grade = 12),
                            testGradingSubmission(2).copy(grade = 8),
                        )
                    },
                )
            val service = SubmissionContentService(source)

            val snapshot = service.gradingSubmissions(1, 1, "teacher")

            assertEquals(listOf(10, 8), snapshot.submissions.map { it.grade })
            service.close()
        }

    @Test
    fun `rejects oversized grading snapshots`() =
        runBlocking {
            val source =
                TestSubmissionSource(
                    exerciseLoad = { exerciseId, _ -> ExerciseRecord(exerciseId, "Exercise", 10) },
                    gradingLoad = { _, _, _ -> (1L..3L).map(::testGradingSubmission) },
                )
            val service =
                SubmissionContentService(
                    source,
                    settings = submissionContentSettings(gradingSubmissionMaxCount = 2),
                )

            val exception =
                assertFailsWith<GradingSubmissionLimitExceededException> {
                    service.gradingSubmissions(1, 1, "teacher")
                }

            assertEquals(2, exception.limit)
            service.close()
        }

    @Test
    fun `grading invalidation also evicts cached submission details`() =
        runBlocking {
            var grade = 1
            val submissionRequests = AtomicInteger()
            val source =
                TestSubmissionSource(
                    submissionLoad = { _, _ ->
                        submissionRequests.incrementAndGet()
                        testSubmission().copy(grade = grade)
                    },
                )
            val service = SubmissionContentService(source)

            assertEquals(
                1,
                service.detail(1, 1, 1, "teacher").grade,
            )
            grade = 2
            service.invalidateGradingSubmissions(1, 1)

            assertEquals(
                2,
                service.detail(1, 1, 1, "teacher").grade,
            )
            assertEquals(2, submissionRequests.get())
            service.close()
        }

    @Test
    fun `invalidation prevents an in-flight detail from repopulating the cache`() =
        runBlocking {
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val requests = AtomicInteger()
            var grade = 1
            val source =
                TestSubmissionSource(
                    submissionLoad = { _, _ ->
                        requests.incrementAndGet()
                        val result = testSubmission().copy(grade = grade)
                        if (requests.get() == 1) {
                            started.complete(Unit)
                            release.await()
                        }
                        result
                    },
                )
            val service = SubmissionContentService(source)

            val first = async { service.detail(1, 1, 1, "teacher") }
            started.await()
            service.invalidateGradingSubmissions(1, 1)
            grade = 2
            release.complete(Unit)

            assertEquals(1, first.await().grade)
            assertEquals(2, service.detail(1, 1, 1, "teacher").grade)
            assertEquals(2, requests.get())
            service.close()
        }

    @Test
    fun `invalidation does not discard another exercise detail load`() =
        runBlocking {
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val requests = AtomicInteger()
            val source =
                TestSubmissionSource(
                    submissionLoad = { submissionId, _ ->
                        requests.incrementAndGet()
                        started.complete(Unit)
                        release.await()
                        testSubmission().copy(id = submissionId, exerciseId = 2)
                    },
                )
            val service = SubmissionContentService(source)

            val first = async { service.detail(1, 1, 2, "teacher") }
            started.await()
            service.invalidateGradingSubmissions(1, 1)
            release.complete(Unit)
            first.await()
            service.detail(1, 1, 2, "teacher")

            assertEquals(1, requests.get())
            service.close()
        }

    @Test
    fun `course invalidation evicts submission details for that course`() =
        runBlocking {
            val requests = AtomicInteger()
            val source =
                TestSubmissionSource(
                    submissionLoad = { submissionId, _ ->
                        requests.incrementAndGet()
                        testSubmission().copy(id = submissionId)
                    },
                )
            val service = SubmissionContentService(source)

            service.detail(1, 1, 1, "teacher")
            service.invalidateCourse(1)
            service.detail(1, 1, 1, "teacher")

            assertEquals(2, requests.get())
            service.close()
        }

    @Test
    fun `grading snapshots larger than the cache weight are not retained`() =
        runBlocking {
            val exerciseRequests = AtomicInteger()
            val source =
                TestSubmissionSource(
                    exerciseLoad = { exerciseId, _ ->
                        exerciseRequests.incrementAndGet()
                        ExerciseRecord(exerciseId, "Exercise", 10)
                    },
                    gradingLoad = { _, _, _ -> listOf(testGradingSubmission(1), testGradingSubmission(2)) },
                )
            val service =
                SubmissionContentService(
                    source,
                    settings =
                        submissionContentSettings(
                            gradingSubmissionMaxCount = 2,
                            metadataMaxBytesPerKind = 1,
                        ),
                )

            service.gradingSubmissions(1, 1, "teacher")
            service.gradingSubmissions(1, 1, "teacher")

            assertEquals(2, exerciseRequests.get())
            service.close()
        }
}

private fun submissionContentSettings(
    gradingSubmissionMaxCount: Int,
    metadataMaxBytesPerKind: Long = 64L * 1024 * 1024,
) = SubmissionContentSettings(
    metadata =
        SubmissionMetadataCacheSettings(
            freshForMillis = 10_000,
            maxAgeMillis = 30_000,
            maxBytesPerKind = metadataMaxBytesPerKind,
            gradingSubmissionMaxCount = gradingSubmissionMaxCount,
        ),
)
