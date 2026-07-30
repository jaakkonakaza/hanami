package fi.aalto.cs.hanami.grading.persistence

import fi.aalto.cs.hanami.courses.persistence.CourseConfigsTable
import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.Table

internal object RubricsTable : Table("rubrics") {
    val courseId = reference("course_id", CourseConfigsTable.courseId, onDelete = ReferenceOption.CASCADE)
    val exerciseId = long("exercise_id")
    val content = text("content")
    val updatedByUserId = long("updated_by_user_id")
    val revision = long("revision")
    val updatedAtMillis = long("updated_at_millis")

    override val primaryKey = PrimaryKey(courseId, exerciseId)
}
