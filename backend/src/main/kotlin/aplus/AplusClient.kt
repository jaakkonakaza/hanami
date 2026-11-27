package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.hanami.grading.DefiniteGradePublicationRejection
import fi.aalto.cs.hanami.outbound.applyHanamiOkHttpDefaults
import fi.aalto.cs.hanami.outbound.readBoundedBody
import io.ktor.client.*
import io.ktor.client.engine.*
import io.ktor.client.engine.okhttp.*
import io.ktor.client.plugins.*
import io.ktor.client.plugins.compression.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.plugins.resources.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.utils.io.cancel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Semaphore
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNamingStrategy
import java.io.IOException
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

open class AplusException(
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

class AplusUnauthorizedException :
    AplusException("A+ rejected the token"),
    DefiniteGradePublicationRejection

class AplusForbiddenException :
    AplusException("A+ denied access"),
    DefiniteGradePublicationRejection

class AplusNotFoundException :
    AplusException("A+ resource was not found"),
    DefiniteGradePublicationRejection

class AplusUpstreamException(
    status: HttpStatusCode,
) : AplusException("A+ returned an unexpected $status response")

open class AplusWriteException(
    status: HttpStatusCode,
    val detail: String,
) : AplusException("A+ write failed with $status")

class AplusWriteRejectedException(
    status: HttpStatusCode,
    detail: String,
) : AplusWriteException(status, detail),
    DefiniteGradePublicationRejection

internal fun aplusHttpEngine(): HttpClientEngine = OkHttp.create { config { applyHanamiOkHttpDefaults() } }

internal data class AplusClientSettings(
    val connectTimeoutMillis: Long = 5_000,
    val socketTimeoutMillis: Long = 60_000,
    val requestTimeoutMillis: Long = 120_000,
    val maxRedirects: Int = 3,
    val maxErrorBodyBytes: Int = 4_096,
    val maxResponseBodyBytes: Int = 25 * 1024 * 1024,
    val maxPaginationBodyBytes: Long = 100L * 1024 * 1024,
    val maxPaginationPages: Int = 1_000,
    val maxPaginationResults: Int = 100_000,
    val maxConcurrentRequests: Int = 8,
    val onRequestDurationMillis: (Long) -> Unit = {},
)

@OptIn(ExperimentalSerializationApi::class)
internal class AplusClient(
    baseUrl: String,
    engine: HttpClientEngine = aplusHttpEngine(),
    webUrl: String? = null,
    private val settings: AplusClientSettings = AplusClientSettings(),
) : AutoCloseable {
    private val maxRedirects = settings.maxRedirects
    private val maxResponseBodyBytes = settings.maxResponseBodyBytes
    private val maxPaginationBodyBytes = settings.maxPaginationBodyBytes
    private val maxPaginationPages = settings.maxPaginationPages
    private val maxPaginationResults = settings.maxPaginationResults
    private val onRequestDurationMillis = settings.onRequestDurationMillis

    init {
        require(settings.connectTimeoutMillis > 0) { "A+ connection timeout must be positive" }
        require(settings.socketTimeoutMillis > 0) { "A+ socket timeout must be positive" }
        require(settings.requestTimeoutMillis > 0) { "A+ request timeout must be positive" }
        require(settings.maxRedirects >= 0) { "A+ redirect limit must not be negative" }
        require(settings.maxErrorBodyBytes > 0) { "A+ error body limit must be positive" }
        require(settings.maxResponseBodyBytes > 0) { "A+ response body limit must be positive" }
        require(settings.maxPaginationBodyBytes >= settings.maxResponseBodyBytes) {
            "A+ pagination body limit must be at least the response body limit"
        }
        require(settings.maxPaginationPages > 0) { "A+ pagination page limit must be positive" }
        require(settings.maxPaginationResults > 0) { "A+ pagination result limit must be positive" }
        require(settings.maxConcurrentRequests > 0) { "A+ request concurrency must be positive" }
    }

    private val unauthorizedListeners = CopyOnWriteArrayList<(String) -> Unit>()
    private val requestStartedAt = ConcurrentHashMap<io.ktor.client.call.HttpClientCall, Long>()
    private val requestPermits = ConcurrentHashMap<io.ktor.client.call.HttpClientCall, Unit>()
    private val requestGate = Semaphore(settings.maxConcurrentRequests)

    data class ParsedBaseUrl(
        val protocol: URLProtocol,
        val host: String,
        val port: Int,
        val apiPath: String,
    ) {
        val webUrl: String
            get() {
                val portPart = if (port == 0 || port == protocol.defaultPort) "" else ":$port"
                return "${protocol.name}://$host$portPart"
            }
    }

    val base: ParsedBaseUrl = parseBaseUrl(baseUrl)
    val webUrl: String = parseWebUrl(webUrl ?: base.webUrl)
    private val urls = AplusUrlPolicy(base, this.webUrl)
    private val pagination =
        AplusPagination(
            aplus = this,
            maxResponseBodyBytes = maxResponseBodyBytes,
            maxPaginationBodyBytes = maxPaginationBodyBytes,
            maxPaginationPages = maxPaginationPages,
            maxPaginationResults = maxPaginationResults,
        )

    @PublishedApi
    internal val responses =
        AplusResponseDecoder(settings.maxErrorBodyBytes) { token ->
            unauthorizedListeners.forEach { it(token) }
        }

    @PublishedApi
    internal val wireJson =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
            namingStrategy = JsonNamingStrategy.SnakeCase
        }

    val client: HttpClient =
        HttpClient(engine) {
            install(Resources)
            install(ContentNegotiation) {
                json(wireJson)
            }
            install(ContentEncoding) {
                gzip()
            }
            install(HttpTimeout) {
                this.connectTimeoutMillis = settings.connectTimeoutMillis
                this.socketTimeoutMillis = settings.socketTimeoutMillis
                this.requestTimeoutMillis = settings.requestTimeoutMillis
            }
            followRedirects = false
            defaultRequest {
                url {
                    protocol = base.protocol
                    host = base.host
                    port = base.port
                    path(base.apiPath)
                }
            }
        }

    fun HttpRequestBuilder.auth(token: String) {
        header(HttpHeaders.Authorization, "Token $token")
    }

    suspend fun get(
        url: String,
        token: String? = null,
    ): HttpResponse {
        var current = urls.resolveRequestUrl(url)
        repeat(maxRedirects + 1) { redirectCount ->
            val response =
                request {
                    client.get(current) {
                        if (token != null) auth(token)
                    }
                }
            if (response.status.value !in 300..399) {
                verify(response, token)
                return response
            }
            try {
                if (redirectCount == maxRedirects) {
                    throw AplusException("A+ returned too many redirects")
                }
                val location =
                    response.headers[HttpHeaders.Location]
                        ?: throw AplusException("A+ returned a redirect without a location")
                val resolved =
                    urls.resolveRedirect(
                        response.call.request.url
                            .toString(),
                        location,
                    )
                current = urls.resolveRequestUrl(resolved)
            } finally {
                response.bodyAsChannel().cancel()
                complete(response)
            }
        }
        error("unreachable")
    }

    suspend inline fun <reified Res : Any, reified Body : Any> postJson(
        resource: Res,
        token: String,
        body: Body,
    ) {
        val response =
            request {
                client.post(resource) {
                    auth(token)
                    contentType(ContentType.Application.Json)
                    setBody(body)
                }
            }
        try {
            responses.verifyWrite(response, token)
        } finally {
            complete(response)
        }
    }

    suspend inline fun <reified Res : Any, reified R : Any> getBody(
        resource: Res,
        token: String,
        maxBytes: Int = maxResponseBodyBytes,
        notifyUnauthorizedListeners: Boolean = true,
    ): R {
        require(maxBytes in 1..maxResponseBodyBytes) {
            "A+ per-call response body limit must be positive and no larger than the global limit"
        }
        val response =
            request { client.get(resource) { auth(token) } }.also {
                verify(it, token.takeIf { notifyUnauthorizedListeners })
            }
        return decodeBody(response, maxBytes)
    }

    suspend inline fun <reified Res : Any, reified R : Any> getFirstPageResults(
        resource: Res,
        token: String,
        maxResults: Int,
    ): List<R> {
        val response =
            request { client.get(resource) { auth(token) } }.also {
                verify(it, token)
            }
        return pagination.firstPage<R>(response, maxResults)
    }

    suspend inline fun <reified Res : Any, reified R : Any> getPagedResults(
        resource: Res,
        token: String,
        maxResults: Int = maxPaginationResults,
    ): List<R> {
        val firstResponse =
            request { client.get(resource) { auth(token) } }.also {
                verify(it, token)
            }
        return pagination.allPages<R>(firstResponse, token, maxResults)
    }

    @PublishedApi
    internal fun resolvePageUrl(
        next: String,
        current: String,
    ): String = urls.resolvePageUrl(next, current)

    fun validateAplusUrl(raw: String): String = urls.validateAplusUrl(raw)

    suspend fun readBodyAsText(
        response: HttpResponse,
        maxBytes: Int,
    ): String {
        require(maxBytes > 0) { "A+ response body limit must be positive" }
        try {
            val text = response.readBoundedBody(maxBytes + 1)
            if (text.toByteArray().size > maxBytes) throw AplusException("A+ response body is too large")
            return text
        } finally {
            complete(response)
        }
    }

    @PublishedApi
    internal suspend inline fun <reified R : Any> decodeBody(
        response: HttpResponse,
        maxBytes: Int,
    ): R {
        val body = readBoundedResponse(response, maxBytes)
        return decodeResponse { wireJson.decodeFromString(body) }
    }

    @PublishedApi
    internal suspend inline fun <reified R : Any> decodePage(
        response: HttpResponse,
        remainingBytes: Long,
    ): DecodedAplusPage<R> {
        val bodyLimit = minOf(maxResponseBodyBytes.toLong(), remainingBytes).toInt()
        val body = readBoundedResponse(response, bodyLimit)
        return DecodedAplusPage(decodeResponse { wireJson.decodeFromString(body) }, body.toByteArray().size.toLong())
    }

    @PublishedApi
    internal suspend fun readBoundedResponse(
        response: HttpResponse,
        maxBytes: Int,
    ): String {
        try {
            val body = response.readBoundedBody(maxBytes + 1)
            if (body.toByteArray().size > maxBytes) throw AplusException("A+ response body is too large")
            return body
        } finally {
            complete(response)
        }
    }

    @PublishedApi
    @Suppress("TooGenericExceptionCaught")
    internal inline fun <T> decodeResponse(block: () -> T): T =
        try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (error: AplusException) {
            throw error
        } catch (error: Exception) {
            throw AplusException("A+ response could not be decoded", error)
        }

    private suspend fun request(block: suspend () -> HttpResponse): HttpResponse {
        val startedAt = System.nanoTime()
        requestGate.acquire()
        var handedOff = false
        return try {
            block().also {
                requestStartedAt[it.call] = startedAt
                requestPermits[it.call] = Unit
                handedOff = true
            }
        } catch (error: AplusException) {
            onRequestDurationMillis((System.nanoTime() - startedAt) / 1_000_000)
            throw error
        } catch (error: IOException) {
            onRequestDurationMillis((System.nanoTime() - startedAt) / 1_000_000)
            throw AplusException("A+ request failed", error)
        } finally {
            if (!handedOff) requestGate.release()
        }
    }

    internal fun complete(response: HttpResponse) {
        requestStartedAt.remove(response.call)?.let { startedAt ->
            onRequestDurationMillis((System.nanoTime() - startedAt) / 1_000_000)
        }
        if (requestPermits.remove(response.call) != null) requestGate.release()
    }

    @PublishedApi
    internal suspend fun verify(
        response: HttpResponse,
        token: String?,
    ) {
        var accepted = false
        try {
            responses.verify(response, token)
            accepted = true
        } finally {
            if (!accepted) complete(response)
        }
    }

    fun addUnauthorizedListener(listener: (String) -> Unit): AutoCloseable {
        unauthorizedListeners += listener
        return AutoCloseable { unauthorizedListeners -= listener }
    }

    override fun close() {
        unauthorizedListeners.clear()
        requestStartedAt.clear()
        client.close()
    }

    companion object {
        fun parseBaseUrl(url: String): ParsedBaseUrl {
            val uri = runCatching { URI(url) }.getOrElse { throw IllegalArgumentException("invalid A+ base URL", it) }
            require(uri.scheme.equals("http", true) || uri.scheme.equals("https", true)) { "A+ base URL must use HTTP(S)" }
            require(!uri.host.isNullOrBlank() && uri.userInfo == null && uri.query == null && uri.fragment == null) {
                "A+ base URL must be an absolute URL without credentials, query, or fragment"
            }
            require(uri.port == -1 || uri.port in 1..65_535) { "A+ base URL must have a valid port" }
            val protocol = if (uri.scheme.equals("http", true)) URLProtocol.HTTP else URLProtocol.HTTPS
            val host = uri.host
            val port = uri.port.coerceAtLeast(0)
            val configuredPath = uri.rawPath
            require(uri.normalize().rawPath == configuredPath) { "A+ base URL must not contain dot segments" }
            require('%' !in configuredPath) { "A+ base URL path must not use percent encoding" }
            val rawPath = configuredPath.ifBlank { "/api/v2/" }
            val apiPath = rawPath.trim('/').ifBlank { "api/v2" }.plus('/')
            return ParsedBaseUrl(protocol, host, port, apiPath)
        }

        private fun parseWebUrl(url: String): String {
            val uri = runCatching { URI(url) }.getOrElse { throw IllegalArgumentException("invalid A+ web URL", it) }
            require(uri.scheme.equals("http", true) || uri.scheme.equals("https", true)) {
                "A+ web URL must use HTTP(S)"
            }
            require(
                !uri.host.isNullOrBlank() &&
                    uri.userInfo == null &&
                    uri.query == null &&
                    uri.fragment == null &&
                    (uri.path.isNullOrEmpty() || uri.path == "/"),
            ) { "A+ web URL must be an origin" }
            val port = if (uri.port >= 0) ":${uri.port}" else ""
            return "${uri.scheme.lowercase()}://${uri.host.lowercase()}$port"
        }
    }
}
