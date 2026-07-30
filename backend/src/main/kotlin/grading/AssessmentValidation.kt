package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.validation.validateInput

/**
 * Ceiling for one stored assessment together with its embedded rubric snapshot. The frontend refuses
 * backend responses above 2 MiB, so the encoded row plus its response envelope must stay under that
 * or the row could never be read back.
 */
const val MAX_ASSESSMENT_BYTES = 1_900_000

fun Assessment.validatedForStorage(): Assessment {
    val encodedBytes = Assessment.encode(this).toByteArray().size
    validateInput(encodedBytes <= MAX_ASSESSMENT_BYTES) {
        "assessment with its rubric snapshot must not exceed $MAX_ASSESSMENT_BYTES bytes"
    }
    return this
}

fun Assessment.validatedFor(
    rubric: Rubric,
    requireComplete: Boolean,
): Assessment {
    validateInput(!requireComplete || (feedbackLanguage != null && feedbackLanguage in rubric.authoredLanguages())) {
        "ready assessment requires a feedback language authored in the rubric"
    }
    val categoriesById = rubric.categories.associateBy { it.id }
    val columnsById = rubric.columns.associateBy { it.id }
    val phraseIdsByCategory =
        rubric.categories.associate { category ->
            category.id to category.phrases.mapTo(mutableSetOf()) { it.id }
        }
    validateInput(selections.keys.all(categoriesById::containsKey)) {
        "assessment contains a selection for an unknown rubric category"
    }
    val validatedSelections =
        selections.mapValues { (categoryId, selection) ->
            val category = requireNotNull(categoriesById[categoryId])
            val maximum = categoryScoreMax(rubric, category)
            val levelsById = category.levels.associateBy { it.id }
            validateInput(selection.pointsOverride?.let { it in 0..maximum } != false) {
                "points override in $categoryId must be in 0..$maximum"
            }
            validateInput(selection.pointsOverride == null || category.gradeScale == null) {
                "points override in $categoryId is not allowed for grade-scale categories"
            }
            validateInput(selection.grade == null || selection.ratingId == null) {
                "grade and achievement level in $categoryId are mutually exclusive"
            }
            validateInput(selection.grade == null || category.gradeScale != null) {
                "grade in $categoryId requires a numeric grade scale"
            }
            validateInput(selection.grade?.let { it in 0..maximum } != false) {
                "grade in $categoryId must be in 0..$maximum"
            }
            val scale = category.gradeScale
            validateInput(
                selection.grade == null || scale == null || selection.grade == 0 ||
                    (scale.max - selection.grade) % scale.step == 0,
            ) {
                "grade in $categoryId must be zero or land on the scale counting down from ${scale?.max} in steps of ${scale?.step}"
            }
            val level = selection.ratingId?.let(levelsById::get)
            validateInput(selection.ratingId == null || level != null) {
                "rating in $categoryId does not belong to the category"
            }
            validateInput(selection.ratingId == null || category.levels.isNotEmpty()) {
                "rating in $categoryId requires achievement levels"
            }
            validateInput(selection.items.all { it.phraseId == null || it.phraseId in phraseIdsByCategory[categoryId].orEmpty() }) {
                "assessment item in $categoryId references a phrase from another category"
            }
            selection.copy(
                rating =
                    level?.let {
                        val column = columnsById[it.columnId]
                        Assessment.RatingSnapshot(
                            title = column?.title.orEmpty(),
                            descriptor = it.descriptor,
                            points = rubric.levelPoints(category, it),
                            maxPoints = maximum,
                        )
                    },
            )
        }
    for (annotations in fileAnnotations.values) {
        for (annotation in annotations) {
            val categoryId = annotation.categoryId
            val phraseId = annotation.phraseId
            validateInput(categoryId == null || categoryId in categoriesById) {
                "annotation references an unknown rubric category"
            }
            validateInput(phraseId == null || categoryId != null) {
                "annotation phrase requires a rubric category"
            }
            if (categoryId != null && phraseId != null) {
                validateInput(phraseId in phraseIdsByCategory.getValue(categoryId)) {
                    "annotation phrase does not belong to its category"
                }
            }
        }
    }
    val validated = copy(selections = validatedSelections)
    validateInput(finalGrade?.let { it in 0..rubric.maxTotal } != false) {
        "final grade must be in 0..${rubric.maxTotal}"
    }
    if (requireComplete) {
        validateInput(scoreRubric(rubric, validated).complete) {
            "every rubric category must be reviewed or scored"
        }
    }
    return validated
}
