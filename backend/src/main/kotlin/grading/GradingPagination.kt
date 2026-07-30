package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.encoding.LengthPrefixedFields
import fi.aalto.cs.hanami.validation.JAVASCRIPT_MAX_SAFE_INTEGER
import fi.aalto.cs.hanami.validation.validateInput
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64

const val DEFAULT_GRADING_PAGE_SIZE = 50
const val MAX_GRADING_PAGE_SIZE = 100
const val MAX_GRADING_QUERY_ENTRIES = 10_000
const val MAX_GRADING_SEARCH_CHARS = 200
const val MAX_GRADING_CURSOR_CHARS = 512

internal data class GradingPageBinding(
    val scope: String,
    val courseId: Long,
    val exerciseId: Long? = null,
    val filter: String? = null,
    val limit: Int,
)

internal data class GradingPageCursor(
    val primary: Long,
    val secondary: Long = 0,
)

@Serializable
private data class GradingCursorEnvelope(
    val version: Int,
    val scope: String,
    val courseId: Long,
    val exerciseId: Long?,
    val filter: String?,
    val limit: Int,
    val primary: Long,
    val secondary: Long,
)

internal object GradingCursorCodec {
    private val json = Json

    fun encode(
        cursor: GradingPageCursor,
        binding: GradingPageBinding,
    ): String {
        validateCursor(cursor)
        return Base64
            .getUrlEncoder()
            .withoutPadding()
            .encodeToString(
                json
                    .encodeToString(
                        GradingCursorEnvelope(
                            version = 1,
                            scope = binding.scope,
                            courseId = binding.courseId,
                            exerciseId = binding.exerciseId,
                            filter = binding.filter,
                            limit = binding.limit,
                            primary = cursor.primary,
                            secondary = cursor.secondary,
                        ),
                    ).toByteArray(StandardCharsets.UTF_8),
            )
    }

    fun decode(
        raw: String?,
        binding: GradingPageBinding,
    ): GradingPageCursor? {
        raw ?: return null
        validateInput(raw.length <= MAX_GRADING_CURSOR_CHARS) { "invalid grading cursor" }
        val envelope =
            runCatching {
                json.decodeFromString<GradingCursorEnvelope>(
                    String(Base64.getUrlDecoder().decode(raw), StandardCharsets.UTF_8),
                )
            }.getOrNull()
        validateInput(
            envelope != null &&
                envelope.version == 1 &&
                envelope.scope == binding.scope &&
                envelope.courseId == binding.courseId &&
                envelope.exerciseId == binding.exerciseId &&
                envelope.filter == binding.filter &&
                envelope.limit == binding.limit,
        ) {
            "invalid grading cursor"
        }
        return GradingPageCursor(
            primary = requireNotNull(envelope).primary,
            secondary = envelope.secondary,
        ).also(::validateCursor)
    }

    private fun validateCursor(cursor: GradingPageCursor) {
        validateInput(
            cursor.primary in 1..JAVASCRIPT_MAX_SAFE_INTEGER &&
                cursor.secondary in 0..JAVASCRIPT_MAX_SAFE_INTEGER,
        ) {
            "invalid grading cursor"
        }
    }
}

internal fun validateGradingPageLimit(limit: Int) {
    validateInput(limit in 1..MAX_GRADING_PAGE_SIZE) {
        "grading page limit must be between 1 and $MAX_GRADING_PAGE_SIZE"
    }
}

internal fun requireGradingCursorProgress(
    previous: Long?,
    next: Long?,
    operation: String,
) {
    check(next == null || previous == null || next > previous) {
        "$operation returned a non-advancing cursor"
    }
}

internal fun gradingQueryFingerprint(vararg dimensions: String): String {
    val digest =
        MessageDigest
            .getInstance("SHA-256")
            .digest(
                LengthPrefixedFields.encodeUtf8(
                    GRADING_QUERY_FINGERPRINT_DOMAIN,
                    *dimensions,
                ),
            )
    return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
}

private const val GRADING_QUERY_FINGERPRINT_DOMAIN = "grading-query-fingerprint/v1"
