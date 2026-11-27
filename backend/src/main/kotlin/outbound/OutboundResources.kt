package fi.aalto.cs.hanami.outbound

import fi.aalto.cs.hanami.validation.InputValidationException
import fi.aalto.cs.hanami.validation.validateInput
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentLength
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeout
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import kotlin.time.Duration.Companion.milliseconds

/** Defines which network destinations a course configuration may reference. */
internal data class OutboundResourcePolicy(
    val allowPrivateUrls: Boolean = false,
) {
    internal fun validateUrl(raw: String) {
        val uri =
            try {
                URI(raw)
            } catch (error: java.net.URISyntaxException) {
                throw InputValidationException("Invalid courseConfigUrl: $raw", error)
            }
        val scheme = uri.scheme?.lowercase()
        validateInput(scheme == "http" || scheme == "https") { "courseConfigUrl must be http(s): $raw" }
        validateInput(uri.rawUserInfo == null) { "courseConfigUrl must not contain user information: $raw" }
        validateInput(uri.rawFragment == null) { "courseConfigUrl must not contain a fragment: $raw" }
        val host = uri.host?.lowercase() ?: throw InputValidationException("courseConfigUrl has no host: $raw")
        validateInput(uri.port == -1 || uri.port in 1..65_535) { "courseConfigUrl has an invalid port: $raw" }
        val rawPath = uri.rawPath.orEmpty()
        validateInput(uri.normalize().rawPath.orEmpty() == rawPath && !hasDotSegment(uri.path.orEmpty())) {
            "courseConfigUrl path must be normalized: $raw"
        }
        if (!allowPrivateUrls && isNonPublicHost(host)) {
            throw InputValidationException("courseConfigUrl points at a non-public host: $raw")
        }
    }

    internal fun validateAddresses(
        host: String,
        addresses: List<InetAddress>,
    ) {
        validateInput(addresses.isNotEmpty()) { "courseConfigUrl host has no addresses: $host" }
        if (allowPrivateUrls) return
        validateInput(addresses.none(::isNonPublicAddress)) {
            "courseConfigUrl resolves to a non-public address: $host"
        }
    }

    internal fun isNonPublicHost(host: String): Boolean {
        val normalized = host.removeSurrounding("[", "]").lowercase()
        return normalized == "localhost" ||
            normalized.endsWith(".localhost") ||
            parseAddress(normalized)?.let(::isNonPublicAddress) == true
    }

    private fun isNonPublicAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress ||
            address.isLoopbackAddress ||
            address.isLinkLocalAddress ||
            address.isSiteLocalAddress ||
            address.isMulticastAddress
        ) {
            return true
        }
        if (address !is Inet4Address && address !is Inet6Address) return true
        return nonPublicAddressRanges.any { address in it }
    }

    private fun parseAddress(host: String): InetAddress? {
        val ipv4 = host.split('.')
        if (ipv4.size == 4 &&
            ipv4.all { part ->
                part.isNotEmpty() && part.all(Char::isDigit) && part.toIntOrNull() in 0..255
            }
        ) {
            return InetAddress.getByAddress(ipv4.map(String::toInt).map(Int::toByte).toByteArray())
        }
        if (':' !in host) return null
        return runCatching { InetAddress.getByName(host.substringBefore('%')) }.getOrNull()
    }

    private fun hasDotSegment(path: String): Boolean = path.split('/').any { it == "." || it == ".." }

    private class AddressRange(
        raw: String,
        private val bitCount: Int,
    ) {
        private val prefix = InetAddress.getByName(raw).address

        operator fun contains(address: InetAddress): Boolean {
            val candidate = address.address
            if (candidate.size != prefix.size) return false
            val bytes = bitCount / 8
            for (index in 0 until bytes) {
                if (candidate[index] != prefix[index]) return false
            }
            val remainingBits = bitCount % 8
            if (remainingBits == 0) return true
            val mask = 0xff shl (8 - remainingBits) and 0xff
            return (candidate[bytes].toInt() and mask) == (prefix[bytes].toInt() and mask)
        }
    }

    companion object {
        val STRICT = OutboundResourcePolicy()

        private val nonPublicAddressRanges =
            listOf(
                AddressRange("0.0.0.0", 8),
                AddressRange("100.64.0.0", 10),
                AddressRange("192.0.0.0", 24),
                AddressRange("192.0.2.0", 24),
                AddressRange("192.88.99.0", 24),
                AddressRange("198.18.0.0", 15),
                AddressRange("198.51.100.0", 24),
                AddressRange("203.0.113.0", 24),
                AddressRange("240.0.0.0", 4),
                AddressRange("::", 96),
                AddressRange("64:ff9b::", 96),
                AddressRange("64:ff9b:1::", 48),
                AddressRange("100::", 64),
                AddressRange("2001::", 32),
                AddressRange("2001:2::", 48),
                AddressRange("2001:20::", 28),
                AddressRange("2001:db8::", 32),
                AddressRange("2002::", 16),
                AddressRange("fc00::", 7),
            )
    }
}

/**
 * Fetches one validated outbound resource without exceeding the caller's byte limit.
 *
 * Implementations validate each redirect before following it and apply the caller's timeout to the
 * complete request.
 */
fun interface OutboundResourceFetcher : AutoCloseable {
    /** Fetches [url] within [maxBytes] and [timeoutMillis]. */
    suspend fun fetch(
        url: String,
        maxBytes: Int,
        timeoutMillis: Long,
    ): ByteArray

    override fun close() {}
}

internal open class OutboundResourceException(
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

internal class ValidatingDns(
    private val delegate: Dns = Dns.SYSTEM,
    policy: OutboundResourcePolicy = OutboundResourcePolicy.STRICT,
    private val validate: (String, List<InetAddress>) -> Unit = policy::validateAddresses,
) : Dns {
    override fun lookup(hostname: String): List<InetAddress> = delegate.lookup(hostname).also { validate(hostname, it) }
}

private const val OKHTTP_MAX_REQUESTS = 64
private const val OKHTTP_MAX_REQUESTS_PER_HOST = 32

/**
 * OkHttp's five-request per-host limit queues requests already admitted by Hanami.
 * Higher dispatcher limits let Hanami control concurrency.
 *
 * Connection retries are disabled because grade POSTs can be replayed.
 * The shared A+ client uses one-shot bodies to prevent HTTP status-based retries.
 */
internal fun OkHttpClient.Builder.applyHanamiOkHttpDefaults() {
    dispatcher(
        Dispatcher().apply {
            maxRequests = OKHTTP_MAX_REQUESTS
            maxRequestsPerHost = OKHTTP_MAX_REQUESTS_PER_HOST
        },
    )
    retryOnConnectionFailure(false)
}

internal fun createOutboundHttpClient(
    policy: OutboundResourcePolicy = OutboundResourcePolicy.STRICT,
    dns: Dns = ValidatingDns(policy = policy),
): HttpClient =
    HttpClient(OkHttp) {
        followRedirects = false
        engine {
            config {
                dns(dns)
                followRedirects(false)
                followSslRedirects(false)
            }
        }
        install(HttpTimeout)
    }

internal class ValidatingOutboundResourceFetcher(
    private val policy: OutboundResourcePolicy = OutboundResourcePolicy.STRICT,
    private val client: HttpClient = createOutboundHttpClient(policy),
) : OutboundResourceFetcher {
    override suspend fun fetch(
        url: String,
        maxBytes: Int,
        timeoutMillis: Long,
    ): ByteArray =
        try {
            policy.validateUrl(url)
            withTimeout(timeoutMillis.milliseconds) {
                fetchFollowingRedirects(url, maxBytes, timeoutMillis)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: OutboundResourceException) {
            throw error
        } catch (error: IOException) {
            throw OutboundResourceException("outbound resource request failed", error)
        }

    private suspend fun fetchFollowingRedirects(
        url: String,
        maxBytes: Int,
        timeoutMillis: Long,
    ): ByteArray {
        var current = url
        repeat(MAX_REDIRECTS + 1) { redirectCount ->
            val response = request(current, timeoutMillis, redirected = redirectCount > 0)
            val redirect = redirectTarget(response, current, redirectCount)
            if (redirect != null) {
                current = redirect
            } else {
                return readResponse(response, maxBytes)
            }
        }
        throw OutboundResourceException("too many outbound resource redirects")
    }

    private suspend fun request(
        url: String,
        timeoutMillis: Long,
        redirected: Boolean,
    ): HttpResponse =
        try {
            client.get(url) {
                timeout {
                    requestTimeoutMillis = timeoutMillis
                    connectTimeoutMillis = timeoutMillis
                    socketTimeoutMillis = timeoutMillis
                }
            }
        } catch (error: InputValidationException) {
            if (!redirected) throw error
            throw OutboundResourceException("outbound resource redirect target is not allowed", error)
        }

    private suspend fun redirectTarget(
        response: HttpResponse,
        currentUrl: String,
        redirectCount: Int,
    ): String? {
        if (response.status.value !in 300..399) return null
        response.bodyAsChannel().cancel(null)
        if (redirectCount >= MAX_REDIRECTS) throw OutboundResourceException("too many outbound resource redirects")
        val location =
            response.headers[HttpHeaders.Location]
                ?: throw OutboundResourceException("outbound resource redirect has no location")
        return try {
            URI(currentUrl).resolve(location).toString().also(policy::validateUrl)
        } catch (error: InputValidationException) {
            throw OutboundResourceException("outbound resource redirect target is not allowed", error)
        } catch (error: IllegalArgumentException) {
            throw OutboundResourceException("outbound resource redirect has an invalid location", error)
        }
    }

    private suspend fun readResponse(
        response: HttpResponse,
        maxBytes: Int,
    ): ByteArray {
        if (response.status != HttpStatusCode.OK) {
            response.bodyAsChannel().cancel(null)
            throw OutboundResourceException("outbound resource returned ${response.status.value}")
        }
        if (response.contentLength()?.let { it > maxBytes } == true) {
            response.bodyAsChannel().cancel(null)
            throw OutboundResourceException("outbound resource is too large")
        }
        val channel = response.bodyAsChannel()
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val count = channel.readAvailable(buffer)
            if (count < 0) return output.toByteArray()
            if (count == 0) continue
            if (output.size() + count > maxBytes) {
                channel.cancel(null)
                throw OutboundResourceException("outbound resource is too large")
            }
            output.write(buffer, 0, count)
        }
    }

    override fun close() {
        client.close()
    }

    private companion object {
        const val MAX_REDIRECTS = 5
    }
}
