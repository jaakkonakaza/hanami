package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.feedback.markShared
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

class FeedbackMarkSharedTest {
    @Test
    fun `marking a document shared rewrites the flag and keeps other fields`() {
        assertEquals(
            """{"title":"Week 1","sharedWithStudent":true}""",
            markShared("""{"title":"Week 1","sharedWithStudent":false}"""),
        )
    }

    @Test
    fun `invalid stored JSON raises a sanitized error without document content`() {
        val secret = "grade: fail, plagiarism suspected"
        val error =
            assertFailsWith<IllegalStateException> {
                markShared("""{"title":"$secret" corrupt""")
            }
        assertEquals("stored document is not valid JSON", error.message)
        assertNull(error.cause, "the parse failure embeds document content and must not travel along")
        var current: Throwable? = error
        while (current != null) {
            assertFalse(secret in current.message.orEmpty())
            assertFalse("corrupt" in current.message.orEmpty())
            current = current.cause
        }
    }
}
