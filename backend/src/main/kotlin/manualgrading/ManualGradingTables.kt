package fi.aalto.cs.hanami.manualgrading

import fi.aalto.cs.hanami.courses.persistence.CourseConfigsTable
import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.Table

internal object ManualGradingCapabilitiesTable : Table("manual_grading_capabilities") {
    val registrationKey = varchar("registration_key", 128)
    val courseId = reference("course_id", CourseConfigsTable.courseId, onDelete = ReferenceOption.CASCADE)
    val courseRevision = long("course_revision")
    val exerciseId = long("exercise_id")
    val submissionId = long("submission_id")
    val callbackUrl = text("callback_url")
    val encryptedCapability = text("encrypted_capability")
    val archiveSha256 = varchar("archive_sha256", 64)
    val filename = varchar("filename", 512)
    val submitterIds = text("submitter_ids")
    val origin = enumerationByName<ManualGradingOrigin>("origin", 32)
    val state = enumerationByName<ManualGradingState>("state", 16)
    val points = integer("points").nullable()
    val maxPoints = integer("max_points").nullable()
    val payloadDigest = varchar("payload_digest", 64).nullable()
    val deliveryLeaseOwner = varchar("delivery_lease_owner", 36).nullable()
    val deliveryLeaseExpiresAtMillis = long("delivery_lease_expires_at_millis").nullable()
    val expiresAtMillis = long("expires_at_millis")
    val completedAtMillis = long("completed_at_millis").nullable()

    override val primaryKey = PrimaryKey(registrationKey)

    init {
        index(false, state, expiresAtMillis)
        index("manual_grading_course_page_idx", false, courseId, submissionId, registrationKey)
        index("manual_grading_exercise_page_idx", false, courseId, exerciseId, submissionId, registrationKey)
        uniqueIndex(courseId, exerciseId, submissionId)
    }
}
