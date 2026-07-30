package fi.aalto.cs.hanami.submissions

import fi.aalto.cs.hanami.auth.AuthorizationScopeId
import fi.aalto.cs.hanami.concurrency.CacheEventListener
import fi.aalto.cs.hanami.concurrency.StaleCacheClock
import fi.aalto.cs.hanami.concurrency.StaleCachePolicy
import fi.aalto.cs.hanami.concurrency.StaleCacheRuntime
import fi.aalto.cs.hanami.concurrency.StaleRefreshQueue
import fi.aalto.cs.hanami.concurrency.StaleWhileRevalidateCache
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.atomic.AtomicLong

private const val MAX_SUBMISSION_DETAIL_CACHE_ENTRIES = 4096
private const val MAX_SUBMISSION_TAG_CACHE_ENTRIES = 1024
private const val MAX_GRADING_SUBMISSION_CACHE_ENTRIES = 256
private const val MAX_CONCURRENT_METADATA_LOADS = 64
private const val MAX_DETAIL_INVALIDATION_ENTRIES = 4096

internal data class SubmissionMetadataCacheSettings(
    val freshForMillis: Long,
    val maxAgeMillis: Long,
    val maxBytesPerKind: Long,
    val gradingSubmissionMaxCount: Int,
)

internal data class SubmissionMetadataCacheRuntime(
    val clock: StaleCacheClock,
    val refreshQueue: StaleRefreshQueue?,
    val cacheEvents: (String, String) -> Unit,
)

internal class SubmissionMetadataCache(
    private val source: SubmissionSource,
    private val settings: SubmissionMetadataCacheSettings,
    private val runtime: SubmissionMetadataCacheRuntime,
) : AutoCloseable {
    private data class DetailKey(
        val courseId: Long,
        val courseRevision: Long,
        val submissionId: Long,
        val authorizationScope: AuthorizationScopeId,
    )

    private data class ExerciseKey(
        val courseId: Long,
        val exerciseId: Long,
        val authorizationScope: AuthorizationScopeId,
    )

    private val details =
        StaleWhileRevalidateCache<DetailKey, SubmissionRecord>(
            policy =
                StaleCachePolicy(
                    freshForMillis = settings.freshForMillis,
                    maxAgeMillis = settings.maxAgeMillis,
                    maxEntries = MAX_SUBMISSION_DETAIL_CACHE_ENTRIES,
                    maxWeight = settings.maxBytesPerKind,
                    weigh = SubmissionRecord::retainedWeightBytes,
                    foregroundConcurrency = MAX_CONCURRENT_METADATA_LOADS,
                ),
            runtime = cacheRuntime("submission_detail"),
            partitionOf = DetailKey::authorizationScope,
        )
    private val tags =
        StaleWhileRevalidateCache<ExerciseKey, Map<Long, List<String>>>(
            policy =
                StaleCachePolicy(
                    freshForMillis = settings.freshForMillis,
                    maxAgeMillis = settings.maxAgeMillis,
                    maxEntries = MAX_SUBMISSION_TAG_CACHE_ENTRIES,
                    maxWeight = settings.maxBytesPerKind,
                    weigh = Map<Long, List<String>>::retainedSubmissionTagWeightBytes,
                    foregroundConcurrency = MAX_CONCURRENT_METADATA_LOADS,
                ),
            runtime = cacheRuntime("submission_tags"),
            partitionOf = ExerciseKey::authorizationScope,
        )
    private val grading =
        StaleWhileRevalidateCache<ExerciseKey, GradingSubmissionSnapshot>(
            policy =
                StaleCachePolicy(
                    freshForMillis = settings.freshForMillis,
                    maxAgeMillis = settings.maxAgeMillis,
                    maxEntries = MAX_GRADING_SUBMISSION_CACHE_ENTRIES,
                    maxWeight = settings.maxBytesPerKind,
                    weigh = GradingSubmissionSnapshot::retainedWeightBytes,
                    foregroundConcurrency = MAX_CONCURRENT_METADATA_LOADS,
                ),
            runtime = cacheRuntime("grading_submissions"),
            partitionOf = ExerciseKey::authorizationScope,
        )
    private val detailInvalidationSequence = AtomicLong()
    private val detailInvalidations = LinkedHashMap<Long, Long>()
    private var detailInvalidationCutoff = 0L

    init {
        require(settings.gradingSubmissionMaxCount > 0) { "grading submission limit must be positive" }
        require(settings.maxBytesPerKind > 0) { "submission metadata cache byte limit must be positive" }
    }

    fun clear() {
        synchronized(detailInvalidations) {
            detailInvalidationCutoff = detailInvalidationSequence.incrementAndGet()
            detailInvalidations.clear()
        }
        details.clear()
        tags.clear()
        grading.clear()
    }

    suspend fun detail(
        courseId: Long,
        courseRevision: Long,
        submissionId: Long,
        token: String,
    ): SubmissionRecord {
        val key = DetailKey(courseId, courseRevision, submissionId, AuthorizationScopeId.fromToken(token))
        val sequenceAtStart = detailInvalidationSequence.get()
        return details
            .get(key) {
                source.submission(submissionId, token).also {
                    if (detailWasInvalidated(it.exerciseId, sequenceAtStart)) {
                        details.invalidate(key, detachInFlight = false)
                    }
                }
            }.value
    }

    suspend fun tagsForExercise(
        courseId: Long,
        exerciseId: Long,
        token: String,
    ): Map<Long, List<String>> {
        val key = ExerciseKey(courseId, exerciseId, AuthorizationScopeId.fromToken(token))
        grading.peek(key)?.value?.submissions?.let { submissions ->
            return submissions.associate { it.id to it.tags }
        }
        return tags.get(key) { source.submissionTags(courseId, exerciseId, token) }.value
    }

    suspend fun gradingSubmissions(
        courseId: Long,
        exerciseId: Long,
        token: String,
    ): GradingSubmissionSnapshot {
        val key = ExerciseKey(courseId, exerciseId, AuthorizationScopeId.fromToken(token))
        return grading
            .get(key) {
                coroutineScope {
                    val exercise = async { source.exercise(exerciseId, token) }
                    val submissions = async { source.gradingSubmissions(courseId, exerciseId, token) }
                    val rows = submissions.await()
                    if (rows.size > settings.gradingSubmissionMaxCount) {
                        throw GradingSubmissionLimitExceededException(settings.gradingSubmissionMaxCount)
                    }
                    val exerciseRecord = exercise.await()
                    GradingSubmissionSnapshot(exerciseRecord, rows.clampedToExerciseMaximum(exerciseRecord.maxPoints))
                }
            }.value
    }

    fun invalidateGradingSubmissions(
        courseId: Long,
        exerciseId: Long,
    ) {
        recordDetailInvalidation(exerciseId)
        grading.invalidateWhere { it.courseId == courseId && it.exerciseId == exerciseId }
        tags.invalidateWhere { it.courseId == courseId && it.exerciseId == exerciseId }
        details.invalidateEntriesWhere { _, record -> record.exerciseId == exerciseId }
    }

    fun invalidateAuthorizationScope(scope: AuthorizationScopeId) {
        details.invalidatePartition(scope)
        tags.invalidatePartition(scope)
        grading.invalidatePartition(scope)
    }

    fun invalidateCourse(courseId: Long) {
        details.invalidateWhere { it.courseId == courseId }
        tags.invalidateWhere { it.courseId == courseId }
        grading.invalidateWhere { it.courseId == courseId }
    }

    override fun close() {
        details.close()
        tags.close()
        grading.close()
    }

    private fun recordDetailInvalidation(exerciseId: Long) {
        synchronized(detailInvalidations) {
            detailInvalidations.remove(exerciseId)
            detailInvalidations[exerciseId] = detailInvalidationSequence.incrementAndGet()
            while (detailInvalidations.size > MAX_DETAIL_INVALIDATION_ENTRIES) {
                val oldest = detailInvalidations.entries.first()
                detailInvalidationCutoff = maxOf(detailInvalidationCutoff, oldest.value)
                detailInvalidations.remove(oldest.key)
            }
        }
    }

    private fun detailWasInvalidated(
        exerciseId: Long,
        sequenceAtStart: Long,
    ): Boolean =
        synchronized(detailInvalidations) {
            sequenceAtStart < detailInvalidationCutoff ||
                (detailInvalidations[exerciseId] ?: Long.MIN_VALUE) > sequenceAtStart
        }

    private fun cacheRuntime(kind: String) =
        StaleCacheRuntime(
            sharedRefreshQueue = runtime.refreshQueue,
            clock = runtime.clock,
            events = CacheEventListener { runtime.cacheEvents(kind, it) },
        )
}

/**
 * A+ does not rescale stored grades when a teacher lowers an exercise maximum, so a grade above
 * the maximum is clamped instead of failing the whole snapshot.
 */
private fun List<GradingSubmissionSummary>.clampedToExerciseMaximum(maxPoints: Int): List<GradingSubmissionSummary> = map { row -> if (row.grade > maxPoints) row.copy(grade = maxPoints) else row }
