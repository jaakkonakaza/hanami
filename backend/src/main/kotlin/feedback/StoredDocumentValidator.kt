package fi.aalto.cs.hanami.feedback

import fi.aalto.cs.hanami.ids.HanamiIds
import fi.aalto.cs.hanami.validation.FileAnnotationLocationInvariant
import fi.aalto.cs.hanami.validation.InputValidationException
import fi.aalto.cs.hanami.validation.validateInput
import kotlinx.serialization.json.Json

internal object StoredDocumentValidator {
    private val documentJson = Json

    fun validate(
        content: String,
        studentId: Long,
    ): StoredDocumentDraft =
        try {
            val document = documentJson.decodeFromString<StoredDocumentDraft>(content)
            document.validate(studentId)
            document
        } catch (error: InputValidationException) {
            throw error
        } catch (error: IllegalArgumentException) {
            throw InputValidationException(error.message ?: "invalid document", error)
        }

    private fun StoredDocumentDraft.validate(studentId: Long) {
        validateInput(this.studentId.toLongOrNull() == studentId) {
            "document student does not match the route"
        }
        validateInput(title.length <= MAX_DOCUMENT_TITLE_CHARS) {
            "document title must not exceed $MAX_DOCUMENT_TITLE_CHARS characters"
        }
        val commentCount =
            blocks.count { it is StoredCommentBlockDraft }.toLong() +
                fileAnnotations.values.sumOf { it.size.toLong() }
        validateInput(commentCount <= MAX_DOCUMENT_COMMENT_COUNT) {
            "document must not contain more than $MAX_DOCUMENT_COMMENT_COUNT comments and annotations"
        }

        val contentIds = mutableSetOf<String>()
        val fileKeys = mutableSetOf<String>()
        blocks.forEach { block ->
            validateInput(HanamiIds.isValid(block.id)) {
                "document block id must be a generated Hanami id"
            }
            validateInput(contentIds.add(block.id)) {
                "document contains duplicate content ids"
            }
            if (block is StoredFileBlockDraft) {
                validateInput(fileKeys.add(block.ref.canonicalFileKey())) {
                    "document contains duplicate file blocks"
                }
            }
        }

        for ((fileKey, annotations) in fileAnnotations) {
            FileAnnotationLocationInvariant.validateFileKey(fileKey)
            annotations.forEach { draft ->
                val annotation = draft.toFileAnnotation()
                annotation.validate()
                validateInput(contentIds.add(annotation.id)) {
                    "document contains duplicate content ids"
                }
            }
        }
    }

    private fun StoredFileReference.canonicalFileKey(): String =
        FileAnnotationLocationInvariant.canonicalFileKey(
            weekId = weekId,
            module = module,
            filename = filename,
            exerciseId = exerciseId,
            submissionId = submissionId,
        )
}
