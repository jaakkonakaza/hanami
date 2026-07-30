package fi.aalto.cs.hanami.grading

internal data class AssessmentPublicationRecord(
    val courseId: Long,
    val exerciseId: Long,
    val studentId: Long,
    val expectedRevision: String,
    val claimOwner: String,
    val sentByUserId: Long,
    val manualSubmissionId: Long?,
)

internal fun interface AssessmentPublicationRecorder {
    suspend fun record(publication: AssessmentPublicationRecord): Boolean
}
