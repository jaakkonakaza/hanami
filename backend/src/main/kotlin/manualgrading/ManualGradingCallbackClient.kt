package fi.aalto.cs.hanami.manualgrading

import fi.aalto.cs.hanami.outbound.applyHanamiOkHttpDefaults
import fi.aalto.cs.hanami.outbound.readBoundedBody
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.forms.submitForm
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.Parameters
import io.ktor.http.isSuccess
import io.ktor.utils.io.cancel
import kotlinx.coroutines.CancellationException
import java.net.URLEncoder

internal class ManualGradingCallbackClient(
    private val client: HttpClient,
    private val maxErrorBodyBytes: Int,
) : AutoCloseable {
    /**
     * Posts the grade to the registered callback.
     *
     * Transport failures are rethrown as [ManualGradingDeliveryException] without a cause: the
     * request URL carries the capability as a query token, and any retained upstream exception
     * could echo it into logs.
     */
    @Suppress("TooGenericExceptionCaught")
    suspend fun post(
        registration: ManualGradingCapabilityRegistration,
        payload: ManualGradePayload,
    ) {
        try {
            postOnce(registration, payload)
        } catch (error: CancellationException) {
            throw error
        } catch (error: ManualGradingException) {
            throw error
        } catch (error: Exception) {
            throw ManualGradingDeliveryException(
                "manual grading callback request failed: ${sanitizedFailure(error, registration.capability)}",
            )
        }
    }

    private suspend fun postOnce(
        registration: ManualGradingCapabilityRegistration,
        payload: ManualGradePayload,
    ) {
        val callbackUrl =
            "${registration.callbackUrl}?token=${URLEncoder.encode(registration.capability, Charsets.UTF_8)}"
        val response =
            client.submitForm(
                url = callbackUrl,
                formParameters =
                    Parameters.build {
                        append("points", payload.points.toString())
                        append("max_points", payload.maxPoints.toString())
                        append("feedback", payload.feedbackHtml)
                        append("grading_data", payload.gradingData)
                        append("notify", "yes")
                    },
            )
        if (response.status.isSuccess()) {
            response.bodyAsChannel().cancel()
            return
        }
        response.readBoundedBody(maxErrorBodyBytes)
        if (response.status.value in 400..499) {
            throw ManualGradingCallbackRejectedException("manual grading callback rejected the request with ${response.status}")
        }
        throw ManualGradingDeliveryException("manual grading callback returned ${response.status}")
    }

    override fun close() = client.close()

    companion object {
        fun createHttpClient(
            connectTimeoutMillis: Long = 5_000,
            requestTimeoutMillis: Long = 30_000,
            socketTimeoutMillis: Long = 30_000,
        ): HttpClient {
            require(connectTimeoutMillis > 0) { "manual grading connection timeout must be positive" }
            require(requestTimeoutMillis > 0) { "manual grading request timeout must be positive" }
            require(socketTimeoutMillis > 0) { "manual grading socket timeout must be positive" }
            return HttpClient(OkHttp) {
                followRedirects = false
                // Grade callback POSTs need the same concurrency limits and retry policy as A+ writes.
                engine { config { applyHanamiOkHttpDefaults() } }
                install(HttpTimeout) {
                    this.connectTimeoutMillis = connectTimeoutMillis
                    this.requestTimeoutMillis = requestTimeoutMillis
                    this.socketTimeoutMillis = socketTimeoutMillis
                }
            }
        }
    }
}

private fun sanitizedFailure(
    error: Exception,
    capability: String,
): String {
    val message =
        error.message
            .orEmpty()
            .replace(capability, REDACTED_CAPABILITY)
            .replace(URLEncoder.encode(capability, Charsets.UTF_8), REDACTED_CAPABILITY)
            .replace(TOKEN_QUERY_PARAMETER, "token=$REDACTED_CAPABILITY")
    return listOfNotNull(error::class.simpleName, message.takeIf { it.isNotEmpty() }).joinToString(": ")
}

private val TOKEN_QUERY_PARAMETER = Regex("""token=[^\s&"'\])]*""")

private const val REDACTED_CAPABILITY = "[redacted]"
