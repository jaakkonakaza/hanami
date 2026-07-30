package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.courses.CourseConfigurationRepository
import fi.aalto.cs.hanami.courses.CourseGrader
import fi.aalto.cs.hanami.grading.AssessmentStatus
import fi.aalto.cs.hanami.grading.AssessmentsTable
import fi.aalto.cs.hanami.grading.CourseAssignmentRow
import fi.aalto.cs.hanami.grading.GradingAssignmentStore
import fi.aalto.cs.hanami.grading.GradingOverviewAssessmentRow
import fi.aalto.cs.hanami.grading.GradingOverviewReadStore
import fi.aalto.cs.hanami.grading.InMemoryGradingOverviewReadStore
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GradingOverviewReadStoreTest : DatabaseTestSupport() {
    @Test
    fun `database and in-memory read stores share bounded override and aggregation contracts`() {
        val database =
            testDatabase("grading-overview-${java.util.UUID.randomUUID()}").also {
                CourseConfigurationRepository(it).create(
                    testCourseConfiguration().copy(
                        graders =
                            listOf(
                                CourseGrader(11, listOf("en")),
                                CourseGrader(15, listOf("fi")),
                            ),
                    ),
                )
            }
        val databaseStore = GradingAssignmentStore(database, nowMillis = { 100L })
        val assignments =
            listOf(
                CourseAssignmentRow(100, 12, 11),
                CourseAssignmentRow(100, 13, 11),
                CourseAssignmentRow(101, 14, 15),
            )
        databaseStore.bulkSet(
            courseId = COURSE_ID,
            exerciseId = 100,
            changes = listOf(12L to 11L, 13L to 11L),
            byUserId = 10,
            expectedCourseRevision = 1,
        )
        databaseStore.bulkSet(
            courseId = COURSE_ID,
            exerciseId = 101,
            changes = listOf(14L to 15L),
            byUserId = 10,
            expectedCourseRevision = 1,
        )
        val assessments =
            listOf(
                GradingOverviewAssessmentRow(100, 12, AssessmentStatus.READY, 15),
                GradingOverviewAssessmentRow(100, 16, AssessmentStatus.DRAFT, 15),
                GradingOverviewAssessmentRow(102, 17, AssessmentStatus.SENT, 11),
            )
        assessments.forEachIndexed { index, row -> insertAssessment(database, row, "assessment-$index") }
        val memoryStore = InMemoryGradingOverviewReadStore(assignments, assessments)

        assertStoreParity(databaseStore, memoryStore)
    }

    private fun assertStoreParity(
        database: GradingOverviewReadStore,
        memory: GradingOverviewReadStore,
    ) {
        val firstDatabase = database.effectiveAssignments(COURSE_ID, null, limit = 2)
        val firstMemory = memory.effectiveAssignments(COURSE_ID, null, limit = 2)
        assertEquals(firstMemory, firstDatabase)
        assertTrue(firstDatabase.exceededLimit)
        assertEquals(11, firstDatabase.items.single { it.studentId == 12L }.assigneeUserId)
        assertEquals(AssessmentStatus.READY, firstDatabase.items.single { it.studentId == 12L }.assessmentStatus)

        assertEquals(
            memory.effectiveAssignments(COURSE_ID, null, limit = 10),
            database.effectiveAssignments(COURSE_ID, null, limit = 10),
        )
        assertEquals(
            memory.effectiveAssignments(COURSE_ID, 15, limit = 10),
            database.effectiveAssignments(COURSE_ID, 15, limit = 10),
        )

        assertEquals(memory.overviewSnapshot(COURSE_ID), database.overviewSnapshot(COURSE_ID))
        assertEquals(
            memory.overviewSnapshot(COURSE_ID, exerciseLimit = 2, workloadLimit = 2),
            database.overviewSnapshot(COURSE_ID, exerciseLimit = 2, workloadLimit = 2),
        )
    }

    private fun insertAssessment(
        database: Database,
        row: GradingOverviewAssessmentRow,
        revision: String,
    ) {
        transaction(database) {
            AssessmentsTable.insert {
                it[courseId] = COURSE_ID
                it[exerciseId] = row.exerciseId
                it[studentId] = row.studentId
                it[content] = "{}"
                it[status] = row.status.name
                it[graderUserId] = row.graderUserId
                it[AssessmentsTable.revision] = revision
            }
        }
    }

    private companion object {
        const val COURSE_ID = 1L
    }
}
