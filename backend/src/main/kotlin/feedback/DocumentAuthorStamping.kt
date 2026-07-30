package fi.aalto.cs.hanami.feedback

import fi.aalto.cs.hanami.grading.FileAnnotationDraft
import fi.aalto.cs.hanami.validation.isJavaScriptSafePositiveInteger
import fi.aalto.cs.hanami.validation.validateInput
import kotlinx.serialization.json.Json

internal const val MAX_STORED_DOCUMENT_BYTES = 1_900_000

internal object DocumentAuthorStamping {
    private val documentJson = Json

    fun stamp(
        draft: StoredDocumentDraft,
        previous: String?,
        editorUserId: Long,
    ): String {
        require(editorUserId.isJavaScriptSafePositiveInteger()) {
            "editor user id must be a positive safe integer"
        }
        val previousDocument =
            previous?.let { stored ->
                runCatching { documentJson.decodeFromString<StoredDocumentContract>(stored) }.getOrNull()
            }
        val knownAuthors = knownAuthors(previousDocument)

        val stored =
            StoredDocumentContract(
                encoding = draft.encoding,
                studentId = draft.studentId,
                title = draft.title,
                sharedWithStudent = draft.sharedWithStudent,
                blocks =
                    draft.blocks.map { block ->
                        when (block) {
                            is StoredFileBlockDraft -> {
                                StoredFileBlock(
                                    id = block.id,
                                    ref = block.ref,
                                )
                            }

                            is StoredCommentBlockDraft -> {
                                StoredCommentBlock(
                                    id = block.id,
                                    content = block.content,
                                    staffOnly = block.staffOnly,
                                    authorUserId = knownAuthors.comments[block.id] ?: editorUserId,
                                )
                            }
                        }
                    },
                fileAnnotations =
                    draft.fileAnnotations.mapValues { (_, annotations) ->
                        annotations.map { annotation ->
                            annotation.toStored(knownAuthors.annotations[annotation.id] ?: editorUserId)
                        }
                    },
            )
        val encoded = documentJson.encodeToString(StoredDocumentContract.serializer(), stored)
        validateInput(encoded.toByteArray().size <= MAX_STORED_DOCUMENT_BYTES) {
            "stored document must not exceed $MAX_STORED_DOCUMENT_BYTES bytes"
        }
        return encoded
    }

    private data class KnownAuthors(
        val comments: Map<String, Long>,
        val annotations: Map<String, Long>,
    )

    private fun knownAuthors(previous: StoredDocumentContract?): KnownAuthors =
        KnownAuthors(
            comments =
                buildMap {
                    previous
                        ?.blocks
                        ?.filterIsInstance<StoredCommentBlock>()
                        ?.forEach { block ->
                            block.authorUserId
                                ?.takeIf(Long::isJavaScriptSafePositiveInteger)
                                ?.let { author -> put(block.id, author) }
                        }
                },
            annotations =
                buildMap {
                    previous
                        ?.fileAnnotations
                        ?.values
                        ?.flatten()
                        ?.forEach { annotation ->
                            annotation.authorUserId
                                ?.takeIf(Long::isJavaScriptSafePositiveInteger)
                                ?.let { author -> put(annotation.id, author) }
                        }
                },
        )

    private fun FileAnnotationDraft.toStored(authorUserId: Long?) = toFileAnnotation(authorUserId)
}
