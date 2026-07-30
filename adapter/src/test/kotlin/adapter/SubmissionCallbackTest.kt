package fi.aalto.cs.hanami.adapter

import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SubmissionCallbackTest {
    private val allowedOrigins = setOf(URI(APLUS_ORIGIN).origin())

    @Test
    fun `the capability is split from the callback URL`() {
        val callback = parse("$CALLBACK_URL?token=$CAPABILITY&lang=en")

        assertEquals(CALLBACK_URL, callback.callbackUrl)
        assertEquals(CAPABILITY, callback.capability)
        assertEquals("$CALLBACK_URL?token=$CAPABILITY&lang=en", callback.requestUrl)
    }

    @Test
    fun `a percent encoded capability is decoded`() {
        val callback = parse("$CALLBACK_URL?token=a%2Bb%3Dc")

        assertEquals("a+b=c", callback.capability)
    }

    @Test
    fun `the rendered callback hides the capability`() {
        val rendered = parse("$CALLBACK_URL?token=$CAPABILITY").toString()

        assertEquals(true, rendered.contains(REDACTED))
        assertEquals(false, rendered.contains(CAPABILITY))
    }

    @Test
    fun `unusable submission URLs are refused`() {
        listOf(
            null,
            "",
            "   ",
            "not a url",
            "ftp://plus.example/api/v2/submissions/1/grader?token=x",
            "$CALLBACK_URL",
            "$CALLBACK_URL?token=",
            "https://user:pass@plus.example/api/v2/submissions/1/grader?token=x",
            "$CALLBACK_URL?token=$CAPABILITY#fragment",
            "$CALLBACK_URL?token=${"x".repeat(SubmissionCallback.MAX_SUBMISSION_URL_CHARS)}",
        ).forEach { candidate ->
            assertFailsWith<AssessException>(candidate.orEmpty()) { parse(candidate) }
        }
    }

    @Test
    fun `a URL outside the configured A+ origins is refused`() {
        listOf(
            "http://backend:8088/api/internal/manual-grading/capabilities?token=$CAPABILITY",
            "http://plus.example/api/v2/submissions/1/grader?token=$CAPABILITY",
            "https://plus.example:8443/api/v2/submissions/1/grader?token=$CAPABILITY",
            "https://plus.example.evil/api/v2/submissions/1/grader?token=$CAPABILITY",
        ).forEach { candidate ->
            assertFailsWith<AssessException>(candidate) { parse(candidate) }
        }
    }

    @Test
    fun `the default port of the configured origin is implied`() {
        val explicit = parse("https://plus.example:443/api/v2/submissions/1/grader?token=$CAPABILITY")

        assertEquals(CAPABILITY, explicit.capability)
    }

    private fun parse(submissionUrl: String?) = SubmissionCallback.parse(submissionUrl, allowedOrigins)
}
