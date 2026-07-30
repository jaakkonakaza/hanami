package fi.aalto.cs.hanami.http

import fi.aalto.cs.hanami.auth.FrontendSessionService
import fi.aalto.cs.hanami.auth.Identity
import fi.aalto.cs.hanami.auth.MissingTokenException
import fi.aalto.cs.hanami.auth.ResolvedFrontendSession
import io.ktor.http.HttpHeaders
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.createRouteScopedPlugin
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.util.AttributeKey

internal const val FRONTEND_SERVICE_HEADER = "X-Hanami-Frontend-Secret"

private val frontendSessionKey = AttributeKey<ResolvedFrontendSession>("frontend-session")
private val frontendSessionIdKey = AttributeKey<String>("frontend-session-id")

internal val FrontendServiceAuthentication =
    createRouteScopedPlugin(
        name = "FrontendServiceAuthentication",
        createConfiguration = ::FrontendAuthenticationConfiguration,
    ) {
        val sessions = requireNotNull(pluginConfig.sessions) { "Frontend session service is required" }
        onCall { call ->
            sessions.verifyServiceSecret(call.request.headers[FRONTEND_SERVICE_HEADER])
        }
    }

internal val FrontendSessionAuthentication =
    createRouteScopedPlugin(
        name = "FrontendSessionAuthentication",
        createConfiguration = ::FrontendAuthenticationConfiguration,
    ) {
        val sessions = requireNotNull(pluginConfig.sessions) { "Frontend session service is required" }
        onCall { call ->
            val method =
                call.request.httpMethod.value
                    .lowercase()
            val path = call.request.path()
            if (isFrontendServiceOnly(method, path)) return@onCall
            val sessionId = call.requireFrontendSessionId()
            call.attributes.put(frontendSessionIdKey, sessionId)
            if (method == "delete" && path == "/internal/frontend/session") return@onCall
            call.attributes.put(frontendSessionKey, sessions.resolve(sessionId))
        }
    }

internal class FrontendAuthenticationConfiguration {
    var sessions: FrontendSessionService? = null
}

internal fun ApplicationCall.frontendTokenOrNull(): String? = attributes.getOrNull(frontendSessionKey)?.token

internal fun ApplicationCall.frontendIdentityOrNull(): Identity? = attributes.getOrNull(frontendSessionKey)?.identity

internal fun ApplicationCall.frontendSessionIdOrNull(): String? = attributes.getOrNull(frontendSessionIdKey)

internal fun ApplicationCall.requireFrontendSessionId(): String = parseBearerToken(request.headers[HttpHeaders.Authorization]) ?: throw MissingTokenException()

private fun parseBearerToken(value: String?): String? =
    value
        ?.takeIf { it.startsWith("Bearer ") }
        ?.removePrefix("Bearer ")
        ?.trim()
        ?.takeIf(String::isNotEmpty)

private val serviceOnlyRoutes =
    setOf(
        "post" to "/internal/frontend/sessions",
        "get" to "/internal/frontend/openapi.json",
        "get" to "/internal/frontend/courses/all",
        "post" to "/internal/frontend/lti/nonces",
    )

internal fun isFrontendServiceOnly(
    method: String,
    path: String,
): Boolean =
    method to path in serviceOnlyRoutes ||
        (
            method == "get" &&
                path.removePrefix(PUBLIC_COURSE_BY_SLUG_PREFIX).let { slug ->
                    path.startsWith(PUBLIC_COURSE_BY_SLUG_PREFIX) &&
                        slug.isNotEmpty() &&
                        '/' !in slug
                }
        )

private const val PUBLIC_COURSE_BY_SLUG_PREFIX = "/internal/frontend/courses/all/"
