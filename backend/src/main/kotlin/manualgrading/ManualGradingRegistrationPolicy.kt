package fi.aalto.cs.hanami.manualgrading

import fi.aalto.cs.hanami.encoding.LengthPrefixedFields
import fi.aalto.cs.hanami.validation.InputValidationException
import fi.aalto.cs.hanami.validation.isJavaScriptSafePositiveInteger
import fi.aalto.cs.hanami.validation.validateInput
import org.jetbrains.exposed.v1.core.ResultRow
import java.net.URI

internal object ManualGradingRegistrationPolicy {
    const val MAX_CALLBACK_URL_CHARS = 2_048
    const val MAX_CAPABILITY_BYTES = 1_024
    const val MAX_SUBMITTER_IDS = 100

    fun validate(
        registration: ManualGradingCapabilityRegistration,
        nowMillis: Long,
    ) {
        validateInput(registration.registrationKey.matches(Regex("^[A-Za-z0-9._:-]{8,128}$"))) {
            "invalid registration key"
        }
        validateInput(
            registration.courseId.isJavaScriptSafePositiveInteger() &&
                registration.courseRevision.isJavaScriptSafePositiveInteger() &&
                registration.exerciseId.isJavaScriptSafePositiveInteger() &&
                registration.submissionId.isJavaScriptSafePositiveInteger(),
        ) {
            "course revision, course, exercise, and submission ids must be positive"
        }
        val callbackUri = callbackUri(registration.callbackUrl)
        validateInput(callbackUri.fragment == null) { "callback URL must not contain a fragment" }
        validateInput(callbackUri.userInfo == null) { "callback URL must not contain user info" }
        validateInput(callbackUri.query == null) { "callback URL must not contain a query" }
        val graderPath = "/api/v2/submissions/${registration.submissionId}/grader"
        validateInput(callbackUri.path == graderPath || callbackUri.path == "$graderPath/") {
            "callback URL does not reference the exact grader callback for submission ${registration.submissionId}"
        }
        validateInput(registration.capability.isNotBlank()) { "manual grading capability must not be blank" }
        validateInput(registration.capability.toByteArray(Charsets.UTF_8).size <= MAX_CAPABILITY_BYTES) {
            "manual grading capability is too long"
        }
        validateInput(registration.archiveSha256.matches(Regex("^[a-f0-9]{64}$"))) { "invalid archive SHA-256" }
        validateInput(registration.filename.isNotBlank() && registration.filename.length <= 512) { "invalid filename" }
        validateInput(registration.submitterIds.size <= MAX_SUBMITTER_IDS) { "too many submitters" }
        validateInput(
            registration.submitterIds.isNotEmpty() &&
                registration.submitterIds.all(Long::isJavaScriptSafePositiveInteger),
        ) {
            "at least one valid submitter is required"
        }
        validateInput(registration.submitterIds == registration.submitterIds.distinct().sorted()) {
            "submitter ids must be unique and sorted"
        }
        validateInput(registration.expiresAtMillis > nowMillis) { "manual grading capability is expired" }
    }

    fun callbackOrigin(callbackUrl: String): String = callbackUri(callbackUrl).origin()

    fun aad(registration: ManualGradingCapabilityRegistration): ByteArray =
        aad(
            registrationKey = registration.registrationKey,
            courseId = registration.courseId,
            courseRevision = registration.courseRevision,
            exerciseId = registration.exerciseId,
            submissionId = registration.submissionId,
            origin = registration.origin,
            callbackOrigin = URI(registration.callbackUrl).origin(),
        )

    fun aad(row: ResultRow): ByteArray =
        aad(
            registrationKey = row[ManualGradingCapabilitiesTable.registrationKey],
            courseId = row[ManualGradingCapabilitiesTable.courseId],
            courseRevision = row[ManualGradingCapabilitiesTable.courseRevision],
            exerciseId = row[ManualGradingCapabilitiesTable.exerciseId],
            submissionId = row[ManualGradingCapabilitiesTable.submissionId],
            origin = row[ManualGradingCapabilitiesTable.origin],
            callbackOrigin = URI(row[ManualGradingCapabilitiesTable.callbackUrl]).origin(),
        )

    private fun aad(
        registrationKey: String,
        courseId: Long,
        courseRevision: Long,
        exerciseId: Long,
        submissionId: Long,
        origin: ManualGradingOrigin,
        callbackOrigin: String,
    ): ByteArray =
        LengthPrefixedFields.encode(
            MANUAL_GRADING_CAPABILITY_AAD_DOMAIN,
            LengthPrefixedFields.utf8(registrationKey),
            LengthPrefixedFields.long(courseId),
            LengthPrefixedFields.long(courseRevision),
            LengthPrefixedFields.long(exerciseId),
            LengthPrefixedFields.long(submissionId),
            LengthPrefixedFields.utf8(origin.name),
            LengthPrefixedFields.utf8(callbackOrigin),
        )

    private fun callbackUri(callbackUrl: String): URI {
        validateInput(callbackUrl.length <= MAX_CALLBACK_URL_CHARS) { "callback URL is too long" }
        val uri =
            runCatching { URI(callbackUrl) }
                .getOrElse { throw InputValidationException("invalid callback URL", it) }
        try {
            uri.origin()
        } catch (error: IllegalArgumentException) {
            throw InputValidationException("invalid callback URL", error)
        }
        return uri
    }

    private const val MANUAL_GRADING_CAPABILITY_AAD_DOMAIN = "manual-grading-capability-aad/v1"
}
