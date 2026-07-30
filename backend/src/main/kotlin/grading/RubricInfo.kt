package fi.aalto.cs.hanami.grading

import kotlinx.serialization.Serializable

@Serializable
data class RubricInfo(
    val exerciseId: Long,
    val title: String,
    val maxTotal: Int,
    val revision: Long,
    val updatedAtMillis: Long,
    val type: Rubric.Type,
    val aggregation: Rubric.Aggregation,
)

@Serializable
data class RubricExerciseCatalogEntry(
    val exerciseId: Long,
    val name: String,
    val weekName: String,
    val maxPoints: Int,
    val rubric: RubricInfo?,
)

@Serializable
data class RubricExerciseCatalog(
    val exercises: List<RubricExerciseCatalogEntry>,
)
