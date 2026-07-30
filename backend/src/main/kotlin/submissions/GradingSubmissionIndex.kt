package fi.aalto.cs.hanami.submissions

import java.util.TreeMap

/** One latest ungraded submission, normalized for a stable primary-student queue key. */
internal data class CanonicalGradingSubmission(
    val studentId: Long,
    val memberIds: List<Long>,
    val submission: GradingSubmissionSummary,
)

/**
 * Immutable queue projection built once with its cached grading snapshot.
 *
 * Rows are sorted by primary student ID, so cursor pages and point reads do not rescan the upstream
 * submission list.
 */
internal class GradingSubmissionIndex private constructor(
    private val byStudent: List<CanonicalGradingSubmission>,
) {
    fun page(
        afterStudentId: Long?,
        limit: Int,
    ): List<CanonicalGradingSubmission> {
        require(limit > 0) { "grading submission page size must be positive" }
        val fromIndex = afterStudentId?.let(::indexAfter) ?: 0
        return byStudent.subList(fromIndex, minOf(fromIndex + limit, byStudent.size))
    }

    operator fun get(studentId: Long): CanonicalGradingSubmission? {
        val index = byStudent.binarySearchBy(studentId) { it.studentId }
        return byStudent.getOrNull(index)
    }

    fun all(): List<CanonicalGradingSubmission> = byStudent

    fun retainedWeightBytes(): Long =
        64L +
            byStudent.sumOf { candidate ->
                40L + candidate.memberIds.size * 16L
            }

    private fun indexAfter(studentId: Long): Int {
        var low = 0
        var high = byStudent.size
        while (low < high) {
            val middle = (low + high).ushr(1)
            if (byStudent[middle].studentId <= studentId) {
                low = middle + 1
            } else {
                high = middle
            }
        }
        return low
    }

    companion object {
        fun build(submissions: List<GradingSubmissionSummary>): GradingSubmissionIndex {
            val latestByStudent = TreeMap<Long, CanonicalGradingSubmission>()
            submissions.forEach { submission ->
                if (submission.graded || submission.submitterIds.isEmpty()) return@forEach
                val memberIds = submission.submitterIds.distinct().sorted()
                val studentId = memberIds.first()
                val existing = latestByStudent[studentId]
                if (existing == null || submission.id > existing.submission.id) {
                    latestByStudent[studentId] =
                        CanonicalGradingSubmission(
                            studentId = studentId,
                            memberIds = memberIds,
                            submission = submission,
                        )
                }
            }
            return GradingSubmissionIndex(latestByStudent.values.toList())
        }
    }
}
