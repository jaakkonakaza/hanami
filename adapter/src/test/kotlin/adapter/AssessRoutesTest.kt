package fi.aalto.cs.hanami.adapter

import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.toHttpDate
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.util.date.GMTDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.security.MessageDigest
import java.util.HexFormat
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AssessRoutesTest {
    private val archive = ByteArray(4_096) { index -> (index % 251).toByte() }

    @Test
    fun `the exercise page is embeddable and offers a single archive field`() =
        withAdapter(UpstreamStub()) {
            val response =
                client.get("$ASSESS_PATH?post_url=https://plus.example/course/exercise/&max_points=10") {
                    header(HttpHeaders.Authorization, bearer())
                }

            assertEquals(HttpStatusCode.OK, response.status)
            val page = response.bodyAsText()
            assertContains(page, "<head data-aplus>")
            assertContains(page, """<style data-aplus>""")
            assertContains(page, """<div id="exercise">""")
            assertContains(page, """action="https://plus.example/course/exercise/"""")
            assertEquals(1, Regex("""type="file"""").findAll(page).count())
            assertContains(page, """accept=".zip,application/zip"""")
            assertFalse(page.contains("""name="points""""))
        }

    @Test
    fun `the exercise page is cacheable and answers a repeat fetch with 304`() =
        withAdapter(UpstreamStub()) {
            val response =
                client.get("$ASSESS_PATH?post_url=$APLUS_ORIGIN/course/exercise/") {
                    header(HttpHeaders.Authorization, bearer())
                }

            assertEquals(HttpStatusCode.OK, response.status)
            val lastModified = response.headers[HttpHeaders.LastModified]
            assertEquals(GMTDate(NOW_MILLIS).toHttpDate(), lastModified)
            assertEquals(GMTDate(NOW_MILLIS + 15 * 60 * 1000L).toHttpDate(), response.headers[HttpHeaders.Expires])

            val repeated =
                client.get("$ASSESS_PATH?post_url=$APLUS_ORIGIN/course/exercise/") {
                    header(HttpHeaders.Authorization, bearer())
                    header(HttpHeaders.IfModifiedSince, lastModified!!)
                }

            assertEquals(HttpStatusCode.NotModified, repeated.status)
            assertEquals("", repeated.bodyAsText())
            assertEquals(GMTDate(NOW_MILLIS + 15 * 60 * 1000L).toHttpDate(), repeated.headers[HttpHeaders.Expires])
        }

    @Test
    fun `an exercise page for another origin is refused`() =
        withAdapter(UpstreamStub()) {
            val response =
                client.get("$ASSESS_PATH?post_url=https://evil.example/course/exercise/") {
                    header(HttpHeaders.Authorization, bearer())
                }

            assertFailed(response)
            assertEquals(null, response.headers[HttpHeaders.Expires])
        }

    @Test
    fun `the exercise page requires a signature`() =
        withAdapter(UpstreamStub()) {
            val response = client.get("$ASSESS_PATH?post_url=https://plus.example/course/exercise/")

            assertEquals(HttpStatusCode.Unauthorized, response.status)
            assertEquals("", response.bodyAsText())
        }

    @Test
    fun `a graded submission is registered and answered with the accepted metas`() {
        val upstream = UpstreamStub()
        withAdapter(upstream) {
            val response = postArchive()

            assertEquals(HttpStatusCode.OK, response.status)
            val page = response.bodyAsText()
            assertContains(page, """<meta name="status" content="accepted" />""")
            assertContains(page, """<meta name="wait" content="1" />""")
            assertFalse(page.contains("""name="points""""))
            assertFalse(page.contains(CAPABILITY))
        }

        val registration = upstream.registrations.single()
        assertEquals(REGISTRATION_SECRET, registration.secretHeader)
        val payload = Json.decodeFromString<ManualGradingRegistrationPayload>(registration.body)
        assertEquals("live:$COURSE_ID:$EXERCISE_ID:$SUBMISSION_ID", payload.registrationKey)
        assertEquals(COURSE_ID, payload.courseId)
        assertEquals(COURSE_REVISION, payload.courseRevision)
        assertEquals(EXERCISE_ID, payload.exerciseId)
        assertEquals(SUBMISSION_ID, payload.submissionId)
        assertEquals(CALLBACK_URL, payload.callbackUrl)
        assertEquals(CAPABILITY, payload.capability)
        assertEquals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(archive)), payload.archiveSha256)
        assertEquals(ARCHIVE_FILENAME, payload.filename)
        assertEquals(listOf(12L, 13L), payload.submitterIds)
        assertEquals("LIVE", payload.origin)
        assertEquals(NOW_MILLIS + 30L * 86_400_000 - 5 * 60 * 1000L, payload.expiresAtMillis)
    }

    @Test
    fun `the requested expiry stays under the backend ceiling despite clock skew`() {
        val upstream = UpstreamStub()
        withAdapter(upstream) { postArchive() }

        val payload = Json.decodeFromString<ManualGradingRegistrationPayload>(upstream.registrations.single().body)
        val backendCeiling = NOW_MILLIS + 30L * 86_400_000
        assertTrue(payload.expiresAtMillis <= backendCeiling - 60_000, "an adapter clock a minute ahead still registers")
    }

    @Test
    fun `an archive larger than the streaming buffer is hashed correctly`() {
        val upstream = UpstreamStub()
        val large = ByteArray(1_048_576) { index -> (index % 97).toByte() }
        withAdapter(upstream) {
            val response =
                client.post("$ASSESS_PATH?submission_url=${encoded(submissionUrl)}") {
                    header(HttpHeaders.Authorization, bearer())
                    setBody(multipart(ARCHIVE_FILENAME, large))
                }

            assertContains(response.bodyAsText(), """content="accepted"""")
        }

        val payload = Json.decodeFromString<ManualGradingRegistrationPayload>(upstream.registrations.single().body)
        assertEquals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(large)), payload.archiveSha256)
    }

    @Test
    fun `re-registering the same submission is left to the backend`() {
        val upstream = UpstreamStub()
        withAdapter(upstream) {
            assertContains(postArchive().bodyAsText(), """content="accepted"""")
            assertContains(postArchive().bodyAsText(), """content="accepted"""")
        }

        assertEquals(2, upstream.registrations.size)
        assertEquals(upstream.registrations[0].body, upstream.registrations[1].body)
    }

    @Test
    fun `the capability reaches the backend only in the registration body`() {
        val upstream = UpstreamStub()
        withAdapter(upstream) { postArchive() }

        val registration = upstream.registrations.single()
        assertFalse(registration.url.contains(CAPABILITY))
        val body = Json.decodeFromString<JsonObject>(registration.body)
        assertEquals(setOf("capability"), body.filterValues { it.toString().contains(CAPABILITY) }.keys)
        val courseLookup = upstream.requests.single { it.url.contains("/exercises/") }
        assertFalse(courseLookup.url.contains(CAPABILITY))
    }

    @Test
    fun `an unsigned grade request is rejected before any upstream call`() {
        val upstream = UpstreamStub()
        withAdapter(upstream) {
            val response = postArchive(authorization = null)

            assertEquals(HttpStatusCode.Unauthorized, response.status)
            assertEquals("", response.bodyAsText())
        }
        assertTrue(upstream.requests.isEmpty())
    }

    @Test
    fun `a grade request signed by another key is rejected`() {
        val upstream = UpstreamStub()
        withAdapter(upstream) {
            val response = postArchive(authorization = bearer(signedToken(key = otherKeys.private)))

            assertEquals(HttpStatusCode.Unauthorized, response.status)
        }
        assertTrue(upstream.requests.isEmpty())
    }

    @Test
    fun `an expired grade request is rejected`() {
        val upstream = UpstreamStub()
        withAdapter(upstream) {
            val expired = signedToken(expiresAtSeconds = NOW_MILLIS / 1_000 - 3_600)

            assertEquals(HttpStatusCode.Unauthorized, postArchive(authorization = bearer(expired)).status)
        }
        assertTrue(upstream.requests.isEmpty())
    }

    @Test
    fun `a submission with more than one file is not registered`() {
        val upstream = UpstreamStub(submissionBody = submissionJson(filenames = listOf(ARCHIVE_FILENAME, "notes.txt")))
        withAdapter(upstream) { assertFailed(postArchive()) }

        assertTrue(upstream.registrations.isEmpty())
    }

    @Test
    fun `a submission without an archive is not registered`() {
        val upstream = UpstreamStub(submissionBody = submissionJson(filenames = listOf("solution.py")))
        withAdapter(upstream) { assertFailed(postArchive()) }

        assertTrue(upstream.registrations.isEmpty())
    }

    @Test
    fun `a posted file that A plus did not record is not registered`() {
        val upstream = UpstreamStub()
        withAdapter(upstream) { assertFailed(postArchive(filename = "other.zip")) }

        assertTrue(upstream.registrations.isEmpty())
    }

    @Test
    fun `a grade request without a file is not registered`() {
        val upstream = UpstreamStub()
        withAdapter(upstream) {
            val response =
                client.post("$ASSESS_PATH?submission_url=${encoded(submissionUrl)}") {
                    header(HttpHeaders.Authorization, bearer())
                    setBody(MultiPartFormDataContent(formData { append("lang", "en") }))
                }

            assertFailed(response)
        }
        assertTrue(upstream.registrations.isEmpty())
    }

    @Test
    fun `an archive larger than the cap is not registered`() {
        val upstream = UpstreamStub()
        withAdapter(upstream, maxArchiveBytes = 1_024) { assertFailed(postArchive()) }

        assertTrue(upstream.registrations.isEmpty())
    }

    @Test
    fun `a failing course lookup stops the registration`() {
        val upstream = UpstreamStub(courseStatus = HttpStatusCode.NotFound, courseBody = """{"code":"not_found"}""")
        withAdapter(upstream) { assertFailed(postArchive()) }

        assertTrue(upstream.registrations.isEmpty())
    }

    @Test
    fun `a conflicting registration leaves the A+ submission untouched`() {
        val upstream = UpstreamStub(registrationStatus = HttpStatusCode.Conflict)
        withAdapter(upstream) {
            val response = postArchive()

            // A+ updates the submission only from a 2xx body: an error page would mark an already
            // graded submission errored and drop its points, a conflict status leaves it as it is.
            assertEquals(HttpStatusCode.Conflict, response.status)
            val body = response.bodyAsText()
            assertFalse(body.contains(CAPABILITY))
            assertFalse(body.contains(REGISTRATION_SECRET))
        }

        assertEquals(1, upstream.registrations.size)
    }

    @Test
    fun `an intake that outlives its budget answers before A plus gives up`() {
        val upstream = UpstreamStub(graderDelayMillis = 30_000)
        withAdapter(upstream, intakeBudgetMillis = 100) { assertFailed(postArchive()) }

        assertTrue(upstream.registrations.isEmpty())
    }

    @Test
    fun `an unavailable A plus stops the registration`() {
        val upstream = UpstreamStub(graderStatus = HttpStatusCode.ServiceUnavailable, graderBody = "unavailable")
        withAdapter(upstream) { assertFailed(postArchive()) }

        assertTrue(upstream.registrations.isEmpty())
    }

    @Test
    fun `a submission URL without a token is not registered`() {
        val upstream = UpstreamStub()
        withAdapter(upstream) {
            val response =
                client.post("$ASSESS_PATH?submission_url=${encoded(CALLBACK_URL)}") {
                    header(HttpHeaders.Authorization, bearer())
                    setBody(multipart(ARCHIVE_FILENAME))
                }

            assertFailed(response)
        }
        assertTrue(upstream.requests.isEmpty())
    }

    @Test
    fun `a submission URL outside the configured A+ origins is never fetched`() {
        val upstream = UpstreamStub()
        withAdapter(upstream) {
            val internal = "http://backend:8088/api/internal/manual-grading/capabilities?token=$CAPABILITY"
            val response =
                client.post("$ASSESS_PATH?submission_url=${encoded(internal)}") {
                    header(HttpHeaders.Authorization, bearer())
                    setBody(multipart(ARCHIVE_FILENAME))
                }

            assertFailed(response)
        }
        assertTrue(upstream.requests.isEmpty())
    }

    @Test
    fun `a submission URL from another host than the recorded submission is not registered`() {
        val upstream =
            UpstreamStub(graderBody = graderJson(submissionUrl = "https://evil.example/api/v2/submissions/501/"))
        withAdapter(upstream) { assertFailed(postArchive()) }

        assertTrue(upstream.registrations.isEmpty())
    }

    private suspend fun assertFailed(response: HttpResponse) {
        val page = response.bodyAsText()
        assertEquals(HttpStatusCode.OK, response.status)
        assertFalse(page.contains("""content="accepted""""), "an error page must not be accepted")
        assertFalse(page.contains(CAPABILITY), "an error page must not leak the capability")
        assertFalse(page.contains(REGISTRATION_SECRET), "an error page must not leak the registration secret")
    }

    private suspend fun ApplicationTestBuilder.postArchive(
        authorization: String? = bearer(),
        filename: String = ARCHIVE_FILENAME,
    ): HttpResponse =
        client.post("$ASSESS_PATH?submission_url=${encoded(submissionUrl)}&max_points=10") {
            authorization?.let { header(HttpHeaders.Authorization, it) }
            setBody(multipart(filename))
        }

    private fun multipart(
        filename: String,
        content: ByteArray = archive,
    ) = MultiPartFormDataContent(
        formData {
            append("lang", "en")
            append(
                "archive",
                content,
                Headers.build {
                    append(HttpHeaders.ContentType, "application/zip")
                    append(HttpHeaders.ContentDisposition, """filename="$filename"""")
                },
            )
        },
    )

    private fun encoded(value: String): String = java.net.URLEncoder.encode(value, Charsets.UTF_8)

    private fun withAdapter(
        upstream: UpstreamStub,
        maxArchiveBytes: Long = AdapterConfig.DEFAULT_MAX_ARCHIVE_BYTES,
        intakeBudgetMillis: Long = 12_000,
        block: suspend ApplicationTestBuilder.() -> Unit,
    ) = testApplication {
        val runtime = runtime(upstream, maxArchiveBytes, intakeBudgetMillis)
        application { adapterModule(runtime) }
        block()
    }
}
