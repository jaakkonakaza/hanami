package fi.aalto.cs.hanami.submissions

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SubmissionContentResponseBudgetTest {
    @Test
    fun `exact response limit stays inline and one byte less demotes the largest preview`() {
        val response =
            response(
                files =
                    listOf(
                        inlineFile("large.txt", 800),
                        inlineFile("small.txt", 200),
                    ),
            )
        val exactBytes = response.encodedBytes()

        assertSame(response, fitSubmissionContentResponse(response, exactBytes))
        val fitted = fitSubmissionContentResponse(response, exactBytes - 1)

        assertEquals(SubmissionFilePreview.DOWNLOAD_ONLY, fitted.files[0].preview)
        assertNull(fitted.files[0].contentBase64)
        assertEquals(SubmissionFilePreviewReason.TOO_LARGE, fitted.files[0].previewReason)
        assertEquals(SubmissionFilePreview.INLINE, fitted.files[1].preview)
        assertTrue(fitted.encodedBytes() <= exactBytes - 1)
    }

    @Test
    fun `metadata that cannot fit without previews is rejected`() {
        val response = response(feedbackHtml = "x".repeat(1_000), files = emptyList())

        assertFailsWith<InvalidSubmissionContentException> {
            fitSubmissionContentResponse(response, 100)
        }
    }

    @Test
    fun `backend ceiling remains below the frontend submission transport limit`() {
        assertTrue(MAX_SUBMISSION_CONTENT_RESPONSE_BYTES < 25 * 1024 * 1024)
    }

    private fun inlineFile(
        filename: String,
        encodedChars: Int,
    ) = SubmissionFileContent(
        filename = filename,
        preview = SubmissionFilePreview.INLINE,
        contentBase64 = "a".repeat(encodedChars),
        unchangedLines = listOf(1, 2),
        matchesTemplate = true,
    )

    private fun response(
        feedbackHtml: String = "",
        files: List<SubmissionFileContent>,
    ) = SubmissionContentResponse(
        id = 1,
        exerciseId = 2,
        maxPoints = 10,
        status = "ready",
        grade = 8,
        submittedAt = null,
        submitterIds = listOf(3),
        htmlUrl = "https://aplus.test/submissions/1",
        feedbackHtml = feedbackHtml,
        tags = emptyList(),
        files = files,
    )
}
