package fi.aalto.cs.hanami.courses.persistence

import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.Table

internal object CourseConfigsTable : Table("course_configs") {
    val courseId = long("course_id")
    val slug = varchar("slug", 100).uniqueIndex()
    val name = varchar("name", 100)
    val languages = text("languages")
    val highlightLanguages = text("highlight_languages")
    val ltiLoginUrl = text("lti_login_url").nullable()
    val listed = bool("listed")
    val searchText = text("search_text")
    val schemaVersion = integer("schema_version")
    val revision = long("revision")
    val configuration = text("configuration")
    override val primaryKey = PrimaryKey(courseId)

    init {
        index(false, listed, courseId)
    }
}

/** Durable CAS generation state retained when a course is deleted and later recreated. */
internal object CourseRevisionStatesTable : Table("course_revision_states") {
    val courseId = long("course_id")
    val lastRevision = long("last_revision").default(0)
    override val primaryKey = PrimaryKey(courseId)
}

internal object CourseGradersTable : Table("course_graders") {
    val courseId = reference("course_id", CourseConfigsTable.courseId, onDelete = ReferenceOption.CASCADE)
    val userId = long("user_id")
    override val primaryKey = PrimaryKey(courseId, userId)
}

internal object CourseManualGradingExercisesTable : Table("course_manual_grading_exercises") {
    val exerciseId = long("exercise_id")
    val courseId = reference("course_id", CourseConfigsTable.courseId, onDelete = ReferenceOption.CASCADE)
    override val primaryKey = PrimaryKey(exerciseId)

    init {
        index(false, courseId)
    }
}
