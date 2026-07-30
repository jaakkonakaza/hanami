package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.outbound.OutboundResourcePolicy
import fi.aalto.cs.hanami.templates.CourseTemplateDependencies
import fi.aalto.cs.hanami.templates.CourseTemplatePolicy
import fi.aalto.cs.hanami.templates.CourseTemplateRuntime
import fi.aalto.cs.hanami.templates.CourseTemplateService
import fi.aalto.cs.hanami.templates.TemplateCatalogProvider
import fi.aalto.cs.hanami.templates.TemplateCatalogRepository
import kotlinx.coroutines.CoroutineDispatcher

internal fun testCourseTemplateService(
    repository: TemplateCatalogRepository,
    provider: TemplateCatalogProvider,
    databaseDispatcher: CoroutineDispatcher,
    refreshDispatcher: CoroutineDispatcher,
    catalogFreshMillis: Long? = null,
    catalogMaxAgeMillis: Long? = null,
    downloadTimeoutMillis: Long? = null,
    failureTtlMillis: Long? = null,
    catalogFailureMaxEntries: Int? = null,
    nowMillis: () -> Long = System::currentTimeMillis,
    retryDelayMillis: ((Int) -> Long)? = null,
    diffComputer: ((String, String) -> List<Int>)? = null,
    outboundPolicy: OutboundResourcePolicy = OutboundResourcePolicy.STRICT,
): CourseTemplateService {
    val defaultPolicy = CourseTemplatePolicy()
    val defaultRuntime = CourseTemplateRuntime()
    return CourseTemplateService(
        dependencies =
            CourseTemplateDependencies(
                repository = repository,
                provider = provider,
                databaseDispatcher = databaseDispatcher,
                refreshDispatcher = refreshDispatcher,
                outboundPolicy = outboundPolicy,
            ),
        policy =
            defaultPolicy.copy(
                catalogFreshMillis = catalogFreshMillis ?: defaultPolicy.catalogFreshMillis,
                catalogMaxAgeMillis = catalogMaxAgeMillis ?: defaultPolicy.catalogMaxAgeMillis,
                downloadTimeoutMillis = downloadTimeoutMillis ?: defaultPolicy.downloadTimeoutMillis,
                failureTtlMillis = failureTtlMillis ?: defaultPolicy.failureTtlMillis,
                catalogFailureMaxEntries =
                    catalogFailureMaxEntries ?: defaultPolicy.catalogFailureMaxEntries,
            ),
        runtime =
            defaultRuntime.copy(
                nowMillis = nowMillis,
                retryDelayMillis = retryDelayMillis ?: defaultRuntime.retryDelayMillis,
                diffComputer = diffComputer ?: defaultRuntime.diffComputer,
            ),
    )
}
