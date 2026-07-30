package fi.aalto.cs.hanami.grading

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
enum class AssessmentStatus { DRAFT, READY, SENT }

@Serializable
data class AssessmentRow(
    val exerciseId: Long,
    val studentId: Long,
    val assessment: Assessment,
    val status: AssessmentStatus,
    val graderUserId: Long,
    val sentAtMillis: Long? = null,
    val sentByUserId: Long? = null,
    /** Opaque optimistic-concurrency token. It is not a timestamp. */
    val revision: String,
    @Transient val sending: Boolean = false,
    @Transient val claimOwner: String? = null,
)

internal data class GradingOverviewAssessmentRow(
    val exerciseId: Long,
    val studentId: Long,
    val status: AssessmentStatus,
    val graderUserId: Long,
)
