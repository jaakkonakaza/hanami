package fi.aalto.cs.hanami.adapter

import java.net.URLEncoder

const val REDACTED = "[redacted]"

/**
 * Strips capability tokens and configured secrets from text that reaches a log or an error body.
 *
 * Upstream failures quote the request URL, which carries the capability as a query token, so every
 * message crossing a trust boundary passes through here.
 */
fun redact(
    text: String?,
    secrets: List<String>,
): String {
    var sanitized = text.orEmpty()
    secrets.filter(String::isNotEmpty).forEach { secret ->
        sanitized = sanitized.replace(secret, REDACTED)
        sanitized = sanitized.replace(URLEncoder.encode(secret, Charsets.UTF_8), REDACTED)
    }
    return sanitized.replace(TOKEN_QUERY_PARAMETER, "token=$REDACTED")
}

/** Describes a failure without its cause: retaining the cause could echo a capability into a log. */
fun sanitizedFailure(
    error: Throwable,
    secrets: List<String>,
): String {
    val message = redact(error.message, secrets)
    return listOfNotNull(error::class.simpleName, message.takeIf { it.isNotEmpty() }).joinToString(": ")
}

private val TOKEN_QUERY_PARAMETER = Regex("""token=[^\s&"'\])]*""")
