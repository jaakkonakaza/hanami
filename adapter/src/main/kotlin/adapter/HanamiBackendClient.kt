package fi.aalto.cs.hanami.adapter

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import java.net.URI

/**
 * Registers capabilities with Hanami over the deployment-internal network.
 *
 * The registration secret is sent as a header and never enters a message: failures are reported by
 * status code only.
 */
class HanamiBackendClient(
    private val client: HttpClient,
    private val backendUrl: URI,
    private val registrationSecret: String,
) {
    suspend fun course(exerciseId: Long): ManualGradingCourseResponse {
        val response =
            request("course lookup") {
                client.get(endpoint("exercises/$exerciseId/course")) {
                    header(REGISTRATION_SECRET_HEADER, registrationSecret)
                }
            }
        if (!response.status.isSuccess()) {
            response.readBoundedBody(MAX_ERROR_BODY_BYTES)
            throw AssessException(
                "Hanami course lookup for exercise $exerciseId returned ${response.status.value}",
            )
        }
        val body = response.readBoundedBody(MAX_RESPONSE_BYTES)
        return runCatching { json.decodeFromString<ManualGradingCourseResponse>(body) }
            .getOrElse { throw AssessException("Hanami course lookup returned an unexpected body") }
    }

    suspend fun register(payload: ManualGradingRegistrationPayload) {
        val response =
            request("capability registration") {
                client.post(endpoint("capabilities")) {
                    header(REGISTRATION_SECRET_HEADER, registrationSecret)
                    contentType(ContentType.Application.Json)
                    setBody(json.encodeToString(ManualGradingRegistrationPayload.serializer(), payload))
                }
            }
        if (response.status.isSuccess()) {
            response.readBoundedBody(MAX_RESPONSE_BYTES)
            return
        }
        response.readBoundedBody(MAX_ERROR_BODY_BYTES)
        if (response.status == HttpStatusCode.Conflict) {
            throw AssessConflictException(
                "Hanami rejected the registration of submission ${payload.submissionId} as conflicting",
            )
        }
        throw AssessException(
            "Hanami capability registration returned ${response.status.value} " +
                "for submission ${payload.submissionId}",
        )
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun request(
        operation: String,
        send: suspend () -> HttpResponse,
    ): HttpResponse =
        try {
            send()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            throw AssessException("Hanami $operation failed: ${sanitizedFailure(error, listOf(registrationSecret))}")
        }

    private fun endpoint(path: String): String = "${backendUrl.toString().trimEnd('/')}/api/internal/manual-grading/$path"

    companion object {
        const val REGISTRATION_SECRET_HEADER = "X-Hanami-Manual-Grading-Secret"
        const val MAX_RESPONSE_BYTES = 64 * 1024
        const val MAX_ERROR_BODY_BYTES = 2_048

        val json = Json { ignoreUnknownKeys = true }
    }
}
