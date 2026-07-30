package fi.aalto.cs.hanami.feedback

import fi.aalto.cs.hanami.grading.studentAnnotationView
import kotlinx.serialization.json.Json

/** Projects the stored staff document onto the student-visible allowlist. */
internal object DocumentVisibility {
    private val documentJson = Json

    fun projectForStudent(content: String): StudentStoredDocumentContract {
        val document =
            runCatching { documentJson.decodeFromString<StoredDocumentContract>(content) }
                .getOrElse { error -> throw IllegalStateException("stored document is invalid", error) }
        return StudentStoredDocumentContract(
            encoding = document.encoding,
            studentId = document.studentId,
            title = document.title,
            sharedWithStudent = document.sharedWithStudent,
            blocks =
                document.blocks.mapNotNull { block ->
                    when (block) {
                        is StoredFileBlock -> {
                            StudentStoredFileBlock(
                                id = block.id,
                                ref = block.ref,
                            )
                        }

                        is StoredCommentBlock -> {
                            block
                                .takeUnless(StoredCommentBlock::staffOnly)
                                ?.let {
                                    StudentStoredCommentBlock(
                                        id = it.id,
                                        content = it.content,
                                    )
                                }
                        }
                    }
                },
            fileAnnotations =
                document.fileAnnotations
                    .mapValues { (_, annotations) ->
                        annotations
                            .filterNot { annotation -> annotation.staffOnly }
                            .map { annotation -> annotation.studentAnnotationView() }
                    }.filterValues { it.isNotEmpty() },
        )
    }
}
