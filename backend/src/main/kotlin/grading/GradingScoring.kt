package fi.aalto.cs.hanami.grading

import kotlin.math.roundToInt

data class CategoryScore(
    val categoryId: String,
    val points: Int?,
    val maxPoints: Int,
    val normalized: Double?,
) {
    val complete: Boolean get() = points != null
}

data class RubricScore(
    val categories: List<CategoryScore>,
    val unroundedTotal: Double?,
    val total: Int?,
    val maxPoints: Int,
    val complete: Boolean,
    val overridden: Boolean,
)

fun appliedPhraseIds(
    assessment: Assessment,
    categoryId: String,
): Set<String> {
    val ids = mutableSetOf<String>()
    assessment.selections[categoryId]?.items.orEmpty().forEach { item ->
        item.phraseId?.let(ids::add)
    }
    assessment.fileAnnotations.values.forEach { annotations ->
        annotations.forEach { annotation ->
            if (annotation.categoryId == categoryId) annotation.phraseId?.let(ids::add)
        }
    }
    return ids
}

fun categoryScoreMax(
    rubric: Rubric,
    category: Rubric.Category,
): Int =
    if (rubric.type == Rubric.Type.MATRIX && rubric.aggregation == Rubric.Aggregation.AVERAGE) {
        100
    } else {
        category.gradeScale?.max ?: category.maxPoints
    }

fun categoryScore(
    rubric: Rubric,
    category: Rubric.Category,
    assessment: Assessment,
): CategoryScore {
    val selection = assessment.selections[category.id]
    val maximum = categoryScoreMax(rubric, category)
    val points =
        when {
            selection?.grade != null -> {
                selection.grade.coerceIn(0, maximum)
            }

            selection?.pointsOverride != null -> {
                selection.pointsOverride.coerceIn(0, maximum)
            }

            category.levels.isNotEmpty() -> {
                selection
                    ?.ratingId
                    ?.let { ratingId -> category.levels.find { it.id == ratingId } }
                    ?.let { rubric.levelPoints(category, it) }
            }

            category.gradeScale != null -> {
                null
            }

            else -> {
                if (!categoryReviewed(assessment, category.id, selection)) {
                    null
                } else {
                    val applied = appliedPhraseIds(assessment, category.id)
                    val phrasePoints = category.phrases.sumOf { if (it.id in applied) (it.points ?: 0).toLong() else 0L }
                    (category.maxPoints + phrasePoints).coerceIn(0L, category.maxPoints.toLong()).toInt()
                }
            }
        }
    return CategoryScore(
        categoryId = category.id,
        points = points,
        maxPoints = maximum,
        normalized = points?.toDouble()?.div(maximum),
    )
}

private val HTML_TAG = Regex("<[^>]*>")
private val NBSP_ENTITY = Regex("&nbsp;", RegexOption.IGNORE_CASE)
private val MATH_PLACEHOLDER = Regex("\\bdata-hanami-math=(['\"])(?:inline|block)\\1", RegexOption.IGNORE_CASE)

/**
 * Emptiness contract shared with the frontend's isEmptyHtml: markup-only rich text (for example
 * "<p></p>") counts as empty on both stacks, while math placeholders count as content.
 */
internal fun isEmptyRichText(value: String): Boolean {
    if (MATH_PLACEHOLDER.containsMatchIn(value)) return false
    return value.replace(HTML_TAG, " ").replace(NBSP_ENTITY, " ").isBlank()
}

private fun categoryReviewed(
    assessment: Assessment,
    categoryId: String,
    selection: Assessment.CategorySelection?,
): Boolean =
    selection?.reviewed == true ||
        selection?.pointsOverride != null ||
        selection?.comment?.let { !isEmptyRichText(it) } == true ||
        selection?.items?.any { it.phraseId != null || !isEmptyRichText(it.content) } == true ||
        assessment.fileAnnotations.values.any { annotations ->
            annotations.any { it.categoryId == categoryId && it.markdown.isNotBlank() }
        }

fun scoreRubric(
    rubric: Rubric,
    assessment: Assessment,
): RubricScore {
    val maximum = rubric.maxTotal
    assessment.finalGrade?.let { override ->
        val total = override.coerceIn(0, maximum)
        return RubricScore(
            categories = rubric.categories.map { categoryScore(rubric, it, assessment) },
            unroundedTotal = total.toDouble(),
            total = total,
            maxPoints = maximum,
            complete = true,
            overridden = true,
        )
    }
    val categories = rubric.categories.map { categoryScore(rubric, it, assessment) }
    if (categories.any { !it.complete }) {
        return RubricScore(
            categories = categories,
            unroundedTotal = null,
            total = null,
            maxPoints = maximum,
            complete = false,
            overridden = false,
        )
    }
    val unrounded =
        when (rubric.aggregation) {
            Rubric.Aggregation.AVERAGE -> {
                maximum * categories.sumOf { requireNotNull(it.normalized) } / categories.size.toDouble()
            }

            Rubric.Aggregation.SUM -> {
                categories.sumOf { requireNotNull(it.points) }.toDouble()
            }
        }
    return RubricScore(
        categories = categories,
        unroundedTotal = unrounded,
        total = unrounded.roundToInt().coerceIn(0, maximum),
        maxPoints = maximum,
        complete = true,
        overridden = false,
    )
}
