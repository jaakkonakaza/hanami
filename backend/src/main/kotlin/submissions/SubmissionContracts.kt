package fi.aalto.cs.hanami.submissions

import kotlinx.serialization.Serializable

@Serializable
enum class SubmissionFilePreview { INLINE, DOWNLOAD_ONLY }

@Serializable
enum class SubmissionFilePreviewReason { TOO_LARGE, }

@Serializable
enum class SubmissionFileDownloadKind { FILE, ARCHIVE }

@Serializable
data class SubmissionFileContent(
    val filename: String,
    val preview: SubmissionFilePreview,
    val contentBase64: String? = null,
    val downloadUrl: String? = null,
    val downloadKind: SubmissionFileDownloadKind? = null,
    val previewReason: SubmissionFilePreviewReason? = null,
    val unchangedLines: List<Int> = emptyList(),
    val matchesTemplate: Boolean = false,
)

@Serializable
data class SubmissionContentResponse(
    val id: Long,
    val exerciseId: Long,
    val maxPoints: Int,
    val status: String,
    val grade: Int,
    val submittedAt: String?,
    val submitterIds: List<Long>,
    val htmlUrl: String,
    val feedbackHtml: String,
    val tags: List<String>,
    val files: List<SubmissionFileContent>,
)
