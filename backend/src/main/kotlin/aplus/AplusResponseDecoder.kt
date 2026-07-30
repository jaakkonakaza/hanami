package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.hanami.outbound.readBoundedBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import io.ktor.utils.io.cancel

internal class AplusResponseDecoder(
    private val maxErrorBodyBytes: Int,
    private val onUnauthorized: (String) -> Unit,
) {
    suspend fun verify(
        response: HttpResponse,
        token: String? = null,
    ) {
        when (response.status) {
            HttpStatusCode.OK -> {
                return
            }

            HttpStatusCode.Unauthorized -> {
                response.bodyAsChannel().cancel()
                token?.let(onUnauthorized)
                throw AplusUnauthorizedException()
            }

            HttpStatusCode.Forbidden -> {
                response.bodyAsChannel().cancel()
                throw AplusForbiddenException()
            }

            HttpStatusCode.NotFound -> {
                response.bodyAsChannel().cancel()
                throw AplusNotFoundException()
            }

            else -> {
                response.bodyAsChannel().cancel()
                throw AplusUpstreamException(response.status)
            }
        }
    }

    suspend fun verifyWrite(
        response: HttpResponse,
        token: String? = null,
    ) {
        if (response.status.isSuccess()) {
            response.bodyAsChannel().cancel()
            return
        }
        when (response.status) {
            HttpStatusCode.Unauthorized -> {
                response.bodyAsChannel().cancel()
                token?.let(onUnauthorized)
                throw AplusUnauthorizedException()
            }

            HttpStatusCode.Forbidden -> {
                response.bodyAsChannel().cancel()
                throw AplusForbiddenException()
            }

            HttpStatusCode.NotFound -> {
                response.bodyAsChannel().cancel()
                throw AplusNotFoundException()
            }

            else -> {
                val detail = response.readBoundedBody(maxErrorBodyBytes)
                if (response.status.value in 400..499) {
                    throw AplusWriteRejectedException(response.status, detail)
                }
                throw AplusWriteException(response.status, detail)
            }
        }
    }
}
