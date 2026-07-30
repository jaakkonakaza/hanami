package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.grading.*
import fi.aalto.cs.hanami.validation.InputValidationException
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class GradingValidationTest : GradingTestSupport() {
    @Test
    fun `rubric validation enforces structural collection budgets`() {
        assertFailsWith<IllegalArgumentException> {
            Rubric(
                title = "x",
                type = Rubric.Type.POINTS,
                aggregation = Rubric.Aggregation.SUM,
                categories =
                    (1..MAX_RUBRIC_CATEGORIES + 1).map { index ->
                        Rubric.Category("Category%04d".format(Locale.ROOT, index), mapOf("en" to "C"), 1)
                    },
            ).validate()
        }
        assertFailsWith<IllegalArgumentException> {
            Rubric(
                title = "x",
                type = Rubric.Type.MATRIX,
                aggregation = Rubric.Aggregation.SUM,
                columns =
                    (1..MAX_RUBRIC_COLUMNS + 1).map { index ->
                        Rubric.Column("column-$index", mapOf("en" to "C"), fraction = 100)
                    },
                categories = listOf(Rubric.Category("Category0001", mapOf("en" to "C"), 1)),
            ).validate()
        }
        assertFailsWith<IllegalArgumentException> {
            Rubric(
                title = "x",
                type = Rubric.Type.POINTS,
                aggregation = Rubric.Aggregation.SUM,
                categories =
                    listOf(
                        Rubric.Category(
                            "Category0001",
                            mapOf("en" to "C"),
                            1,
                            phrases =
                                (1..MAX_RUBRIC_PHRASES + 1).map { index ->
                                    Rubric.Phrase("Phrase%06d".format(Locale.ROOT, index), text = mapOf("en" to "P"))
                                },
                        ),
                    ),
            ).validate()
        }
    }

    @Test
    fun `rubric validation enforces localized and aggregate text budgets`() {
        val tooManyLanguages = languageMap(MAX_RUBRIC_LOCALIZED_VARIANTS + 1, "x")
        assertFailsWith<IllegalArgumentException> {
            pointsRubric(Rubric.Category("Category0001", tooManyLanguages, 1)).validate()
        }
        assertFailsWith<IllegalArgumentException> {
            pointsRubric(
                Rubric.Category(
                    "Category0001",
                    mapOf("en" to "x".repeat(MAX_RUBRIC_LOCALIZED_VALUE_CHARS + 1)),
                    1,
                ),
            ).validate()
        }
        assertFailsWith<IllegalArgumentException> {
            pointsRubric(
                Rubric.Category(
                    "Category0001",
                    languageMap(MAX_RUBRIC_LOCALIZED_VARIANTS, "x".repeat(MAX_RUBRIC_LOCALIZED_VALUE_CHARS)),
                    1,
                ),
                Rubric.Category(
                    "Category0002",
                    languageMap(MAX_RUBRIC_LOCALIZED_VARIANTS, "y".repeat(MAX_RUBRIC_LOCALIZED_VALUE_CHARS)),
                    1,
                ),
            ).validate()
        }
        assertFailsWith<IllegalArgumentException> {
            pointsRubric(
                Rubric.Category("Category0001", mapOf("en" to "C"), 1),
                title = "x".repeat(MAX_RUBRIC_TITLE_CHARS + 1),
            ).validate()
        }
    }

    @Test
    fun `rubric validation enforces the encoded byte budget independently of characters`() {
        val threeByteCharacter = "\u0800"
        val rubric =
            pointsRubric(
                Rubric.Category(
                    "Category0001",
                    languageMap(
                        MAX_RUBRIC_LOCALIZED_VARIANTS,
                        threeByteCharacter.repeat(MAX_RUBRIC_LOCALIZED_VALUE_CHARS),
                    ),
                    1,
                    phrases =
                        listOf(
                            Rubric.Phrase(
                                "Phrase000001",
                                text = languageMap(4, threeByteCharacter.repeat(2_000)),
                            ),
                        ),
                ),
            )

        assertFailsWith<IllegalArgumentException> { rubric.validate() }
        assertFailsWith<IllegalArgumentException> { Rubric.encode(rubric) }
    }

    @Test
    fun `rubric validation rejects bad tones and grade scales`() {
        assertFailsWith<IllegalArgumentException> {
            pointsRubric(
                Rubric.Category(
                    "Category0001",
                    mapOf("en" to "a"),
                    5,
                    phrases = listOf(Rubric.Phrase("Phrase000001", null, mapOf("en" to "p"), tone = "harsh")),
                ),
            ).validate()
        }
        assertFailsWith<IllegalArgumentException> {
            scaleRubric(scaleCategory("Category0001", Rubric.GradeScale(0, 1))).validate()
        }
        assertFailsWith<IllegalArgumentException> {
            scaleRubric(scaleCategory("Category0001", Rubric.GradeScale(200, 0))).validate()
        }
    }

    @Test
    fun `rubric validation rejects duplicates and negatives`() {
        assertFailsWith<IllegalArgumentException> {
            pointsRubric(
                Rubric.Category("Category0001", mapOf("en" to "a"), 5),
                Rubric.Category("Category0001", mapOf("en" to "b"), 5),
            ).validate()
        }
        assertFailsWith<IllegalArgumentException> {
            pointsRubric(Rubric.Category("a", mapOf("en" to "a"), 5)).validate()
        }
        assertFailsWith<IllegalArgumentException> {
            pointsRubric(Rubric.Category("Category0001", mapOf("en" to "a"), -1)).validate()
        }
        assertFailsWith<IllegalArgumentException> {
            Rubric(
                title = "x",
                type = Rubric.Type.POINTS,
                aggregation = Rubric.Aggregation.SUM,
                categories = emptyList(),
            ).validate()
        }
    }

    @Test
    fun `rubric validation matches the rubric output maximum against the exercise maximum`() {
        val category = Rubric.Category("Category0001", mapOf("en" to "A"), 5)
        assertFailsWith<IllegalArgumentException> {
            pointsRubric(category).validate(exerciseMaxPoints = 10)
        }
        pointsRubric(category, category.copy(id = "Category0002")).validate(exerciseMaxPoints = 10)
        scaleRubric(scaleCategory("Category0001"), outputMaxPoints = 10).validate(exerciseMaxPoints = 10)
    }

    @Test
    fun `rubric validation enforces the rules of every rubric type`() {
        assertFailsWith<IllegalArgumentException> {
            matrixRubric(columnFraction = 101).validate()
        }
        assertFailsWith<IllegalArgumentException> {
            matrixRubric(columnFraction = -1).validate()
        }
        assertFailsWith<IllegalArgumentException> {
            matrixRubric().copy(outputMaxPoints = 10).validate()
        }
        val strayOutputMaximum =
            assertFailsWith<InputValidationException> {
                pointsRubric(Rubric.Category("Category0001", mapOf("en" to "A"), 4))
                    .copy(outputMaxPoints = 10)
                    .validate()
            }
        assertEquals("summed rubrics must not define outputMaxPoints", strayOutputMaximum.message)
        assertFailsWith<IllegalArgumentException> {
            matrixRubric()
                .let { rubric ->
                    rubric.copy(
                        categories =
                            rubric.categories.map { it.copy(gradeScale = Rubric.GradeScale(4, 1)) },
                    )
                }.validate()
        }
        assertFailsWith<IllegalArgumentException> {
            Rubric(
                title = "x",
                type = Rubric.Type.MATRIX,
                aggregation = Rubric.Aggregation.SUM,
                categories = listOf(Rubric.Category("Category0001", mapOf("en" to "A"), 4)),
            ).validate()
        }
        assertFailsWith<IllegalArgumentException> {
            matrixRubric()
                .let { rubric ->
                    rubric.copy(categories = rubric.categories.map { it.copy(levels = emptyList()) })
                }.validate()
        }
        assertFailsWith<IllegalArgumentException> {
            matrixRubric()
                .let { rubric ->
                    rubric.copy(categories = rubric.categories.map { it.copy(maxPoints = 0) })
                }.validate()
        }
        assertFailsWith<IllegalArgumentException> {
            matrixRubric().copy(type = Rubric.Type.POINTS, columns = emptyList()).validate()
        }
        assertFailsWith<IllegalArgumentException> {
            pointsRubric(Rubric.Category("Category0001", mapOf("en" to "A"), 4))
                .copy(columns = listOf(Rubric.Column("low", mapOf("en" to "Low"), fraction = 0)))
                .validate()
        }
        assertFailsWith<IllegalArgumentException> {
            scaleRubric(scaleCategory("Category0001").copy(maxPoints = 1)).validate()
        }
        assertFailsWith<IllegalArgumentException> {
            scaleRubric(Rubric.Category("Category0001", mapOf("en" to "A"), 0)).validate()
        }
        assertFailsWith<IllegalArgumentException> {
            scaleRubric(scaleCategory("Category0001"), outputMaxPoints = null).validate()
        }
        assertFailsWith<IllegalArgumentException> {
            scaleRubric(
                scaleCategory("Category0001").copy(
                    phrases = listOf(Rubric.Phrase("Phrase000001", -1, mapOf("en" to "p"))),
                ),
            ).validate()
        }
        assertFailsWith<IllegalArgumentException> {
            matrixRubric()
                .let { rubric ->
                    rubric.copy(
                        categories =
                            rubric.categories.map {
                                it.copy(phrases = listOf(Rubric.Phrase("Phrase000001", -1, mapOf("en" to "p"))))
                            },
                    )
                }.validate()
        }
        scaleRubric(
            scaleCategory("Category0001").copy(
                phrases = listOf(Rubric.Phrase("Phrase000001", null, mapOf("en" to "p"))),
            ),
        ).validate()
    }

    @Test
    fun `rubric validation caps the maximum total even when the sum would wrap`() {
        val summedPastTheCeiling =
            assertFailsWith<InputValidationException> {
                pointsRubric(
                    Rubric.Category("Category0001", mapOf("en" to "A"), MAX_GRADING_POINTS),
                    Rubric.Category("Category0002", mapOf("en" to "B"), MAX_GRADING_POINTS),
                ).validate()
            }
        assertEquals("rubric maximum total must not exceed $MAX_GRADING_POINTS", summedPastTheCeiling.message)
        assertFailsWith<IllegalArgumentException> {
            pointsRubric(
                Rubric.Category("Category0001", mapOf("en" to "A"), Int.MAX_VALUE),
                Rubric.Category("Category0002", mapOf("en" to "B"), Int.MAX_VALUE),
            ).validate()
        }
        assertFailsWith<IllegalArgumentException> {
            scaleRubric(scaleCategory("Category0001"), outputMaxPoints = MAX_GRADING_POINTS + 1).validate()
        }
    }

    @Test
    fun `the maximum total of an averaged rubric is its output maximum, not its category scales`() {
        val scales =
            (1..10).map { index ->
                scaleCategory("Category%04d".format(Locale.ROOT, index), Rubric.GradeScale(MAX_GRADING_POINTS, 1))
            }

        scaleRubric(*scales.toTypedArray(), outputMaxPoints = 20).validate()

        val aboveTheCeiling =
            assertFailsWith<InputValidationException> {
                scaleRubric(*scales.toTypedArray(), outputMaxPoints = MAX_GRADING_POINTS + 1).validate()
            }
        assertEquals(
            "averaged rubrics outputMaxPoints must be in 1..$MAX_GRADING_POINTS",
            aboveTheCeiling.message,
        )
    }

    @Test
    fun `rubric validation bounds phrase points to the rubric ceiling`() {
        fun withPhrasePoints(points: Int) =
            pointsRubric(
                Rubric.Category(
                    id = "Category0001",
                    title = mapOf("en" to "A"),
                    maxPoints = 5,
                    phrases = listOf(Rubric.Phrase("Phrase000001", points, mapOf("en" to "p"))),
                ),
            )

        withPhrasePoints(-100_000).validate()
        withPhrasePoints(100_000).validate()
        assertFailsWith<IllegalArgumentException> { withPhrasePoints(-100_001).validate() }
        assertFailsWith<IllegalArgumentException> { withPhrasePoints(100_001).validate() }
        assertFailsWith<IllegalArgumentException> { withPhrasePoints(Int.MIN_VALUE).validate() }
    }

    @Test
    fun `matrix validation requires one stable cell per column`() {
        val valid = matrixRubric()
        valid.validate()
        assertFailsWith<IllegalArgumentException> {
            valid
                .copy(
                    categories =
                        listOf(
                            valid.categories.single().copy(
                                levels =
                                    valid.categories
                                        .single()
                                        .levels
                                        .take(1),
                            ),
                        ),
                ).validate()
        }
        assertFailsWith<IllegalArgumentException> {
            valid
                .copy(
                    categories =
                        listOf(
                            valid.categories.single().copy(
                                levels =
                                    valid.categories.single().levels.map {
                                        it.copy(columnId = "low")
                                    },
                            ),
                        ),
                ).validate()
        }
        assertFailsWith<IllegalArgumentException> {
            valid
                .copy(
                    categories =
                        listOf(
                            valid.categories.single(),
                            valid.categories.single().copy(id = "Category0002"),
                        ),
                ).validate()
        }
    }

    private fun pointsRubric(
        vararg categories: Rubric.Category,
        title: String = "x",
    ) = Rubric(
        title = title,
        type = Rubric.Type.POINTS,
        aggregation = Rubric.Aggregation.SUM,
        categories = categories.toList(),
    )

    private fun scaleRubric(
        vararg categories: Rubric.Category,
        outputMaxPoints: Int? = 10,
    ) = Rubric(
        title = "x",
        type = Rubric.Type.SCALE,
        aggregation = Rubric.Aggregation.AVERAGE,
        outputMaxPoints = outputMaxPoints,
        categories = categories.toList(),
    )

    private fun scaleCategory(
        id: String,
        gradeScale: Rubric.GradeScale = Rubric.GradeScale(4, 1),
    ) = Rubric.Category(id, mapOf("en" to "A"), 0, gradeScale = gradeScale)

    private fun matrixRubric(columnFraction: Int = 0) =
        Rubric(
            title = "x",
            type = Rubric.Type.MATRIX,
            aggregation = Rubric.Aggregation.SUM,
            columns =
                listOf(
                    Rubric.Column("low", mapOf("en" to "Low"), fraction = columnFraction),
                    Rubric.Column("high", mapOf("en" to "High"), fraction = 100),
                ),
            categories =
                listOf(
                    Rubric.Category(
                        id = "Category0001",
                        title = mapOf("en" to "A"),
                        maxPoints = 4,
                        levels =
                            listOf(
                                Rubric.Level("a-low", "low", mapOf("en" to "Not yet")),
                                Rubric.Level("a-high", "high", mapOf("en" to "Meets")),
                            ),
                    ),
                ),
        )

    private fun languageMap(
        size: Int,
        value: String,
    ): Map<String, String> =
        (0 until size).associate { index ->
            "${'a' + index / 26}${'a' + index % 26}" to value
        }
}
