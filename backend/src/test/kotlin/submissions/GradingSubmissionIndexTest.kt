package fi.aalto.cs.hanami.submissions

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GradingSubmissionIndexTest {
    @Test
    fun `normalizes group members and keeps one latest ungraded submission per primary student`() {
        val index =
            snapshotIndex(
                listOf(
                    submission(10, listOf(3, 2)),
                    submission(11, listOf(2, 3)),
                    submission(12, listOf(4, 2, 4)),
                    submission(99, listOf(2, 4), graded = true),
                    submission(13, listOf(5), graded = true),
                    submission(14, emptyList()),
                ),
            )

        val candidate = requireNotNull(index[2])
        assertEquals(12, candidate.submission.id)
        assertEquals(listOf(2L, 4L), candidate.memberIds)
        assertNull(index[3])
        assertNull(index[5])
    }

    @Test
    fun `pages advance by primary student without repeating or skipping candidates`() {
        val index =
            snapshotIndex(
                listOf(
                    submission(30, listOf(7)),
                    submission(10, listOf(1)),
                    submission(20, listOf(4)),
                    submission(31, listOf(7)),
                ),
            )

        val first = index.page(afterStudentId = null, limit = 2)
        val second = index.page(afterStudentId = first.last().studentId, limit = 2)

        assertEquals(listOf(1L, 4L), first.map(CanonicalGradingSubmission::studentId))
        assertEquals(listOf(7L), second.map(CanonicalGradingSubmission::studentId))
        assertEquals(31, second.single().submission.id)
        assertEquals(emptyList(), index.page(afterStudentId = 7, limit = 2))
    }

    @Test
    fun `retained weight includes canonical group membership`() {
        val individual = snapshotIndex(listOf(submission(10, listOf(2))))
        val group = snapshotIndex(listOf(submission(10, listOf(4, 2, 3))))

        assertEquals(individual.retainedWeightBytes() + 32L, group.retainedWeightBytes())
    }

    private fun snapshotIndex(submissions: List<GradingSubmissionSummary>) =
        GradingSubmissionSnapshot(
            exercise = ExerciseRecord(100, "Exercise", 10),
            submissions = submissions,
        ).queueIndex

    private fun submission(
        id: Long,
        submitterIds: List<Long>,
        graded: Boolean = false,
    ) = GradingSubmissionSummary(
        id = id,
        grade = 0,
        submitterIds = submitterIds,
        submittedAt = null,
        graded = graded,
        tags = emptyList(),
    )
}
