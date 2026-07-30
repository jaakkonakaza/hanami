package fi.aalto.cs.hanami.adapter

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.delay
import java.net.URI
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64

const val REGISTRATION_SECRET = "adapter-registration-secret-0123456789"
const val CAPABILITY = "capability-token-value"
const val SUBMISSION_ID = 501L
const val EXERCISE_ID = 100L
const val COURSE_ID = 7L
const val COURSE_REVISION = 12L
const val APLUS_ORIGIN = "https://plus.example"
const val APLUS_UID = "aplus"
const val CALLBACK_URL = "$APLUS_ORIGIN/api/v2/submissions/$SUBMISSION_ID/grader"
const val ARCHIVE_FILENAME = "signal-lost.zip"
const val NOW_MILLIS = 1_784_000_000_000L

// EXERCISE_HTTP_TIMEOUT in aplus/settings.py: how long A+ waits for an exercise service answer
// before giving up on a request it will not retry.
const val APLUS_EXERCISE_HTTP_TIMEOUT_MILLIS = 15_000L

val submissionUrl = "$CALLBACK_URL?token=$CAPABILITY"

val fixedClock: Clock = Clock.fixed(Instant.ofEpochMilli(NOW_MILLIS), ZoneOffset.UTC)

val aplusKeys: KeyPair = generateKeys()

val otherKeys: KeyPair = generateKeys()

fun generateKeys(): KeyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()

fun pem(keys: KeyPair): String =
    "-----BEGIN PUBLIC KEY-----\n" +
        Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(keys.public.encoded) +
        "\n-----END PUBLIC KEY-----\n"

/**
 * Mints a token in the shape aplus-auth produces for an A+ service request.
 *
 * Those tokens carry the A+ UID as both issuer and subject and, unless the operator narrows it,
 * `aud` from `DEFAULT_AUD_UID`. They carry no lifetime claims at all, which is why both default to
 * absent here.
 */
fun signedToken(
    key: PrivateKey = aplusKeys.private,
    algorithm: String = "RS256",
    signatureAlgorithm: String = "SHA256withRSA",
    issuer: String = APLUS_UID,
    subject: String = APLUS_UID,
    audience: String = "unknown",
    expiresAtSeconds: Long? = null,
    issuedAtSeconds: Long? = null,
): String {
    val header = encode("""{"typ":"JWT","alg":"$algorithm"}""")
    val claims =
        listOfNotNull(
            """"iss":"$issuer"""",
            """"sub":"$subject"""",
            """"aud":"$audience"""",
            issuedAtSeconds?.let { """"iat":$it""" },
            expiresAtSeconds?.let { """"exp":$it""" },
        )
    val payload = encode(claims.joinToString(",", prefix = "{", postfix = "}"))
    val signature =
        Signature.getInstance(signatureAlgorithm).run {
            initSign(key)
            update("$header.$payload".toByteArray(Charsets.US_ASCII))
            sign()
        }
    return "$header.$payload.${Base64.getUrlEncoder().withoutPadding().encodeToString(signature)}"
}

fun bearer(token: String = signedToken()): String = "Bearer $token"

private fun encode(value: String): String = Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray(Charsets.UTF_8))

fun graderJson(
    submissionId: Long = SUBMISSION_ID,
    exerciseId: Long = EXERCISE_ID,
    submissionUrl: String = "$APLUS_ORIGIN/api/v2/submissions/$submissionId/",
): String =
    """
    {
      "url": "$APLUS_ORIGIN/api/v2/submissions/$submissionId/grader",
      "submission": {"id": $submissionId, "url": "$submissionUrl", "html_url": "$APLUS_ORIGIN/s/$submissionId"},
      "exercise": {"id": $exerciseId, "url": "$APLUS_ORIGIN/api/v2/exercises/$exerciseId/"},
      "is_graded": false
    }
    """.trimIndent()

fun submissionJson(
    filenames: List<String> = listOf(ARCHIVE_FILENAME),
    submitterIds: List<Long> = listOf(13, 12),
): String {
    val files =
        filenames.joinToString(", ") { filename ->
            """{"filename": "$filename", "param_name": "archive"}"""
        }
    val submitters = submitterIds.joinToString(", ") { id -> """{"id": $id, "username": "user$id"}""" }
    return """{"id": $SUBMISSION_ID, "files": [$files], "submitters": [$submitters], "status": "waiting"}"""
}

fun courseJson(): String = """{"courseId": $COURSE_ID, "courseRevision": $COURSE_REVISION}"""

data class RecordedRequest(
    val method: String,
    val url: String,
    val secretHeader: String?,
    val body: String,
)

class UpstreamStub(
    val graderStatus: HttpStatusCode = HttpStatusCode.OK,
    val graderDelayMillis: Long = 0,
    val graderBody: String = graderJson(),
    val submissionStatus: HttpStatusCode = HttpStatusCode.OK,
    val submissionBody: String = submissionJson(),
    val courseStatus: HttpStatusCode = HttpStatusCode.OK,
    val courseBody: String = courseJson(),
    val registrationStatus: HttpStatusCode = HttpStatusCode.Created,
) {
    val requests = mutableListOf<RecordedRequest>()

    val registrations get() = requests.filter { it.url.contains("/manual-grading/capabilities") }

    fun client(): HttpClient =
        HttpClient(
            MockEngine { request ->
                requests += record(request)
                when {
                    request.url.encodedPath.endsWith("/grader") -> {
                        delay(graderDelayMillis)
                        respondJson(graderStatus, graderBody)
                    }

                    request.url.encodedPath.startsWith("/api/v2/submissions/") -> {
                        respondJson(submissionStatus, submissionBody)
                    }

                    request.url.encodedPath.endsWith("/course") -> {
                        respondJson(courseStatus, courseBody)
                    }

                    request.url.encodedPath.endsWith("/capabilities") -> {
                        respondJson(registrationStatus, """{"registrationKey": "live"}""")
                    }

                    else -> {
                        respondError(HttpStatusCode.NotFound)
                    }
                }
            },
        )

    private fun record(request: HttpRequestData): RecordedRequest =
        RecordedRequest(
            method = request.method.value,
            url = request.url.toString(),
            secretHeader = request.headers[HanamiBackendClient.REGISTRATION_SECRET_HEADER],
            body = (request.body as? TextContent)?.text.orEmpty(),
        )
}

private fun MockRequestHandleScope.respondJson(
    status: HttpStatusCode,
    body: String,
) = respond(
    ByteReadChannel(body.toByteArray()),
    status,
    headersOf(HttpHeaders.ContentType, "application/json"),
)

fun runtime(
    upstream: UpstreamStub,
    maxArchiveBytes: Long = AdapterConfig.DEFAULT_MAX_ARCHIVE_BYTES,
    intakeBudgetMillis: Long = 12_000,
): AdapterRuntime {
    val client = upstream.client()
    val config =
        AdapterConfig(
            aplusPublicKey = rsaPublicKey(pem(aplusKeys)),
            aplusOrigins = setOf(URI(APLUS_ORIGIN).origin()),
            aplusUid = APLUS_UID,
            audience = null,
            backendUrl = URI("http://backend:8088"),
            registrationSecret = REGISTRATION_SECRET,
            maxArchiveBytes = maxArchiveBytes,
            capabilityLifetimeMillis = 30L * 86_400_000,
            connectTimeoutMillis = 5_000,
            requestTimeoutMillis = 10_000,
            socketTimeoutMillis = 10_000,
            intakeBudgetMillis = intakeBudgetMillis,
        )
    return AdapterRuntime(
        config = config,
        verifier = AplusJwtVerifier(config.aplusPublicKey, config.aplusUid, config.audience, fixedClock),
        aplus = AplusSubmissionClient(client),
        backend = HanamiBackendClient(client, config.backendUrl, config.registrationSecret),
        clock = fixedClock,
        client = client,
    )
}
