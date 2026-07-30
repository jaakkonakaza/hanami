package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.validation.JAVASCRIPT_MAX_SAFE_INTEGER
import fi.aalto.cs.hanami.validation.validateInput
import kotlinx.serialization.Serializable

/** One ready page bounds both its response and the external publication work in one command. */
const val READY_ASSESSMENT_PAGE_SIZE = 20

const val STUDENT_ASSESSMENT_PAGE_SIZE = 20
const val MAX_STUDENT_ASSESSMENT_CURSOR_CHARS = 96

@Serializable
data class ReadyAssessmentRef(
    val studentId: Long,
    val revision: String,
)

@Serializable
data class ReadyAssessmentPage(
    val items: List<ReadyAssessmentRef>,
    val nextCursor: Long?,
)

@Serializable
data class StudentAssessmentSummary(
    val assessmentRef: String,
    val exerciseId: Long,
    val rubricTitle: String,
    val totalPoints: Int,
    val maxPoints: Int,
    val sentAtMillis: Long,
)

@Serializable
data class StudentAssessmentSummaryPage(
    val items: List<StudentAssessmentSummary>,
    val nextCursor: String?,
)

internal data class StudentAssessmentSummaryRowPage(
    val items: List<StudentAssessmentSummary>,
    val nextCursor: String?,
)

internal data class StudentAssessmentRef(
    val sentAtMillis: Long,
    val exerciseId: Long,
    val studentId: Long,
) {
    fun encode(): String = "$sentAtMillis:$exerciseId:$studentId"

    companion object {
        fun parseCursor(value: String?): StudentAssessmentRef? {
            if (value == null) return null
            return parse(value)
        }

        fun parse(value: String?): StudentAssessmentRef {
            validateInput(value != null && value.length <= MAX_STUDENT_ASSESSMENT_CURSOR_CHARS) {
                "invalid student assessment cursor"
            }
            val parts = requireNotNull(value).split(':')
            validateInput(parts.size == 3) { "invalid student assessment cursor" }
            val sentAtMillis = parts[0].toLongOrNull()
            val exerciseId = parts[1].toLongOrNull()
            val studentId = parts[2].toLongOrNull()
            validateInput(
                sentAtMillis != null &&
                    sentAtMillis in 1..JAVASCRIPT_MAX_SAFE_INTEGER &&
                    exerciseId != null &&
                    exerciseId in 1..JAVASCRIPT_MAX_SAFE_INTEGER &&
                    studentId != null &&
                    studentId in 1..JAVASCRIPT_MAX_SAFE_INTEGER,
            ) {
                "invalid student assessment cursor"
            }
            return StudentAssessmentRef(
                requireNotNull(sentAtMillis),
                requireNotNull(exerciseId),
                requireNotNull(studentId),
            )
        }
    }
}
