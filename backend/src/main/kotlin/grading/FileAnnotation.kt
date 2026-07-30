package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.ids.HanamiIds
import fi.aalto.cs.hanami.validation.isJavaScriptSafePositiveInteger
import fi.aalto.cs.hanami.validation.validateInput
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.Serializable

@Serializable
data class AnnotationRegion(
    val startLine: Int,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val startColumn: Int? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val endLine: Int? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val endColumn: Int? = null,
) {
    val resolvedEndLine: Int get() = endLine ?: startLine

    fun validate() {
        validateInput(startLine > 0) {
            "annotation start line must be positive"
        }
        validateInput(startColumn?.let { it > 0 } != false && endColumn?.let { it > 0 } != false) {
            "annotation columns must be positive"
        }
        validateInput(resolvedEndLine >= startLine) {
            "annotation end line must not precede its start line"
        }
        if (resolvedEndLine == startLine && endColumn != null) {
            validateInput(endColumn > (startColumn ?: 1)) {
                "annotation end column must follow its start column"
            }
        }
    }
}

/**
 * Annotation stored in Hanami assessments and feedback documents.
 *
 * The enclosing map identifies the file. Renderers derive syntax highlighting, while SARIF is used
 * only for imports and exports.
 */
@Serializable
data class FileAnnotation(
    val id: String,
    val region: AnnotationRegion,
    val markdown: String,
    val tone: String,
    val staffOnly: Boolean,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val categoryId: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val phraseId: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val authorUserId: Long? = null,
) {
    fun validate(): String {
        validateInput(HanamiIds.isValid(id)) {
            "annotation id must be a generated Hanami id"
        }
        region.validate()
        validateInput(tone in ANNOTATION_TONES) {
            "annotation tone must be supported"
        }
        validateInput(categoryId?.let(HanamiIds::isValid) != false) {
            "annotation category id must be a generated Hanami id"
        }
        validateInput(phraseId?.let(HanamiIds::isValid) != false) {
            "annotation phrase id must be a generated Hanami id"
        }
        validateInput(authorUserId?.isJavaScriptSafePositiveInteger() != false) {
            "annotation author user id must be a positive safe integer"
        }
        return id
    }

    fun withAuthor(author: Long?): FileAnnotation {
        require(author == null || author.isJavaScriptSafePositiveInteger()) {
            "annotation author user id must be a positive safe integer"
        }
        return copy(authorUserId = author)
    }
}

/** Annotation data accepted from clients. The server supplies the grader identity. */
@Serializable
data class FileAnnotationDraft(
    val id: String,
    val region: AnnotationRegion,
    val markdown: String,
    val tone: String,
    val staffOnly: Boolean,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val categoryId: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val phraseId: String? = null,
) {
    fun toFileAnnotation(authorUserId: Long? = null): FileAnnotation =
        FileAnnotation(
            id = id,
            region = region,
            markdown = markdown,
            tone = tone,
            staffOnly = staffOnly,
            categoryId = categoryId,
            phraseId = phraseId,
            authorUserId = authorUserId,
        )
}

/**
 * Bounded source excerpt captured with an assessment annotation.
 *
 * The excerpt contains plain source text. Renderers derive highlighted tokens and theme colors
 * from it.
 */
@Serializable
data class SourceExcerpt(
    val firstLine: Int,
    val text: String,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val sourceLanguage: String? = null,
    val truncatedBefore: Boolean = false,
    val truncatedAfter: Boolean = false,
) {
    val lineCount: Int get() = text.count { it == '\n' } + 1
    val lastLine: Long get() = firstLine.toLong() + lineCount - 1

    fun validate() {
        validateInput(firstLine > 0) {
            "source excerpt first line must be positive"
        }
        validateInput(text.isNotEmpty() && text.length <= MAX_STORED_CHARS) {
            "source excerpt text must contain 1..$MAX_STORED_CHARS characters"
        }
        validateInput(lineCount <= MAX_STORED_LINES) {
            "source excerpt must not exceed $MAX_STORED_LINES lines"
        }
        validateInput(
            sourceLanguage?.let {
                it.length <= MAX_SOURCE_LANGUAGE_CHARS && SOURCE_LANGUAGE.matches(it)
            } != false,
        ) {
            "source excerpt language is invalid"
        }
    }

    fun covers(region: AnnotationRegion): Boolean {
        val endLine = region.resolvedEndLine
        if (region.startLine.toLong() !in firstLine.toLong()..lastLine || endLine.toLong() !in firstLine.toLong()..lastLine) {
            return false
        }
        val lines = text.split('\n')
        val startText = lines[region.startLine - firstLine]
        val endText = lines[endLine - firstLine]
        if ((region.startColumn ?: 1) > startText.length + 1) return false
        if (region.endColumn?.let { it > endText.length + 1 } == true) return false
        return true
    }

    companion object {
        /** Limits for one excerpt. The complete encoded assessment is also limited to 1.9 MiB. */
        const val MAX_STORED_CHARS = 100_000
        const val MAX_STORED_LINES = 10_000
        const val MAX_SOURCE_LANGUAGE_CHARS = 64
        const val SOURCE_LANGUAGE_PATTERN = "[A-Za-z0-9][A-Za-z0-9_+.#-]*"

        private val SOURCE_LANGUAGE = Regex(SOURCE_LANGUAGE_PATTERN)
    }
}

val ANNOTATION_TONES = setOf("good", "info", "note", "improve")
