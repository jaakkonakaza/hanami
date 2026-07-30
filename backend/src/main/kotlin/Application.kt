package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.aplus.AplusClient
import fi.aalto.cs.hanami.aplus.AplusGateway
import fi.aalto.cs.hanami.aplus.AplusGatewaySettings
import fi.aalto.cs.hanami.app.BackendConfig
import fi.aalto.cs.hanami.app.LocalCacheInvalidator
import fi.aalto.cs.hanami.app.OperationalMetrics
import fi.aalto.cs.hanami.auth.FrontendSessionRepository
import fi.aalto.cs.hanami.auth.FrontendSessionService
import fi.aalto.cs.hanami.auth.LtiNonceRepository
import fi.aalto.cs.hanami.auth.LtiReplayProtectionService
import fi.aalto.cs.hanami.auth.SessionService
import fi.aalto.cs.hanami.auth.TokenCacheCapacity
import fi.aalto.cs.hanami.auth.TokenService
import fi.aalto.cs.hanami.auth.TokenServiceRuntime
import fi.aalto.cs.hanami.auth.TokenServiceSettings
import fi.aalto.cs.hanami.codequestions.CodeQuestionMetrics
import fi.aalto.cs.hanami.codequestions.CodeQuestionService
import fi.aalto.cs.hanami.codequestions.CodeQuestionStore
import fi.aalto.cs.hanami.concurrency.CacheEventListener
import fi.aalto.cs.hanami.concurrency.StaleCacheRuntime
import fi.aalto.cs.hanami.concurrency.StaleRefreshQueue
import fi.aalto.cs.hanami.concurrency.ownedFixedCoroutineDispatcher
import fi.aalto.cs.hanami.courses.CourseAvailabilityCache
import fi.aalto.cs.hanami.courses.CourseAvailabilityPolicy
import fi.aalto.cs.hanami.courses.CourseConfigurationRepository
import fi.aalto.cs.hanami.courses.CourseRefreshJobs
import fi.aalto.cs.hanami.courses.CourseService
import fi.aalto.cs.hanami.courses.CourseSettingsPersistence
import fi.aalto.cs.hanami.courses.CourseSettingsRuntime
import fi.aalto.cs.hanami.courses.CourseSettingsService
import fi.aalto.cs.hanami.courses.CourseSettingsUpstream
import fi.aalto.cs.hanami.courses.CourseStore
import fi.aalto.cs.hanami.courses.CourseStoreSettings
import fi.aalto.cs.hanami.encoding.internalJson
import fi.aalto.cs.hanami.feedback.DocumentStore
import fi.aalto.cs.hanami.feedback.FeedbackService
import fi.aalto.cs.hanami.feedback.SmtpMailer
import fi.aalto.cs.hanami.grading.AssessmentStore
import fi.aalto.cs.hanami.grading.GradePublicationDependencies
import fi.aalto.cs.hanami.grading.GradingAssignmentStore
import fi.aalto.cs.hanami.grading.GradingCollaborators
import fi.aalto.cs.hanami.grading.GradingRepositories
import fi.aalto.cs.hanami.grading.GradingRuntime
import fi.aalto.cs.hanami.grading.GradingService
import fi.aalto.cs.hanami.grading.RubricStore
import fi.aalto.cs.hanami.http.CourseAuthorizer
import fi.aalto.cs.hanami.http.configureErrorHandling
import fi.aalto.cs.hanami.http.configureRouting
import fi.aalto.cs.hanami.manualgrading.ManualGradingAdminService
import fi.aalto.cs.hanami.manualgrading.ManualGradingService
import fi.aalto.cs.hanami.outbound.OutboundResourcePolicy
import fi.aalto.cs.hanami.persistence.ExposedAssessmentPublicationRecorder
import fi.aalto.cs.hanami.persistence.ExposedCourseReplacementStore
import fi.aalto.cs.hanami.persistence.Persistence
import fi.aalto.cs.hanami.preferences.PreferencesService
import fi.aalto.cs.hanami.preferences.UserPreferencesStore
import fi.aalto.cs.hanami.submissions.SubmissionContentRuntime
import fi.aalto.cs.hanami.submissions.SubmissionContentService
import fi.aalto.cs.hanami.submissions.SubmissionContentSettings
import fi.aalto.cs.hanami.submissions.SubmissionFileCacheSettings
import fi.aalto.cs.hanami.submissions.SubmissionLoadSettings
import fi.aalto.cs.hanami.submissions.SubmissionMetadataCacheSettings
import fi.aalto.cs.hanami.templates.CourseConfigZipTemplateProvider
import fi.aalto.cs.hanami.templates.CourseTemplateDependencies
import fi.aalto.cs.hanami.templates.CourseTemplatePolicy
import fi.aalto.cs.hanami.templates.CourseTemplateService
import fi.aalto.cs.hanami.templates.TemplateCatalogRepository
import io.ktor.http.HttpHeaders
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.metrics.micrometer.MicrometerMetrics
import io.ktor.server.plugins.callid.*
import io.ktor.server.plugins.calllogging.*
import io.ktor.server.plugins.contentnegotiation.*
import io.micrometer.core.instrument.Meter
import io.micrometer.core.instrument.config.MeterFilter
import io.micrometer.core.instrument.distribution.DistributionStatisticConfig
import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.jdbc.Database
import org.slf4j.event.Level
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

private const val FEEDBACK_MAIL_PARALLELISM = 4

internal data class AppUpstreamResources(
    val transport: AplusClient,
    val gateway: AplusGateway,
    val tokens: TokenService,
    val tokenEvictionListener: AutoCloseable,
    val refreshQueue: StaleRefreshQueue? = null,
)

internal data class AppAuthenticationServices(
    val session: SessionService,
    val frontendSessions: FrontendSessionService,
    val ltiReplayProtection: LtiReplayProtectionService,
)

internal data class AppCourseServices(
    val courses: CourseService,
    val availability: CourseAvailabilityCache,
    val templates: CourseTemplateService,
    val templateRefreshDispatcher: AutoCloseable?,
    val settings: CourseSettingsService,
    val refreshJobs: CourseRefreshJobs,
)

internal data class AppFeatureServices(
    val manualGrading: ManualGradingService?,
    val manualGradingAdmin: ManualGradingAdminService,
    val submissionContent: SubmissionContentService,
    val feedback: FeedbackService,
    val codeQuestions: CodeQuestionService,
    val grading: GradingService,
    val preferences: PreferencesService,
)

internal data class AppRuntimeResources(
    val metricsRegistry: PrometheusMeterRegistry,
    val metricsClose: AutoCloseable,
    val feedbackMailDispatcher: ExecutorCoroutineDispatcher,
    val databaseHandle: Persistence.Handle? = null,
    val databaseReadiness: suspend () -> Boolean = { false },
)

private data class AppDomainStores(
    val database: Database,
    val dispatcher: CoroutineDispatcher,
    val registry: CourseConfigurationRepository,
    val rubrics: RubricStore,
    val assessments: AssessmentStore,
    val assignments: GradingAssignmentStore,
)

private data class AppDomainCollaborators(
    val gateway: AplusGateway,
    val templates: CourseTemplateService,
    val courses: CourseService,
    val availability: CourseAvailabilityCache,
    val manualGrading: ManualGradingService?,
    val submissionContent: SubmissionContentService,
    val cacheInvalidator: LocalCacheInvalidator,
)

private data class ConfiguredDomainServices(
    val courseSettings: CourseSettingsService,
    val grading: GradingService,
    val manualGradingAdmin: ManualGradingAdminService,
)

class AppServices internal constructor(
    private val upstream: AppUpstreamResources,
    private val authentication: AppAuthenticationServices,
    private val courses: AppCourseServices,
    private val features: AppFeatureServices,
    private val runtime: AppRuntimeResources,
) : AutoCloseable {
    val session: SessionService = authentication.session
    val frontendSessions: FrontendSessionService = authentication.frontendSessions
    val ltiReplayProtection: LtiReplayProtectionService = authentication.ltiReplayProtection
    val courseService: CourseService = courses.courses
    val manualGrading: ManualGradingService? = features.manualGrading
    val manualGradingAdmin: ManualGradingAdminService = features.manualGradingAdmin
    val submissionContent: SubmissionContentService = features.submissionContent
    val courseSettings: CourseSettingsService = courses.settings
    internal val courseRefreshJobs: CourseRefreshJobs = courses.refreshJobs
    val feedback: FeedbackService = features.feedback
    val codeQuestions: CodeQuestionService = features.codeQuestions
    val grading: GradingService = features.grading
    val preferenceService: PreferencesService = features.preferences
    internal val metricsRegistry: PrometheusMeterRegistry = runtime.metricsRegistry

    val courseAuthorizer = CourseAuthorizer(session, courseSettings)
    private val closed = AtomicBoolean()

    @Suppress("TooGenericExceptionCaught")
    suspend fun isReady(): Boolean =
        try {
            runtime.databaseReadiness()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            false
        }

    fun scrapeMetrics(): String = metricsRegistry.scrape()

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        closeAll(
            listOf(
                courseRefreshJobs,
                manualGrading,
                submissionContent,
                courses.templates,
                feedback,
                runtime.feedbackMailDispatcher,
                codeQuestions,
                courseService,
                courses.availability,
                upstream.tokenEvictionListener,
                frontendSessions,
                ltiReplayProtection,
                upstream.tokens,
                upstream.gateway,
                upstream.refreshQueue,
                courses.templateRefreshDispatcher,
                upstream.transport,
                runtime.databaseHandle,
                runtime.metricsClose,
            ),
        )
    }

    companion object {
        @Suppress("TooGenericExceptionCaught")
        fun fromEnvironment(config: BackendConfig = BackendConfig.fromEnvironment()): AppServices {
            val outboundPolicy = OutboundResourcePolicy(config.outboundResources.allowPrivateCourseConfigUrls)
            val constructionResources = mutableListOf<AutoCloseable>()

            fun <T : AutoCloseable> own(resource: T): T = resource.also(constructionResources::add)

            try {
                val metricsRegistry = configuredMetricsRegistry()
                val operationalMetrics = OperationalMetrics(metricsRegistry)
                val metricsClose = own(AutoCloseable(metricsRegistry::close))
                val refreshQueue =
                    own(StaleRefreshQueue(queueDepthChanged = { operationalMetrics.cacheQueueDepth("refresh", it) }))
                val aplus = own(configuredAplusClient(config, operationalMetrics))
                val databaseHandle = own(Persistence.connect(config.database, metricsRegistry))
                val db = databaseHandle.database
                val gateway = own(configuredGateway(config, aplus, operationalMetrics, refreshQueue, outboundPolicy))
                val courseStore = configuredCourseStore(config, operationalMetrics, refreshQueue)
                val tokens = own(configuredTokenService(config, gateway, operationalMetrics, refreshQueue))
                val registry = CourseConfigurationRepository(db, outboundPolicy, config.aplus.webUrl)
                val courseAvailability = own(configuredAvailabilityCache(config, operationalMetrics, refreshQueue))
                val courseService = own(CourseService(gateway, courseStore, courseAvailability))
                val courseRefreshJobs = own(CourseRefreshJobs())
                val documents = DocumentStore(db)
                val rubrics = RubricStore(db)
                val assessments = AssessmentStore(db)
                val assignments = GradingAssignmentStore(db)
                val preferences = UserPreferencesStore(db)
                val sessionService = SessionService(tokens)
                val frontendSessions =
                    own(
                        FrontendSessionService(
                            FrontendSessionRepository(db, databaseHandle.dispatcher),
                            sessionService,
                            config.frontendSessions,
                        ),
                    )
                val ltiReplayProtection =
                    own(LtiReplayProtectionService(LtiNonceRepository(db, databaseHandle.dispatcher)))
                val feedbackMailDispatcher =
                    own(ownedFixedCoroutineDispatcher(FEEDBACK_MAIL_PARALLELISM, "hanami-feedback-mail"))
                val mailer = own(SmtpMailer.fromSettings(config.smtp))
                val templateRefreshDispatcher =
                    own(ownedFixedCoroutineDispatcher(4, "hanami-template-refresh"))
                val templates =
                    own(
                        configuredTemplateService(
                            config,
                            TemplateCatalogRepository(db),
                            databaseHandle.dispatcher,
                            templateRefreshDispatcher,
                            outboundPolicy,
                        ),
                    )
                val manualGrading =
                    ManualGradingService
                        .fromSettings(db, config.manualGrading, databaseHandle.dispatcher)
                        ?.let(::own)
                val submissionContent =
                    own(
                        configuredSubmissionContent(
                            config,
                            gateway,
                            templates,
                            courseService,
                            refreshQueue,
                            operationalMetrics,
                        ),
                    )
                val cacheInvalidator = LocalCacheInvalidator(courseService, courseAvailability, submissionContent)
                val tokenEvictionListener =
                    own(
                        aplus.addUnauthorizedListener { token ->
                            tokens.reject(token)
                            cacheInvalidator.tokenRejected(token)
                        },
                    )
                val feedback =
                    FeedbackService(
                        documents,
                        mailer,
                        courseService,
                        databaseHandle.dispatcher,
                        feedbackMailDispatcher,
                    )
                val codeQuestions =
                    own(
                        configuredCodeQuestionService(
                            config,
                            db,
                            databaseHandle.dispatcher,
                            courseService,
                            metricsRegistry,
                        ),
                    )
                val domain =
                    configuredDomainServices(
                        stores =
                            AppDomainStores(
                                database = db,
                                dispatcher = databaseHandle.dispatcher,
                                registry = registry,
                                rubrics = rubrics,
                                assessments = assessments,
                                assignments = assignments,
                            ),
                        collaborators =
                            AppDomainCollaborators(
                                gateway = gateway,
                                templates = templates,
                                courses = courseService,
                                availability = courseAvailability,
                                manualGrading = manualGrading,
                                submissionContent = submissionContent,
                                cacheInvalidator = cacheInvalidator,
                            ),
                        onPublicationReconciliationRequired =
                            operationalMetrics::gradePublicationReconciliationRequired,
                    )
                val services =
                    AppServices(
                        upstream =
                            AppUpstreamResources(
                                transport = aplus,
                                gateway = gateway,
                                tokens = tokens,
                                tokenEvictionListener = tokenEvictionListener,
                                refreshQueue = refreshQueue,
                            ),
                        authentication =
                            AppAuthenticationServices(
                                session = sessionService,
                                frontendSessions = frontendSessions,
                                ltiReplayProtection = ltiReplayProtection,
                            ),
                        courses =
                            AppCourseServices(
                                courses = courseService,
                                availability = courseAvailability,
                                templates = templates,
                                templateRefreshDispatcher = templateRefreshDispatcher,
                                settings = domain.courseSettings,
                                refreshJobs = courseRefreshJobs,
                            ),
                        features =
                            AppFeatureServices(
                                manualGrading = manualGrading,
                                manualGradingAdmin = domain.manualGradingAdmin,
                                submissionContent = submissionContent,
                                feedback = feedback,
                                codeQuestions = codeQuestions,
                                grading = domain.grading,
                                preferences = PreferencesService(preferences, databaseHandle.dispatcher),
                            ),
                        runtime =
                            configuredRuntimeResources(
                                metricsRegistry,
                                metricsClose,
                                feedbackMailDispatcher,
                                databaseHandle,
                                db,
                            ),
                    )
                constructionResources.clear()
                return services
            } catch (error: Exception) {
                runCatching { closeAll(constructionResources.asReversed()) }
                    .exceptionOrNull()
                    ?.let(error::addSuppressed)
                throw error
            }
        }
    }
}

private fun configuredDomainServices(
    stores: AppDomainStores,
    collaborators: AppDomainCollaborators,
    onPublicationReconciliationRequired: () -> Unit,
): ConfiguredDomainServices {
    val courseSettings =
        CourseSettingsService(
            persistence =
                CourseSettingsPersistence(
                    registry = stores.registry,
                    replacements = ExposedCourseReplacementStore(stores.database, stores.registry),
                    databaseDispatcher = stores.dispatcher,
                ),
            upstream =
                CourseSettingsUpstream(
                    identities = collaborators.gateway,
                    source = collaborators.gateway,
                    templates = collaborators.templates,
                ),
            runtime =
                CourseSettingsRuntime(
                    courses = collaborators.courses,
                    invalidateManualGradingCourse = { courseId ->
                        collaborators.manualGrading?.invalidateCourse(courseId)
                    },
                    invalidateCourseCaches = collaborators.cacheInvalidator::courseChanged,
                ),
        )
    val grading =
        GradingService(
            repositories =
                GradingRepositories(
                    rubrics = stores.rubrics,
                    assessments = stores.assessments,
                    assignments = stores.assignments,
                ),
            collaborators =
                GradingCollaborators(
                    courses = collaborators.courses,
                    submissionContent = collaborators.submissionContent,
                    manualGrading = collaborators.manualGrading,
                ),
            publicationDependencies =
                GradePublicationDependencies(
                    gradePublisher = collaborators.gateway,
                    submissionSource = collaborators.gateway,
                    submissionContent = collaborators.submissionContent,
                    manualGrading = collaborators.manualGrading,
                    publicationRecorder =
                        ExposedAssessmentPublicationRecorder(stores.database, stores.dispatcher),
                ),
            runtime =
                GradingRuntime(
                    databaseDispatcher = stores.dispatcher,
                    onPublicationReconciliationRequired = onPublicationReconciliationRequired,
                ),
        )
    return ConfiguredDomainServices(
        courseSettings = courseSettings,
        grading = grading,
        manualGradingAdmin =
            ManualGradingAdminService(
                manualGrading = collaborators.manualGrading,
                courseForExercise = courseSettings::courseForManualGradingExercise,
                deleteInternalAssessments = grading::deleteInternalAssessments,
            ),
    )
}

private fun configuredRuntimeResources(
    metricsRegistry: PrometheusMeterRegistry,
    metricsClose: AutoCloseable,
    feedbackMailDispatcher: ExecutorCoroutineDispatcher,
    databaseHandle: Persistence.Handle,
    database: Database,
) = AppRuntimeResources(
    metricsRegistry = metricsRegistry,
    metricsClose = metricsClose,
    feedbackMailDispatcher = feedbackMailDispatcher,
    databaseHandle = databaseHandle,
    databaseReadiness = {
        withContext(databaseHandle.dispatcher) { Persistence.isReady(database) }
    },
)

private fun configuredSubmissionContent(
    config: BackendConfig,
    gateway: AplusGateway,
    templates: CourseTemplateService,
    courses: CourseService,
    refreshQueue: StaleRefreshQueue,
    metrics: OperationalMetrics,
) = SubmissionContentService(
    source = gateway,
    enricher = templates,
    exerciseAccess = courses::ownsExercise,
    settings =
        SubmissionContentSettings(
            files =
                SubmissionFileCacheSettings(
                    maxBytes = config.cache.submissionFileBytes,
                    maxEntryBytes = config.cache.submissionFileEntryBytes,
                    ttlMillis = config.cache.submissionFileTtlMillis,
                ),
            metadata =
                SubmissionMetadataCacheSettings(
                    freshForMillis = config.cache.activeGradingFreshMillis,
                    maxAgeMillis = config.cache.activeGradingMaxAgeMillis,
                    maxBytesPerKind = config.cache.metadataMaxBytesPerKind,
                    gradingSubmissionMaxCount = config.cache.gradingSubmissionMaxCount,
                ),
            loads =
                SubmissionLoadSettings(
                    maxActiveLoads = config.cache.submissionLoadMaxActive,
                    maxQueuedLoads = config.cache.submissionLoadMaxQueued,
                    downloadConcurrency = config.cache.submissionDownloadConcurrency,
                ),
        ),
    runtime =
        SubmissionContentRuntime(
            refreshQueue = refreshQueue,
            cacheEvents = metrics::cacheEvent,
        ),
)

private fun configuredGateway(
    config: BackendConfig,
    aplus: AplusClient,
    metrics: OperationalMetrics,
    refreshQueue: StaleRefreshQueue,
    outboundPolicy: OutboundResourcePolicy,
) = AplusGateway(
    client = aplus,
    settings =
        AplusGatewaySettings(
            ltiMenuLabel = config.aplus.ltiMenuLabel,
            metadataFreshMillis = config.cache.metadataFreshMillis,
            metadataMaxAgeMillis = config.cache.metadataMaxAgeMillis,
            metadataMaxBytesPerKind = config.cache.metadataMaxBytesPerKind,
            structureFreshMillis = config.cache.snapshotFreshMillis,
            structureMaxAgeMillis = config.cache.snapshotMaxAgeMillis,
            structureMaxBytes = config.cache.snapshotMaxBytes,
            exerciseFormConcurrency = config.aplus.exerciseFormConcurrency,
        ),
    refreshQueue = refreshQueue,
    cacheEvents = metrics::cacheEvent,
    outboundPolicy = outboundPolicy,
)

private fun configuredTokenService(
    config: BackendConfig,
    gateway: AplusGateway,
    metrics: OperationalMetrics,
    refreshQueue: StaleRefreshQueue,
) = TokenService(
    identities = gateway,
    settings =
        TokenServiceSettings(
            freshForMillis = config.cache.authFreshMillis,
            maxAgeMillis = config.cache.authMaxAgeMillis,
            negativeTtlMillis = config.cache.authNegativeTtlMillis,
            capacity =
                TokenCacheCapacity(
                    maxEntries = config.cache.authMaxEntries,
                    maxBytes = config.cache.authMaxBytes,
                ),
        ),
    runtime =
        TokenServiceRuntime(
            cacheEvents = { metrics.cacheEvent("identity", it) },
            cacheQueueDepth = { metrics.cacheQueueDepth("identity", it) },
            refreshQueue = refreshQueue,
        ),
)

private fun configuredMetricsRegistry(): PrometheusMeterRegistry =
    PrometheusMeterRegistry(PrometheusConfig.DEFAULT).also { registry ->
        registry.config().meterFilter(
            object : MeterFilter {
                private val requestStatistics =
                    DistributionStatisticConfig.Builder().percentiles(0.5, 0.9, 0.95, 0.99).build()

                override fun configure(
                    id: Meter.Id,
                    config: DistributionStatisticConfig,
                ): DistributionStatisticConfig = if (id.name == "ktor.http.server.requests") requestStatistics.merge(config) else config
            },
        )
    }

private fun configuredCodeQuestionService(
    config: BackendConfig,
    database: Database,
    dispatcher: CoroutineDispatcher,
    courses: CourseService,
    metrics: PrometheusMeterRegistry,
): CodeQuestionService =
    CodeQuestionService(
        CodeQuestionStore(
            database,
            dispatcher,
            settings = config.codeQuestions,
            metrics = CodeQuestionMetrics(metrics),
        ),
        courses,
        settings = config.codeQuestions,
    )

private fun configuredAplusClient(
    config: BackendConfig,
    metrics: OperationalMetrics,
) = AplusClient(
    baseUrl = config.aplus.baseUrl.toString(),
    webUrl = config.aplus.webUrl.toString(),
    settings =
        fi.aalto.cs.hanami.aplus.AplusClientSettings(
            connectTimeoutMillis = config.aplus.connectTimeoutMillis,
            socketTimeoutMillis = config.aplus.socketTimeoutMillis,
            requestTimeoutMillis = config.aplus.requestTimeoutMillis,
            maxRedirects = config.aplus.maxRedirects,
            maxErrorBodyBytes = config.aplus.maxErrorBodyBytes,
            maxResponseBodyBytes = config.aplus.maxResponseBodyBytes,
            maxPaginationBodyBytes = config.aplus.maxPaginationBodyBytes,
            maxConcurrentRequests = maxOf(8, config.aplus.exerciseFormConcurrency),
            onRequestDurationMillis = metrics::upstreamDuration,
        ),
)

private fun configuredCourseStore(
    config: BackendConfig,
    metrics: OperationalMetrics,
    refreshQueue: StaleRefreshQueue,
) = CourseStore(
    settings =
        CourseStoreSettings(
            rosterFreshMillis = config.cache.rosterFreshMillis,
            rosterMaxAgeMillis = config.cache.rosterMaxAgeMillis,
            rosterMaxBytes = config.cache.rosterMaxBytes,
            studentDisplayMaxBytes = config.cache.studentDisplayMaxBytes,
            progressFreshMillis = config.cache.progressFreshMillis,
            progressMaxAgeMillis = config.cache.progressMaxAgeMillis,
            progressMaxBytes = config.cache.progressMaxBytes,
            maxEntriesPerKind = config.cache.courseMaxEntriesPerKind,
        ),
    cacheEvents = metrics::cacheEvent,
    cacheQueueDepth = metrics::cacheQueueDepth,
    refreshQueue = refreshQueue,
)

private fun configuredAvailabilityCache(
    config: BackendConfig,
    metrics: OperationalMetrics,
    refreshQueue: StaleRefreshQueue,
) = CourseAvailabilityCache(
    policy =
        CourseAvailabilityPolicy(
            freshForMillis = config.cache.availabilityFreshMillis,
            maxAgeMillis = config.cache.availabilityMaxAgeMillis,
            failureTtlMillis = config.cache.availabilityFailureTtlMillis,
            maxEntries = config.cache.availabilityMaxEntries,
        ),
    runtime =
        StaleCacheRuntime(
            events = CacheEventListener { metrics.cacheEvent("availability", it) },
            queueDepthChanged = { metrics.cacheQueueDepth("availability", it) },
            sharedRefreshQueue = refreshQueue,
        ),
)

private fun configuredTemplateService(
    config: BackendConfig,
    repository: TemplateCatalogRepository,
    databaseDispatcher: CoroutineDispatcher,
    refreshDispatcher: CoroutineDispatcher,
    outboundPolicy: OutboundResourcePolicy,
) = CourseTemplateService(
    dependencies =
        CourseTemplateDependencies(
            repository = repository,
            provider = CourseConfigZipTemplateProvider(outboundPolicy),
            databaseDispatcher = databaseDispatcher,
            refreshDispatcher = refreshDispatcher,
            outboundPolicy = outboundPolicy,
        ),
    policy =
        CourseTemplatePolicy(
            catalogFreshMillis = config.templates.catalogFreshMillis,
            catalogMaxAgeMillis = config.templates.catalogMaxAgeMillis,
            catalogFailureMaxEntries = config.templates.catalogFailureMaxEntries,
            downloadTimeoutMillis = config.templates.downloadTimeoutMillis,
            failureTtlMillis = config.templates.failureTtlMillis,
        ),
)

@Suppress("TooGenericExceptionCaught")
internal fun closeAll(resources: Iterable<AutoCloseable?>) {
    var failure: Exception? = null
    resources.forEach { resource ->
        if (resource != null) {
            try {
                resource.close()
            } catch (error: Exception) {
                failure?.addSuppressed(error) ?: run { failure = error }
            }
        }
    }
    failure?.let { throw it }
}

fun main(args: Array<String>) {
    io.ktor.server.netty.EngineMain
        .main(args)
}

fun Application.module() {
    val services = AppServices.fromEnvironment()
    configureApplication(services) { mainModule(it) }
}

@Suppress("TooGenericExceptionCaught")
internal fun configureApplication(
    services: AppServices,
    configure: (AppServices) -> Unit,
) {
    try {
        configure(services)
    } catch (error: Exception) {
        runCatching(services::close).exceptionOrNull()?.let(error::addSuppressed)
        throw error
    }
}

fun Application.mainModule(services: AppServices) {
    install(ContentNegotiation) { json(internalJson) }
    install(MicrometerMetrics) {
        registry = services.metricsRegistry
        registerDistributionStatisticConfig = false
    }
    configureRequestIds()
    install(CallLogging) {
        level = Level.INFO
        callIdMdc("call-id")
        // A null status means the call never produced a response.
        filter { call -> (call.response.status()?.value ?: 500) >= 400 }
    }
    monitor.subscribe(ApplicationStopped) { services.close() }
    configureErrorHandling(services.frontendSessions)
    configureRouting(services)
}

internal fun Application.configureRequestIds() {
    install(CallId) {
        retrieveFromHeader(HttpHeaders.XRequestId)
        verify { it.length in 1..128 && it.matches(Regex("^[A-Za-z0-9._:-]+$")) }
        generate { UUID.randomUUID().toString() }
        replyToHeader(HttpHeaders.XRequestId)
    }
}
