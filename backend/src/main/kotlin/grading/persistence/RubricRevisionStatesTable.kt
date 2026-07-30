package fi.aalto.cs.hanami.grading.persistence

import org.jetbrains.exposed.v1.core.Table

/**
 * Durable per-exercise rubric generation and publication-serialization state.
 *
 * Rows survive rubric and course-configuration deletion so recreating either cannot make an old
 * client revision current again.
 */
internal object RubricRevisionStatesTable : Table("rubric_revision_states") {
    val courseId = long("course_id")
    val exerciseId = long("exercise_id")
    val lastRevision = long("last_revision").default(0)

    override val primaryKey = PrimaryKey(courseId, exerciseId)
}
