package fi.aalto.cs.hanami.templates

import fi.aalto.cs.hanami.concurrency.cancelAndJoinScope
import fi.aalto.cs.hanami.courses.CourseConfigurationValidator
import fi.aalto.cs.hanami.courses.CourseEntry
import fi.aalto.cs.hanami.courses.CourseTemplates
import fi.aalto.cs.hanami.courses.TemplateCatalogState
import fi.aalto.cs.hanami.courses.TemplateCatalogStatus
import fi.aalto.cs.hanami.outbound.OutboundResourcePolicy
import fi.aalto.cs.hanami.submissions.SubmissionContentResponse
import fi.aalto.cs.hanami.submissions.SubmissionEnricher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.min
import kotlin.random.Random

private const val DEFAULT_TEMPLATE_CATALOG_FRESH_SECONDS = 21_600L
private const val DEFAULT_TEMPLATE_CATALOG_MAX_AGE_SECONDS = 86_400L
private const val DEFAULT_TEMPLATE_DOWNLOAD_TIMEOUT_SECONDS = 30L
private const val DEFAULT_TEMPLATE_FAILURE_TTL_SECONDS = 300L
private const val DEFAULT_TEMPLATE_CATALOG_FAILURE_MAX_ENTRIES = 10_000
private const val MAX_TEMPLATE_RETRY_EXPONENT = 6

internal data class CourseTemplateDependencies(
    val repository: TemplateCatalogRepository,
    val provider: TemplateCatalogProvider,
    val databaseDispatcher: CoroutineDispatcher,
    val refreshDispatcher: CoroutineDispatcher,
    val outboundPolicy: OutboundResourcePolicy = OutboundResourcePolicy.STRICT,
)

internal data class CourseTemplatePolicy(
    val catalogFreshMillis: Long = DEFAULT_TEMPLATE_CATALOG_FRESH_SECONDS * 1_000,
    val catalogMaxAgeMillis: Long = DEFAULT_TEMPLATE_CATALOG_MAX_AGE_SECONDS * 1_000,
    val downloadTimeoutMillis: Long = DEFAULT_TEMPLATE_DOWNLOAD_TIMEOUT_SECONDS * 1_000,
    val failureTtlMillis: Long = DEFAULT_TEMPLATE_FAILURE_TTL_SECONDS * 1_000,
    val catalogFailureMaxEntries: Int = DEFAULT_TEMPLATE_CATALOG_FAILURE_MAX_ENTRIES,
)

internal data class CourseTemplateRuntime(
    val nowMillis: () -> Long = System::currentTimeMillis,
    val retryDelayMillis: (Int) -> Long = ::catalogRetryDelayMillis,
    val diffComputer: (String, String) -> List<Int> = ::computeUnchangedLines,
)

/**
 * Owns template catalog refresh, archive activation, matching, and submission enrichment.
 *
 * Concurrent refreshes for one course share the same operation. Invalidation cancels refresh and
 * archive work so an obsolete catalog cannot repopulate course caches.
 */
internal class CourseTemplateService(
    dependencies: CourseTemplateDependencies,
    private val policy: CourseTemplatePolicy = CourseTemplatePolicy(),
    private val runtime: CourseTemplateRuntime = CourseTemplateRuntime(),
) : AutoCloseable,
    CourseTemplates,
    SubmissionEnricher {
    private val repository = dependencies.repository
    private val provider = dependencies.provider
    private val databaseDispatcher = dependencies.databaseDispatcher
    private val scope = CoroutineScope(SupervisorJob() + dependencies.refreshDispatcher)
    private val refreshes = ConcurrentHashMap<Long, Deferred<CatalogSnapshot?>>()
    private val refreshBackoff =
        CatalogRefreshBackoff(
            maxEntries = policy.catalogFailureMaxEntries,
            maxFailureCount = MAX_TEMPLATE_RETRY_EXPONENT,
            nowMillis = runtime.nowMillis,
            retryDelayMillis = runtime.retryDelayMillis,
        )
    private val refreshPermits = Semaphore(4)
    private val moduleActivator =
        TemplateModuleActivator(
            repository,
            provider,
            scope,
            databaseDispatcher,
            policy.downloadTimeoutMillis,
            policy.failureTtlMillis,
            runtime.nowMillis,
        )
    private val catalogRefresher =
        TemplateCatalogRefresher(
            repository,
            provider,
            dependencies.outboundPolicy,
            databaseDispatcher,
            policy.downloadTimeoutMillis,
            runtime.nowMillis,
        )
    private val submissionEnricher =
        TemplateSubmissionEnricher(
            repository,
            moduleActivator,
            ::ensureCatalog,
            scope,
            databaseDispatcher,
            policy.downloadTimeoutMillis,
            runtime.nowMillis,
            runtime.diffComputer,
        )

    override fun close() {
        scope.cancelAndJoinScope()
        provider.close()
        refreshes.clear()
        refreshBackoff.clear()
        moduleActivator.clear()
        submissionEnricher.clear()
    }

    override suspend fun enrich(
        course: CourseEntry,
        exerciseId: Long,
        response: SubmissionContentResponse,
    ): SubmissionContentResponse = submissionEnricher.enrich(course, exerciseId, response)

    override suspend fun refresh(course: CourseEntry): TemplateCatalogStatus {
        ensureCatalog(course, force = true)
        return status(course)
    }

    override suspend fun status(course: CourseEntry): TemplateCatalogStatus =
        withContext(databaseDispatcher) {
            val effective = CourseConfigurationValidator.effectiveTemplateExtensions(course.configuration)
            val sourceUrl = course.courseConfigUrl
            if (sourceUrl == null) {
                unconfiguredStatus(effective)
            } else {
                repository.status(course.id, sourceUrl, effective)
            }
        }

    private fun unconfiguredStatus(effectiveExtensions: List<String>) =
        TemplateCatalogStatus(
            source = null,
            state = TemplateCatalogState.UNCONFIGURED,
            discoveredModules = 0,
            cachedModules = 0,
            failedModules = 0,
            lastSuccessfulCheckAt = null,
            errorCode = null,
            effectiveExtensions = effectiveExtensions,
        )

    override fun invalidateCourse(courseId: Long) {
        refreshes.remove(courseId)?.cancel()
        refreshBackoff.remove(courseId)
        cancelCourseDownloads(courseId)
    }

    internal suspend fun ensureCatalog(
        course: CourseEntry,
        force: Boolean,
    ): CatalogSnapshot? {
        val sourceUrl = course.courseConfigUrl ?: return null
        val current = withContext(databaseDispatcher) { repository.loadCatalog(course.id) }
        if (!force && current != null && current.sourceUrl == sourceUrl) {
            if (!mayRetry(course.id)) return current.snapshot
            val successfulAt = current.lastSuccessfulCheckAt
            if (successfulAt != null) {
                val age = runtime.nowMillis() - successfulAt
                if (age in 0..<policy.catalogFreshMillis) return current.snapshot
                if (age in 0..<policy.catalogMaxAgeMillis) {
                    if (mayRetry(course.id)) startRefresh(course, sourceUrl, force = false)
                    return current.snapshot
                }
            }
        }
        val deferred = startRefresh(course, sourceUrl, force)
        deferred.start()
        return deferred.await()
    }

    private fun startRefresh(
        course: CourseEntry,
        sourceUrl: String,
        force: Boolean,
    ): Deferred<CatalogSnapshot?> {
        refreshes[course.id]?.let { return it }
        val candidate =
            scope.async(start = CoroutineStart.LAZY) {
                refreshPermits
                    .withPermit {
                        reusableCatalog(course, sourceUrl, force)?.snapshot
                            ?: catalogRefresher.refresh(course, sourceUrl)
                    }.also { snapshot ->
                        if (snapshot?.state == TemplateCatalogState.READY) {
                            refreshBackoff.remove(course.id)
                        } else if (snapshot != null) {
                            refreshBackoff.recordFailure(course.id)
                            moduleActivator.cancelCourse(course.id)
                        }
                    }
            }
        candidate.invokeOnCompletion { refreshes.remove(course.id, candidate) }
        val concurrent = refreshes.putIfAbsent(course.id, candidate)
        if (concurrent != null) {
            candidate.cancel()
            return concurrent
        }
        candidate.start()
        return candidate
    }

    private suspend fun reusableCatalog(
        course: CourseEntry,
        sourceUrl: String,
        force: Boolean,
    ): PersistedCatalog? {
        if (force) return null
        val current = withContext(databaseDispatcher) { repository.loadCatalog(course.id) }
        if (current == null || current.sourceUrl != sourceUrl) return null
        if (!mayRetry(course.id)) return current
        val successfulAt = current.lastSuccessfulCheckAt ?: return null
        val age = runtime.nowMillis() - successfulAt
        return current.takeIf { age in 0..<policy.catalogFreshMillis }
    }

    private fun cancelCourseDownloads(courseId: Long) {
        moduleActivator.cancelCourse(courseId)
    }

    private fun mayRetry(courseId: Long): Boolean = refreshBackoff.mayRetry(courseId)
}

private fun catalogRetryDelayMillis(failureCount: Int): Long {
    val exponent = (failureCount - 1).coerceIn(0, MAX_TEMPLATE_RETRY_EXPONENT)
    val base = min(30_000L shl exponent, 15 * 60_000L)
    return min(base + Random.nextLong(0, base / 5 + 1), 15 * 60_000L)
}
