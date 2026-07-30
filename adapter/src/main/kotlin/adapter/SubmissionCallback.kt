package fi.aalto.cs.hanami.adapter

import java.net.URI
import java.net.URLDecoder

/**
 * The `submission_url` A+ passes to the service, split into its addressable and secret halves.
 *
 * [requestUrl] keeps the capability token for authenticated reads; [callbackUrl] is the query-free
 * URL Hanami stores and later posts the grade to.
 */
data class SubmissionCallback(
    val requestUrl: String,
    val callbackUrl: String,
    val capability: String,
) {
    override fun toString(): String = "SubmissionCallback(callbackUrl=$callbackUrl, capability=$REDACTED)"

    companion object {
        const val MAX_SUBMISSION_URL_CHARS = 2_048

        /**
         * Splits the URL A+ passed, refusing anything outside [allowedOrigins].
         *
         * The adapter fetches this URL, so the origin check happens before the value is used for
         * anything: without it a signed request could aim the adapter at any host reachable from
         * the deployment network.
         */
        fun parse(
            submissionUrl: String?,
            allowedOrigins: Set<String>,
        ): SubmissionCallback {
            val raw = submissionUrl?.trim().orEmpty()
            if (raw.isEmpty()) throw AssessException("submission_url is missing")
            if (raw.length > MAX_SUBMISSION_URL_CHARS) throw AssessException("submission_url is too long")
            val uri =
                runCatching { URI(raw) }.getOrElse { throw AssessException("submission_url is not a valid URL") }
            val scheme = uri.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") throw AssessException("submission_url must use HTTP or HTTPS")
            if (uri.host.isNullOrBlank()) throw AssessException("submission_url must have a host")
            if (uri.userInfo != null) throw AssessException("submission_url must not contain user info")
            if (uri.fragment != null) throw AssessException("submission_url must not contain a fragment")
            val origin =
                runCatching { uri.origin() }.getOrElse { throw AssessException("submission_url is not a valid URL") }
            if (origin !in allowedOrigins) throw AssessException("submission_url is not on a configured A+ origin")
            val capability =
                queryParameter(uri.rawQuery, "token")
                    ?: throw AssessException("submission_url does not carry a grading token")
            if (capability.isBlank()) throw AssessException("submission_url carries a blank grading token")
            val callbackUrl = URI(uri.scheme, uri.authority, uri.path, null, null).toString()
            return SubmissionCallback(requestUrl = raw, callbackUrl = callbackUrl, capability = capability)
        }

        private fun queryParameter(
            rawQuery: String?,
            name: String,
        ): String? =
            rawQuery
                ?.split('&')
                ?.firstNotNullOfOrNull { pair ->
                    val separator = pair.indexOf('=')
                    if (separator < 0 || decode(pair.substring(0, separator)) != name) {
                        null
                    } else {
                        decode(pair.substring(separator + 1))
                    }
                }

        private fun decode(value: String): String = runCatching { URLDecoder.decode(value, Charsets.UTF_8) }.getOrElse { value }
    }
}
