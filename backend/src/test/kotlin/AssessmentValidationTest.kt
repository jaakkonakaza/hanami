package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.grading.AnnotationRegion
import fi.aalto.cs.hanami.grading.Assessment
import fi.aalto.cs.hanami.grading.FileAnnotation
import fi.aalto.cs.hanami.grading.MAX_GRADING_POINTS
import fi.aalto.cs.hanami.grading.MAX_STUDENT_ASSESSMENT_CURSOR_CHARS
import fi.aalto.cs.hanami.grading.Rubric
import fi.aalto.cs.hanami.grading.StudentAssessmentRef
import fi.aalto.cs.hanami.grading.validatedFor
import fi.aalto.cs.hanami.validation.InputValidationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AssessmentValidationTest {
    @Test
    fun `stored assessment scoring integers use the canonical grading bound`() {
        val categoryId = "Category0001"
        listOf(
            Assessment(finalGrade = MAX_GRADING_POINTS + 1),
            Assessment(
                selections =
                    mapOf(
                        categoryId to
                            Assessment.CategorySelection(
                                pointsOverride = MAX_GRADING_POINTS + 1,
                            ),
                    ),
            ),
            Assessment(
                selections =
                    mapOf(
                        categoryId to
                            Assessment.CategorySelection(
                                grade = MAX_GRADING_POINTS + 1,
                            ),
                    ),
            ),
            Assessment(
                selections =
                    mapOf(
                        categoryId to
                            Assessment.CategorySelection(
                                rating =
                                    Assessment.RatingSnapshot(
                                        title = emptyMap(),
                                        descriptor = emptyMap(),
                                        points = MAX_GRADING_POINTS + 1,
                                        maxPoints = MAX_GRADING_POINTS + 1,
                                    ),
                            ),
                    ),
            ),
        ).forEach { assessment ->
            assertFailsWith<InputValidationException> { Assessment.encode(assessment) }
        }

        Assessment.encode(
            Assessment(
                finalGrade = MAX_GRADING_POINTS,
                selections =
                    mapOf(
                        categoryId to
                            Assessment.CategorySelection(
                                pointsOverride = MAX_GRADING_POINTS,
                                rating =
                                    Assessment.RatingSnapshot(
                                        title = emptyMap(),
                                        descriptor = emptyMap(),
                                        points = MAX_GRADING_POINTS,
                                        maxPoints = MAX_GRADING_POINTS,
                                    ),
                            ),
                    ),
            ),
        )
    }

    @Test
    fun `student assessment cursor is bounded and uses safe positive ids`() {
        listOf(
            "x".repeat(MAX_STUDENT_ASSESSMENT_CURSOR_CHARS + 1),
            "0:1:1",
            "1:0:1",
            "1:1:0",
            "9007199254740992:1:1",
            "1:9007199254740992:1",
            "1:1:9007199254740992",
        ).forEach { cursor ->
            assertFailsWith<InputValidationException> {
                StudentAssessmentRef.parse(cursor)
            }
        }
    }

    private val column = Rubric.Column("meets", mapOf("en" to "Meets"), fraction = 75)
    private val category =
        Rubric.Category(
            id = "quality",
            title = mapOf("en" to "Quality"),
            maxPoints = 4,
            levels =
                listOf(
                    Rubric.Level(
                        id = "quality-meets",
                        columnId = column.id,
                        descriptor = mapOf("en" to "Clear and cohesive"),
                    ),
                ),
            phrases = listOf(Rubric.Phrase("quality-note", text = mapOf("en" to "Quality note"))),
        )
    private val rubric =
        Rubric(
            title = "Analytic",
            type = Rubric.Type.MATRIX,
            aggregation = Rubric.Aggregation.SUM,
            columns = listOf(column),
            categories = listOf(category),
        )

    @Test
    fun `validation snapshots the selected level`() {
        val validated =
            Assessment(
                feedbackLanguage = "en",
                selections =
                    mapOf(
                        category.id to Assessment.CategorySelection(ratingId = "quality-meets"),
                    ),
            ).validatedFor(rubric, requireComplete = true)

        assertEquals(
            Assessment.RatingSnapshot(
                title = mapOf("en" to "Meets"),
                descriptor = mapOf("en" to "Clear and cohesive"),
                points = 3,
                maxPoints = 4,
            ),
            validated.selections.getValue(category.id).rating,
        )
    }

    @Test
    fun `ready assessment rejects a missing rating`() {
        assertFailsWith<InputValidationException> {
            Assessment(feedbackLanguage = "en").validatedFor(rubric, requireComplete = true)
        }
    }

    @Test
    fun `deduction category must be reviewed before it is ready`() {
        val deductionRubric =
            Rubric(
                title = "Points",
                type = Rubric.Type.POINTS,
                aggregation = Rubric.Aggregation.SUM,
                categories =
                    listOf(
                        Rubric.Category(
                            id = "quality",
                            title = mapOf("en" to "Quality"),
                            maxPoints = 4,
                        ),
                    ),
            )
        val error =
            assertFailsWith<InputValidationException> {
                Assessment(feedbackLanguage = "en").validatedFor(deductionRubric, requireComplete = true)
            }
        assertEquals("every rubric category must be reviewed or scored", error.message)

        val validated =
            Assessment(
                feedbackLanguage = "en",
                selections =
                    mapOf(
                        "quality" to Assessment.CategorySelection(reviewed = true),
                    ),
            ).validatedFor(deductionRubric, requireComplete = true)

        assertEquals(true, validated.selections.getValue("quality").reviewed)
    }

    @Test
    fun `rating must belong to its category`() {
        assertFailsWith<InputValidationException> {
            Assessment(
                selections =
                    mapOf(
                        category.id to Assessment.CategorySelection(ratingId = "another-level"),
                    ),
            ).validatedFor(rubric, requireComplete = false)
        }
    }

    @Test
    fun `ready assessment requires an authored feedback language`() {
        val complete =
            Assessment(
                feedbackLanguage = "fi",
                selections =
                    mapOf(
                        category.id to Assessment.CategorySelection(ratingId = "quality-meets"),
                    ),
            )

        val error =
            assertFailsWith<InputValidationException> {
                complete.validatedFor(rubric, requireComplete = true)
            }
        assertEquals("ready assessment requires a feedback language authored in the rubric", error.message)

        complete.copy(feedbackLanguage = "en").validatedFor(rubric, requireComplete = true)
    }

    @Test
    fun `grade must land on the scale counting down from its maximum`() {
        val scaleRubric =
            Rubric(
                title = "Scaled",
                type = Rubric.Type.SCALE,
                aggregation = Rubric.Aggregation.AVERAGE,
                outputMaxPoints = 10,
                categories =
                    listOf(
                        Rubric.Category(
                            id = "scale",
                            title = mapOf("en" to "Scale"),
                            maxPoints = 0,
                            gradeScale = Rubric.GradeScale(max = 10, step = 3),
                        ),
                    ),
            )
        for (valid in listOf(10, 7, 4, 1, 0)) {
            Assessment(
                selections = mapOf("scale" to Assessment.CategorySelection(grade = valid)),
            ).validatedFor(scaleRubric, requireComplete = false)
        }
        assertFailsWith<InputValidationException> {
            Assessment(
                selections = mapOf("scale" to Assessment.CategorySelection(grade = 3)),
            ).validatedFor(scaleRubric, requireComplete = false)
        }
    }

    @Test
    fun `grade-scale category rejects a points override`() {
        val scaleRubric =
            Rubric(
                title = "Scaled",
                type = Rubric.Type.SCALE,
                aggregation = Rubric.Aggregation.AVERAGE,
                outputMaxPoints = 10,
                categories =
                    listOf(
                        Rubric.Category(
                            id = "scale",
                            title = mapOf("en" to "Scale"),
                            maxPoints = 0,
                            gradeScale = Rubric.GradeScale(max = 10, step = 3),
                        ),
                    ),
            )
        assertFailsWith<InputValidationException> {
            Assessment(
                selections = mapOf("scale" to Assessment.CategorySelection(pointsOverride = 3)),
            ).validatedFor(scaleRubric, requireComplete = false)
        }
    }

    @Test
    fun `matrix category rejects a numeric grade`() {
        assertFailsWith<InputValidationException> {
            Assessment(
                feedbackLanguage = "en",
                selections =
                    mapOf(
                        category.id to Assessment.CategorySelection(grade = 3),
                    ),
            ).validatedFor(rubric, requireComplete = true)
        }
    }

    @Test
    fun `annotation category must exist in the rubric`() {
        assertFailsWith<InputValidationException> {
            assessmentWithAnnotation(categoryId = "missing", phraseId = null)
                .validatedFor(rubric, requireComplete = false)
        }
    }

    @Test
    fun `annotation phrase must belong to its category`() {
        assertFailsWith<InputValidationException> {
            assessmentWithAnnotation(categoryId = category.id, phraseId = "missing")
                .validatedFor(rubric, requireComplete = false)
        }
    }

    @Test
    fun `student feedback uses the finalized rubric and rating snapshots`() {
        val validated =
            Assessment(
                feedbackLanguage = "en",
                selections =
                    mapOf(
                        category.id to Assessment.CategorySelection(ratingId = "quality-meets"),
                    ),
            ).validatedFor(rubric, requireComplete = true)
                .copy(rubricSnapshot = rubric)
        val view =
            fi.aalto.cs.hanami.grading.studentAssessmentView(
                exerciseId = 1,
                row =
                    fi.aalto.cs.hanami.grading.AssessmentRow(
                        exerciseId = 1,
                        studentId = 12,
                        assessment = validated,
                        status = fi.aalto.cs.hanami.grading.AssessmentStatus.SENT,
                        graderUserId = 1,
                        revision = "00000000-0000-0000-0000-000000000001",
                    ),
            )

        assertEquals("Analytic", view.rubricTitle)
        assertEquals(
            "Quality",
            view.categories
                .single()
                .title
                .getValue("en"),
        )
        assertEquals(
            "Clear and cohesive",
            view.categories
                .single()
                .rating
                ?.descriptor
                ?.getValue("en"),
        )
    }

    private fun assessmentWithAnnotation(
        categoryId: String?,
        phraseId: String?,
    ) = Assessment(
        fileAnnotations =
            mapOf(
                "1/m/main.kt@2:3" to
                    listOf(
                        FileAnnotation(
                            id = "Annot0000001",
                            region = AnnotationRegion(startLine = 1),
                            markdown = "Feedback",
                            tone = "note",
                            staffOnly = false,
                            categoryId = categoryId,
                            phraseId = phraseId,
                        ),
                    ),
            ),
    )
}
