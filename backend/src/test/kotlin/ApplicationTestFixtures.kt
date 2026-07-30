package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.aplus.AplusClient
import fi.aalto.cs.hanami.aplus.AplusGateway
import fi.aalto.cs.hanami.app.LocalCacheInvalidator
import fi.aalto.cs.hanami.app.OperationalMetrics
import fi.aalto.cs.hanami.auth.FrontendSessionCipher
import fi.aalto.cs.hanami.auth.FrontendSessionCipherContext
import fi.aalto.cs.hanami.auth.FrontendSessionRepository
import fi.aalto.cs.hanami.auth.FrontendSessionService
import fi.aalto.cs.hanami.auth.FrontendSessionSettings
import fi.aalto.cs.hanami.auth.LtiNonceRepository
import fi.aalto.cs.hanami.auth.LtiReplayProtectionService
import fi.aalto.cs.hanami.auth.StoredFrontendSession
import fi.aalto.cs.hanami.auth.TokenService
import fi.aalto.cs.hanami.auth.TokenServiceRuntime
import fi.aalto.cs.hanami.codequestions.CodeQuestionService
import fi.aalto.cs.hanami.codequestions.CodeQuestionStore
import fi.aalto.cs.hanami.concurrency.StaleCacheClock
import fi.aalto.cs.hanami.concurrency.ownedFixedCoroutineDispatcher
import fi.aalto.cs.hanami.courses.*
import fi.aalto.cs.hanami.courses.CourseAvailabilityCache
import fi.aalto.cs.hanami.courses.CourseRefreshJobs
import fi.aalto.cs.hanami.courses.CourseService
import fi.aalto.cs.hanami.courses.CourseSettingsService
import fi.aalto.cs.hanami.courses.CourseStore
import fi.aalto.cs.hanami.feedback.DocumentStore
import fi.aalto.cs.hanami.feedback.FeedbackService
import fi.aalto.cs.hanami.feedback.Mailer
import fi.aalto.cs.hanami.grading.AssessmentStore
import fi.aalto.cs.hanami.grading.GradePublicationDependencies
import fi.aalto.cs.hanami.grading.GradingAssignmentStore
import fi.aalto.cs.hanami.grading.GradingCollaborators
import fi.aalto.cs.hanami.grading.GradingRepositories
import fi.aalto.cs.hanami.grading.GradingRuntime
import fi.aalto.cs.hanami.grading.GradingService
import fi.aalto.cs.hanami.grading.RubricStore
import fi.aalto.cs.hanami.manualgrading.CapabilityCipher
import fi.aalto.cs.hanami.manualgrading.ManualGradingAdminService
import fi.aalto.cs.hanami.manualgrading.ManualGradingCapabilityStore
import fi.aalto.cs.hanami.manualgrading.ManualGradingService
import fi.aalto.cs.hanami.persistence.ExposedAssessmentPublicationRecorder
import fi.aalto.cs.hanami.persistence.ExposedCourseReplacementStore
import fi.aalto.cs.hanami.persistence.Persistence
import fi.aalto.cs.hanami.preferences.PreferencesService
import fi.aalto.cs.hanami.preferences.UserPreferencesStore
import fi.aalto.cs.hanami.submissions.SubmissionContentService
import fi.aalto.cs.hanami.templates.CourseConfigZipTemplateProvider
import fi.aalto.cs.hanami.templates.CourseTemplateService
import fi.aalto.cs.hanami.templates.TemplateCatalogProvider
import fi.aalto.cs.hanami.templates.TemplateCatalogRepository
import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.jetbrains.exposed.v1.jdbc.Database
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.HexFormat

internal const val TEST_FRONTEND_SERVICE_SECRET = "test-frontend-service-secret-1234"

internal data class TestServiceOptions(
    val database: Database? = null,
    val externalDatabaseDispatcher: CoroutineDispatcher = Dispatchers.IO,
    val templateProvider: TemplateCatalogProvider = CourseConfigZipTemplateProvider(),
    val databaseReadiness: suspend () -> Boolean = { true },
    val frontendSessionSettings: FrontendSessionSettings = testFrontendSessionSettings(),
    val frontendSessionClock: () -> Long = System::currentTimeMillis,
    val codeQuestionClock: () -> Long = System::currentTimeMillis,
    val seedFrontendSessions: Boolean = true,
    val feedbackMailDispatcher: ExecutorCoroutineDispatcher? = null,
)

internal fun testServices(
    aplus: AplusClient = fakeAplus(),
    mailer: Mailer = RecordingMailer(),
    submissionContent: SubmissionContentService? = null,
    configuration: CourseConfiguration = testCourseConfiguration(),
    options: TestServiceOptions = TestServiceOptions(),
): AppServices {
    val metricsRegistry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)
    val operationalMetrics = OperationalMetrics(metricsRegistry)
    val databaseHandle =
        if (options.database == null) {
            Persistence.connectInMemoryHandle("test-${java.util.UUID.randomUUID()}", metricsRegistry)
        } else {
            null
        }
    val ownedDatabase = options.database ?: requireNotNull(databaseHandle).database
    val databaseDispatcher = databaseHandle?.dispatcher ?: options.externalDatabaseDispatcher
    val gateway = AplusGateway(aplus)
    val tokens =
        TokenService(
            gateway,
            runtime =
                TokenServiceRuntime(
                    clock = StaleCacheClock(options.frontendSessionClock, options.frontendSessionClock),
                ),
        )
    val sessionService =
        fi.aalto.cs.hanami.auth
            .SessionService(tokens)
    val courseStore = CourseStore()
    val registry = CourseConfigurationRepository(ownedDatabase).also { it.create(configuration) }
    val courseAvailability = CourseAvailabilityCache()
    val courseService = CourseService(gateway, courseStore, courseAvailability)
    val courseRefreshJobs = CourseRefreshJobs()
    val documents = DocumentStore(ownedDatabase)
    val codeQuestions =
        CodeQuestionService(
            CodeQuestionStore(ownedDatabase, databaseDispatcher, nowMillis = options.codeQuestionClock),
            courseService,
            cleanupIntervalMillis = Long.MAX_VALUE,
        )
    val rubrics = RubricStore(ownedDatabase)
    val assessments = AssessmentStore(ownedDatabase)
    val assignments = GradingAssignmentStore(ownedDatabase)
    val preferences = UserPreferencesStore(ownedDatabase)
    val templates =
        testCourseTemplateService(
            TemplateCatalogRepository(ownedDatabase),
            options.templateProvider,
            databaseDispatcher,
            Dispatchers.IO,
        )
    val ownedSubmissionContent =
        submissionContent ?: SubmissionContentService(gateway, enricher = templates, exerciseAccess = courseService::ownsExercise)
    val cacheInvalidator = LocalCacheInvalidator(courseService, courseAvailability, ownedSubmissionContent)
    val manualGrading =
        testManualGradingService(
            ManualGradingCapabilityStore(
                ownedDatabase,
                CapabilityCipher.fromSecret("test-manual-grading-encryption-key"),
            ),
            "test-manual-grading-registration-secret",
            listOf("http://grader:8080", "http://plus:8000"),
            persistenceDispatcher = databaseDispatcher,
        )
    val courseSettings =
        CourseSettingsService(
            persistence =
                CourseSettingsPersistence(
                    registry = registry,
                    replacements = ExposedCourseReplacementStore(ownedDatabase, registry),
                    databaseDispatcher = databaseDispatcher,
                ),
            upstream =
                CourseSettingsUpstream(
                    identities = gateway,
                    source = gateway,
                    templates = templates,
                ),
            runtime =
                CourseSettingsRuntime(
                    courses = courseService,
                    invalidateManualGradingCourse = manualGrading::invalidateCourse,
                    invalidateCourseCaches = cacheInvalidator::courseChanged,
                ),
        )
    val grading =
        GradingService(
            repositories =
                GradingRepositories(
                    rubrics = rubrics,
                    assessments = assessments,
                    assignments = assignments,
                ),
            collaborators =
                GradingCollaborators(
                    courses = courseService,
                    submissionContent = ownedSubmissionContent,
                    manualGrading = manualGrading,
                ),
            publicationDependencies =
                GradePublicationDependencies(
                    gradePublisher = gateway,
                    submissionSource = gateway,
                    submissionContent = ownedSubmissionContent,
                    manualGrading = manualGrading,
                    publicationRecorder = ExposedAssessmentPublicationRecorder(ownedDatabase, databaseDispatcher),
                ),
            runtime =
                GradingRuntime(
                    databaseDispatcher = databaseDispatcher,
                    onPublicationReconciliationRequired =
                        operationalMetrics::gradePublicationReconciliationRequired,
                ),
        )
    val manualGradingAdmin =
        ManualGradingAdminService(
            manualGrading = manualGrading,
            courseForExercise = courseSettings::courseForManualGradingExercise,
            deleteInternalAssessments = grading::deleteInternalAssessments,
        )
    val frontendSessionRepository = FrontendSessionRepository(ownedDatabase, databaseDispatcher)
    if (options.seedFrontendSessions) {
        runBlocking {
            seedTestFrontendSessions(frontendSessionRepository, options.frontendSessionSettings, options.frontendSessionClock())
        }
    }
    val frontendSessions =
        FrontendSessionService(
            frontendSessionRepository,
            sessionService,
            options.frontendSessionSettings,
            clock = options.frontendSessionClock,
        )
    val tokenEvictionListener =
        aplus.addUnauthorizedListener { token ->
            tokens.reject(token)
            cacheInvalidator.tokenRejected(token)
        }
    val feedbackMailDispatcher =
        options.feedbackMailDispatcher ?: ownedFixedCoroutineDispatcher(4, "hanami-test-feedback-mail")
    return AppServices(
        upstream =
            AppUpstreamResources(
                transport = aplus,
                gateway = gateway,
                tokens = tokens,
                tokenEvictionListener = tokenEvictionListener,
            ),
        authentication =
            AppAuthenticationServices(
                session = sessionService,
                frontendSessions = frontendSessions,
                ltiReplayProtection = LtiReplayProtectionService(LtiNonceRepository(ownedDatabase, databaseDispatcher)),
            ),
        courses =
            AppCourseServices(
                courses = courseService,
                availability = courseAvailability,
                templates = templates,
                templateRefreshDispatcher = null,
                settings = courseSettings,
                refreshJobs = courseRefreshJobs,
            ),
        features =
            AppFeatureServices(
                manualGrading = manualGrading,
                manualGradingAdmin = manualGradingAdmin,
                submissionContent = ownedSubmissionContent,
                feedback =
                    FeedbackService(
                        documents,
                        mailer,
                        courseService,
                        databaseDispatcher,
                        feedbackMailDispatcher,
                    ),
                codeQuestions = codeQuestions,
                grading = grading,
                preferences = PreferencesService(preferences, databaseDispatcher),
            ),
        runtime =
            AppRuntimeResources(
                metricsRegistry = metricsRegistry,
                metricsClose = AutoCloseable(metricsRegistry::close),
                feedbackMailDispatcher = feedbackMailDispatcher,
                databaseHandle = databaseHandle,
                databaseReadiness = options.databaseReadiness,
            ),
    )
}

private suspend fun seedTestFrontendSessions(
    repository: FrontendSessionRepository,
    settings: FrontendSessionSettings,
    now: Long,
) {
    val cipher = FrontendSessionCipher(settings.encryptionKeys)
    TEST_FRONTEND_SESSION_USERS.forEach { (token, userId) ->
        val sessionId = testFrontendSessionId(token)
        val digest = sha256(sessionId)
        val staff = token != STUDENT_TOKEN
        val idleTimeout = if (staff) settings.staffIdleTimeoutMillis else settings.studentIdleTimeoutMillis
        val absoluteTimeout = if (staff) settings.staffAbsoluteTimeoutMillis else settings.studentAbsoluteTimeoutMillis
        val absoluteExpiry = now + absoluteTimeout
        val context = FrontendSessionCipherContext(digest, userId, now, absoluteExpiry)
        repository.create(
            StoredFrontendSession(
                digest = digest,
                encryptedToken = cipher.encrypt(token, settings.activeEncryptionKeyVersion, context),
                encryptionKeyVersion = settings.activeEncryptionKeyVersion,
                userId = userId,
                createdAtMillis = now,
                lastUsedAtMillis = now,
                idleExpiresAtMillis = now + idleTimeout,
                absoluteExpiresAtMillis = absoluteExpiry,
                revokedAtMillis = null,
            ),
            settings.maxActiveSessionsPerUser,
        )
    }
}

internal fun testFrontendSessionId(token: String): String = Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(token.toByteArray(StandardCharsets.UTF_8)))

private fun sha256(value: String): String =
    MessageDigest
        .getInstance("SHA-256")
        .digest(value.toByteArray(StandardCharsets.US_ASCII))
        .let(HexFormat.of()::formatHex)

private val TEST_FRONTEND_SESSION_USERS =
    mapOf(
        TEACHER_TOKEN to 10L,
        ASSISTANT_TOKEN to 11L,
        ASSISTANT2_TOKEN to 15L,
        STUDENT_TOKEN to 12L,
        OTHER_STUDENT_TOKEN to 16L,
    )

internal fun testFrontendSessionSettings(): FrontendSessionSettings =
    FrontendSessionSettings(
        activeEncryptionKeyVersion = "test",
        encryptionKeys = mapOf("test" to ByteArray(32) { 1 }),
        serviceSecret = TEST_FRONTEND_SERVICE_SECRET,
        studentIdleTimeoutMillis = 7 * 86_400_000L,
        studentAbsoluteTimeoutMillis = 90 * 86_400_000L,
        staffIdleTimeoutMillis = 86_400_000L,
        staffAbsoluteTimeoutMillis = 30 * 86_400_000L,
        lastUseWriteIntervalMillis = 3_600_000,
        cleanupIntervalMillis = 300_000,
        cleanupBatchSize = 100,
        maxActiveSessionsPerUser = 20,
        creationEnabled = true,
    )
