package fi.aalto.cs.hanami.codequestions

import fi.aalto.cs.hanami.courses.persistence.CourseConfigsTable
import fi.aalto.cs.hanami.ids.HanamiIds
import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.greaterEq

internal object CodeQuestionRequestsTable : Table("code_question_requests") {
    val id = varchar("id", HanamiIds.LENGTH)
    val courseId =
        long("course_id").references(
            CourseConfigsTable.courseId,
            onDelete = ReferenceOption.CASCADE,
        )
    val studentUserId = long("student_user_id")
    val title = varchar("title", CodeQuestionLimits.MAX_TITLE_CHARS)
    val fileCount = integer("file_count")
    val questionCount = integer("question_count")
    val contentBytes = long("content_bytes")
    val questionBytes = long("question_bytes")
    val createdAtMillis = long("created_at_millis")
    val updatedAtMillis = long("updated_at_millis")
    val expiresAtMillis = long("expires_at_millis")

    override val primaryKey = PrimaryKey(id)

    init {
        index(false, courseId, title, id)
        index(false, courseId, fileCount, id)
        index(false, courseId, questionCount, id)
        index(false, courseId, expiresAtMillis, id)
        index(false, courseId, studentUserId, createdAtMillis)
        index(false, expiresAtMillis)
    }
}

internal object CodeQuestionFilesTable : Table("code_question_files") {
    val requestId =
        varchar("request_id", HanamiIds.LENGTH).references(
            CodeQuestionRequestsTable.id,
            onDelete = ReferenceOption.CASCADE,
        )
    val id = varchar("id", HanamiIds.LENGTH)
    val path = varchar("path", CodeQuestionLimits.MAX_PATH_CHARS)
    val content = text("content")
    val byteSize = integer("byte_size")
    val lineCount = integer("line_count")
    val lineLengths = text("line_lengths")
    val position = integer("position")

    override val primaryKey = PrimaryKey(requestId, id)

    init {
        uniqueIndex(requestId, path)
    }
}

internal object CodeQuestionAnnotationsTable : Table("code_question_annotations") {
    val requestId = varchar("request_id", HanamiIds.LENGTH)
    val id = varchar("id", HanamiIds.LENGTH)
    val fileId = varchar("file_id", HanamiIds.LENGTH)
    val startLine = integer("start_line")
    val startColumn = integer("start_column").nullable()
    val endLine = integer("end_line").nullable()
    val endColumn = integer("end_column").nullable()
    val markdown = text("markdown")
    val position = integer("position")

    override val primaryKey = PrimaryKey(requestId, id)

    init {
        foreignKey(
            requestId,
            fileId,
            target = CodeQuestionFilesTable.primaryKey,
            onDelete = ReferenceOption.CASCADE,
        )
        index(false, requestId, position)
    }
}

internal object CodeQuestionUsageTable : Table("code_question_usage") {
    val courseId =
        long("course_id").references(
            CourseConfigsTable.courseId,
            onDelete = ReferenceOption.CASCADE,
        )
    val studentUserId = long("student_user_id")
    val activeFileBytes = long("active_file_bytes")
    val activeQuestionBytes = long("active_question_bytes")
    val activeRequests = integer("active_requests")
    val uploadWindowStartedAtMillis = long("upload_window_started_at_millis")
    val uploadedBytesInWindow = long("uploaded_bytes_in_window")
    val uploadsInWindow = integer("uploads_in_window")

    override val primaryKey = PrimaryKey(courseId, studentUserId)

    init {
        check("code_question_usage_active_file_bytes_nonnegative") { activeFileBytes greaterEq 0L }
        check("code_question_usage_active_question_bytes_nonnegative") { activeQuestionBytes greaterEq 0L }
        check("code_question_usage_active_requests_nonnegative") { activeRequests greaterEq 0 }
    }
}

internal object CodeQuestionCourseUsageTable : Table("code_question_course_usage") {
    val courseId =
        long("course_id").references(
            CourseConfigsTable.courseId,
            onDelete = ReferenceOption.CASCADE,
        )
    val activeFileBytes = long("active_file_bytes")
    val activeQuestionBytes = long("active_question_bytes")
    val activeRequests = integer("active_requests")

    override val primaryKey = PrimaryKey(courseId)

    init {
        check("code_question_course_usage_active_file_bytes_nonnegative") { activeFileBytes greaterEq 0L }
        check("code_question_course_usage_active_question_bytes_nonnegative") { activeQuestionBytes greaterEq 0L }
        check("code_question_course_usage_active_requests_nonnegative") { activeRequests greaterEq 0 }
    }
}
