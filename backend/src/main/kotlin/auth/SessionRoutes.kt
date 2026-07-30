package fi.aalto.cs.hanami.auth

import fi.aalto.cs.hanami.encoding.encodeInternalJsonResponse
import fi.aalto.cs.hanami.http.authenticatedIdentity
import fi.aalto.cs.hanami.http.requireFrontendSessionId
import fi.aalto.cs.hanami.preferences.PreferencesService
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.openapi.jsonSchema
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.openapi.describe
import io.ktor.utils.io.ExperimentalKtorApi

@OptIn(ExperimentalKtorApi::class)
internal fun Route.sessionRoutes(
    sessions: SessionService,
    preferences: PreferencesService,
) {
    get("/session") {
        val identity = call.authenticatedIdentity(sessions)
        val response =
            MeResponse(
                userId = identity.userId,
                username = identity.username,
                fullName = identity.fullName,
                email = identity.email,
                preferences = preferences.get(identity.userId),
            )
        call.respondText(encodeInternalJsonResponse(MeResponse.serializer(), response), ContentType.Application.Json)
    }.describe {
        responses {
            response(HttpStatusCode.OK.value) {
                description = "Current frontend session"
                schema = jsonSchema<MeResponse>()
            }
        }
    }
}

internal fun Route.frontendSessionRevocationRoute(frontendSessions: FrontendSessionService) {
    delete("/session") {
        frontendSessions.revoke(call.requireFrontendSessionId())
        call.respond(HttpStatusCode.NoContent)
    }
}
