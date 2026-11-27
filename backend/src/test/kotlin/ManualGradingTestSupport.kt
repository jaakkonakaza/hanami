package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.aplus.AplusClient
import fi.aalto.cs.hanami.aplus.AplusGateway
import fi.aalto.cs.hanami.manualgrading.*
import fi.aalto.cs.hanami.submissions.SubmissionFileReference
import fi.aalto.cs.hanami.submissions.SubmissionSource
import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineDispatcher
import java.util.HexFormat

internal fun ManualGradingCapabilityStore.claimDelivery(
    registrationKey: String,
    courseId: Long,
    expectedCourseRevision: Long,
    points: Int,
    maxPoints: Int,
    payloadDigest: String,
    owner: String,
    leaseMillis: Long,
): ManualGradingDeliveryClaim? =
    claimDelivery(
        ManualGradingDeliveryRequest(
            registrationKey = registrationKey,
            courseId = courseId,
            expectedCourseRevision = expectedCourseRevision,
            points = points,
            maxPoints = maxPoints,
            payloadDigest = payloadDigest,
            owner = owner,
            leaseMillis = leaseMillis,
        ),
    )

internal fun testManualGradingService(
    store: ManualGradingCapabilityStore,
    registrationSecret: String,
    allowedCallbackOrigins: Collection<String>,
    callbackClient: HttpClient? = null,
    archiveDownloader: (suspend (SubmissionSource, String, SubmissionFileReference) -> ByteArray)? = null,
    callbackMaxErrorBodyBytes: Int = 4_096,
    pollingPolicy: ManualGradePollingPolicy = ManualGradePollingPolicy(),
    pause: (suspend (Long) -> Unit)? = null,
    persistenceDispatcher: CoroutineDispatcher,
): ManualGradingService {
    val defaultRuntime = ManualGradingRuntime(persistenceDispatcher)
    return ManualGradingService(
        store = store,
        settings =
            ManualGradingServiceSettings(
                registrationSecret = registrationSecret,
                allowedCallbackOrigins = allowedCallbackOrigins,
                callbackMaxErrorBodyBytes = callbackMaxErrorBodyBytes,
                pollingPolicy = pollingPolicy,
            ),
        runtime =
            defaultRuntime.copy(
                callbackClient = callbackClient,
                archiveDownloader = archiveDownloader ?: defaultRuntime.archiveDownloader,
                pause = pause ?: defaultRuntime.pause,
            ),
    )
}

open class ManualGradingTestSupport : DatabaseTestSupport() {
    protected companion object {
        const val STRONG_REGISTRATION_SECRET = "manual-grading-registration-secret-for-tests"
    }

    protected val archive = "fixture capstone archive".toByteArray()
    protected val archiveSha256: String =
        java.security.MessageDigest
            .getInstance("SHA-256")
            .digest(archive)
            .let(HexFormat.of()::formatHex)
    protected val archiveDownloader: suspend (
        SubmissionSource,
        String,
        SubmissionFileReference,
    ) -> ByteArray = { _, _, _ -> archive }

    override fun databaseCourseConfiguration() = testCourseConfiguration().copy(manualGradingExercises = listOf(100))

    protected fun registration(
        key: String = "seeded-submission-501",
        submissionId: Long = 501,
        courseRevision: Long = 1,
        expiresAtMillis: Long = System.currentTimeMillis() + 60_000,
    ) = ManualGradingCapabilityRegistration(
        registrationKey = key,
        courseId = 1,
        courseRevision = courseRevision,
        exerciseId = 100,
        submissionId = submissionId,
        callbackUrl = "http://plus:8000/api/v2/submissions/$submissionId/grader/",
        capability = "s$submissionId.x.secret-callback-hash",
        archiveSha256 = archiveSha256,
        filename = "s1000001-signal-lost.zip",
        submitterIds = listOf(12),
        origin = ManualGradingOrigin.SEEDED,
        expiresAtMillis = expiresAtMillis,
    )

    protected fun submissionJson(
        exerciseId: Long = 100,
        submitters: List<Long> = listOf(12),
        status: String = "ready",
        grade: Int = 77,
        latePenalty: Double? = null,
    ) = """
        {
          "id":501,"feedback":"manual","html_url":"h","status":"$status","grade":$grade,
          "late_penalty_applied":${latePenalty ?: "null"},"exercise":{"id":$exerciseId,"max_points":200},
          "files":[{"id":9,"url":"http://aplus.test/files/capstone.zip","filename":"s1000001-signal-lost.zip","param_name":"archive"}],
          "submitters":[${submitters.joinToString(",") { """{"id":$it,"username":"u$it","is_external":false}""" }}]
        }
        """.trimIndent()
}

internal suspend fun ManualGradingService.sendManualGrade(
    aplus: AplusClient,
    token: String = "teacher-token",
    target: ManualGradeTarget = testManualGradeTarget(),
    payload: ManualGradePayload = testManualGradePayload(),
) = sendManualGrade(
    submissions = AplusGateway(aplus),
    token = token,
    target = target,
    payload = payload,
)

internal suspend fun ManualGradingService.sendManualGrade(
    submissions: SubmissionSource,
    token: String = "teacher-token",
    courseRevision: Long = 1,
    target: ManualGradeTarget = testManualGradeTarget(),
    payload: ManualGradePayload = testManualGradePayload(),
) = send(
    ManualGradeDeliveryCommand(
        submissions = submissions,
        token = token,
        courseRevision = courseRevision,
        target = target,
        payload = payload,
    ),
)

internal fun testManualGradeTarget() = ManualGradeTarget(courseId = 1, exerciseId = 100, submissionId = 501)

internal fun testManualGradePayload() =
    ManualGradePayload(
        points = 77,
        maxPoints = 200,
        feedbackHtml = "<p>Manual feedback</p>",
        gradingData = "{}",
    )
