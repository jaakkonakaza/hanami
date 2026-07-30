package fi.aalto.cs.hanami.http

import fi.aalto.cs.hanami.auth.ForbiddenException
import fi.aalto.cs.hanami.auth.Identity
import fi.aalto.cs.hanami.auth.MissingTokenException
import fi.aalto.cs.hanami.auth.Role
import fi.aalto.cs.hanami.auth.SessionService
import fi.aalto.cs.hanami.courses.AuthorizedCourseRequest
import fi.aalto.cs.hanami.courses.CourseSettingsService
import io.ktor.http.HttpHeaders
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.path

class CourseAuthorizer(
    private val sessions: SessionService,
    private val courseSettings: CourseSettingsService,
) {
    suspend fun authorize(
        token: String,
        resolvedIdentity: Identity?,
        courseId: Long,
        minimumRole: Role,
    ): AuthorizedCourseRequest {
        val identity = resolvedIdentity ?: sessions.identify(token)
        val role = identity.roleFor(courseId)
        if (role < minimumRole) throw ForbiddenException(courseId, role)
        val entry = courseSettings.get(courseId)
        if (role < Role.ASSISTANT && !entry.listed) throw ForbiddenException(courseId, role)
        return AuthorizedCourseRequest(entry, token, identity, role)
    }
}

internal fun parseAuthorizationToken(value: String?): String? =
    value
        ?.takeIf { it.startsWith("Token ") }
        ?.removePrefix("Token ")
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

fun ApplicationCall.requireToken(): String {
    frontendTokenOrNull()?.let { return it }
    if (request.path().startsWith("/internal/frontend/")) throw MissingTokenException()
    return parseAuthorizationToken(request.headers[HttpHeaders.Authorization]) ?: throw MissingTokenException()
}

suspend fun ApplicationCall.authenticatedIdentity(sessions: SessionService): Identity = frontendIdentityOrNull() ?: sessions.identify(requireToken())

suspend fun ApplicationCall.requireRole(
    authorizer: CourseAuthorizer,
    courseId: Long,
    minimumRole: Role,
): String = authorizeCourse(authorizer, courseId, minimumRole).token

suspend fun ApplicationCall.authorizeCourse(
    authorizer: CourseAuthorizer,
    courseId: Long,
    minimumRole: Role,
): AuthorizedCourseRequest = authorizer.authorize(requireToken(), frontendIdentityOrNull(), courseId, minimumRole)
