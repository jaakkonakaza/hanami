package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.aplus.client.AplusLimits
import fi.aalto.cs.aplus.client.AplusResponse
import fi.aalto.cs.aplus.client.AplusUrlException
import fi.aalto.cs.hanami.grading.DefiniteGradePublicationRejection
import fi.aalto.cs.hanami.outbound.applyHanamiOkHttpDefaults
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.api.Send
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.plugins.compression.ContentEncoding
import io.ktor.http.HttpStatusCode
import io.ktor.http.URLProtocol
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Semaphore
import java.io.IOException
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import fi.aalto.cs.aplus.client.AplusClient as SharedAplusClient
import fi.aalto.cs.aplus.client.AplusException as SharedAplusException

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

/**
 * Hanami supplies admission, metrics, error mapping, and URL aliases.
 * Wire I/O and pagination are shared.
 */
internal class AplusClient(
    baseUrl: String,
    engine: HttpClientEngine = aplusHttpEngine(),
    webUrl: String? = null,
    private val settings: AplusClientSettings = AplusClientSettings(),
) : AutoCloseable {
    private val unauthorizedListeners = CopyOnWriteArrayList<(String) -> Unit>()

    init {
        require(settings.connectTimeoutMillis > 0 && settings.socketTimeoutMillis > 0 && settings.requestTimeoutMillis > 0) {
            "A+ timeouts must be positive"
        }
        require(settings.maxRedirects >= 0) { "A+ redirect limit must not be negative" }
        require(settings.maxPaginationBodyBytes >= settings.maxResponseBodyBytes) {
            "A+ pagination body limit must be at least the response body limit"
        }
    }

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
    private val http =
        HttpClient(engine) {
            install(ContentEncoding) { gzip() }
            install(HttpTimeout) {
                connectTimeoutMillis = settings.connectTimeoutMillis
                socketTimeoutMillis = settings.socketTimeoutMillis
                requestTimeoutMillis = settings.requestTimeoutMillis
            }
            install(admission(Semaphore(settings.maxConcurrentRequests), settings.onRequestDurationMillis))
            followRedirects = false
        }

    private val api =
        SharedAplusClient(
            http,
            baseUrl,
            { null },
            limits =
                AplusLimits(
                    settings.maxResponseBodyBytes,
                    settings.maxErrorBodyBytes,
                    settings.maxPaginationBodyBytes,
                    settings.maxPaginationResults,
                    settings.maxPaginationPages,
                ),
            linkResolver = urls::resolveRequestUrl,
        )

    suspend fun <T> read(
        token: String,
        maxBytes: Int = settings.maxResponseBodyBytes,
        notifyUnauthorizedListeners: Boolean = true,
        block: suspend (SharedAplusClient) -> T,
    ): T {
        require(maxBytes in 1..settings.maxResponseBodyBytes) { "A+ per-call response limit must stay within the global limit" }
        return apiRequest(token, notifyUnauthorizedListeners = notifyUnauthorizedListeners) {
            block(it.withLimits(it.limits.copy(maxResponseBytes = maxBytes)))
        }
    }

    suspend fun <T> write(
        token: String,
        block: suspend (SharedAplusClient) -> T,
    ): T = apiRequest(token, write = true, block = block)

    fun validateAplusUrl(raw: String): String = urls.validateAplusUrl(raw)

    suspend fun readText(
        url: String,
        maxBytes: Int,
        token: String? = null,
    ): AplusResponse<String> = apiRequest(token) { it.readText(url, maxBytes, settings.maxRedirects) }

    suspend fun downloadFile(
        url: String,
        token: String,
        maxBytes: Int,
    ): ByteArray =
        apiRequest(token) {
            try {
                it.readBytes(url, maxBytes, settings.maxRedirects)
            } catch (error: SharedAplusException.LimitExceeded) {
                throw IllegalArgumentException("submission file is too large", error)
            }
        }

    private suspend fun <T> apiRequest(
        token: String?,
        write: Boolean = false,
        notifyUnauthorizedListeners: Boolean = true,
        block: suspend (SharedAplusClient) -> T,
    ): T =
        try {
            block(api.withToken(token))
        } catch (error: CancellationException) {
            throw error
        } catch (error: AplusUrlException) {
            throw AplusException("A+ returned an invalid URL", error)
        } catch (error: SharedAplusException) {
            throw when (error) {
                is SharedAplusException.Unauthorized -> {
                    if (notifyUnauthorizedListeners && token != null) unauthorizedListeners.forEach { it(token) }
                    AplusUnauthorizedException()
                }

                is SharedAplusException.Forbidden -> {
                    AplusForbiddenException()
                }

                is SharedAplusException.NotFound -> {
                    AplusNotFoundException()
                }

                is SharedAplusException.Malformed -> {
                    AplusException("A+ response could not be decoded", error)
                }

                is SharedAplusException.LimitExceeded -> {
                    AplusException("A+ response body is too large", error)
                }

                is SharedAplusException.Pagination -> {
                    AplusException(error.message ?: "A+ pagination failed", error)
                }

                else -> {
                    when {
                        write && error.status.value in 400..499 -> AplusWriteRejectedException(error.status, error.body)
                        write -> AplusWriteException(error.status, error.body)
                        else -> AplusUpstreamException(error.status)
                    }
                }
            }
        } catch (error: IOException) {
            throw AplusException("A+ request failed", error)
        }

    fun addUnauthorizedListener(listener: (String) -> Unit): AutoCloseable {
        unauthorizedListeners += listener
        return AutoCloseable { unauthorizedListeners -= listener }
    }

    override fun close() {
        unauthorizedListeners.clear()
        http.close()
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

/**
 * Each page and redirect hop consumes a semaphore permit until its response body is consumed.
 * Duration includes time spent waiting for a permit.
 */
private fun admission(
    gate: Semaphore,
    onDurationMillis: (Long) -> Unit,
) = createClientPlugin("AplusAdmission") {
    on(Send) { request ->
        val startedAt = System.nanoTime()
        gate.acquire()
        val finished = AtomicBoolean()
        val finish = {
            if (finished.compareAndSet(false, true)) {
                gate.release()
                onDurationMillis((System.nanoTime() - startedAt) / 1_000_000)
            }
        }
        val call = runCatching { proceed(request) }.onFailure { finish() }.getOrThrow()
        call.response.coroutineContext.job
            .invokeOnCompletion { finish() }
        call
    }
}
