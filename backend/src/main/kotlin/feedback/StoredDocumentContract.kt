package fi.aalto.cs.hanami.feedback

import fi.aalto.cs.hanami.grading.FileAnnotation
import fi.aalto.cs.hanami.grading.FileAnnotationDraft
import fi.aalto.cs.hanami.grading.StudentAnnotationView
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Stored feedback document returned to staff, including server-owned fields. */
@Serializable
data class StoredDocumentContract(
    val encoding: StoredDocumentEncoding,
    val studentId: String,
    val title: String,
    val sharedWithStudent: Boolean = false,
    val blocks: List<StoredDocumentBlock>,
    val fileAnnotations: Map<String, List<FileAnnotation>>,
)

/** Feedback document accepted from clients. The server adds author identities. */
@Serializable
data class StoredDocumentDraft(
    val encoding: StoredDocumentEncoding,
    val studentId: String,
    val title: String,
    val sharedWithStudent: Boolean = false,
    val blocks: List<StoredDocumentDraftBlock>,
    val fileAnnotations: Map<String, List<FileAnnotationDraft>>,
)

/** Feedback document returned to students. It omits staff-only data and author identities. */
@Serializable
data class StudentStoredDocumentContract(
    val encoding: StoredDocumentEncoding,
    val studentId: String,
    val title: String,
    val sharedWithStudent: Boolean,
    val blocks: List<StudentStoredDocumentBlock>,
    val fileAnnotations: Map<String, List<StudentAnnotationView>>,
)

@Serializable
enum class StoredDocumentEncoding {
    @SerialName(STORED_DOCUMENT_ENCODING)
    HANAMI_MARKDOWN,
}

@Serializable
sealed interface StoredDocumentBlock {
    val id: String
}

@Serializable
@SerialName("file")
data class StoredFileBlock(
    override val id: String,
    val ref: StoredFileReference,
) : StoredDocumentBlock

@Serializable
@SerialName("comment")
data class StoredCommentBlock(
    override val id: String,
    val content: String,
    val staffOnly: Boolean = false,
    val authorUserId: Long? = null,
) : StoredDocumentBlock

@Serializable
sealed interface StoredDocumentDraftBlock {
    val id: String
}

@Serializable
@SerialName("file")
data class StoredFileBlockDraft(
    override val id: String,
    val ref: StoredFileReference,
) : StoredDocumentDraftBlock

@Serializable
@SerialName("comment")
data class StoredCommentBlockDraft(
    override val id: String,
    val content: String,
    val staffOnly: Boolean = false,
) : StoredDocumentDraftBlock

@Serializable
sealed interface StudentStoredDocumentBlock {
    val id: String
}

@Serializable
@SerialName("file")
data class StudentStoredFileBlock(
    override val id: String,
    val ref: StoredFileReference,
) : StudentStoredDocumentBlock

@Serializable
@SerialName("comment")
data class StudentStoredCommentBlock(
    override val id: String,
    val content: String,
) : StudentStoredDocumentBlock

@Serializable
data class StoredFileReference(
    val weekId: Long,
    val module: String,
    val filename: String,
    val exerciseId: Long,
    val submissionId: Long,
)

internal const val STORED_DOCUMENT_ENCODING = "hanami-markdown"
