package fi.aalto.cs.hanami.preferences

import fi.aalto.cs.hanami.auth.SessionService
import fi.aalto.cs.hanami.http.authenticatedIdentity
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.patch

internal fun Route.preferenceRoutes(
    sessions: SessionService,
    preferences: PreferencesService,
) {
    get("/preferences") {
        val identity = call.authenticatedIdentity(sessions)
        call.respond(preferences.get(identity.userId))
    }

    patch("/preferences") {
        val identity = call.authenticatedIdentity(sessions)
        call.respond(preferences.patch(identity.userId, call.receive<UserPreferencesPatch>()))
    }
}
