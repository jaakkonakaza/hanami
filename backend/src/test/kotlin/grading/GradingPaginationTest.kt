package fi.aalto.cs.hanami.grading

import kotlin.test.Test
import kotlin.test.assertNotEquals

class GradingPaginationTest {
    @Test
    fun `query fingerprint distinguishes delimiters inside dimensions`() {
        val first = gradingQueryFingerprint("a", "b\u0000c")
        val second = gradingQueryFingerprint("a\u0000b", "c")

        assertNotEquals(first, second)
    }
}
