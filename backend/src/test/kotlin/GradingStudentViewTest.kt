package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.grading.*
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class GradingStudentViewTest : GradingTestSupport() {
    @Test
    fun `grades and final grades are clamped to their scales`() {
        val scaled =
            Rubric.Category(
                id = "c",
                title = mapOf("en" to "c"),
                maxPoints = 0,
                gradeScale = Rubric.GradeScale(max = 200, step = 10),
            )

        fun with(grade: Int) = Assessment(selections = mapOf("c" to Assessment.CategorySelection(grade = grade)))
        assertEquals(0, categoryPoints(scaled, with(-5)))
        assertEquals(200, categoryPoints(scaled, with(1800)))
        assertEquals(
            0,
            categoryPoints(
                rubric.categories[0],
                Assessment(
                    selections =
                        mapOf("Category0001" to Assessment.CategorySelection(grade = -1)),
                ),
            ),
        )

        assertEquals(0, totalPoints(rubric, Assessment(finalGrade = -5)))
        assertEquals(30, totalPoints(rubric, Assessment(finalGrade = 9999)))
    }

    @Test
    fun `student view uses grade-scale denominators and phrase fallback texts`() {
        val gradedRubric =
            Rubric(
                title = "Adventure",
                type = Rubric.Type.SCALE,
                aggregation = Rubric.Aggregation.AVERAGE,
                outputMaxPoints = 210,
                categories =
                    listOf(
                        rubric.categories[0].copy(
                            maxPoints = 0,
                            gradeScale = Rubric.GradeScale(max = 200, step = 10),
                            phrases = rubric.categories[0].phrases.map { it.copy(points = null) },
                        ),
                        rubric.categories[1].copy(
                            maxPoints = 0,
                            gradeScale = Rubric.GradeScale(max = 10, step = 1),
                        ),
                    ),
            )
        val assessment =
            Assessment(
                rubricSnapshot = gradedRubric,
                feedbackLanguage = "en",
                selections =
                    mapOf(
                        "Category0001" to
                            Assessment.CategorySelection(
                                grade = 180,
                                items = listOf(item("Item00000001", "Phrase000001", "")),
                            ),
                        "Category0002" to Assessment.CategorySelection(grade = 10),
                    ),
            )
        val row =
            AssessmentRow(
                exerciseId = 1,
                studentId = 12,
                assessment = assessment,
                status = AssessmentStatus.SENT,
                graderUserId = 1,
                revision = "00000000-0000-0000-0000-000000000001",
            )
        val view = studentAssessmentView(1, row)
        assertEquals("en", view.feedbackLanguage)
        assertEquals(210, view.maxPoints)
        assertEquals(200, view.categories[0].maxPoints)
        assertEquals(180, view.categories[0].points)
        assertEquals(
            "",
            view.categories[0]
                .items
                .single()
                .content,
        )
        assertEquals(
            "Missing quit command",
            view.categories[0]
                .phraseTexts
                .getValue("Phrase000001")
                .getValue("en"),
        )
        assertEquals(
            "Phrase000001",
            view.categories[0]
                .items
                .single()
                .phraseId,
        )
    }

    @Test
    fun `phrases without points contribute nothing`() {
        val category =
            Rubric.Category(
                id = "c",
                title = mapOf("en" to "c"),
                maxPoints = 10,
                phrases =
                    listOf(
                        Rubric.Phrase("tpl", null, mapOf("en" to "Template"), tone = "good"),
                        Rubric.Phrase("neg", -3, mapOf("en" to "Bad")),
                    ),
            )
        val assessment =
            Assessment(
                selections =
                    mapOf(
                        "c" to Assessment.CategorySelection(items = listOf(item("i1", "tpl"), item("i2", "neg"))),
                    ),
            )
        assertEquals(7, categoryPoints(category, assessment))
    }

    @Test
    fun `numeric grade wins over override and phrases`() {
        fun with(
            grade: Int?,
            pointsOverride: Int?,
        ) = Assessment(
            selections =
                mapOf(
                    "Category0001" to
                        Assessment.CategorySelection(
                            items =
                                listOf(
                                    item("Item00000001", "Phrase000001"),
                                    item("Item00000002", "Phrase000002"),
                                ),
                            pointsOverride = pointsOverride,
                            grade = grade,
                        ),
                ),
        )
        assertEquals(17, categoryPoints(rubric.categories[0], with(grade = 17, pointsOverride = 4)))
        assertEquals(4, categoryPoints(rubric.categories[0], with(grade = null, pointsOverride = 4)))
        assertEquals(13, categoryPoints(rubric.categories[0], with(grade = null, pointsOverride = null)))
    }

    @Test
    fun `grade may exceed maxPoints when a grade scale is used`() {
        val category =
            Rubric.Category(
                id = "c",
                title = mapOf("en" to "c"),
                maxPoints = 0,
                gradeScale = Rubric.GradeScale(max = 200, step = 10),
            )
        val assessment = Assessment(selections = mapOf("c" to Assessment.CategorySelection(grade = 150)))
        assertEquals(150, categoryPoints(category, assessment))
    }

    @Test
    fun `final grade wins over category sum`() {
        val assessment =
            Assessment(
                memberIds = listOf(12),
                selections =
                    mapOf(
                        "Category0001" to Assessment.CategorySelection(grade = 15),
                        "Category0002" to Assessment.CategorySelection(reviewed = true),
                    ),
                finalGrade = 25,
            )
        assertEquals(25, totalPoints(rubric, assessment))
        assertEquals(15 + 10, totalPoints(rubric, assessment.copy(finalGrade = null)))
    }

    @Test
    fun `student view exposes items with tones`() {
        val assessment =
            Assessment(
                rubricSnapshot = rubric,
                feedbackLanguage = "en",
                selections =
                    mapOf(
                        "Category0001" to
                            Assessment.CategorySelection(
                                items =
                                    listOf(
                                        item("Item00000001", "Phrase000003", "Nice rooms"),
                                        item("Item00000002", null, "Free note"),
                                        item("Item00000003", "Phrase000001", "  "),
                                    ),
                            ),
                        "Category0002" to Assessment.CategorySelection(reviewed = true),
                    ),
                fileAnnotations =
                    mapOf(
                        "18/Hello/functions.py@100:1" to
                            listOf(
                                annotation("visible", "Category0001", AnnotationFixture(content = "Student note")).withAuthor(42),
                                annotation(
                                    "staff",
                                    "Category0001",
                                    AnnotationFixture(content = "Staff note", staffOnly = true),
                                ),
                            ),
                    ),
            )
        val row =
            AssessmentRow(
                exerciseId = 1,
                studentId = 12,
                assessment = assessment,
                status = AssessmentStatus.SENT,
                graderUserId = 1,
                revision = "00000000-0000-0000-0000-000000000001",
            )
        val view = studentAssessmentView(1, row)
        val items = view.categories[0].items
        assertEquals(3, items.size)
        assertEquals("note", items[0].tone)
        assertEquals("note", items[1].tone)
        assertEquals("  ", items[2].content)
        assertEquals(
            "Missing quit command",
            view.categories[0]
                .phraseTexts
                .getValue("Phrase000001")
                .getValue("en"),
        )
        assertEquals("Phrase000001", items[2].phraseId)
        assertEquals("note", items[2].tone)
        assertEquals(
            listOf("Student note"),
            view.fileAnnotations
                .getValue("18/Hello/functions.py@100:1")
                .map { it.markdown },
        )
        assertFalse("authorUserId" in Json.encodeToString(view))
    }
}
