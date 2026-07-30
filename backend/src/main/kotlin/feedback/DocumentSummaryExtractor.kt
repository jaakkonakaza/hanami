package fi.aalto.cs.hanami.feedback

import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory

internal object DocumentSummaryExtractor {
    private val documentJson = Json

    fun isShared(content: String): Boolean =
        runCatching { documentJson.decodeFromString<StoredDocumentContract>(content).sharedWithStudent }
            .getOrDefault(false)

    fun summarize(
        id: String,
        content: String,
    ): StoredDocumentSummary {
        val document =
            runCatching { documentJson.decodeFromString<StoredDocumentContract>(content) }.getOrElse {
                logger.warn("Summarizing document {} failed: stored content is invalid", id)
                null
            }
        val annotations =
            document
                ?.fileAnnotations
                ?.values
                ?.flatten()
                .orEmpty()
        val annotationCount = annotations.size
        val studentAnnotationCount = annotations.count { !it.staffOnly }
        val blocks = document?.blocks.orEmpty()
        val comments = blocks.filterIsInstance<StoredCommentBlock>()
        val commentCount = annotationCount + comments.size
        val studentCommentCount = studentAnnotationCount + comments.count { !it.staffOnly }
        val title = document?.title.orEmpty()
        return StoredDocumentSummary(
            title = title,
            commentCount = commentCount,
            studentCommentCount = studentCommentCount,
            hasContent = title.isNotEmpty() || commentCount > 0 || blocks.isNotEmpty(),
            sharedWithStudent = document?.sharedWithStudent == true,
        )
    }

    private val logger = LoggerFactory.getLogger(DocumentSummaryExtractor::class.java)
}
