package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.grading.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale
import kotlin.io.path.Path
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GradingScoringTest : GradingTestSupport() {
    @Test
    fun `backend matches the shared scoring contract`() {
        val cases = Json.parseToJsonElement(Path("../test-fixtures/contracts/rubric-scoring-cases.json").readText()).jsonArray
        for (case in cases) {
            val input = case.jsonObject
            val rubric = Rubric.parse(input.getValue("rubric").toString())
            val assessment = Assessment.parse(input.getValue("assessment").toString())
            val expected = input.getValue("expected").jsonObject
            val score = scoreRubric(rubric, assessment)

            assertEquals(expected.getValue("total").jsonPrimitive.intOrNull, score.total, input.getValue("name").toString())
            assertEquals(expected.getValue("maxPoints").jsonPrimitive.int, score.maxPoints)
            assertEquals(expected.getValue("complete").jsonPrimitive.boolean, score.complete)
            assertEquals(expected.getValue("overridden").jsonPrimitive.boolean, score.overridden)
            expected["unroundedTotal"]?.jsonPrimitive?.doubleOrNull?.let { unrounded ->
                assertEquals(unrounded, requireNotNull(score.unroundedTotal), absoluteTolerance = 1e-9)
            }
            if (expected["unroundedTotal"]?.jsonPrimitive?.doubleOrNull == null) {
                assertEquals(null, score.unroundedTotal)
            }
            expected["categories"]?.jsonArray?.forEach { entry ->
                val categoryId =
                    entry.jsonObject
                        .getValue("id")
                        .jsonPrimitive.content
                val scored = score.categories.single { it.categoryId == categoryId }
                assertEquals(
                    entry.jsonObject
                        .getValue("points")
                        .jsonPrimitive.intOrNull,
                    scored.points,
                    "${input.getValue("name")} $categoryId",
                )
            }
        }
    }

    @Test
    fun `deduction category remains incomplete until reviewed`() {
        val score = scoreRubric(rubric, Assessment())

        assertNull(score.categories[0].points)
        assertFalse(score.complete)
        assertNull(score.total)
        assertEquals(
            20,
            categoryPoints(
                rubric.categories[0],
                Assessment(
                    selections =
                        mapOf(
                            "Category0001" to Assessment.CategorySelection(reviewed = true),
                        ),
                ),
            ),
        )
    }

    @Test
    fun `markup-only rich text does not review a deduction category`() {
        fun with(selection: Assessment.CategorySelection) = Assessment(selections = mapOf("Category0001" to selection))

        val markupOnly =
            with(
                Assessment.CategorySelection(
                    comment = "<p></p>",
                    items = listOf(item("Item00000001", null, content = "<p> &nbsp; </p>")),
                ),
            )
        assertNull(categoryScore(rubric, rubric.categories[0], markupOnly).points)
        assertFalse(scoreRubric(rubric, markupOnly).complete)

        assertEquals(
            20,
            categoryPoints(rubric.categories[0], with(Assessment.CategorySelection(comment = "<p>Solid work</p>"))),
        )
        assertEquals(
            20,
            categoryPoints(
                rubric.categories[0],
                with(Assessment.CategorySelection(comment = "<span data-hanami-math=\"inline\"></span>")),
            ),
        )
    }

    @Test
    fun `applied phrases deduct from category max`() {
        val assessment =
            Assessment(
                selections =
                    mapOf(
                        "Category0001" to
                            Assessment.CategorySelection(
                                items =
                                    listOf(
                                        item("Item00000001", "Phrase000001"),
                                        item("Item00000002", "Phrase000002"),
                                    ),
                            ),
                    ),
            )
        assertEquals(13, categoryPoints(rubric.categories[0], assessment))
    }

    @Test
    fun `phrases applied through annotations deduct too`() {
        val assessment =
            Assessment(
                fileAnnotations =
                    mapOf(
                        "18/Hello/functions.py@100:1" to
                            listOf(
                                annotation(
                                    "a1",
                                    categoryId = "Category0001",
                                    fixture = AnnotationFixture(phraseId = "Phrase000002"),
                                ),
                            ),
                    ),
            )
        assertEquals(15, categoryPoints(rubric.categories[0], assessment))
    }

    @Test
    fun `applying the same phrase twice counts its points once`() {
        val assessment =
            Assessment(
                selections =
                    mapOf(
                        "Category0001" to
                            Assessment.CategorySelection(
                                items = listOf(item("Item00000001", "Phrase000002")),
                            ),
                    ),
                fileAnnotations =
                    mapOf(
                        "18/Hello/functions.py@100:1" to
                            listOf(
                                annotation(
                                    "a1",
                                    categoryId = "Category0001",
                                    fixture = AnnotationFixture(phraseId = "Phrase000002"),
                                ),
                                annotation(
                                    "a2",
                                    categoryId = "Category0001",
                                    fixture = AnnotationFixture(phraseId = "Phrase000002"),
                                ),
                            ),
                    ),
            )
        assertEquals(setOf("Phrase000002"), appliedPhraseIds(assessment, "Category0001"))
        assertEquals(15, categoryPoints(rubric.categories[0], assessment))
    }

    @Test
    fun `annotations filed under another category do not affect this one`() {
        val assessment =
            Assessment(
                selections =
                    mapOf(
                        "Category0001" to Assessment.CategorySelection(reviewed = true),
                    ),
                fileAnnotations =
                    mapOf(
                        "18/Hello/functions.py@100:1" to
                            listOf(
                                annotation(
                                    "a1",
                                    categoryId = "Category0002",
                                    fixture = AnnotationFixture(phraseId = "Phrase000002"),
                                ),
                            ),
                    ),
            )
        assertEquals(20, categoryPoints(rubric.categories[0], assessment))
    }

    @Test
    fun `category points never go below zero or above max`() {
        fun single(
            category: Rubric.Category,
            phraseId: String,
        ) = Assessment(
            selections = mapOf(category.id to Assessment.CategorySelection(items = listOf(item("i", phraseId)))),
        )

        val heavy =
            Rubric.Category(
                id = "c",
                title = mapOf("en" to "c"),
                maxPoints = 3,
                phrases = listOf(Rubric.Phrase("p", -10, mapOf("en" to "p"))),
            )
        assertEquals(0, categoryPoints(heavy, single(heavy, "p")))

        val bonus =
            Rubric.Category(
                id = "c",
                title = mapOf("en" to "c"),
                maxPoints = 3,
                phrases = listOf(Rubric.Phrase("p", 10, mapOf("en" to "p"))),
            )
        assertEquals(3, categoryPoints(bonus, single(bonus, "p")))
    }

    @Test
    fun `extreme phrase points clamp instead of wrapping`() {
        fun category(points: Int) =
            Rubric.Category(
                id = "Category0001",
                title = mapOf("en" to "A"),
                maxPoints = 5,
                phrases =
                    listOf(
                        Rubric.Phrase("Phrase000001", points, mapOf("en" to "first")),
                        Rubric.Phrase("Phrase000002", points, mapOf("en" to "second")),
                    ),
            )

        val applied =
            Assessment(
                selections =
                    mapOf(
                        "Category0001" to
                            Assessment.CategorySelection(
                                items =
                                    listOf(
                                        item("Item00000001", "Phrase000001"),
                                        item("Item00000002", "Phrase000002"),
                                    ),
                            ),
                    ),
            )

        assertEquals(0, categoryPoints(category(Int.MIN_VALUE), applied))
        assertEquals(5, categoryPoints(category(Int.MAX_VALUE), applied))
    }

    @Test
    fun `points override wins and is clamped`() {
        fun withOverride(value: Int?) =
            Assessment(
                selections =
                    mapOf(
                        "Category0001" to
                            Assessment.CategorySelection(
                                items = listOf(item("Item00000001", "Phrase000001")),
                                pointsOverride = value,
                            ),
                    ),
            )
        assertEquals(7, categoryPoints(rubric.categories[0], withOverride(7)))
        assertEquals(20, categoryPoints(rubric.categories[0], withOverride(99)))
        assertEquals(0, categoryPoints(rubric.categories[0], withOverride(-1)))
        assertEquals(18, categoryPoints(rubric.categories[0], withOverride(null)))
    }

    @Test
    fun `total sums category points`() {
        val assessment =
            Assessment(
                memberIds = listOf(12),
                selections =
                    mapOf(
                        "Category0001" to
                            Assessment.CategorySelection(
                                items = listOf(item("Item00000001", "Phrase000001")),
                            ),
                        "Category0002" to Assessment.CategorySelection(reviewed = true),
                    ),
            )
        assertEquals(18 + 10, totalPoints(rubric, assessment))
    }

    @Test
    fun `scale rubrics normalize category scales before averaging`() {
        val averaged =
            Rubric(
                title = "Competencies",
                type = Rubric.Type.SCALE,
                aggregation = Rubric.Aggregation.AVERAGE,
                outputMaxPoints = 100,
                categories =
                    listOf(
                        scaleCategory("correctness", 30),
                        scaleCategory("design", 20),
                        scaleCategory("communication", 10),
                    ),
            )
        val assessment =
            Assessment(
                selections =
                    mapOf(
                        "correctness" to Assessment.CategorySelection(grade = 24),
                        "design" to Assessment.CategorySelection(grade = 14),
                        "communication" to Assessment.CategorySelection(grade = 9),
                    ),
            )

        val score = scoreRubric(averaged, assessment)

        assertTrue(score.complete)
        assertEquals(80.0, score.unroundedTotal)
        assertEquals(80, score.total)
        assertEquals(100, score.maxPoints)
    }

    @Test
    fun `matrix cell points derive from the column fraction`() {
        val sevenPoints = matrixRubric(fractions = listOf(33, 50, 100), maxPoints = 7)
        val criterion = sevenPoints.categories.single()

        assertEquals(2, sevenPoints.levelPoints(criterion, criterion.levels[0]))
        assertEquals(4, sevenPoints.levelPoints(criterion, criterion.levels[1]))
        assertEquals(7, sevenPoints.levelPoints(criterion, criterion.levels[2]))

        val fivePoints = matrixRubric(fractions = listOf(50), maxPoints = 5)
        val halved = fivePoints.categories.single()

        assertEquals(3, fivePoints.levelPoints(halved, halved.levels.single()))
    }

    @Test
    fun `matrix totals sum the derived cell points`() {
        val matrix = matrixRubric(fractions = listOf(50, 100), maxPoints = 10, categoryCount = 2)
        val assessment =
            Assessment(
                selections =
                    mapOf(
                        "Category0001" to Assessment.CategorySelection(ratingId = "Category0001-1"),
                        "Category0002" to Assessment.CategorySelection(ratingId = "Category0002-0"),
                    ),
            )

        val score = scoreRubric(matrix, assessment)

        assertEquals(listOf(10, 5), score.categories.map { it.points })
        assertEquals(15, score.total)
        assertEquals(20, score.maxPoints)
    }

    @Test
    fun `numeric and matrix categories remain incomplete until rated`() {
        val scaled =
            Rubric(
                title = "Scale",
                type = Rubric.Type.SCALE,
                aggregation = Rubric.Aggregation.AVERAGE,
                outputMaxPoints = 10,
                categories = listOf(scaleCategory("scale", 10)),
            )
        assertFalse(scoreRubric(scaled, Assessment()).complete)
        assertEquals(
            5,
            totalPoints(scaled, Assessment(selections = mapOf("scale" to Assessment.CategorySelection(grade = 5)))),
        )

        val matrix = matrixRubric(fractions = listOf(100), maxPoints = 4)
        val incomplete = scoreRubric(matrix, Assessment())

        assertFalse(incomplete.complete)
        assertNull(incomplete.total)
        assertEquals(listOf(null), incomplete.categories.map { it.points })

        val complete =
            scoreRubric(
                matrix,
                Assessment(
                    selections =
                        mapOf("Category0001" to Assessment.CategorySelection(ratingId = "Category0001-0")),
                ),
            )
        assertTrue(complete.complete)
        assertEquals(4, complete.total)
    }

    @Test
    fun `final override completes and clamps an otherwise incomplete rubric`() {
        val scaled =
            Rubric(
                title = "Scale",
                type = Rubric.Type.SCALE,
                aggregation = Rubric.Aggregation.AVERAGE,
                outputMaxPoints = 10,
                categories = listOf(scaleCategory("scale", 10)),
            )

        val score = scoreRubric(scaled, Assessment(finalGrade = 7))

        assertTrue(score.complete)
        assertTrue(score.overridden)
        assertEquals(7, score.total)

        assertEquals(10, scoreRubric(scaled, Assessment(finalGrade = 99)).total)
        assertEquals(0, scoreRubric(scaled, Assessment(finalGrade = -5)).total)
    }

    private fun scaleCategory(
        id: String,
        maximum: Int,
    ) = Rubric.Category(
        id = id,
        title = mapOf("en" to id),
        maxPoints = 0,
        gradeScale = Rubric.GradeScale(maximum, 1),
    )

    private fun matrixRubric(
        fractions: List<Int>,
        maxPoints: Int,
        categoryCount: Int = 1,
    ) = Rubric(
        title = "Matrix",
        type = Rubric.Type.MATRIX,
        aggregation = Rubric.Aggregation.SUM,
        columns =
            fractions.mapIndexed { index, fraction ->
                Rubric.Column("column-$index", mapOf("en" to "Column $index"), fraction = fraction)
            },
        categories =
            (1..categoryCount).map { number ->
                val id = "Category%04d".format(Locale.ROOT, number)
                Rubric.Category(
                    id = id,
                    title = mapOf("en" to id),
                    maxPoints = maxPoints,
                    levels =
                        fractions.indices.map { index ->
                            Rubric.Level("$id-$index", "column-$index", mapOf("en" to "Level $index"))
                        },
                )
            },
    )
}
