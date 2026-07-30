package fi.aalto.cs.hanami.submissions

import fi.aalto.cs.hanami.encoding.internalJsonResponseBytes

const val MAX_SUBMISSION_CONTENT_RESPONSE_BYTES = 24 * 1024 * 1024

internal fun fitSubmissionContentResponse(
    response: SubmissionContentResponse,
    maxBytes: Int = MAX_SUBMISSION_CONTENT_RESPONSE_BYTES,
): SubmissionContentResponse {
    require(maxBytes > 0) { "submission response limit must be positive" }
    val initialBytes = response.encodedBytes()
    if (initialBytes <= maxBytes) return response

    val files = response.files.toMutableList()
    var estimatedBytes = initialBytes
    val inlineFiles =
        files.indices
            .filter { files[it].contentBase64 != null }
            .sortedWith(
                compareByDescending<Int> { files[it].contentBase64?.length ?: 0 }
                    .thenBy { it },
            )
    for (index in inlineFiles) {
        val original = files[index]
        val demoted =
            original.copy(
                preview = SubmissionFilePreview.DOWNLOAD_ONLY,
                contentBase64 = null,
                previewReason = SubmissionFilePreviewReason.TOO_LARGE,
                unchangedLines = emptyList(),
                matchesTemplate = false,
            )
        estimatedBytes -= original.encodedBytes() - demoted.encodedBytes()
        files[index] = demoted
        if (estimatedBytes <= maxBytes) {
            val fitted = response.copy(files = files)
            if (fitted.encodedBytes() <= maxBytes) return fitted
        }
    }
    throw InvalidSubmissionContentException("submission response metadata is too large")
}

internal fun SubmissionContentResponse.encodedBytes(): Int = internalJsonResponseBytes(SubmissionContentResponse.serializer(), this)

private fun SubmissionFileContent.encodedBytes(): Int = internalJsonResponseBytes(SubmissionFileContent.serializer(), this)
