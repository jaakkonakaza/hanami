package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.http.FRONTEND_SERVICE_HEADER
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders

internal fun HttpRequestBuilder.frontendSessionHeader(token: String) {
    frontendServiceHeader()
    header(HttpHeaders.Authorization, "Bearer ${testFrontendSessionId(token)}")
}

internal fun HttpRequestBuilder.frontendServiceHeader() {
    header(FRONTEND_SERVICE_HEADER, TEST_FRONTEND_SERVICE_SECRET)
}
