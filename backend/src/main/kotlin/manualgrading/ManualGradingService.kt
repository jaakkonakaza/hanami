package fi.aalto.cs.hanami.manualgrading

import fi.aalto.cs.hanami.submissions.MAX_ARCHIVE_BYTES
import fi.aalto.cs.hanami.submissions.SubmissionFileReference
import fi.aalto.cs.hanami.submissions.SubmissionSource
import fi.aalto.cs.hanami.validation.validateInput
import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.jdbc.Database
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import kotlin.time.Duration.Companion.milliseconds

internal data class ManualGradingServiceSettings(
    val registrationSecret: String,
    val allowedCallbackOrigins: Collection<String>,
    val callbackMaxErrorBodyBytes: Int = 4_096,
    val pollingPolicy: ManualGradePollingPolicy = ManualGradePollingPolicy(),
)

internal data class ManualGradingRuntime(
    val persistenceDispatcher: CoroutineDispatcher,
    val callbackClient: HttpClient? = null,
    val archiveDownloader: suspend (SubmissionSource, String, SubmissionFileReference) -> ByteArray =
        { submissions, token, file -> submissions.downloadFile(file, token, MAX_ARCHIVE_BYTES) },
    val pause: suspend (Long) -> Unit = { delay(it.milliseconds) },
)

/**
 * Registers manual-grading capabilities and coordinates deferred grade delivery.
 *
 * Registration requires the configured secret and an allowlisted callback origin. A delivery that
 * may have reached the callback remains pending until confirmation resolves; callers must not
 * replace its payload.
 */
class ManualGradingService internal constructor(
    private val store: ManualGradingCapabilityStore,
    settings: ManualGradingServiceSettings,
    runtime: ManualGradingRuntime,
) : AutoCloseable {
    private val registrationSecret = settings.registrationSecret
    private val persistenceDispatcher = runtime.persistenceDispatcher
    private val allowedOrigins = settings.allowedCallbackOrigins.mapTo(mutableSetOf(), ::validatedOrigin)

    init {
        require(registrationSecret.toByteArray().size >= 32) {
            "MANUAL_GRADING_REGISTRATION_SECRET must contain at least 32 UTF-8 bytes"
        }
        require(allowedOrigins.isNotEmpty()) { "at least one manual grading callback origin is required" }
        require(settings.callbackMaxErrorBodyBytes > 0) { "manual grading callback error body limit must be positive" }
    }

    private val callback =
        ManualGradingCallbackClient(
            runtime.callbackClient ?: ManualGradingCallbackClient.createHttpClient(),
            settings.callbackMaxErrorBodyBytes,
        )
    private val delivery =
        ManualGradeDeliveryCoordinator(
            store,
            callback,
            runtime.archiveDownloader,
            settings.pollingPolicy,
            persistenceDispatcher,
            runtime.pause,
        )

    override fun close() {
        delivery.clear()
        callback.close()
    }

    suspend fun register(
        providedSecret: String?,
        registration: ManualGradingCapabilityRegistration,
    ): ManualGradingCapabilityView {
        authenticateRegistration(providedSecret)
        val callbackOrigin = ManualGradingRegistrationPolicy.callbackOrigin(registration.callbackUrl)
        validateInput(callbackOrigin in allowedOrigins) { "callback URL origin is not allowed" }
        return withContext(persistenceDispatcher) { store.register(registration) }
    }

    internal suspend fun list(
        providedSecret: String?,
        courseId: Long,
        exerciseId: Long?,
        cursor: ManualGradingCursor? = null,
        limit: Int = DEFAULT_MANUAL_GRADING_PAGE_SIZE,
    ): ManualGradingCapabilityPage {
        authenticateRegistration(providedSecret)
        return withContext(persistenceDispatcher) {
            store.listPage(courseId, exerciseId, cursor, limit)
        }
    }

    suspend fun delete(
        providedSecret: String?,
        courseId: Long,
        exerciseId: Long,
    ): ManualGradingDeletionOutcome {
        authenticateRegistration(providedSecret)
        val outcome = withContext(persistenceDispatcher) { store.delete(courseId, exerciseId) }
        if (outcome is ManualGradingDeletionOutcome.Deleted && outcome.count > 0) {
            delivery.invalidateExercise(courseId, exerciseId)
        }
        return outcome
    }

    suspend fun delete(
        providedSecret: String?,
        courseId: Long,
        exerciseId: Long,
        submissionId: Long,
    ): ManualGradingDeletionOutcome {
        authenticateRegistration(providedSecret)
        val outcome =
            withContext(persistenceDispatcher) {
                store.delete(courseId, exerciseId, submissionId)
            }
        if (outcome is ManualGradingDeletionOutcome.Deleted && outcome.count > 0) {
            delivery.invalidate(courseId, exerciseId, submissionId)
        }
        return outcome
    }

    fun invalidateCourse(courseId: Long) = delivery.invalidateCourse(courseId)

    suspend fun isPending(
        courseId: Long,
        exerciseId: Long,
        submissionId: Long,
    ): Boolean = delivery.isPending(courseId, exerciseId, submissionId)

    internal suspend fun isDeliveryInFlight(
        courseId: Long,
        exerciseId: Long,
        submissionId: Long,
    ): Boolean = delivery.isDeliveryInFlight(courseId, exerciseId, submissionId)

    fun authenticateRegistration(providedSecret: String?) {
        if (providedSecret == null) throw ManualGradingSecretException()
        val digest = MessageDigest.getInstance("SHA-256")
        val expected = digest.digest(registrationSecret.toByteArray(StandardCharsets.UTF_8))
        val provided = digest.digest(providedSecret.toByteArray(StandardCharsets.UTF_8))
        if (!MessageDigest.isEqual(expected, provided)) {
            throw ManualGradingSecretException()
        }
    }

    suspend fun send(command: ManualGradeDeliveryCommand) = delivery.send(command)

    /**
     * Sends a manual grade only while the assessment publication claim remains authoritative.
     *
     * The callback authorization runs after all local and A+ validation and immediately before
     * the external callback. Losing authorization releases the unused manual-delivery claim.
     */
    internal suspend fun send(
        command: ManualGradeDeliveryCommand,
        authorizeCallback: suspend () -> Boolean,
    ) = delivery.send(command, authorizeCallback)

    companion object {
        private fun validatedOrigin(raw: String): String {
            val uri = URI(raw)
            require(uri.path.isNullOrEmpty() && uri.query == null && uri.fragment == null) {
                "manual grading callback allowlist entries must be origins"
            }
            return uri.origin()
        }

        fun fromSettings(
            db: Database,
            settings: ManualGradingSettings?,
            persistenceDispatcher: CoroutineDispatcher,
        ): ManualGradingService? =
            settings?.let {
                ManualGradingService(
                    store =
                        ManualGradingCapabilityStore(
                            db,
                            CapabilityCipher.fromSecrets(it.encryptionKeys),
                            completedRetentionMillis = it.completedRetentionMillis,
                            capabilityLifetimeMillis = it.capabilityLifetimeMillis,
                        ),
                    settings =
                        ManualGradingServiceSettings(
                            registrationSecret = it.registrationSecret,
                            allowedCallbackOrigins = it.callbackOrigins.map(URI::toString),
                            callbackMaxErrorBodyBytes = it.maxErrorBodyBytes,
                        ),
                    runtime =
                        ManualGradingRuntime(
                            persistenceDispatcher = persistenceDispatcher,
                            callbackClient =
                                ManualGradingCallbackClient.createHttpClient(
                                    it.connectTimeoutMillis,
                                    it.requestTimeoutMillis,
                                    it.socketTimeoutMillis,
                                ),
                        ),
                )
            }
    }
}
