package fi.aalto.cs.hanami.codequestions

import kotlinx.serialization.Serializable

object CodeQuestionLimits {
    const val MAX_FILES_PER_REQUEST = 20
    const val MAX_FILE_BYTES = 512 * 1024
    const val MAX_LINES_PER_FILE = 2_000
    const val MAX_LINE_CHARS = 20_000
    const val MAX_ACTIVE_BYTES_PER_STUDENT = 2L * 1024 * 1024
    const val MAX_ACTIVE_QUESTION_BYTES_PER_STUDENT = 512L * 1024
    const val MAX_ACTIVE_REQUESTS_PER_STUDENT = 10
    const val MAX_TITLE_CHARS = 120
    const val MAX_PATH_CHARS = 500
    const val MAX_QUESTIONS_PER_REQUEST = 100
    const val MAX_QUESTION_CHARS = 10_000
    const val MAX_QUESTION_BYTES_PER_REQUEST = 256 * 1024
    const val MAX_ANNOTATION_LINE_SPAN = 200
    const val MAX_ANNOTATION_RENDER_LINES_PER_REQUEST = 2_000
    const val MAX_ANNOTATION_RENDER_CHARS_PER_REQUEST = 4L * 1024 * 1024
    const val MAX_CURSOR_CHARS = 2048
    const val MAX_SEARCH_CHARS = 200
    const val MAX_LIST_PAGE_SIZE = 100
    const val MAX_CLEANUP_BATCH_SIZE = 10_000
    val retentionDays = setOf(1, 7, 30, 90, 180)
    const val DEFAULT_RETENTION_DAYS = 180
}

enum class CodeQuestionSortKey {
    QUESTION,
    FILES,
    QUESTIONS,
    EXPIRES,
}

enum class CodeQuestionSortDirection {
    ASC,
    DESC,
}

data class CodeQuestionSort(
    val key: CodeQuestionSortKey = CodeQuestionSortKey.EXPIRES,
    val direction: CodeQuestionSortDirection = CodeQuestionSortDirection.ASC,
)

data class CodeQuestionSettings(
    val maxActiveFileBytesPerCourse: Long = 5L * 1024 * 1024 * 1024,
    val maxActiveQuestionBytesPerCourse: Long = 512L * 1024 * 1024,
    val maxActiveRequestsPerCourse: Int = 50_000,
    val maxUploadedBytesPerStudentHour: Long = 20L * 1024 * 1024,
    val maxUploadsPerStudentHour: Int = 30,
    val cleanupIntervalMillis: Long = 5 * 60_000L,
    val cleanupBatchSize: Int = 1_000,
    val cleanupBatchBytes: Long = 64L * 1024 * 1024,
)

internal data class CodeQuestionCleanupBatch(
    val deleted: Int,
    val bytes: Long,
    val hasMore: Boolean,
    val oldestExpiredAtMillis: Long?,
)

@Serializable
data class CodeQuestionRegion(
    val startLine: Int,
    val startColumn: Int? = null,
    val endLine: Int? = null,
    val endColumn: Int? = null,
)

@Serializable
data class CodeQuestionAnnotation(
    val id: String,
    val fileId: String,
    val region: CodeQuestionRegion,
    val markdown: String,
)

@Serializable
data class UpdateCodeQuestionRequest(
    val title: String,
    val retentionDays: Int,
    val questions: List<CodeQuestionAnnotation>,
)

@Serializable
data class CodeQuestionFileManifest(
    val id: String,
    val path: String,
    val byteSize: Int,
    val lineCount: Int,
)

@Serializable
data class CodeQuestionSummary(
    val id: String,
    val studentUserId: Long,
    val studentUsername: String?,
    val studentName: String?,
    val participantPageUrl: String?,
    val title: String,
    val fileCount: Int,
    val questionCount: Int,
    val contentBytes: Long,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val expiresAtMillis: Long,
)

@Serializable
data class CodeQuestionDetail(
    val summary: CodeQuestionSummary,
    val files: List<CodeQuestionFileManifest>,
    val questions: List<CodeQuestionAnnotation>,
    val editable: Boolean,
)

@Serializable
data class CodeQuestionFileResponse(
    val id: String,
    val path: String,
    val content: String,
    val highlightLanguages: List<String>,
)

@Serializable
data class CodeQuestionListResponse(
    val items: List<CodeQuestionSummary>,
    val nextCursor: String?,
)

@Serializable
data class CreatedCodeQuestion(
    val id: String,
    val updatedAtMillis: Long,
)

@Serializable
data class CodeQuestionFilesChanged(
    val files: List<CodeQuestionFileManifest>,
    val updatedAtMillis: Long,
)

internal data class UploadedCodeQuestionFile(
    val path: String,
    val content: String,
    val byteSize: Int,
    val lineLengths: List<Int>,
)

internal data class StoredCodeQuestionDetail(
    val summary: CodeQuestionSummary,
    val files: List<CodeQuestionFileManifest>,
    val questions: List<CodeQuestionAnnotation>,
)

internal data class StoredCodeQuestionAnnotation(
    val annotation: CodeQuestionAnnotation,
    val position: Int,
)

internal data class StoredCodeQuestionFile(
    val id: String,
    val path: String,
    val content: String,
)

internal data class CreateCodeQuestionCommand(
    val title: String,
    val retentionDays: Int,
    val files: List<UploadedCodeQuestionFile>,
)

internal class CodeQuestionRevisionConflictException : IllegalStateException("code-question request revision conflict")
