package fi.aalto.cs.hanami.http

import fi.aalto.cs.hanami.validation.isJavaScriptSafePositiveInteger
import io.ktor.http.HttpHeaders
import io.ktor.server.application.ApplicationCall

internal fun parseRevision(call: ApplicationCall): Long? = parseStrongNumericEtag(call.request.headers[HttpHeaders.IfMatch])

internal fun parseStrongNumericEtag(value: String?): Long? {
    val match = value?.trim()?.let(STRONG_NUMERIC_ETAG::matchEntire) ?: return null
    return match.groupValues[1].toLongOrNull()?.takeIf(Long::isJavaScriptSafePositiveInteger)
}

private val STRONG_NUMERIC_ETAG = Regex("\"([0-9]+)\"")
