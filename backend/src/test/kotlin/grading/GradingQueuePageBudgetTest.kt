package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.encoding.InternalResponseTooLargeException
import fi.aalto.cs.hanami.encoding.MAX_INTERNAL_JSON_RESPONSE_BYTES
import fi.aalto.cs.hanami.encoding.internalJsonResponseBytes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class GradingQueuePageBudgetTest {
    @Test
    fun `page stops at the largest entry prefix that fits the frontend response budget`() {
        val largeEntry = entry("x".repeat(900_000))
        val queue =
            largestGradingQueuePageThatFits(listOf(largeEntry, largeEntry.copy(studentId = 2))) { entries ->
                response(entries, nextCursor = entries.size.takeIf { it < 2 }?.let { "cursor-$it" })
            }

        assertEquals(1, queue.entries.size)
        assertEquals("cursor-1", queue.nextCursor)
        assertTrue(
            internalJsonResponseBytes(GradingQueue.serializer(), queue) <=
                MAX_INTERNAL_JSON_RESPONSE_BYTES,
        )
    }

    @Test
    fun `an individually oversized entry cannot produce a zero-progress page`() {
        val oversized = entry("x".repeat(MAX_INTERNAL_JSON_RESPONSE_BYTES))

        assertFailsWith<InternalResponseTooLargeException> {
            largestGradingQueuePageThatFits(listOf(oversized)) { entries ->
                response(entries, nextCursor = "same-position")
            }
        }
    }

    private fun entry(name: String) =
        GradingQueueEntry(
            studentId = 1,
            submissionId = 10,
            submissionTime = null,
            autoGrade = null,
            submissionTags = emptyList(),
            languageTags = emptyList(),
            claimedTagSlugs = emptyList(),
            assessmentStatus = null,
            assessmentPoints = null,
            members = listOf(GradingQueueEntry.Member(1, name)),
        )

    private fun response(
        entries: List<GradingQueueEntry>,
        nextCursor: String?,
    ) = GradingQueue(
        exerciseId = 1,
        exerciseName = "Exercise",
        exerciseMaxPoints = 10,
        entries = entries,
        summary = GradingQueueSummary(2, 2, 0, 0, 0),
        filteredTotal = 2,
        graderUserIds = emptyList(),
        previousCursor = null,
        nextCursor = nextCursor,
    )
}
