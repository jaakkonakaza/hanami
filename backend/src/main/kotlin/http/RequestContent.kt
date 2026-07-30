package fi.aalto.cs.hanami.http

import io.ktor.http.ContentType
import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.UnsupportedMediaTypeException
import io.ktor.server.request.contentType
import io.ktor.server.request.receiveText

suspend fun ApplicationCall.receiveJsonText(): String {
    val contentType = request.contentType().withoutParameters()
    if (!contentType.match(ContentType.Application.Json)) throw UnsupportedMediaTypeException(contentType)
    return receiveText()
}
