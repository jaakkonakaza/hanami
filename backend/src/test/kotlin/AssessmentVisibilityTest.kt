package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.grading.Assessment
import fi.aalto.cs.hanami.grading.AssessmentRow
import fi.aalto.cs.hanami.grading.AssessmentStatus
import fi.aalto.cs.hanami.grading.Rubric
import fi.aalto.cs.hanami.grading.SourceExcerpt
import fi.aalto.cs.hanami.grading.publishedAssessmentView
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class AssessmentVisibilityTest : GradingTestSupport() {
    @Test
    fun `student publication removes staff content and author identities`() {
        val visibleAnnotation =
            annotation("visible", "Category0001")
                .withAuthor(42)
        val rubric =
            Rubric(
                title = "Public rubric",
                type = Rubric.Type.POINTS,
                aggregation = Rubric.Aggregation.SUM,
                categories =
                    listOf(
                        Rubric.Category(
                            id = "Category0001",
                            title = mapOf("en" to "Basic"),
                            maxPoints = 1,
                        ),
                    ),
            )
        val assessment =
            Assessment(
                feedbackLanguage = "en",
                selections =
                    mapOf(
                        "Category0001" to
                            Assessment.CategorySelection(
                                items = listOf(Assessment.GeneralItem("Item00000001", authorUserId = 42)),
                                reviewed = true,
                            ),
                    ),
                fileAnnotations =
                    mapOf(
                        "18/Hello/functions.py@100:1" to
                            listOf(
                                visibleAnnotation,
                                annotation("private", "Category0001", AnnotationFixture(staffOnly = true)).withAuthor(43),
                            ),
                    ),
                sourceExcerpts =
                    mapOf(
                        "visible00000" to SourceExcerpt(4, "student source"),
                        "private00000" to SourceExcerpt(4, "private source"),
                    ),
                staffNotes = "private",
                rubricSnapshot = rubric,
            )

        val published =
            publishedAssessmentView(
                AssessmentRow(
                    exerciseId = 100,
                    studentId = 12,
                    assessment = assessment,
                    status = AssessmentStatus.READY,
                    graderUserId = 42,
                    revision = "00000000-0000-0000-0000-000000000001",
                ),
            )

        assertEquals(
            "Item00000001",
            published.categories
                .single()
                .items
                .single()
                .id,
        )
        assertEquals(
            listOf("visible00000"),
            published.fileAnnotations
                .getValue("18/Hello/functions.py@100:1")
                .map { it.id },
        )
        assertEquals(setOf("visible00000"), published.sourceExcerpts.keys)
        val encoded = Json.encodeToString(published)
        assertFalse("private" in encoded)
        assertFalse("authorUserId" in encoded)
        assertFalse("submissionId" in encoded)
        assertFalse("memberIds" in encoded)
    }
}
