package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.grading.RubricStore
import kotlin.test.Test
import kotlin.test.assertEquals

class RubricStoreTest : DatabaseTestSupport() {
    @Test
    fun `rubric info lookup reads requested ids across bounded batches`() {
        val database = databaseWithCourse("rubric-info-batches")
        persistTestRubric(database, exerciseId = 100)
        persistTestRubric(database, exerciseId = 101)
        persistTestRubric(database, exerciseId = 10_999)
        val requested =
            buildSet {
                add(100L)
                addAll(10_000L..10_999L)
            }

        val result = RubricStore(database).infoByExerciseIds(courseId = 1, exerciseIds = requested)

        assertEquals(setOf(100L, 10_999L), result.keys)
    }
}
