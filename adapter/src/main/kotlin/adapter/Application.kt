package fi.aalto.cs.hanami.adapter

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.application.install
import io.ktor.server.plugins.callid.CallId
import io.ktor.server.plugins.callid.callIdMdc
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import org.slf4j.event.Level
import java.util.UUID

@Suppress("TooGenericExceptionCaught")
fun Application.module() {
    val runtime = AdapterRuntime.create(AdapterConfig.fromEnvironment())
    try {
        adapterModule(runtime)
    } catch (error: Exception) {
        runCatching(runtime::close).exceptionOrNull()?.let(error::addSuppressed)
        throw error
    }
}

fun Application.adapterModule(runtime: AdapterRuntime) {
    install(CallId) {
        retrieveFromHeader(HttpHeaders.XRequestId)
        verify { it.length in 1..128 && it.matches(Regex("^[A-Za-z0-9._:-]+$")) }
        generate { UUID.randomUUID().toString() }
        replyToHeader(HttpHeaders.XRequestId)
    }
    install(CallLogging) {
        level = Level.INFO
        callIdMdc("call-id")
        // A null status means the call never produced a response.
        filter { call -> (call.response.status()?.value ?: 500) >= 400 }
    }
    monitor.subscribe(ApplicationStopped) { runtime.close() }
    routing {
        assessRoutes(runtime)
        healthRoutes()
    }
}

private fun Route.healthRoutes() {
    route("/health") {
        get("/live") {
            call.respondText("ok\n", ContentType.Text.Plain)
        }
        get("/ready") {
            call.respondText("ok\n", ContentType.Text.Plain)
        }
    }
}
