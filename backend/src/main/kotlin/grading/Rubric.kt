package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.courses.CourseConfigurationValidator
import fi.aalto.cs.hanami.ids.HanamiIds
import fi.aalto.cs.hanami.validation.validateInput
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.util.HexFormat

const val MAX_RUBRIC_BYTES = 500_000
const val MAX_RUBRIC_CATEGORIES = 100
const val MAX_RUBRIC_COLUMNS = 20
const val MAX_RUBRIC_PHRASES = 1_000
const val MAX_RUBRIC_LEVELS = 2_000
const val MAX_RUBRIC_LOCALIZED_VARIANTS = 20
const val MAX_RUBRIC_LOCALIZED_VALUE_CHARS = 8_000
const val MAX_RUBRIC_TEXT_CHARS = 250_000
const val MAX_RUBRIC_TITLE_CHARS = 500
const val MAX_RUBRIC_ID_CHARS = 128
const val MAX_GRADING_POINTS = 100_000

@Serializable
data class Rubric(
    val title: String,
    val type: Type,
    val aggregation: Aggregation,
    val categories: List<Category>,
    /** Average aggregation only: the output maximum the normalized category mean is projected onto. */
    val outputMaxPoints: Int? = null,
    /** Matrix rubrics only. */
    val columns: List<Column> = emptyList(),
) {
    @Serializable
    enum class Type {
        @SerialName("matrix")
        MATRIX,

        @SerialName("points")
        POINTS,

        @SerialName("scale")
        SCALE,
    }

    @Serializable
    enum class Aggregation {
        @SerialName("sum")
        SUM,

        @SerialName("average")
        AVERAGE,
    }

    @Serializable
    data class Column(
        val id: String,
        val title: Map<String, String>,
        /** Achievement level as a percentage from 0 to 100. */
        val fraction: Int,
    )

    @Serializable
    data class Category(
        val id: String,
        val title: Map<String, String>,
        /** Scale and averaged matrix categories use 0. Other categories use 1..MAX_GRADING_POINTS. */
        val maxPoints: Int = 0,
        val phrases: List<Phrase> = emptyList(),
        /** Scale rubrics only. */
        val gradeScale: GradeScale? = null,
        /** Matrix rubrics only: exactly one level per rubric column. */
        val levels: List<Level> = emptyList(),
    )

    @Serializable
    data class GradeScale(
        val max: Int,
        val step: Int,
    )

    @Serializable
    data class Level(
        val id: String,
        val columnId: String,
        val descriptor: Map<String, String>,
    )

    @Serializable
    data class Phrase(
        val id: String,
        val points: Int? = null,
        val text: Map<String, String>,
        val tone: String = "note",
        val group: Map<String, String>? = null,
    )

    val maxTotal: Int
        get() =
            when (aggregation) {
                Aggregation.SUM -> categories.sumOf { it.gradeScale?.max ?: it.maxPoints }
                Aggregation.AVERAGE -> outputMaxPoints ?: 0
            }

    /**
     * Matrix cell scores are derived, never stored. Summed matrices use criterion points; averaged
     * matrices use the column percentage so small assignment maxima do not collapse adjacent levels.
     */
    fun levelPoints(
        category: Category,
        level: Level,
    ): Int {
        val fraction = columns.first { it.id == level.columnId }.fraction
        return when (aggregation) {
            Aggregation.SUM -> Math.round(fraction / 100.0 * category.maxPoints).toInt()
            Aggregation.AVERAGE -> fraction
        }
    }

    fun authoredLanguages(): Set<String> =
        buildSet {
            fun collect(text: Map<String, String>?) {
                text.orEmpty().forEach { (language, value) ->
                    if (value.isNotBlank()) add(language)
                }
            }
            columns.forEach { collect(it.title) }
            categories.forEach { category ->
                collect(category.title)
                category.levels.forEach { collect(it.descriptor) }
                category.phrases.forEach { phrase ->
                    collect(phrase.text)
                    collect(phrase.group)
                }
            }
        }

    fun structureFingerprint(): String {
        val canonical =
            buildString {
                fun field(value: Any?) {
                    val text = value?.toString().orEmpty()
                    append(text.length).append(':').append(text).append('|')
                }
                field(type.name)
                field(aggregation.name)
                field(outputMaxPoints)
                columns.sortedBy(Column::id).forEach { column ->
                    field("column")
                    field(column.id)
                    field(column.fraction)
                }
                categories.sortedBy(Category::id).forEach { category ->
                    field("category")
                    field(category.id)
                    field(category.maxPoints)
                    field(category.gradeScale?.max)
                    field(category.gradeScale?.step)
                    category.levels.sortedBy(Level::id).forEach { level ->
                        field("level")
                        field(level.id)
                        field(level.columnId)
                    }
                    category.phrases.sortedBy(Phrase::id).forEach { phrase ->
                        field("phrase")
                        field(phrase.id)
                        field(phrase.points)
                    }
                }
            }
        return HexFormat
            .of()
            .formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray()))
    }

    fun validate(exerciseMaxPoints: Int? = null) {
        validateInput(title.isNotBlank()) { "rubric title must not be blank" }
        validateInput(title.length <= MAX_RUBRIC_TITLE_CHARS) {
            "rubric title must not exceed $MAX_RUBRIC_TITLE_CHARS characters"
        }
        validateInput(categories.isNotEmpty()) { "rubric must have at least one category" }
        validateInput(categories.size <= MAX_RUBRIC_CATEGORIES) {
            "rubric must not contain more than $MAX_RUBRIC_CATEGORIES categories"
        }
        validateInput(columns.size <= MAX_RUBRIC_COLUMNS) {
            "rubric must not contain more than $MAX_RUBRIC_COLUMNS columns"
        }
        validateInput(categories.sumOf { it.phrases.size.toLong() } <= MAX_RUBRIC_PHRASES) {
            "rubric must not contain more than $MAX_RUBRIC_PHRASES phrases"
        }
        validateInput(categories.sumOf { it.levels.size.toLong() } <= MAX_RUBRIC_LEVELS) {
            "rubric must not contain more than $MAX_RUBRIC_LEVELS achievement levels"
        }
        val aggregateTextChars =
            title.length.toLong() +
                columns.sumOf {
                    it.title.values
                        .sumOf(String::length)
                        .toLong()
                } +
                categories.sumOf { category ->
                    category.title.values
                        .sumOf(String::length)
                        .toLong() +
                        category.levels.sumOf {
                            it.descriptor.values
                                .sumOf(String::length)
                                .toLong()
                        } +
                        category.phrases.sumOf { phrase ->
                            phrase.text.values
                                .sumOf(String::length)
                                .toLong() +
                                phrase.group
                                    ?.values
                                    ?.sumOf(String::length)
                                    .orZero()
                                    .toLong()
                        }
                }
        validateInput(aggregateTextChars <= MAX_RUBRIC_TEXT_CHARS) {
            "rubric text must not exceed $MAX_RUBRIC_TEXT_CHARS characters"
        }
        exerciseMaxPoints?.let { maximum ->
            validateInput(maximum > 0) {
                "exercise maximum must be positive"
            }
            validateInput(maxTotal == maximum) {
                "rubric output maximum $maxTotal must match exercise maximum $maximum"
            }
        }
        val columnIds = columns.map { it.id }
        val columnIdSet = columnIds.toSet()
        validateInput(columnIdSet.size == columnIds.size) { "rubric column ids must be unique" }
        for (column in columns) {
            validateInput(column.id.isNotBlank()) { "rubric column id must not be blank" }
            validateInput(column.id.length <= MAX_RUBRIC_ID_CHARS) {
                "rubric column id must not exceed $MAX_RUBRIC_ID_CHARS characters"
            }
            validateLocalizedText(column.title, "rubric column ${column.id} title")
        }
        val categoryIds = categories.map { it.id }
        validateInput(categoryIds.toSet().size == categoryIds.size) { "category ids must be unique" }
        val phraseIds = categories.flatMap(Category::phrases).map(Phrase::id)
        validateInput(phraseIds.toSet().size == phraseIds.size) { "phrase ids must be unique" }
        for (category in categories) {
            validateInput(HanamiIds.isValid(category.id)) { "category id must be a generated Hanami id" }
            validateLocalizedText(category.title, "category ${category.id} title")
            for (phrase in category.phrases) {
                validateInput(HanamiIds.isValid(phrase.id)) { "phrase id must be a generated Hanami id" }
                validateInput(phrase.points?.let { it in -MAX_GRADING_POINTS..MAX_GRADING_POINTS } != false) {
                    "phrase ${phrase.id} points must be in -$MAX_GRADING_POINTS..$MAX_GRADING_POINTS"
                }
                validateLocalizedText(phrase.text, "phrase ${phrase.id} text")
                validateInput(phrase.tone in PHRASE_TONES) { "phrase ${phrase.id} tone must be one of $PHRASE_TONES" }
                phrase.group?.let { validateLocalizedText(it, "phrase ${phrase.id} group") }
            }
        }
        validateTypeRules(columnIdSet)
        // Runs after the per-type rules: only then is maxTotal meaningful, and only then is its sum
        // bounded (at most MAX_RUBRIC_CATEGORIES categories of at most MAX_GRADING_POINTS each), so
        // it cannot overflow before reaching this check.
        validateInput(maxTotal <= MAX_GRADING_POINTS) {
            "rubric maximum total must not exceed $MAX_GRADING_POINTS"
        }
        val encodedBytes = json.encodeToString(serializer(), this).toByteArray().size
        validateInput(encodedBytes <= MAX_RUBRIC_BYTES) {
            "rubric must not exceed $MAX_RUBRIC_BYTES encoded bytes"
        }
    }

    private fun validateTypeRules(columnIdSet: Set<String>) {
        when (aggregation) {
            Aggregation.SUM -> {
                validateInput(outputMaxPoints == null) {
                    "summed rubrics must not define outputMaxPoints"
                }
            }

            Aggregation.AVERAGE -> {
                validateInput((outputMaxPoints ?: 0) in 1..MAX_GRADING_POINTS) {
                    "averaged rubrics outputMaxPoints must be in 1..$MAX_GRADING_POINTS"
                }
            }
        }
        when (type) {
            Type.MATRIX -> {
                validateInput(columns.isNotEmpty()) { "matrix rubrics require columns" }
                columns.forEach { column ->
                    validateInput(column.fraction in 0..100) { "column ${column.id} fraction must be in 0..100" }
                }
                val levelIds = mutableSetOf<String>()
                categories.forEach { category ->
                    validateInput(category.gradeScale == null) {
                        "category ${category.id} must not define a gradeScale in a matrix rubric"
                    }
                    val validMaxPoints =
                        when (aggregation) {
                            Aggregation.SUM -> category.maxPoints in 1..MAX_GRADING_POINTS
                            Aggregation.AVERAGE -> category.maxPoints == 0
                        }
                    validateInput(validMaxPoints) {
                        "category maxPoints in ${category.id} must match the matrix aggregation"
                    }
                    validateInput(category.levels.map { it.columnId }.toSet() == columnIdSet) {
                        "category ${category.id} must have exactly one level for every rubric column"
                    }
                    validateInput(category.levels.size == columns.size) {
                        "category ${category.id} must have exactly one level for every rubric column"
                    }
                    category.levels.forEach { level ->
                        validateInput(level.id.isNotBlank()) {
                            "achievement level id in ${category.id} must not be blank"
                        }
                        validateInput(level.id.length <= MAX_RUBRIC_ID_CHARS) {
                            "achievement level id must not exceed $MAX_RUBRIC_ID_CHARS characters"
                        }
                        validateInput(levelIds.add(level.id)) { "achievement level ids must be unique" }
                        validateLocalizedText(level.descriptor, "achievement level ${level.id} descriptor")
                    }
                }
            }

            Type.POINTS, Type.SCALE -> {
                validateInput(columns.isEmpty()) { "columns require a matrix rubric" }
                categories.forEach { category ->
                    validateInput(category.levels.isEmpty()) { "achievement levels require a matrix rubric" }
                }
            }
        }
        if (type == Type.POINTS) {
            categories.forEach { category ->
                validateInput(category.gradeScale == null) {
                    "category ${category.id} must not define a gradeScale in a points rubric"
                }
                validateInput(category.maxPoints in 1..MAX_GRADING_POINTS) {
                    "category maxPoints in ${category.id} must be in 1..$MAX_GRADING_POINTS"
                }
            }
        }
        if (type == Type.SCALE) {
            categories.forEach { category ->
                validateInput(category.gradeScale != null) {
                    "category ${category.id} requires a gradeScale in a scale rubric"
                }
                validateInput(category.maxPoints == 0) {
                    "category ${category.id} must not define maxPoints in a scale rubric"
                }
                category.gradeScale?.let { scale ->
                    validateInput(scale.max in 1..MAX_GRADING_POINTS) {
                        "gradeScale max in ${category.id} must be in 1..$MAX_GRADING_POINTS"
                    }
                    validateInput(scale.step in 1..scale.max) {
                        "gradeScale step in ${category.id} must be in 1..max"
                    }
                }
            }
        }
        if (type != Type.POINTS) {
            categories.forEach { category ->
                category.phrases.forEach { phrase ->
                    validateInput(phrase.points == null) { "phrase ${phrase.id} points require a points rubric" }
                }
            }
        }
    }

    private fun validateLocalizedText(
        value: Map<String, String>,
        field: String,
    ) {
        validateInput(value.size <= MAX_RUBRIC_LOCALIZED_VARIANTS) {
            "$field must not contain more than $MAX_RUBRIC_LOCALIZED_VARIANTS language variants"
        }
        validateInput(value.keys.all(CourseConfigurationValidator.LANGUAGE_SLUG::matches)) {
            "$field has an invalid language"
        }
        validateInput(value.values.all { it.length <= MAX_RUBRIC_LOCALIZED_VALUE_CHARS }) {
            "$field values must not exceed $MAX_RUBRIC_LOCALIZED_VALUE_CHARS characters"
        }
        validateInput(value.values.any { it.isNotBlank() }) { "$field must not be blank" }
    }

    companion object {
        val PHRASE_TONES = listOf("good", "note", "improve")

        private val json = Json

        fun parse(raw: String): Rubric = json.decodeFromString(serializer(), raw).also { it.validate() }

        fun encode(rubric: Rubric): String {
            rubric.validate()
            return json.encodeToString(serializer(), rubric)
        }
    }
}

private fun Int?.orZero(): Int = this ?: 0
