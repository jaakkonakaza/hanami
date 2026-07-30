package fi.aalto.cs.hanami.submissions

import fi.aalto.cs.hanami.auth.AuthorizationScopeId
import fi.aalto.cs.hanami.concurrency.mapConcurrent
import fi.aalto.cs.hanami.content.sanitizeUpstreamFeedbackHtml
import fi.aalto.cs.hanami.encoding.LengthPrefixedFields
import kotlinx.coroutines.CoroutineScope
import java.io.IOException
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

private const val MAX_SUBMISSION_FILE_CACHE_ENTRIES = 4096

internal data class SubmissionContentLoaderSettings(
    val downloadConcurrency: Int,
    val maxCacheBytes: Long,
    val maxCacheEntryBytes: Long,
    val cacheTtlMillis: Long,
    val nowMillis: () -> Long,
    val maxSubmissionDownloadBytes: Int = MAX_SUBMISSION_DOWNLOAD_BYTES,
)

internal class SubmissionContentLoader(
    private val source: SubmissionSource,
    private val archiveCodec: SubmissionArchiveCodec,
    private val scope: CoroutineScope,
    admission: SubmissionLoadAdmission,
    private val settings: SubmissionContentLoaderSettings,
) {
    internal enum class LoadKind {
        CONTENT,
        ARCHIVE,
    }

    internal data class LoadKey(
        val kind: LoadKind,
        val scope: ScopeKey,
        val submissionId: Long,
        val metadataScope: String,
    )

    internal data class ScopeKey(
        val courseId: Long,
        val authorizationScope: AuthorizationScopeId,
    )

    internal data class FileCacheKey(
        val scope: ScopeKey,
        val referenceScope: String,
    )

    private data class LoadedSource(
        val key: FileCacheKey,
        val files: List<SubmissionFileBytes>,
        val decodedBytes: Int,
    )

    private data class LoadedArchive(
        val filename: String,
        val entries: List<Pair<String, ByteArray>>,
        val originalBytes: ByteArray? = null,
    ) {
        fun materialize(): SubmissionArchive =
            originalBytes?.let { SubmissionArchive.original(filename, it) }
                ?: SubmissionArchive.rebuilt(filename, entries)
    }

    private data class ScopeFence(
        val generation: AtomicLong = AtomicLong(),
        val activeLoads: AtomicInteger = AtomicInteger(),
    )

    private data class CoursePartition(
        val courseId: Long,
    )

    private val cache =
        SubmissionCache(
            settings.maxCacheBytes,
            settings.maxCacheEntryBytes,
            settings.cacheTtlMillis,
            MAX_SUBMISSION_FILE_CACHE_ENTRIES,
            { _: FileCacheKey, loaded: LoadedSource ->
                256L + loaded.files.sumOf(SubmissionFileBytes::retainedWeightBytes)
            },
            partitionsOf = { key ->
                listOf(key.scope.authorizationScope, CoursePartition(key.scope.courseId))
            },
            elapsedMillis = settings.nowMillis,
        )
    private val contentLoads = SubmissionLoadCoordinator<LoadKey, SubmissionContentResponse>(scope, admission)
    private val archiveLoads = SubmissionLoadCoordinator<LoadKey, LoadedArchive>(scope, admission)
    private val scopeFences = ConcurrentHashMap<ScopeKey, ScopeFence>()

    init {
        require(settings.downloadConcurrency > 0) { "submission download concurrency must be positive" }
        require(settings.maxSubmissionDownloadBytes > 0) { "submission download limit must be positive" }
    }

    @Synchronized
    fun clear() {
        scopeFences.values.forEach { it.generation.incrementAndGet() }
        contentLoads.cancelAll()
        archiveLoads.cancelAll()
        cache.clear()
    }

    suspend fun content(
        courseId: Long,
        detail: SubmissionRecord,
        token: String,
    ): SubmissionContentResponse {
        val scopeKey = ScopeKey(courseId, AuthorizationScopeId.fromToken(token))
        val key = detail.loadKey(LoadKind.CONTENT, scopeKey)
        return contentLoads.load(key) {
            val (fence, generation) = beginScopeLoad(scopeKey)
            try {
                validateSubmissionContent {
                    require(detail.files.size <= MAX_ARCHIVE_ENTRIES) { "submission has too many files" }
                    val decodedBudget = SubmissionContentBudget()
                    val sources =
                        mapConcurrent(detail.files, settings.downloadConcurrency) { file ->
                            load(scopeKey, file, token).also { loaded ->
                                decodedBudget.reserve(loaded.decodedBytes)
                            }
                        }
                    val files = sources.flatMap(LoadedSource::files)
                    require(files.size <= MAX_ARCHIVE_ENTRIES) { "submission has too many files" }
                    require(files.map { it.filename }.toSet().size == files.size) {
                        "submission contains duplicate file paths"
                    }
                    storeIfCurrent(fence, generation, sources)
                    fitSubmissionContentResponse(
                        SubmissionContentResponse(
                            id = detail.id,
                            exerciseId = detail.exerciseId,
                            maxPoints = detail.maxPoints,
                            status = detail.status,
                            grade = detail.grade,
                            submittedAt = detail.submittedAt,
                            submitterIds = detail.submitterIds,
                            htmlUrl = detail.htmlUrl,
                            feedbackHtml =
                                detail.feedbackHtml
                                    .takeIf(String::isNotBlank)
                                    ?.let(::sanitizeUpstreamFeedbackHtml)
                                    .orEmpty(),
                            tags = emptyList(),
                            files = boundInlineContent(files).map(SubmissionFileBytes::encoded),
                        ),
                    )
                }
            } finally {
                endScopeLoad(scopeKey, fence)
            }
        }
    }

    suspend fun archive(
        courseId: Long,
        detail: SubmissionRecord,
        token: String,
    ): SubmissionArchive {
        val scopeKey = ScopeKey(courseId, AuthorizationScopeId.fromToken(token))
        val key = detail.loadKey(LoadKind.ARCHIVE, scopeKey)
        return archiveLoads
            .load(key) {
                validateSubmissionContent {
                    require(detail.files.isNotEmpty()) { "submission has no files" }
                    require(detail.files.size <= MAX_ARCHIVE_ENTRIES) { "submission has too many files" }
                    val paths = archiveCodec.uniquePaths(detail.files.map { it.filename })
                    val budget = SubmissionContentBudget(settings.maxSubmissionDownloadBytes.toLong())
                    val sources =
                        detail.files.zip(paths).map { (file, path) ->
                            val remaining = budget.remaining()
                            require(remaining > 0) { "submission content is too large" }
                            val bytes = source.downloadFile(file, token, remaining)
                            budget.reserve(bytes.size)
                            path to bytes
                        }
                    val original =
                        sources.singleOrNull()?.takeIf { (path) ->
                            path.endsWith(".zip", ignoreCase = true)
                        }
                    if (original != null) {
                        LoadedArchive(
                            filename = original.first.substringAfterLast('/'),
                            entries = emptyList(),
                            originalBytes = original.second,
                        )
                    } else {
                        LoadedArchive(
                            filename = "submission-${detail.id}.zip",
                            entries = sources.sortedBy { it.first },
                        )
                    }
                }
            }.materialize()
    }

    private suspend fun load(
        scopeKey: ScopeKey,
        file: SubmissionFileReference,
        token: String,
    ): LoadedSource {
        val key = file.cacheKey(scopeKey)
        cache.get(key)?.let { return it }
        return cache.coalesce(key, scope) { download(key, file, token) }
    }

    private suspend fun download(
        key: FileCacheKey,
        file: SubmissionFileReference,
        token: String,
    ): LoadedSource {
        if (file.filename.endsWith(".zip", ignoreCase = true)) {
            val bytes = source.downloadFile(file, token, MAX_ARCHIVE_BYTES)
            val expanded =
                try {
                    archiveCodec.expand(bytes, downloadUrl = file.url)
                } catch (error: IOException) {
                    throw InvalidSubmissionContentException("submission archive could not be read", error)
                }
            return LoadedSource(key, expanded.files, expanded.decodedBytes)
        }
        val bytes =
            try {
                source.downloadFile(file, token, MAX_INLINE_FILE_BYTES)
            } catch (_: IllegalArgumentException) {
                null
            }
        val content =
            SubmissionFileBytes(
                filename = file.filename,
                bytes = bytes,
                downloadUrl = file.url,
                downloadKind = SubmissionFileDownloadKind.FILE,
                previewReason = if (bytes == null) SubmissionFilePreviewReason.TOO_LARGE else null,
            )
        return LoadedSource(key, listOf(content), bytes?.size ?: 0)
    }

    @Synchronized
    fun invalidateAuthorizationScope(authorizationScope: AuthorizationScopeId) {
        invalidateWhere(authorizationScope) { it.authorizationScope == authorizationScope }
    }

    @Synchronized
    fun invalidateCourse(courseId: Long) {
        invalidateWhere(CoursePartition(courseId)) { it.courseId == courseId }
    }

    @Synchronized
    private fun invalidateWhere(
        partition: Any,
        predicate: (ScopeKey) -> Boolean,
    ) {
        scopeFences.filterKeys(predicate).values.forEach { it.generation.incrementAndGet() }
        contentLoads.cancelWhere { predicate(it.scope) }
        archiveLoads.cancelWhere { predicate(it.scope) }
        cache.invalidatePartition(partition)
    }

    @Synchronized
    private fun storeIfCurrent(
        fence: ScopeFence,
        expectedGeneration: Long,
        sources: List<LoadedSource>,
    ) {
        if (fence.generation.get() != expectedGeneration) return
        sources.forEach { cache.store(it.key, it) }
    }

    @Synchronized
    private fun beginScopeLoad(scopeKey: ScopeKey): Pair<ScopeFence, Long> {
        val fence = scopeFences.computeIfAbsent(scopeKey) { ScopeFence() }
        fence.activeLoads.incrementAndGet()
        return fence to fence.generation.get()
    }

    @Synchronized
    private fun endScopeLoad(
        scopeKey: ScopeKey,
        fence: ScopeFence,
    ) {
        if (fence.activeLoads.decrementAndGet() == 0) scopeFences.remove(scopeKey, fence)
    }
}

private fun SubmissionRecord.loadKey(
    kind: SubmissionContentLoader.LoadKind,
    scope: SubmissionContentLoader.ScopeKey,
): SubmissionContentLoader.LoadKey =
    SubmissionContentLoader.LoadKey(
        kind = kind,
        scope = scope,
        submissionId = id,
        metadataScope = submissionContentMetadataScope(),
    )

internal fun SubmissionRecord.submissionContentMetadataScope(): String =
    digestScope(
        SUBMISSION_CONTENT_METADATA_DOMAIN,
        LengthPrefixedFields.long(id),
        LengthPrefixedFields.utf8(feedbackHtml),
        LengthPrefixedFields.utf8(htmlUrl),
        LengthPrefixedFields.utf8(status),
        LengthPrefixedFields.int(grade),
        LengthPrefixedFields.nullableDouble(latePenaltyApplied),
        LengthPrefixedFields.long(exerciseId),
        LengthPrefixedFields.int(maxPoints),
        LengthPrefixedFields.nullableUtf8(submittedAt),
        LengthPrefixedFields.nullableLong(graderId),
        LengthPrefixedFields.encode(
            SUBMISSION_CONTENT_SUBMITTERS_DOMAIN,
            submitterIds.map(LengthPrefixedFields::long),
        ),
        LengthPrefixedFields.encode(
            SUBMISSION_CONTENT_FILES_DOMAIN,
            files.map(SubmissionFileReference::framedReference),
        ),
    )

internal fun SubmissionFileReference.cacheKey(
    scope: SubmissionContentLoader.ScopeKey,
): SubmissionContentLoader.FileCacheKey =
    SubmissionContentLoader.FileCacheKey(
        scope = scope,
        referenceScope =
            digestScope(
                SUBMISSION_FILE_CACHE_KEY_DOMAIN,
                framedReference(),
            ),
    )

private fun SubmissionFileReference.framedReference(): ByteArray =
    LengthPrefixedFields.encode(
        SUBMISSION_FILE_REFERENCE_DOMAIN,
        LengthPrefixedFields.long(id),
        LengthPrefixedFields.utf8(url),
        LengthPrefixedFields.utf8(filename),
        LengthPrefixedFields.utf8(parameterName),
    )

private fun digestScope(
    domain: String,
    vararg fields: ByteArray,
): String =
    Base64
        .getUrlEncoder()
        .withoutPadding()
        .encodeToString(
            MessageDigest
                .getInstance("SHA-256")
                .digest(LengthPrefixedFields.encode(domain, fields.asIterable())),
        )

private suspend fun <T> validateSubmissionContent(block: suspend () -> T): T =
    try {
        block()
    } catch (error: InvalidSubmissionContentException) {
        throw error
    } catch (error: IllegalArgumentException) {
        throw InvalidSubmissionContentException(error.message ?: "submission content is invalid", error)
    }

private const val SUBMISSION_CONTENT_METADATA_DOMAIN = "submission-content-metadata/v1"
private const val SUBMISSION_CONTENT_SUBMITTERS_DOMAIN = "submission-content-submitters/v1"
private const val SUBMISSION_CONTENT_FILES_DOMAIN = "submission-content-files/v1"
private const val SUBMISSION_FILE_REFERENCE_DOMAIN = "submission-file-reference/v1"
private const val SUBMISSION_FILE_CACHE_KEY_DOMAIN = "submission-file-cache-key/v1"
