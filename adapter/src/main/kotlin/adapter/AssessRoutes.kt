package fi.aalto.cs.hanami.adapter

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.PartData
import io.ktor.http.toHttpDate
import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.callid.callId
import io.ktor.server.request.receiveMultipart
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.util.date.GMTDate
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import org.slf4j.LoggerFactory
import java.net.URI
import java.security.MessageDigest
import java.util.HexFormat

const val ASSESS_PATH = "/assess"

private const val MAX_POST_URL_CHARS = 2_048
private const val ARCHIVE_BUFFER_BYTES = 64 * 1024

// A+ regenerates its cached copy of an exercise page as soon as the page has no future Expires
// stamp, which would mean one round trip per student view. mooc-grader caches for 15 minutes.
private const val PAGE_CACHE_MILLIS = 15 * 60 * 1000L

// The backend refuses an expiry beyond its own ceiling, which it samples after the adapter stamps
// the payload. With both lifetimes at their equal defaults the margin is the only room for clock
// skew between hosts.
private const val CAPABILITY_EXPIRY_MARGIN_MILLIS = 5 * 60 * 1000L

// Ktor applies formFieldLimit to every multipart part, so it has to clear the archive cap. The
// headroom keeps the streamed byte count below as the limit that reports an oversized archive.
private const val MULTIPART_HEADROOM_BYTES = 1024L * 1024

private val log = LoggerFactory.getLogger("fi.aalto.cs.hanami.adapter.assess")

/**
 * The exercise service A+ calls.
 *
 * `GET` renders the upload form, `POST` registers the stored submission for manual grading. The
 * accepted response is emitted only after Hanami has durably accepted the capability.
 */
fun Route.assessRoutes(runtime: AdapterRuntime) {
    route(ASSESS_PATH) {
        get {
            if (!call.verified(runtime)) return@get
            call.respondExercisePage(runtime)
        }
        post {
            if (!call.verified(runtime)) return@post
            call.registerSubmission(runtime)
        }
    }
}

/**
 * Renders the upload form with the cache headers A+ needs.
 *
 * Without an `Expires` stamp A+ re-fetches the page for every student view; with it the page is
 * fetched once per cache window. A+ echoes the `Last-Modified` value it stored, so an unchanged
 * page can answer `304` and let A+ keep the copy it already has.
 */
private suspend fun ApplicationCall.respondExercisePage(runtime: AdapterRuntime) {
    val postUrl = request.queryParameters["post_url"].orEmpty()
    if (!isAplusUrl(postUrl, runtime.config.aplusOrigins)) {
        respondFailure("post_url is missing or not on a configured A+ origin")
        return
    }
    val lastModified = GMTDate(runtime.startedAtMillis).toHttpDate()
    response.header(HttpHeaders.LastModified, lastModified)
    response.header(HttpHeaders.Expires, GMTDate(runtime.clock.millis() + PAGE_CACHE_MILLIS).toHttpDate())
    if (request.headers[HttpHeaders.IfModifiedSince] == lastModified) {
        respond(HttpStatusCode.NotModified)
        return
    }
    respondText(ExercisePages.form(postUrl), ContentType.Text.Html, HttpStatusCode.OK)
}

@Suppress("TooGenericExceptionCaught")
private suspend fun ApplicationCall.registerSubmission(runtime: AdapterRuntime) {
    var capability: String? = null
    try {
        withTimeout(runtime.config.intakeBudgetMillis) {
            val callback =
                SubmissionCallback.parse(request.queryParameters["submission_url"], runtime.config.aplusOrigins)
            capability = callback.capability
            val facts = runtime.aplus.facts(callback)
            val archiveSha256 = hashArchive(runtime.config.maxArchiveBytes, facts.filename)
            val course = runtime.backend.course(facts.exerciseId)
            runtime.backend.register(
                ManualGradingRegistrationPayload(
                    registrationKey = "live:${course.courseId}:${facts.exerciseId}:${facts.submissionId}",
                    courseId = course.courseId,
                    courseRevision = course.courseRevision,
                    exerciseId = facts.exerciseId,
                    submissionId = facts.submissionId,
                    callbackUrl = callback.callbackUrl,
                    capability = callback.capability,
                    archiveSha256 = archiveSha256,
                    filename = facts.filename,
                    submitterIds = facts.submitterIds,
                    origin = ManualGradingRegistrationPayload.LIVE_ORIGIN,
                    expiresAtMillis =
                        runtime.clock.millis() + runtime.config.capabilityLifetimeMillis -
                            CAPABILITY_EXPIRY_MARGIN_MILLIS,
                ),
            )
            log.info("Registered submission {} of exercise {} for manual grading", facts.submissionId, facts.exerciseId)
        }
        respondText(ExercisePages.accepted(), ContentType.Text.Html, HttpStatusCode.OK)
    } catch (error: TimeoutCancellationException) {
        respondFailure("the intake did not finish in time: ${sanitizedFailure(error, secrets(runtime, capability))}")
    } catch (error: CancellationException) {
        throw error
    } catch (error: AssessConflictException) {
        respondConflict(redact(error.message, secrets(runtime, capability)))
    } catch (error: AssessException) {
        respondFailure(redact(error.message, secrets(runtime, capability)))
    } catch (error: Exception) {
        respondFailure(sanitizedFailure(error, secrets(runtime, capability)))
    }
}

private fun secrets(
    runtime: AdapterRuntime,
    capability: String?,
): List<String> = listOfNotNull(capability, runtime.config.registrationSecret)

/**
 * Streams the multipart archive through a SHA-256 digest.
 *
 * The archive is never buffered as a whole and never written to disk: Hanami downloads it from A+
 * again at grading time and matches this hash.
 */
private suspend fun ApplicationCall.hashArchive(
    maxArchiveBytes: Long,
    expectedFilename: String,
): String {
    val digest = MessageDigest.getInstance("SHA-256")
    var archiveBytes = -1L
    val multipart = receiveMultipart(formFieldLimit = maxArchiveBytes + MULTIPART_HEADROOM_BYTES)
    while (true) {
        val part = multipart.readPart() ?: break
        try {
            if (part is PartData.FileItem) {
                if (archiveBytes >= 0) throw AssessException("the grade request carried more than one file")
                if (part.originalFileName != expectedFilename) {
                    throw AssessException("the posted file is not the archive A+ recorded for the submission")
                }
                archiveBytes = digest.consume(part, maxArchiveBytes)
            }
        } finally {
            part.release()
        }
    }
    if (archiveBytes < 0) throw AssessException("the grade request carried no archive")
    if (archiveBytes == 0L) throw AssessException("the posted archive is empty")
    return HexFormat.of().formatHex(digest.digest())
}

private suspend fun MessageDigest.consume(
    part: PartData.FileItem,
    maxArchiveBytes: Long,
): Long {
    val channel = part.provider()
    val buffer = ByteArray(ARCHIVE_BUFFER_BYTES)
    var total = 0L
    while (true) {
        when (val read = channel.readAvailable(buffer, 0, buffer.size)) {
            -1 -> {
                break
            }

            0 -> {
                if (!channel.awaitContent()) break
            }

            else -> {
                total += read
                if (total > maxArchiveBytes) {
                    throw AssessException("the posted archive exceeds the $maxArchiveBytes byte limit")
                }
                update(buffer, 0, read)
            }
        }
    }
    return total
}

private suspend fun ApplicationCall.verified(runtime: AdapterRuntime): Boolean {
    try {
        runtime.verifier.verify(request.headers[HttpHeaders.Authorization])
    } catch (error: JwtVerificationException) {
        log.warn("Rejected an unauthenticated A+ request: {}", error.message)
        respondText("", ContentType.Text.Plain, HttpStatusCode.Unauthorized)
        return false
    }
    return true
}

private suspend fun ApplicationCall.respondFailure(reason: String) {
    log.warn("Manual grading intake failed: {}", reason)
    respondText(ExercisePages.failed(callId), ContentType.Text.Html, HttpStatusCode.OK)
}

private suspend fun ApplicationCall.respondConflict(reason: String) {
    log.warn("Manual grading intake conflicted: {}", reason)
    respondText("", ContentType.Text.Plain, HttpStatusCode.Conflict)
}

private fun isAplusUrl(
    value: String,
    allowedOrigins: Set<String>,
): Boolean {
    if (value.isEmpty() || value.length > MAX_POST_URL_CHARS) return false
    val uri = runCatching { URI(value) }.getOrNull() ?: return false
    return runCatching { uri.origin() }.getOrNull() in allowedOrigins
}
