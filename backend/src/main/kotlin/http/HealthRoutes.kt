package fi.aalto.cs.hanami.http

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.route

internal fun Route.healthRoutes(readiness: suspend () -> Boolean) {
    route("/health") {
        get("/live") {
            call.respondText("ok\n")
        }
        get("/ready") {
            if (readiness()) {
                call.respondText("ok\n")
            } else {
                call.respondText("not ready\n", status = HttpStatusCode.ServiceUnavailable)
            }
        }
    }
}

internal fun Route.metricsRoutes(scrape: () -> String) {
    get("/metrics") {
        call.respondText(
            scrape(),
            ContentType.parse("text/plain; version=0.0.4; charset=utf-8"),
        )
    }
}
