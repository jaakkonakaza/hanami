package fi.aalto.cs.hanami.codequestions

import fi.aalto.cs.hanami.ids.HanamiIds
import fi.aalto.cs.hanami.validation.JAVASCRIPT_MAX_SAFE_INTEGER
import fi.aalto.cs.hanami.validation.validateInput
import java.nio.charset.StandardCharsets
import java.util.Base64

private val supportedCodeQuestionControlCharacters = setOf('\t', '\n', '\r', '\u000C')
private val codeQuestionAnnotationId = Regex(HanamiIds.PATTERN)

internal fun validateCodeQuestionTitle(value: String): String =
    value.trim().also {
        validateInput(it.isNotEmpty() && it.length <= CodeQuestionLimits.MAX_TITLE_CHARS) {
            "title must contain 1 to ${CodeQuestionLimits.MAX_TITLE_CHARS} characters"
        }
        validateInput(it.none(::isUnsafeInlineTextCharacter)) {
            "title contains unsupported control characters"
        }
    }

internal fun validateUploadedCodeQuestionFiles(files: List<UploadedCodeQuestionFile>): Long {
    validateInput(files.isNotEmpty()) { "files are required" }
    validateInput(files.size <= CodeQuestionLimits.MAX_FILES_PER_REQUEST) { "too many files" }
    validateInput(files.map { it.path }.toSet().size == files.size) { "file paths must be unique" }
    files.forEach { file ->
        validateInput(file.byteSize in 0..CodeQuestionLimits.MAX_FILE_BYTES) {
            "file byte size is invalid"
        }
        validateInput(file.lineLengths.size <= CodeQuestionLimits.MAX_LINES_PER_FILE) {
            "file has too many lines"
        }
        validateInput(file.lineLengths.all { it in 0..CodeQuestionLimits.MAX_LINE_CHARS }) {
            "file contains an excessively long line"
        }
    }
    return files.sumOf { it.byteSize.toLong() }.also { fileBytes ->
        validateInput(fileBytes <= CodeQuestionLimits.MAX_ACTIVE_BYTES_PER_STUDENT) {
            "uploaded files exceed the active content quota"
        }
    }
}

internal fun validateCodeQuestions(questions: List<CodeQuestionAnnotation>): Long {
    validateInput(questions.size <= CodeQuestionLimits.MAX_QUESTIONS_PER_REQUEST) {
        "too many questions"
    }
    validateInput(questions.map { it.id }.toSet().size == questions.size) {
        "question ids must be unique"
    }
    val bytes = questionBytes(questions)
    validateInput(bytes <= CodeQuestionLimits.MAX_QUESTION_BYTES_PER_REQUEST) {
        "questions exceed the request byte limit"
    }
    questions.forEach { question ->
        validateInput(question.id.matches(codeQuestionAnnotationId)) {
            "invalid question id"
        }
        validateInput(
            question.markdown.isNotBlank() &&
                question.markdown.length <= CodeQuestionLimits.MAX_QUESTION_CHARS,
        ) {
            "question markdown must contain 1 to ${CodeQuestionLimits.MAX_QUESTION_CHARS} characters"
        }
        validateInput(question.markdown.none(::isUnsafeMultilineTextCharacter)) {
            "question markdown contains unsupported control characters"
        }
        val region = question.region
        validateInput(region.startLine > 0) { "question startLine must be positive" }
        val endLine = region.endLine ?: region.startLine
        validateInput(endLine >= region.startLine) {
            "question region is reversed"
        }
        validateInput(endLine - region.startLine + 1 <= CodeQuestionLimits.MAX_ANNOTATION_LINE_SPAN) {
            "question region spans too many lines"
        }
        listOfNotNull(region.startColumn, region.endColumn).forEach {
            validateInput(it > 0) { "question columns must be positive" }
        }
        if (endLine == region.startLine && region.startColumn != null && region.endColumn != null) {
            validateInput(region.endColumn >= region.startColumn) {
                "question region is reversed"
            }
        }
    }
    return bytes
}

internal fun validateCodeQuestionFiles(
    questions: List<CodeQuestionAnnotation>,
    files: Map<String, List<Int>>,
) {
    var renderedLines = 0L
    var renderedCharacters = 0L
    questions.forEach { question ->
        val lineLengths = files[question.fileId]
        validateInput(lineLengths != null) { "question references an unknown file" }
        val lengths = requireNotNull(lineLengths)
        val endLine = question.region.endLine ?: question.region.startLine
        validateInput(endLine <= lengths.size) {
            "question region is outside the file"
        }
        question.region.startColumn?.let { column ->
            validateInput(column <= lengths[question.region.startLine - 1] + 1) {
                "question startColumn is outside the line"
            }
        }
        question.region.endColumn?.let { column ->
            validateInput(column <= lengths[endLine - 1] + 1) {
                "question endColumn is outside the line"
            }
        }
        renderedLines += endLine - question.region.startLine + 1L
        renderedCharacters +=
            (question.region.startLine..endLine).sumOf { line ->
                maxOf(1, lengths[line - 1]).toLong()
            }
    }
    validateInput(renderedLines <= CodeQuestionLimits.MAX_ANNOTATION_RENDER_LINES_PER_REQUEST) {
        "questions cover too many rendered lines"
    }
    validateInput(renderedCharacters <= CodeQuestionLimits.MAX_ANNOTATION_RENDER_CHARS_PER_REQUEST) {
        "questions cover too much rendered source"
    }
}

internal fun questionBytes(questions: List<CodeQuestionAnnotation>): Long = questions.sumOf { questionBytes(it.id, it.fileId, it.markdown) }

internal fun questionBytes(
    id: String,
    fileId: String,
    markdown: String,
): Long =
    id
        .toByteArray(StandardCharsets.UTF_8)
        .size
        .toLong() +
        fileId.toByteArray(StandardCharsets.UTF_8).size +
        markdown.toByteArray(StandardCharsets.UTF_8).size +
        32

internal fun codeQuestionLineLengths(content: String): List<Int> = content.split('\n').map { line -> line.removeSuffix("\r").length }

internal fun encodeCodeQuestionLineLengths(lineLengths: List<Int>): String = lineLengths.joinToString(",")

internal fun decodeCodeQuestionLineLengths(encoded: String): List<Int> =
    if (encoded.isEmpty()) {
        emptyList()
    } else {
        encoded.split(',').map(String::toInt)
    }

internal fun isUnsafeInlineTextCharacter(character: Char): Boolean = character.isISOControl() || isBidiControl(character)

internal fun isUnsafeMultilineTextCharacter(character: Char): Boolean =
    (character.isISOControl() && character !in supportedCodeQuestionControlCharacters) ||
        isBidiControl(character)

internal fun isBidiControl(character: Char): Boolean =
    character in '\u202A'..'\u202E' ||
        character in '\u2066'..'\u2069' ||
        character == '\u200E' ||
        character == '\u200F' ||
        character == '\u061C'

internal fun codeQuestionExpiry(
    createdAtMillis: Long,
    retentionDays: Int,
): Long =
    Math
        .addExact(createdAtMillis, Math.multiplyExact(retentionDays.toLong(), 86_400_000L))
        .also { expiry ->
            check(expiry <= JAVASCRIPT_MAX_SAFE_INTEGER) {
                "code question expiry exceeds the JSON integer range"
            }
        }

internal object CodeQuestionCursorCodec {
    fun encode(
        value: String,
        id: String,
        sort: CodeQuestionSort,
        search: String,
    ): String {
        val encodedSearch =
            Base64
                .getUrlEncoder()
                .withoutPadding()
                .encodeToString(search.toByteArray(StandardCharsets.UTF_8))
        val encodedValue =
            Base64
                .getUrlEncoder()
                .withoutPadding()
                .encodeToString(value.toByteArray(StandardCharsets.UTF_8))
        return "${sort.key.name.lowercase()}.${sort.direction.name.lowercase()}.$encodedSearch.$encodedValue.$id"
    }

    fun decode(
        value: String,
        sort: CodeQuestionSort,
        search: String,
    ): Pair<String, String> {
        validateInput(value.length <= CodeQuestionLimits.MAX_CURSOR_CHARS) {
            "invalid cursor"
        }
        val parts = value.split('.', limit = 5)
        val id = parts.getOrNull(4)
        val decodedSearch =
            runCatching {
                String(
                    Base64
                        .getUrlDecoder()
                        .decode(parts.getOrNull(2) ?: error("missing cursor value")),
                    StandardCharsets.UTF_8,
                )
            }.getOrNull()
        val decodedValue =
            runCatching {
                String(
                    Base64
                        .getUrlDecoder()
                        .decode(parts.getOrNull(3) ?: error("missing cursor value")),
                    StandardCharsets.UTF_8,
                )
            }.getOrNull()
        validateInput(
            parts.getOrNull(0) == sort.key.name.lowercase() &&
                parts.getOrNull(1) == sort.direction.name.lowercase() &&
                decodedSearch == search &&
                decodedValue != null &&
                id != null &&
                HanamiIds.isValid(id),
        ) {
            "invalid cursor"
        }
        return requireNotNull(decodedValue) to requireNotNull(id)
    }
}
