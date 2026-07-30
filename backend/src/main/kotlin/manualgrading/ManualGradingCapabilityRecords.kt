package fi.aalto.cs.hanami.manualgrading

import fi.aalto.cs.hanami.courses.StaleCourseException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.core.ResultRow

internal class ManualGradingCapabilityRecordCodec(
    private val cipher: CapabilityCipher,
) {
    fun decode(row: ResultRow): ManualGradingCapability {
        val registration =
            ManualGradingCapabilityRegistration(
                registrationKey = row[ManualGradingCapabilitiesTable.registrationKey],
                courseId = row[ManualGradingCapabilitiesTable.courseId],
                courseRevision = row[ManualGradingCapabilitiesTable.courseRevision],
                exerciseId = row[ManualGradingCapabilitiesTable.exerciseId],
                submissionId = row[ManualGradingCapabilitiesTable.submissionId],
                callbackUrl = row[ManualGradingCapabilitiesTable.callbackUrl],
                capability =
                    cipher.decrypt(
                        row[ManualGradingCapabilitiesTable.encryptedCapability],
                        ManualGradingRegistrationPolicy.aad(row),
                    ),
                archiveSha256 = row[ManualGradingCapabilitiesTable.archiveSha256],
                filename = row[ManualGradingCapabilitiesTable.filename],
                submitterIds = decodeSubmitterIds(row),
                origin = row[ManualGradingCapabilitiesTable.origin],
                expiresAtMillis = row[ManualGradingCapabilitiesTable.expiresAtMillis],
            )
        return ManualGradingCapability(
            registration = registration,
            state = row[ManualGradingCapabilitiesTable.state],
            points = row[ManualGradingCapabilitiesTable.points],
            maxPoints = row[ManualGradingCapabilitiesTable.maxPoints],
            payloadDigest = row[ManualGradingCapabilitiesTable.payloadDigest],
        )
    }

    fun decodeView(row: ResultRow): ManualGradingCapabilityView =
        ManualGradingCapabilityView(
            registrationKey = row[ManualGradingCapabilitiesTable.registrationKey],
            courseId = row[ManualGradingCapabilitiesTable.courseId],
            courseRevision = row[ManualGradingCapabilitiesTable.courseRevision],
            exerciseId = row[ManualGradingCapabilitiesTable.exerciseId],
            submissionId = row[ManualGradingCapabilitiesTable.submissionId],
            archiveSha256 = row[ManualGradingCapabilitiesTable.archiveSha256],
            filename = row[ManualGradingCapabilitiesTable.filename],
            submitterIds = decodeSubmitterIds(row),
            origin = row[ManualGradingCapabilitiesTable.origin],
            state = row[ManualGradingCapabilitiesTable.state],
            expiresAtMillis = row[ManualGradingCapabilitiesTable.expiresAtMillis],
        )

    private fun decodeSubmitterIds(row: ResultRow): List<Long> =
        Json.decodeFromString(
            ListSerializer(Long.serializer()),
            row[ManualGradingCapabilitiesTable.submitterIds],
        )
}

internal fun ManualGradingCapability.asView(): ManualGradingCapabilityView =
    ManualGradingCapabilityView(
        registrationKey = registration.registrationKey,
        courseId = registration.courseId,
        courseRevision = registration.courseRevision,
        exerciseId = registration.exerciseId,
        submissionId = registration.submissionId,
        archiveSha256 = registration.archiveSha256,
        filename = registration.filename,
        submitterIds = registration.submitterIds,
        origin = registration.origin,
        state = state,
        expiresAtMillis = registration.expiresAtMillis,
    )

internal fun ManualGradingCapability.requireGeneration(
    courseId: Long,
    expectedCourseRevision: Long,
) {
    if (registration.courseId != courseId || registration.courseRevision != expectedCourseRevision) {
        throw StaleCourseException()
    }
}
