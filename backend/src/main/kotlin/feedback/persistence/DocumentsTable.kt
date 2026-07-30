package fi.aalto.cs.hanami.feedback.persistence

import fi.aalto.cs.hanami.courses.persistence.CourseConfigsTable
import fi.aalto.cs.hanami.ids.HanamiIds
import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.Table

internal object DocumentsTable : Table("documents") {
    val id = varchar("id", HanamiIds.LENGTH)
    val courseId = reference("course_id", CourseConfigsTable.courseId, onDelete = ReferenceOption.CASCADE)
    val studentId = long("student_id")
    val authorUserId = long("author_user_id")
    val content = text("content")
    val title = text("title")
    val commentCount = integer("comment_count")
    val studentCommentCount = integer("student_comment_count")
    val hasContent = bool("has_content")
    val sharedWithStudent = bool("shared_with_student")
    val updatedAtMillis = long("updated_at_millis")

    override val primaryKey = PrimaryKey(id)

    init {
        index("documents_course_student_updated", false, courseId, studentId, updatedAtMillis)
        index("documents_course_updated", false, courseId, updatedAtMillis)
        index("documents_student_shared_page", false, courseId, studentId, sharedWithStudent, updatedAtMillis, id)
        index("documents_staff_modified_page", false, courseId, hasContent, updatedAtMillis, id)
        index("documents_staff_title_page", false, courseId, hasContent, title, id)
        index("documents_staff_comments_page", false, courseId, hasContent, commentCount, id)
        index("documents_owner_modified_page", false, courseId, authorUserId, hasContent, updatedAtMillis, id)
        index("documents_owner_title_page", false, courseId, authorUserId, hasContent, title, id)
        index("documents_owner_comments_page", false, courseId, authorUserId, hasContent, commentCount, id)
    }
}
