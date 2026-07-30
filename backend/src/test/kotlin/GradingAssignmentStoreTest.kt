package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.courses.CourseConfigurationRepository
import fi.aalto.cs.hanami.courses.CourseGrader
import fi.aalto.cs.hanami.grading.AssignmentChange
import fi.aalto.cs.hanami.grading.AssignmentWriteOutcome
import fi.aalto.cs.hanami.grading.AutoAssignmentPlanRow
import fi.aalto.cs.hanami.grading.GradingAssignment
import fi.aalto.cs.hanami.grading.GradingAssignmentStore
import fi.aalto.cs.hanami.grading.MAX_GRADING_PAGE_SIZE
import fi.aalto.cs.hanami.validation.InputValidationException
import org.jetbrains.exposed.v1.jdbc.Database
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class GradingAssignmentStoreTest : DatabaseTestSupport() {
    @Test
    fun `assignment pages have stable query-bound cursors`() {
        val store = GradingAssignmentStore(assignmentDatabase(), nowMillis = { 100L })
        store.bulkSet(
            COURSE_ID,
            EXERCISE_ID,
            listOf(14L to 20L, 12L to 21L, 13L to 20L),
            byUserId = 10,
            expectedCourseRevision = 1,
        )

        val first = store.listPage(COURSE_ID, EXERCISE_ID, limit = 2, cursor = null)
        assertEquals(listOf(12L, 13L), first.items.map(GradingAssignment::studentId))
        val cursor = requireNotNull(first.nextCursor)
        val second = store.listPage(COURSE_ID, EXERCISE_ID, limit = 2, cursor = cursor)
        assertEquals(listOf(14L), second.items.map(GradingAssignment::studentId))
        assertEquals(null, second.nextCursor)

        assertFailsWith<InputValidationException> {
            store.listPage(COURSE_ID, EXERCISE_ID, limit = 1, cursor = cursor)
        }
        assertFailsWith<InputValidationException> {
            store.listPage(COURSE_ID, EXERCISE_ID + 1, limit = 2, cursor = cursor)
        }
    }

    @Test
    fun `a manual change made after the observation conflicts instead of being reverted`() {
        val store = GradingAssignmentStore(assignmentDatabase(), nowMillis = { 100L })
        store.bulkSet(
            COURSE_ID,
            EXERCISE_ID,
            listOf(12L to 20L, 13L to 21L),
            byUserId = 10,
            expectedCourseRevision = 1,
        )
        val observed = store.listObservedPage(COURSE_ID, EXERCISE_ID, null).items.associateBy { it.studentId }

        store.bulkSet(
            COURSE_ID,
            EXERCISE_ID,
            listOf(13L to 20L),
            byUserId = 11,
            expectedCourseRevision = 1,
        )

        val outcome =
            store.compareAndSet(
                COURSE_ID,
                EXERCISE_ID,
                listOf(
                    AssignmentChange(12, observed.getValue(12).revision, assigneeUserId = 21),
                    AssignmentChange(13, observed.getValue(13).revision, assigneeUserId = 21),
                ),
                byUserId = 10,
                expectedCourseRevision = 1,
            )

        assertEquals(AssignmentWriteOutcome.Conflict(listOf(13L)), outcome)
        assertEquals(
            listOf(GradingAssignment(12, 20), GradingAssignment(13, 20)),
            store.listPage(COURSE_ID, EXERCISE_ID, MAX_GRADING_PAGE_SIZE, null).items,
            "a conflicted write leaves every row untouched",
        )
    }

    @Test
    fun `a compared write applies while every observed assignee still matches`() {
        val store = GradingAssignmentStore(assignmentDatabase(), nowMillis = { 100L })
        store.bulkSet(
            COURSE_ID,
            EXERCISE_ID,
            listOf(12L to 20L),
            byUserId = 10,
            expectedCourseRevision = 1,
        )
        val revision =
            store
                .listObservedPage(COURSE_ID, EXERCISE_ID, null)
                .items
                .single()
                .revision

        val outcome =
            store.compareAndSet(
                COURSE_ID,
                EXERCISE_ID,
                listOf(
                    AssignmentChange(12, expectedRevision = revision, assigneeUserId = null),
                    AssignmentChange(13, expectedRevision = null, assigneeUserId = 21),
                ),
                byUserId = 10,
                expectedCourseRevision = 1,
            )

        assertEquals(AssignmentWriteOutcome.Applied, outcome)
        assertEquals(
            listOf(GradingAssignment(13, 21)),
            store.listPage(COURSE_ID, EXERCISE_ID, MAX_GRADING_PAGE_SIZE, null).items,
        )
    }

    @Test
    fun `an assignment created after the observation conflicts`() {
        val store = GradingAssignmentStore(assignmentDatabase(), nowMillis = { 100L })

        store.bulkSet(
            COURSE_ID,
            EXERCISE_ID,
            listOf(13L to 21L),
            byUserId = 11,
            expectedCourseRevision = 1,
        )

        val outcome =
            store.compareAndSet(
                COURSE_ID,
                EXERCISE_ID,
                listOf(AssignmentChange(13, expectedRevision = null, assigneeUserId = 20)),
                byUserId = 10,
                expectedCourseRevision = 1,
            )

        assertEquals(AssignmentWriteOutcome.Conflict(listOf(13L)), outcome)
        assertEquals(
            listOf(GradingAssignment(13, 21)),
            store.listPage(COURSE_ID, EXERCISE_ID, MAX_GRADING_PAGE_SIZE, null).items,
        )
    }

    @Test
    fun `restoring an observed assignee still conflicts by revision`() {
        val store = GradingAssignmentStore(assignmentDatabase(), nowMillis = { 100L })
        store.bulkSet(
            COURSE_ID,
            EXERCISE_ID,
            listOf(12L to 20L),
            byUserId = 10,
            expectedCourseRevision = 1,
        )
        val observed = store.listObservedPage(COURSE_ID, EXERCISE_ID, null).items.single()

        store.bulkSet(
            COURSE_ID,
            EXERCISE_ID,
            listOf(12L to 21L),
            byUserId = 11,
            expectedCourseRevision = 1,
        )
        store.bulkSet(
            COURSE_ID,
            EXERCISE_ID,
            listOf(12L to 20L),
            byUserId = 11,
            expectedCourseRevision = 1,
        )

        val outcome =
            store.compareAndSet(
                COURSE_ID,
                EXERCISE_ID,
                listOf(AssignmentChange(12, observed.revision, assigneeUserId = 21)),
                byUserId = 10,
                expectedCourseRevision = 1,
            )

        assertEquals(AssignmentWriteOutcome.Conflict(listOf(12L)), outcome)
        assertEquals(
            listOf(GradingAssignment(12, 20)),
            store.listPage(COURSE_ID, EXERCISE_ID, MAX_GRADING_PAGE_SIZE, null).items,
        )
    }

    @Test
    fun `staged automatic assignment applies atomically and preserves candidate ordering`() {
        val store = GradingAssignmentStore(assignmentDatabase(), nowMillis = { 100L })
        store.bulkSet(
            COURSE_ID,
            EXERCISE_ID,
            listOf(12L to 20L),
            byUserId = 10,
            expectedCourseRevision = 1,
        )
        val observed = store.listObservedPage(COURSE_ID, EXERCISE_ID, null).items.single()
        val runId =
            java.util.UUID
                .randomUUID()
                .toString()
        store.beginAutoAssignmentPlan(runId, COURSE_ID, EXERCISE_ID)
        store.stageAutoAssignmentPlanRows(
            runId,
            COURSE_ID,
            EXERCISE_ID,
            listOf(
                AutoAssignmentPlanRow(12, observed.revision, listOf(20, 21), null),
                AutoAssignmentPlanRow(13, null, listOf(20), null),
                AutoAssignmentPlanRow(14, null, listOf(20, 21), null),
            ),
        )

        val first = store.listAutoAssignmentCandidatesPage(runId, COURSE_ID, EXERCISE_ID, null, limit = 2)
        assertEquals(listOf(13L, 12L), first.items.map { it.studentId })
        store.resolveAutoAssignmentCandidates(
            runId,
            COURSE_ID,
            EXERCISE_ID,
            first.items.map { it.studentId to it.eligibleAssigneeUserIds.first() },
        )
        val second =
            store.listAutoAssignmentCandidatesPage(
                runId,
                COURSE_ID,
                EXERCISE_ID,
                requireNotNull(first.nextCursor),
                limit = 2,
            )
        assertEquals(listOf(14L), second.items.map { it.studentId })
        store.resolveAutoAssignmentCandidates(
            runId,
            COURSE_ID,
            EXERCISE_ID,
            listOf(second.items.single().studentId to 21L),
        )

        assertEquals(
            AssignmentWriteOutcome.Applied,
            store.applyAutoAssignmentPlan(runId, COURSE_ID, EXERCISE_ID, byUserId = 10, expectedCourseRevision = 1),
        )
        assertEquals(
            listOf(
                GradingAssignment(12, 20),
                GradingAssignment(13, 20),
                GradingAssignment(14, 21),
            ),
            store.listPage(COURSE_ID, EXERCISE_ID, MAX_GRADING_PAGE_SIZE, null).items,
        )
    }

    @Test
    fun `candidate resolution validates the current normalized eligibility relation`() {
        val store = GradingAssignmentStore(assignmentDatabase(), nowMillis = { 100L })
        val runId =
            java.util.UUID
                .randomUUID()
                .toString()
        store.beginAutoAssignmentPlan(runId, COURSE_ID, EXERCISE_ID)
        store.stageAutoAssignmentPlanRows(
            runId,
            COURSE_ID,
            EXERCISE_ID,
            listOf(AutoAssignmentPlanRow(12, null, listOf(20), null)),
        )
        val staleCandidate =
            store
                .listAutoAssignmentCandidatesPage(runId, COURSE_ID, EXERCISE_ID, null)
                .items
                .single()

        store.stageAutoAssignmentPlanRows(
            runId,
            COURSE_ID,
            EXERCISE_ID,
            listOf(AutoAssignmentPlanRow(12, null, listOf(21), null)),
        )

        assertFailsWith<IllegalStateException> {
            store.resolveAutoAssignmentCandidates(
                runId,
                COURSE_ID,
                EXERCISE_ID,
                listOf(staleCandidate.studentId to staleCandidate.eligibleAssigneeUserIds.single()),
            )
        }
        assertEquals(
            listOf(21L),
            store
                .listAutoAssignmentCandidatesPage(runId, COURSE_ID, EXERCISE_ID, null)
                .items
                .single()
                .eligibleAssigneeUserIds,
        )
        store.resolveAutoAssignmentCandidates(runId, COURSE_ID, EXERCISE_ID, listOf(12L to 21L))
        assertEquals(
            AssignmentWriteOutcome.Applied,
            store.applyAutoAssignmentPlan(runId, COURSE_ID, EXERCISE_ID, byUserId = 10, expectedCourseRevision = 1),
        )
        assertEquals(GradingAssignment(12, 21), store.get(COURSE_ID, EXERCISE_ID, 12))
    }

    @Test
    fun `candidate staging rejects malformed eligibility sets`() {
        val store = GradingAssignmentStore(assignmentDatabase(), nowMillis = { 100L })
        val runId =
            java.util.UUID
                .randomUUID()
                .toString()
        store.beginAutoAssignmentPlan(runId, COURSE_ID, EXERCISE_ID)

        assertFailsWith<IllegalArgumentException> {
            store.stageAutoAssignmentPlanRows(
                runId,
                COURSE_ID,
                EXERCISE_ID,
                listOf(AutoAssignmentPlanRow(12, null, emptyList(), null)),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            store.stageAutoAssignmentPlanRows(
                runId,
                COURSE_ID,
                EXERCISE_ID,
                listOf(AutoAssignmentPlanRow(12, null, listOf(20, 20), null)),
            )
        }
    }

    @Test
    fun `staged automatic assignment conflict leaves every row unchanged and cleans the plan`() {
        val store = GradingAssignmentStore(assignmentDatabase(), nowMillis = { 100L })
        store.bulkSet(
            COURSE_ID,
            EXERCISE_ID,
            listOf(12L to 20L, 13L to 20L),
            byUserId = 10,
            expectedCourseRevision = 1,
        )
        val observed = store.listObservedPage(COURSE_ID, EXERCISE_ID, null).items.associateBy { it.studentId }
        val runId =
            java.util.UUID
                .randomUUID()
                .toString()
        store.beginAutoAssignmentPlan(runId, COURSE_ID, EXERCISE_ID)
        assertFailsWith<IllegalStateException> {
            store.stageAutoAssignmentPlanRows(runId, COURSE_ID, EXERCISE_ID + 1, emptyList())
        }
        store.stageAutoAssignmentPlanRows(
            runId,
            COURSE_ID,
            EXERCISE_ID,
            listOf(
                AutoAssignmentPlanRow(12, observed.getValue(12).revision, null, 21),
                AutoAssignmentPlanRow(13, observed.getValue(13).revision, null, 21),
            ),
        )
        store.bulkSet(
            COURSE_ID,
            EXERCISE_ID,
            listOf(13L to 21L),
            byUserId = 11,
            expectedCourseRevision = 1,
        )

        assertEquals(
            AssignmentWriteOutcome.Conflict(listOf(13L)),
            store.applyAutoAssignmentPlan(runId, COURSE_ID, EXERCISE_ID, byUserId = 10, expectedCourseRevision = 1),
        )
        assertEquals(
            listOf(GradingAssignment(12, 20), GradingAssignment(13, 21)),
            store.listPage(COURSE_ID, EXERCISE_ID, MAX_GRADING_PAGE_SIZE, null).items,
        )
        assertFailsWith<IllegalStateException> {
            store.listAutoAssignmentCandidatesPage(runId, COURSE_ID, EXERCISE_ID, null)
        }
    }

    @Test
    fun `starting a plan removes expired abandoned plans`() {
        var now = 100L
        val store = GradingAssignmentStore(assignmentDatabase(), nowMillis = { now })
        val abandoned =
            java.util.UUID
                .randomUUID()
                .toString()
        store.beginAutoAssignmentPlan(abandoned, COURSE_ID, EXERCISE_ID)
        now += 60 * 60_000L + 1
        store.beginAutoAssignmentPlan(
            java.util.UUID
                .randomUUID()
                .toString(),
            COURSE_ID,
            EXERCISE_ID,
        )

        assertFailsWith<IllegalStateException> {
            store.stageAutoAssignmentPlanRows(abandoned, COURSE_ID, EXERCISE_ID, emptyList())
        }
    }

    @Test
    fun `plan expiry sweep never removes another exercise's plan`() {
        var now = 100L
        val store = GradingAssignmentStore(assignmentDatabase(), nowMillis = { now })
        val otherExercisePlan =
            java.util.UUID
                .randomUUID()
                .toString()
        store.beginAutoAssignmentPlan(otherExercisePlan, COURSE_ID, EXERCISE_ID + 1)
        now += 60 * 60_000L + 1
        store.beginAutoAssignmentPlan(
            java.util.UUID
                .randomUUID()
                .toString(),
            COURSE_ID,
            EXERCISE_ID,
        )

        store.stageAutoAssignmentPlanRows(
            otherExercisePlan,
            COURSE_ID,
            EXERCISE_ID + 1,
            listOf(AutoAssignmentPlanRow(12, null, null, 21)),
        )

        store.beginAutoAssignmentPlan(
            java.util.UUID
                .randomUUID()
                .toString(),
            COURSE_ID,
            EXERCISE_ID + 1,
        )
        assertFailsWith<IllegalStateException>("the exercise's own next run sweeps its expired plan") {
            store.stageAutoAssignmentPlanRows(otherExercisePlan, COURSE_ID, EXERCISE_ID + 1, emptyList())
        }
    }

    private fun assignmentDatabase(): Database =
        testDatabase("grading-assignments-${java.util.UUID.randomUUID()}").also { database ->
            CourseConfigurationRepository(database).create(
                testCourseConfiguration().copy(
                    graders =
                        listOf(
                            CourseGrader(20, languages = listOf("en")),
                            CourseGrader(21, languages = listOf("fi")),
                        ),
                ),
            )
        }

    private companion object {
        const val COURSE_ID = 1L
        const val EXERCISE_ID = 100L
    }
}
