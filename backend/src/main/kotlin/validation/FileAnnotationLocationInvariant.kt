package fi.aalto.cs.hanami.validation

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

internal object FileAnnotationLocationInvariant {
    const val MAX_FILE_KEY_CHARS = 2_048

    data class ParsedFileKey(
        val weekId: Long,
        val module: String,
        val filename: String,
        val exerciseId: Long,
        val submissionId: Long,
    )

    fun validateFileKey(fileKey: String) {
        parseFileKey(fileKey)
    }

    fun parseFileKey(fileKey: String): ParsedFileKey {
        val match = fileKey.takeIf { it.length <= MAX_FILE_KEY_CHARS }?.let(FILE_KEY_PATTERN::matchEntire)
        val weekId = match?.groupValues?.get(1).safePositiveIdOrNull()
        val module = match?.groupValues?.get(2)?.decodeComponentOrNull()
        val filename = match?.groupValues?.get(3)?.decodeComponentOrNull()
        val exerciseId = match?.groupValues?.get(4).safePositiveIdOrNull()
        val submissionId = match?.groupValues?.get(5).safePositiveIdOrNull()
        validateInput(
            match != null &&
                weekId != null &&
                module != null &&
                filename != null &&
                exerciseId != null &&
                submissionId != null,
        ) {
            "annotation file key is invalid"
        }
        return ParsedFileKey(
            weekId = requireNotNull(weekId),
            module = requireNotNull(module),
            filename = requireNotNull(filename),
            exerciseId = requireNotNull(exerciseId),
            submissionId = requireNotNull(submissionId),
        )
    }

    fun canonicalFileKey(
        weekId: Long,
        module: String,
        filename: String,
        exerciseId: Long,
        submissionId: Long,
    ): String {
        val encodedModule = module.encodeComponentOrNull()
        val encodedFilename = filename.encodeComponentOrNull()
        validateInput(
            listOf(weekId, exerciseId, submissionId).all(::isSafePositiveId) &&
                encodedModule != null &&
                encodedFilename != null,
        ) {
            "file reference is invalid"
        }
        val fileKey = "$weekId/${requireNotNull(encodedModule)}/${requireNotNull(encodedFilename)}@$exerciseId:$submissionId"
        validateInput(fileKey.length <= MAX_FILE_KEY_CHARS) {
            "file reference is invalid"
        }
        return fileKey
    }

    private fun String?.safePositiveIdOrNull(): Long? {
        if (this == null || !matches(POSITIVE_INTEGER)) return null
        return toLongOrNull()?.takeIf(::isSafePositiveId)
    }

    private fun isSafePositiveId(value: Long): Boolean = value in 1..JAVASCRIPT_MAX_SAFE_INTEGER

    private fun String.encodeComponentOrNull(): String? {
        if (!isSafePath()) return null
        val bytes =
            runCatching {
                val encoded =
                    StandardCharsets.UTF_8
                        .newEncoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .encode(CharBuffer.wrap(this))
                ByteArray(encoded.remaining()).also(encoded::get)
            }.getOrNull() ?: return null
        return buildString(bytes.size) {
            bytes.forEach { byte ->
                val value = byte.toInt() and 0xff
                if (value.isUnreservedAscii()) {
                    append(value.toChar())
                } else {
                    append('%')
                    append(HEX_DIGITS[value ushr 4])
                    append(HEX_DIGITS[value and 0x0f])
                }
            }
        }
    }

    private fun String.decodeComponentOrNull(): String? {
        if (!ENCODED_COMPONENT_PATTERN.matches(this)) return null
        val bytes = ByteArrayOutputStream(length)
        var index = 0
        while (index < length) {
            if (this[index] == '%') {
                bytes.write(substring(index + 1, index + 3).toInt(16))
                index += 3
            } else {
                bytes.write(this[index].code)
                index += 1
            }
        }
        val decoded =
            runCatching {
                StandardCharsets.UTF_8
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes.toByteArray()))
                    .toString()
            }.getOrNull() ?: return null
        return decoded.takeIf { decoded.encodeComponentOrNull() == this }
    }

    private fun String.isSafePath(): Boolean = split('/').all { it.isSafePathSegment() }

    private fun String.isSafePathSegment(): Boolean =
        isNotEmpty() &&
            this != "." &&
            this != ".." &&
            none { it == '\\' || it.isISOControl() }

    private fun Int.isUnreservedAscii(): Boolean =
        this in 'a'.code..'z'.code ||
            this in 'A'.code..'Z'.code ||
            this in '0'.code..'9'.code ||
            this == '-'.code ||
            this == '.'.code ||
            this == '_'.code ||
            this == '~'.code

    private const val ENCODED_COMPONENT_SOURCE = "(?:[A-Za-z0-9._~-]|%[0-9A-F]{2})+"
    private const val HEX_DIGITS = "0123456789ABCDEF"
    private val ENCODED_COMPONENT_PATTERN = Regex(ENCODED_COMPONENT_SOURCE)
    private val FILE_KEY_PATTERN =
        Regex(
            "^([1-9][0-9]*)/($ENCODED_COMPONENT_SOURCE)/($ENCODED_COMPONENT_SOURCE)" +
                "@([1-9][0-9]*):([1-9][0-9]*)$",
        )
    private val POSITIVE_INTEGER = Regex("[1-9][0-9]*")
}
