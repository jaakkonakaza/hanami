package fi.aalto.cs.hanami.adapter

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.Json
import java.net.URI
import java.net.URLEncoder

/**
 * Reads the authoritative facts of an A+ submission.
 *
 * Request parameters and multipart field names are attacker-visible, so submission and exercise
 * identity, the submitters, and the file list all come from A+ itself.
 */
class AplusSubmissionClient(
    private val client: HttpClient,
    private val maxResponseBytes: Int = MAX_RESPONSE_BYTES,
) {
    @Suppress("TooGenericExceptionCaught")
    suspend fun facts(callback: SubmissionCallback): AplusSubmissionFacts =
        try {
            read(callback)
        } catch (error: CancellationException) {
            throw error
        } catch (error: AssessException) {
            throw error
        } catch (error: Exception) {
            throw AssessException(
                "A+ submission lookup failed: ${sanitizedFailure(error, listOf(callback.capability))}",
            )
        }

    private suspend fun read(callback: SubmissionCallback): AplusSubmissionFacts {
        val grader = decode(client.get(callback.requestUrl), AplusGraderView.serializer(), "grader")
        requireGraderCallback(callback, grader.submission.id)
        val detailUrl = tokenized(sameOrigin(callback, grader.submission.url), callback.capability)
        val submission = decode(client.get(detailUrl), AplusSubmissionView.serializer(), "submission")
        val filename = singleArchive(submission)
        val submitterIds =
            submission.submitters
                .map(AplusSubmitter::id)
                .distinct()
                .sorted()
        if (submitterIds.isEmpty()) throw AssessException("A+ submission has no submitters")
        if (submitterIds.any { it <= 0 }) throw AssessException("A+ submission has an invalid submitter id")
        return AplusSubmissionFacts(
            submissionId = grader.submission.id,
            exerciseId = grader.exercise.id,
            filename = filename,
            submitterIds = submitterIds,
        )
    }

    private fun singleArchive(submission: AplusSubmissionView): String {
        if (submission.files.size != 1) {
            throw AssessException("manual grading requires exactly one submitted file, got ${submission.files.size}")
        }
        val filename = submission.files.single().filename
        if (!filename.endsWith(ARCHIVE_SUFFIX, ignoreCase = true)) {
            throw AssessException("manual grading requires a $ARCHIVE_SUFFIX archive")
        }
        if (filename.isBlank() || filename.length > MAX_FILENAME_CHARS) {
            throw AssessException("A+ reported an unusable archive filename")
        }
        return filename
    }

    private fun requireGraderCallback(
        callback: SubmissionCallback,
        submissionId: Long,
    ) {
        if (submissionId <= 0) throw AssessException("A+ reported an invalid submission id")
        val path = URI(callback.callbackUrl).path.trimEnd('/')
        if (path != "/api/v2/submissions/$submissionId/grader") {
            throw AssessException("submission_url does not address the grader callback of submission $submissionId")
        }
    }

    private fun sameOrigin(
        callback: SubmissionCallback,
        submissionUrl: String,
    ): URI {
        val expected = URI(callback.callbackUrl)
        val actual =
            runCatching { URI(submissionUrl) }
                .getOrElse { throw AssessException("A+ reported an invalid submission URL") }
        val sameHost =
            actual.scheme.equals(expected.scheme, ignoreCase = true) &&
                actual.host.equals(expected.host, ignoreCase = true) &&
                actual.port == expected.port &&
                actual.userInfo == null
        if (!sameHost) throw AssessException("A+ reported a submission URL outside the callback origin")
        return actual
    }

    private fun tokenized(
        url: URI,
        capability: String,
    ): String {
        val separator = if (url.rawQuery.isNullOrEmpty()) "?" else "&"
        return "$url$separator" + "token=" + URLEncoder.encode(capability, Charsets.UTF_8)
    }

    private suspend fun <T> decode(
        response: HttpResponse,
        serializer: DeserializationStrategy<T>,
        resource: String,
    ): T {
        if (!response.status.isSuccess()) {
            response.readBoundedBody(MAX_ERROR_BODY_BYTES)
            throw AssessException("A+ $resource request returned ${response.status.value}")
        }
        val body = response.readBoundedBody(maxResponseBytes)
        return runCatching { json.decodeFromString(serializer, body) }
            .getOrElse { throw AssessException("A+ $resource response is not in the expected format") }
    }

    companion object {
        const val MAX_RESPONSE_BYTES = 1024 * 1024
        const val MAX_ERROR_BODY_BYTES = 2_048
        const val MAX_FILENAME_CHARS = 512
        const val ARCHIVE_SUFFIX = ".zip"

        val json = Json { ignoreUnknownKeys = true }
    }
}
