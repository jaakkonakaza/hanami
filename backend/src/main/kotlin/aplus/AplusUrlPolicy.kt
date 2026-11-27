package fi.aalto.cs.hanami.aplus

import java.net.URI

internal class AplusUrlPolicy(
    private val base: AplusClient.ParsedBaseUrl,
    webUrl: String,
) {
    private val internalOrigin = URI(base.webUrl)
    private val publicOrigin = URI(webUrl)

    fun validateAplusUrl(raw: String): String {
        val resolved =
            runCatching { URI("${base.webUrl}/${base.apiPath.trimStart('/')}").resolve(raw) }
                .getOrElse { throw AplusException("A+ returned an invalid URL") }
        val normalized = normalize(resolved, "A+ returned an invalid URL")
        requireConfiguredOrigin(normalized)
        return normalized.toString()
    }

    fun resolveRequestUrl(raw: String): String = internalUrl(URI(validateAplusUrl(raw))).toString()

    private fun requireConfiguredOrigin(uri: URI) {
        val scheme = uri.scheme?.lowercase()
        if (scheme !in setOf("http", "https") ||
            uri.userInfo != null ||
            uri.host.isNullOrBlank() ||
            uri.fragment != null ||
            !isConfiguredOrigin(uri)
        ) {
            throw AplusException("A+ returned a cross-origin URL")
        }
    }

    private fun isConfiguredOrigin(uri: URI): Boolean = sameOrigin(uri, internalOrigin) || sameOrigin(uri, publicOrigin)

    private fun internalUrl(uri: URI): URI =
        if (sameOrigin(uri, internalOrigin)) {
            uri
        } else {
            URI("${base.webUrl}${uri.rawPath}${uri.rawQuery?.let { "?$it" }.orEmpty()}")
        }

    private fun sameOrigin(
        left: URI,
        right: URI,
    ): Boolean =
        left.scheme.equals(right.scheme, ignoreCase = true) &&
            left.host?.equals(right.host, ignoreCase = true) == true &&
            effectivePort(left) == effectivePort(right)

    private fun effectivePort(uri: URI): Int =
        when {
            uri.port >= 0 -> uri.port
            uri.scheme.equals("https", ignoreCase = true) -> 443
            else -> 80
        }

    private fun normalize(
        uri: URI,
        message: String,
    ): URI {
        if (uri.rawPath.contains('%', ignoreCase = true)) {
            val decoded = uri.path
            val normalizedDecoded = URI(null, null, decoded, null).normalize().path
            if (decoded != normalizedDecoded) throw AplusException(message)
        }
        val normalized = uri.normalize()
        if (normalized.fragment != null) throw AplusException(message)
        return normalized
    }
}
