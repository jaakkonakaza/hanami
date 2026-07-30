package fi.aalto.cs.hanami.feedback

import fi.aalto.cs.hanami.courses.StudentView
import fi.aalto.cs.hanami.ids.HanamiIds
import fi.aalto.cs.hanami.validation.JAVASCRIPT_MAX_SAFE_INTEGER
import fi.aalto.cs.hanami.validation.validateInput
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets
import java.util.Base64

const val STUDENT_DOCUMENT_PAGE_SIZE = 100
const val MAX_DOCUMENT_TITLE_CHARS = 500
const val MAX_DOCUMENT_COMMENT_COUNT = 10_000
const val DEFAULT_STAFF_DOCUMENT_PAGE_SIZE = 50
const val MAX_STAFF_DOCUMENT_PAGE_SIZE = 100
const val MAX_DOCUMENT_CURSOR_CHARS = 2_048
const val MAX_STUDENT_DOCUMENT_CURSOR_CHARS = 64

internal data class StoredDocumentSummary(
    val title: String,
    val commentCount: Int,
    val studentCommentCount: Int,
    val hasContent: Boolean,
    val sharedWithStudent: Boolean,
)

internal data class StoredStaffDocumentSummary(
    val id: String,
    val studentId: Long,
    val title: String,
    val commentCount: Int,
    val sharedWithStudent: Boolean,
    val updatedAtMillis: Long,
)

internal data class StoredStaffDocumentPage(
    val items: List<StoredStaffDocumentSummary>,
    val nextCursor: String?,
)

@Serializable
data class StaffDocumentSummary(
    val id: String,
    val studentId: Long,
    val student: StaffDocumentStudent?,
    val title: String,
    val commentCount: Int,
    val sharedWithStudent: Boolean,
    val updatedAtMillis: Long,
)

@Serializable
data class StaffDocumentStudent(
    val id: Long,
    val username: String?,
    val fullName: String?,
    val tagSlugs: List<String>,
    val participantPageUrl: String?,
)

internal fun StudentView.toStaffDocumentStudent() =
    StaffDocumentStudent(
        id = id,
        username = username,
        fullName = fullName,
        tagSlugs = tagSlugs,
        participantPageUrl = participantPageUrl,
    )

@Serializable
data class StaffDocumentPage(
    val items: List<StaffDocumentSummary>,
    val nextCursor: String?,
)

@Serializable
enum class StaffDocumentSort {
    @SerialName("modified")
    MODIFIED,

    @SerialName("title")
    TITLE,

    @SerialName("comments")
    COMMENTS,
}

@Serializable
enum class StaffDocumentDirection {
    @SerialName("asc")
    ASC,

    @SerialName("desc")
    DESC,
}

internal data class StaffDocumentPageQuery(
    val courseId: Long,
    val ownerUserId: Long?,
    val studentId: Long?,
    val hasContent: Boolean?,
    val sort: StaffDocumentSort,
    val direction: StaffDocumentDirection,
    val limit: Int,
    val cursor: String?,
)

internal data class StaffDocumentListOptions(
    val studentId: Long?,
    val hasContent: Boolean?,
    val sort: StaffDocumentSort,
    val direction: StaffDocumentDirection,
    val limit: Int,
    val cursor: String?,
)

internal data class StaffDocumentCursor(
    val value: String,
    val id: String,
)

@Serializable
private data class StaffDocumentCursorEnvelope(
    val version: Int,
    val courseId: Long,
    val ownerUserId: Long?,
    val studentId: Long?,
    val hasContent: Boolean?,
    val sort: StaffDocumentSort,
    val direction: StaffDocumentDirection,
    val limit: Int,
    val value: String,
    val id: String,
)

internal object StaffDocumentCursorCodec {
    private val json = Json

    fun encode(
        value: String,
        id: String,
        query: StaffDocumentPageQuery,
    ): String =
        Base64
            .getUrlEncoder()
            .withoutPadding()
            .encodeToString(
                json
                    .encodeToString(
                        StaffDocumentCursorEnvelope(
                            version = 1,
                            courseId = query.courseId,
                            ownerUserId = query.ownerUserId,
                            studentId = query.studentId,
                            hasContent = query.hasContent,
                            sort = query.sort,
                            direction = query.direction,
                            limit = query.limit,
                            value = value,
                            id = id,
                        ),
                    ).toByteArray(StandardCharsets.UTF_8),
            )

    fun decode(query: StaffDocumentPageQuery): StaffDocumentCursor? {
        val cursor = query.cursor ?: return null
        validateInput(cursor.length <= MAX_DOCUMENT_CURSOR_CHARS) { "invalid document cursor" }
        val envelope =
            runCatching {
                json.decodeFromString<StaffDocumentCursorEnvelope>(
                    String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8),
                )
            }.getOrNull()
        validateInput(
            envelope != null &&
                envelope.version == 1 &&
                envelope.courseId == query.courseId &&
                envelope.ownerUserId == query.ownerUserId &&
                envelope.studentId == query.studentId &&
                envelope.hasContent == query.hasContent &&
                envelope.sort == query.sort &&
                envelope.direction == query.direction &&
                envelope.limit == query.limit &&
                HanamiIds.isValid(envelope.id) &&
                envelope.value.isValidCursorValue(query.sort),
        ) {
            "invalid document cursor"
        }
        return StaffDocumentCursor(requireNotNull(envelope).value, envelope.id)
    }

    private fun String.isValidCursorValue(sort: StaffDocumentSort): Boolean =
        when (sort) {
            StaffDocumentSort.MODIFIED -> toLongOrNull()?.let { it >= 0 } == true
            StaffDocumentSort.TITLE -> length <= MAX_DOCUMENT_TITLE_CHARS
            StaffDocumentSort.COMMENTS -> toIntOrNull()?.let { it >= 0 } == true
        }
}

@Serializable
data class StudentDocumentSummary(
    val id: String,
    val title: String,
    val commentCount: Int,
    val updatedAtMillis: Long,
)

@Serializable
data class StudentDocumentPage(
    val items: List<StudentDocumentSummary>,
    val nextCursor: String?,
)

internal data class StudentDocumentCursor(
    val updatedAtMillis: Long,
    val id: String,
) {
    fun encode(): String = "$updatedAtMillis:$id"

    companion object {
        fun parse(value: String?): StudentDocumentCursor? {
            if (value == null) return null
            validateInput(value.length <= MAX_STUDENT_DOCUMENT_CURSOR_CHARS) {
                "invalid student document cursor"
            }
            val parts = value.split(':', limit = 2)
            val updatedAtMillis = parts.firstOrNull()?.toLongOrNull()
            val id = parts.getOrNull(1)
            validateInput(
                parts.size == 2 &&
                    updatedAtMillis != null &&
                    updatedAtMillis in 0..JAVASCRIPT_MAX_SAFE_INTEGER &&
                    id != null &&
                    HanamiIds.isValid(id),
            ) {
                "invalid student document cursor"
            }
            return StudentDocumentCursor(requireNotNull(updatedAtMillis), requireNotNull(id))
        }
    }
}
