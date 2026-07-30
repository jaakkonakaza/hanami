package fi.aalto.cs.hanami.auth

import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post

internal fun Route.ltiReplayProtectionRoutes(replayProtection: LtiReplayProtectionService) {
    post("/lti/nonces") {
        replayProtection.consume(call.receive<ConsumeLtiNonceRequest>())
        call.respond(HttpStatusCode.NoContent)
    }
}
