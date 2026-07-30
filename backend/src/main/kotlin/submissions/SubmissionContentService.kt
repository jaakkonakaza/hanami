package fi.aalto.cs.hanami.submissions

import fi.aalto.cs.hanami.auth.AuthorizationScopeId
import fi.aalto.cs.hanami.auth.Role
import fi.aalto.cs.hanami.concurrency.StaleCacheClock
import fi.aalto.cs.hanami.concurrency.StaleRefreshQueue
import fi.aalto.cs.hanami.concurrency.cancelAndJoinScope
import fi.aalto.cs.hanami.courses.AuthorizedCourseRequest
import fi.aalto.cs.hanami.courses.CourseEntry
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

private const val DEFAULT_SUBMISSION_FILE_CACHE_BYTES = 256L * 1024 * 1024
private const val DEFAULT_SUBMISSION_FILE_CACHE_ENTRY_BYTES = 2L * 1024 * 1024
private const val DEFAULT_SUBMISSION_FILE_CACHE_TTL_SECONDS = 86_400L
private const val DEFAULT_GRADING_SUBMISSION_MAX_COUNT = 10_000
private const val DEFAULT_SUBMISSION_METADATA_CACHE_BYTES_PER_KIND = 64L * 1024 * 1024
private const val DEFAULT_SUBMISSION_LOAD_MAX_ACTIVE = 8
private const val DEFAULT_SUBMISSION_LOAD_MAX_QUEUED = 32
private const val DEFAULT_SUBMISSION_DOWNLOAD_CONCURRENCY = 4

internal data class SubmissionFileCacheSettings(
    val maxBytes: Long = DEFAULT_SUBMISSION_FILE_CACHE_BYTES,
    val maxEntryBytes: Long = DEFAULT_SUBMISSION_FILE_CACHE_ENTRY_BYTES,
    val ttlMillis: Long = DEFAULT_SUBMISSION_FILE_CACHE_TTL_SECONDS * 1000,
)

internal data class SubmissionLoadSettings(
    val maxActiveLoads: Int = DEFAULT_SUBMISSION_LOAD_MAX_ACTIVE,
    val maxQueuedLoads: Int = DEFAULT_SUBMISSION_LOAD_MAX_QUEUED,
    val downloadConcurrency: Int = DEFAULT_SUBMISSION_DOWNLOAD_CONCURRENCY,
)

internal data class SubmissionContentSettings(
    val files: SubmissionFileCacheSettings = SubmissionFileCacheSettings(),
    val metadata: SubmissionMetadataCacheSettings =
        SubmissionMetadataCacheSettings(
            freshForMillis = 10_000,
            maxAgeMillis = 30_000,
            maxBytesPerKind = DEFAULT_SUBMISSION_METADATA_CACHE_BYTES_PER_KIND,
            gradingSubmissionMaxCount = DEFAULT_GRADING_SUBMISSION_MAX_COUNT,
        ),
    val loads: SubmissionLoadSettings = SubmissionLoadSettings(),
)

internal data class SubmissionContentRuntime(
    val clock: StaleCacheClock = StaleCacheClock(),
    val refreshQueue: StaleRefreshQueue? = null,
    val cacheEvents: (String, String) -> Unit = { _, _ -> },
    val dispatcher: CoroutineDispatcher = Dispatchers.Default,
)

internal fun interface SubmissionEnricher {
    suspend fun enrich(
        course: CourseEntry,
        exerciseId: Long,
        response: SubmissionContentResponse,
    ): SubmissionContentResponse
}

internal fun interface SubmissionExerciseAccess {
    suspend fun owns(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
    ): Boolean
}

/** Distinguishes missing upstream content from content denied by submitter ownership. */
sealed interface SubmissionContentAccess {
    data class Found(
        val content: SubmissionContentResponse,
    ) : SubmissionContentAccess

    data object NotFound : SubmissionContentAccess

    data object Forbidden : SubmissionContentAccess
}

/** Carries a one-shot archive or reports that the submission is missing. */
sealed interface SubmissionArchiveAccess {
    data class Found(
        val archive: SubmissionArchive,
    ) : SubmissionArchiveAccess

    data object NotFound : SubmissionArchiveAccess
}

/**
 * Loads submission metadata, previews, and archives behind current authorization checks.
 *
 * Staff requests verify the course exercise before reading caches. Student requests also verify
 * submitter ownership. Metadata is scoped by token, while file content uses a bounded shared cache.
 */
class SubmissionContentService internal constructor(
    source: SubmissionSource,
    archiveCodec: SubmissionArchiveCodec = SubmissionArchiveCodec(),
    private val enricher: SubmissionEnricher? = null,
    private val exerciseAccess: SubmissionExerciseAccess? = null,
    private val settings: SubmissionContentSettings = SubmissionContentSettings(),
    runtime: SubmissionContentRuntime = SubmissionContentRuntime(),
) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + runtime.dispatcher)
    private val admission = SubmissionLoadAdmission(settings.loads.maxActiveLoads, settings.loads.maxQueuedLoads)
    private val metadata =
        SubmissionMetadataCache(
            source = source,
            settings = settings.metadata,
            runtime =
                SubmissionMetadataCacheRuntime(
                    clock = runtime.clock,
                    refreshQueue = runtime.refreshQueue,
                    cacheEvents = runtime.cacheEvents,
                ),
        )
    private val loader =
        SubmissionContentLoader(
            source,
            archiveCodec,
            scope,
            admission,
            SubmissionContentLoaderSettings(
                downloadConcurrency = settings.loads.downloadConcurrency,
                maxCacheBytes = settings.files.maxBytes,
                maxCacheEntryBytes = settings.files.maxEntryBytes,
                cacheTtlMillis = settings.files.ttlMillis,
                nowMillis = runtime.clock.elapsedMillis,
            ),
        )

    override fun close() {
        admission.close()
        scope.cancelAndJoinScope()
        metadata.close()
        loader.clear()
    }

    suspend fun staffContent(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        submissionId: Long,
    ): SubmissionContentAccess {
        require(request.role >= Role.ASSISTANT)
        if (!ownsExercise(request, exerciseId)) return SubmissionContentAccess.NotFound
        val detail = detail(request.entry.id, request.entry.revision, submissionId, request.token)
        if (detail.exerciseId != exerciseId) return SubmissionContentAccess.NotFound
        val content = contentWithTags(request.entry.id, detail, request.token)
        return SubmissionContentAccess.Found(enrich(request.entry, exerciseId, content))
    }

    suspend fun studentContent(
        request: AuthorizedCourseRequest,
        submissionId: Long,
    ): SubmissionContentAccess {
        val detail = detail(request.entry.id, request.entry.revision, submissionId, request.token)
        if (!ownsExercise(request, detail.exerciseId)) return SubmissionContentAccess.NotFound
        if (request.role < Role.ASSISTANT && request.identity.userId !in detail.submitterIds) {
            return SubmissionContentAccess.Forbidden
        }
        return SubmissionContentAccess.Found(
            enrich(request.entry, detail.exerciseId, content(request.entry.id, detail, request.token)),
        )
    }

    suspend fun staffArchive(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        submissionId: Long,
    ): SubmissionArchiveAccess {
        require(request.role >= Role.ASSISTANT)
        if (!ownsExercise(request, exerciseId)) return SubmissionArchiveAccess.NotFound
        val detail = detail(request.entry.id, request.entry.revision, submissionId, request.token)
        if (detail.exerciseId != exerciseId) return SubmissionArchiveAccess.NotFound
        return SubmissionArchiveAccess.Found(archive(request.entry.id, detail, request.token))
    }

    suspend fun gradingDetail(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        submissionId: Long,
    ): SubmissionRecord? {
        require(request.role >= Role.ASSISTANT)
        if (!ownsExercise(request, exerciseId)) return null
        return detail(request.entry.id, request.entry.revision, submissionId, request.token)
            .takeIf { it.exerciseId == exerciseId }
    }

    suspend fun gradingSubmissions(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
    ): GradingSubmissionSnapshot? {
        require(request.role >= Role.ASSISTANT)
        if (!ownsExercise(request, exerciseId)) return null
        return gradingSubmissions(request.entry.id, exerciseId, request.token)
    }

    internal suspend fun detail(
        courseId: Long,
        courseRevision: Long,
        submissionId: Long,
        token: String,
    ): SubmissionRecord = metadata.detail(courseId, courseRevision, submissionId, token)

    internal suspend fun tagsForExercise(
        courseId: Long,
        exerciseId: Long,
        token: String,
    ): Map<Long, List<String>> = metadata.tagsForExercise(courseId, exerciseId, token)

    internal suspend fun gradingSubmissions(
        courseId: Long,
        exerciseId: Long,
        token: String,
    ): GradingSubmissionSnapshot = metadata.gradingSubmissions(courseId, exerciseId, token)

    fun invalidateGradingSubmissions(
        courseId: Long,
        exerciseId: Long,
    ) = metadata.invalidateGradingSubmissions(courseId, exerciseId)

    internal suspend fun contentWithTags(
        courseId: Long,
        detail: SubmissionRecord,
        token: String,
    ): SubmissionContentResponse =
        coroutineScope {
            val tags = async { tagsForExercise(courseId, detail.exerciseId, token) }
            val content = async { content(courseId, detail, token) }
            fitSubmissionContentResponse(
                content.await().copy(tags = tags.await()[detail.id].orEmpty()),
            )
        }

    internal suspend fun content(
        courseId: Long,
        detail: SubmissionRecord,
        token: String,
    ): SubmissionContentResponse = loader.content(courseId, detail, token)

    internal suspend fun archive(
        courseId: Long,
        detail: SubmissionRecord,
        token: String,
    ): SubmissionArchive = loader.archive(courseId, detail, token)

    internal fun invalidateAuthorizationScope(scope: AuthorizationScopeId) {
        metadata.invalidateAuthorizationScope(scope)
        loader.invalidateAuthorizationScope(scope)
    }

    internal fun invalidateCourse(courseId: Long) {
        metadata.invalidateCourse(courseId)
        loader.invalidateCourse(courseId)
    }

    private suspend fun enrich(
        course: CourseEntry,
        exerciseId: Long,
        response: SubmissionContentResponse,
    ): SubmissionContentResponse =
        fitSubmissionContentResponse(
            enricher?.enrich(course, exerciseId, response) ?: response,
        )

    private suspend fun ownsExercise(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
    ): Boolean = requireNotNull(exerciseAccess) { "submission exercise access is not configured" }.owns(request, exerciseId)
}
